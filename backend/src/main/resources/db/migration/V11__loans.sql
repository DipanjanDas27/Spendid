ALTER TABLE ledger_accounts DROP CONSTRAINT ledger_accounts_kind_check,
    ADD CHECK (kind IN ('BANK','CASH','GENERAL_INCOME','GENERAL_EXPENSE','OPENING_EQUITY',
                        'EVENT_RECEIVABLE','EVENT_PAYABLE','LOAN_RECEIVABLE','LOAN_PAYABLE'));
CREATE UNIQUE INDEX loan_system_accounts ON ledger_accounts(user_id,kind)
    WHERE kind IN ('LOAN_RECEIVABLE','LOAN_PAYABLE');
ALTER TABLE financial_transactions DROP CONSTRAINT financial_transactions_kind_check,
    ADD CHECK (kind IN ('OPENING','INCOME','EXPENSE','TRANSFER','REVERSAL','REFUND','EVENT_EXPENSE',
                        'EVENT_SETTLEMENT','LOAN_ORIGINATION','LOAN_REPAYMENT'));

ALTER TABLE command_receipts DROP CONSTRAINT command_receipts_operation_check,
    ADD CHECK (operation IN ('CREATE_ACCOUNT','UPDATE_ACCOUNT','CREATE_CATEGORY','UPDATE_CATEGORY',
        'CREATE_PAYEE','UPDATE_PAYEE','POST_TRANSACTION','CREATE_EVENT','ADD_PARTICIPANT',
        'RECORD_EVENT_EXPENSE','REVERSE_EVENT_EXPENSE','SETTLE_EVENT','REVERSE_SETTLEMENT','CREATE_LOAN','REPAY_LOAN'));

CREATE TABLE loan_parties (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES users(id),
    name varchar(150) NOT NULL CHECK (btrim(name)<>''),
    UNIQUE(user_id,id)
);

-- The loan and repayment IDs are also the IDs of their canonical transactions.
CREATE TABLE loans (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL,
    party_id uuid NOT NULL,
    direction text NOT NULL CHECK (direction IN ('LENT','BORROWED')),
    principal_amount inr_amount NOT NULL CHECK (principal_amount>0),
    issue_date date NOT NULL CHECK (isfinite(issue_date)),
    currency_code text NOT NULL DEFAULT 'INR' CHECK (currency_code='INR'),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE(user_id,id),
    FOREIGN KEY(user_id,id) REFERENCES financial_transactions(user_id,id),
    FOREIGN KEY(user_id,party_id) REFERENCES loan_parties(user_id,id)
);
CREATE INDEX loans_by_party ON loans(user_id,party_id,direction);

CREATE TABLE loan_repayments (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL,
    loan_id uuid NOT NULL,
    principal_amount inr_amount NOT NULL,
    interest_amount inr_amount NOT NULL,
    repayment_date date NOT NULL CHECK (isfinite(repayment_date)),
    created_at timestamptz NOT NULL DEFAULT now(),
    CHECK (principal_amount + interest_amount > 0 AND principal_amount + interest_amount < 1000000000000000),
    FOREIGN KEY(user_id,id) REFERENCES financial_transactions(user_id,id),
    FOREIGN KEY(user_id,loan_id) REFERENCES loans(user_id,id)
);
CREATE INDEX repayments_by_loan ON loan_repayments(user_id,loan_id,repayment_date);
CREATE TRIGGER immutable_loans BEFORE UPDATE OR DELETE ON loans
    FOR EACH ROW EXECUTE FUNCTION reject_history_change();
CREATE TRIGGER immutable_repayments BEFORE UPDATE OR DELETE ON loan_repayments
    FOR EACH ROW EXECUTE FUNCTION reject_history_change();

CREATE FUNCTION lock_loan() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    PERFORM FROM loans WHERE user_id=NEW.user_id AND id=NEW.loan_id FOR NO KEY UPDATE;
    RETURN NEW;
END $$;
CREATE TRIGGER serialize_repayments BEFORE INSERT ON loan_repayments
    FOR EACH ROW EXECUTE FUNCTION lock_loan();

-- Check both directions of the link. A personal transaction cannot be claimed as a loan later.
CREATE FUNCTION require_loan_header() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (SELECT FROM financial_transactions t JOIN journal_entries j ON j.id=t.id
        WHERE t.user_id=NEW.user_id AND t.id=NEW.id AND t.kind=TG_ARGV[0]
          AND j.posting_xid=pg_current_xact_id()) THEN
        RAISE EXCEPTION 'Missing matching loan transaction' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER loan_header BEFORE INSERT ON loans
    FOR EACH ROW EXECUTE FUNCTION require_loan_header('LOAN_ORIGINATION');
CREATE TRIGGER repayment_header BEFORE INSERT ON loan_repayments
    FOR EACH ROW EXECUTE FUNCTION require_loan_header('LOAN_REPAYMENT');

CREATE FUNCTION check_loan_journal(t financial_transactions) RETURNS void LANGUAGE plpgsql AS $$
DECLARE
    lent boolean;
    payment boolean := t.kind='LOAN_REPAYMENT';
    incoming boolean;
    principal numeric;
    interest numeric;
    posted date;
    lines record;
BEGIN
    IF payment THEN
        SELECT l.direction='LENT',r.principal_amount,r.interest_amount,r.repayment_date
        INTO lent,principal,interest,posted
        FROM loan_repayments r JOIN loans l ON (l.user_id,l.id)=(r.user_id,r.loan_id)
        WHERE r.user_id=t.user_id AND r.id=t.id AND r.repayment_date>=l.issue_date;
    ELSE
        SELECT direction='LENT',principal_amount,0,issue_date INTO lent,principal,interest,posted
        FROM loans WHERE user_id=t.user_id AND id=t.id;
    END IF;
    IF posted IS DISTINCT FROM t.effective_date OR t.replaces IS NOT NULL THEN
        RAISE EXCEPTION 'Missing or mismatched loan record' USING ERRCODE='23514';
    END IF;
    incoming := lent=payment;
    SELECT count(*) n, count(l.category_id) categories,
        count(*) FILTER (WHERE f.opened_on<=posted AND
            (CASE WHEN incoming THEN l.debit_amount ELSE l.credit_amount END)=principal+interest) cash,
        count(*) FILTER (WHERE a.kind=(CASE WHEN lent THEN 'LOAN_RECEIVABLE' ELSE 'LOAN_PAYABLE' END)
            AND (CASE WHEN incoming THEN l.credit_amount ELSE l.debit_amount END)=principal) controls,
        count(*) FILTER (WHERE a.kind=(CASE WHEN lent THEN 'GENERAL_INCOME' ELSE 'GENERAL_EXPENSE' END)
            AND (CASE WHEN incoming THEN l.credit_amount ELSE l.debit_amount END)=interest) interest_lines
    INTO lines FROM journal_lines l JOIN ledger_accounts a ON a.id=l.ledger_account_id
    LEFT JOIN financial_accounts f ON f.ledger_account_id=a.id
    WHERE l.user_id=t.user_id AND l.journal_entry_id=t.id;
    IF lines.categories<>0 OR lines.cash<>1 OR lines.n<>1+(principal>0)::int+(interest>0)::int
       OR (principal>0 AND lines.controls<>1) OR (interest>0 AND lines.interest_lines<>1) THEN
        RAISE EXCEPTION 'Loan journal does not match principal and interest' USING ERRCODE='23514';
    END IF;
END $$;

CREATE VIEW loan_totals AS
    SELECT l.user_id,l.id loan_id,coalesce(sum(r.principal_amount),0) principal_paid,
           coalesce(sum(r.interest_amount),0) interest_paid,
           l.principal_amount-coalesce(sum(r.principal_amount),0) outstanding
    FROM loans l LEFT JOIN loan_repayments r ON (r.user_id,r.loan_id)=(l.user_id,l.id)
    GROUP BY l.id;

CREATE FUNCTION check_principal() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF EXISTS (SELECT FROM loan_totals WHERE user_id=NEW.user_id AND loan_id=NEW.loan_id AND outstanding<0) THEN
        RAISE EXCEPTION 'Repayment exceeds principal' USING ERRCODE='23514';
    END IF;
    RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER loan_principal_limit AFTER INSERT ON loan_repayments
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION check_principal();

CREATE OR REPLACE FUNCTION validate_posting() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    t financial_transactions%ROWTYPE;
    original financial_transactions%ROWTYPE;
    stats record;
BEGIN
    IF TG_TABLE_NAME = 'financial_transactions' THEN
        t := NEW;
    ELSE
        SELECT * INTO STRICT t FROM financial_transactions WHERE id = NEW.journal_entry_id;
    END IF;

    IF t.effective_date > (CURRENT_TIMESTAMP AT TIME ZONE
        (SELECT time_zone FROM users WHERE id = t.user_id))::date THEN
        RAISE EXCEPTION 'Future posting date' USING ERRCODE = '23514';
    END IF;

    IF t.kind IN ('LOAN_ORIGINATION','LOAN_REPAYMENT') THEN
        PERFORM check_loan_journal(t);
        RETURN NULL;
    END IF;

    IF t.kind='EVENT_SETTLEMENT' THEN
        IF NOT EXISTS (SELECT FROM event_settlements WHERE financial_transaction_id=t.id AND user_id=t.user_id) THEN
            RAISE EXCEPTION 'Missing event settlement' USING ERRCODE='23514';
        END IF;
        PERFORM check_settlement(t.id);
        RETURN NULL;
    END IF;

    IF t.kind='EVENT_EXPENSE' THEN
        IF NOT EXISTS (SELECT FROM event_expenses WHERE financial_transaction_id=t.id AND user_id=t.user_id) THEN
            RAISE EXCEPTION 'Missing event expense' USING ERRCODE='23514';
        END IF;
        PERFORM check_event_expense(t.id);
        RETURN NULL;
    END IF;

    -- Require an exact inverse including category attribution and effective date.
    IF t.kind = 'REVERSAL' THEN
        SELECT * INTO STRICT original FROM financial_transactions WHERE id = t.reversal_of;
        IF original.kind IN ('LOAN_ORIGINATION','LOAN_REPAYMENT') THEN
            RAISE EXCEPTION 'Loan corrections deferred' USING ERRCODE='23514';
        END IF;
        IF original.kind='EVENT_SETTLEMENT' AND NOT EXISTS (SELECT FROM event_settlement_reversals
            WHERE financial_transaction_id=t.id AND settlement_id=original.id AND user_id=t.user_id) THEN
            RAISE EXCEPTION 'Missing payment reversal' USING ERRCODE='23514';
        END IF;
        IF original.kind='EVENT_EXPENSE' AND NOT EXISTS (SELECT FROM event_expense_reversals
            WHERE financial_transaction_id=t.id AND expense_id=original.id AND user_id=t.user_id) THEN
            RAISE EXCEPTION 'Missing event reversal' USING ERRCODE='23514';
        END IF;
        IF original.kind = 'EXPENSE' AND has_active_refunds(t.user_id, original.id) THEN
            RAISE EXCEPTION 'Reverse active refunds first' USING ERRCODE = '23514';
        END IF;
        IF original.kind = 'REVERSAL' OR t.effective_date <> original.effective_date
           OR NOT EXISTS (SELECT FROM journal_lines WHERE user_id = t.user_id AND journal_entry_id = original.id)
           OR EXISTS (
               SELECT FROM (
                   SELECT ledger_account_id, category_id, debit_amount, credit_amount, 1 AS copies
                   FROM journal_lines WHERE user_id = t.user_id AND journal_entry_id = original.id
                   UNION ALL
                   SELECT ledger_account_id, category_id, credit_amount, debit_amount, -1
                   FROM journal_lines WHERE user_id = t.user_id AND journal_entry_id = t.id
               ) inverse
               GROUP BY ledger_account_id, category_id, debit_amount, credit_amount
               HAVING sum(copies) <> 0
           ) THEN
            RAISE EXCEPTION 'Invalid reversal' USING ERRCODE = '23514';
        END IF;
        RETURN NULL;
    END IF;

    IF t.kind = 'REFUND' THEN
        SELECT * INTO STRICT original FROM financial_transactions
        WHERE user_id = t.user_id AND id = t.refund_of;
        IF original.kind <> 'EXPENSE' OR t.effective_date < original.effective_date
           OR t.payee_id IS DISTINCT FROM original.payee_id
           OR EXISTS (SELECT FROM financial_transactions WHERE user_id = t.user_id AND reversal_of = original.id)
           OR EXISTS (SELECT FROM refundable_amounts(t.user_id, original.id) WHERE remaining < 0) THEN
            RAISE EXCEPTION 'Invalid merchant refund' USING ERRCODE = '23514';
        END IF;
    END IF;

    IF t.replaces IS NOT NULL AND NOT EXISTS (
        SELECT FROM financial_transactions o
        JOIN financial_transactions r ON r.reversal_of = o.id AND r.user_id = o.user_id
        JOIN journal_entries j ON j.id = r.id
        JOIN journal_entries prior ON prior.id = o.id
        WHERE o.id = t.replaces AND o.user_id = t.user_id AND o.kind NOT IN ('REVERSAL','EVENT_EXPENSE','EVENT_SETTLEMENT')
          AND prior.posting_xid <> pg_current_xact_id()
          AND o.opening_account_id IS NOT DISTINCT FROM t.opening_account_id
          AND j.posting_xid = pg_current_xact_id()
    ) THEN
        RAISE EXCEPTION 'Replacement requires matching atomic reversal' USING ERRCODE = '23514';
    END IF;

    SELECT count(*) AS n, sum(l.debit_amount) AS dr, sum(l.credit_amount) AS cr,
        count(DISTINCT a.id) AS assets,
        count(*) FILTER (WHERE a.id IS NOT NULL AND l.debit_amount > 0) AS asset_dr,
        count(*) FILTER (WHERE a.id IS NOT NULL AND l.credit_amount > 0) AS asset_cr,
        count(*) FILTER (WHERE k.kind = 'GENERAL_INCOME' AND l.credit_amount > 0) AS income,
        count(*) FILTER (WHERE k.kind = 'GENERAL_EXPENSE' AND l.debit_amount > 0) AS expense,
        count(*) FILTER (WHERE k.kind = 'OPENING_EQUITY' AND l.credit_amount > 0) AS equity,
        bool_or(a.id = t.opening_account_id AND a.opened_on = t.effective_date) AS opening_match,
        count(*) FILTER (WHERE k.kind = 'GENERAL_EXPENSE' AND l.credit_amount > 0) AS refund,
        bool_or(a.opened_on > t.effective_date OR
            (l.category_id IS NOT NULL AND k.kind <> 'GENERAL_' || c.kind)) AS invalid
    INTO stats
    FROM journal_lines l
    JOIN ledger_accounts k ON k.id = l.ledger_account_id
    LEFT JOIN financial_accounts a ON a.ledger_account_id = k.id
    LEFT JOIN categories c ON c.id = l.category_id
    WHERE l.user_id = t.user_id AND l.journal_entry_id = t.id;

    IF stats.n < 2 OR stats.dr <> stats.cr OR stats.invalid OR NOT (CASE t.kind
        WHEN 'OPENING' THEN stats.n = 2 AND stats.asset_dr = 1 AND stats.equity = 1
            AND stats.opening_match IS TRUE
        WHEN 'TRANSFER' THEN stats.n = 2 AND stats.assets = 2
            AND stats.asset_dr = 1 AND stats.asset_cr = 1
        WHEN 'INCOME' THEN stats.asset_dr = 1 AND stats.income = stats.n - 1
        WHEN 'REFUND' THEN stats.asset_dr = 1 AND stats.refund = stats.n - 1
        WHEN 'EXPENSE' THEN stats.asset_cr = 1 AND stats.expense = stats.n - 1
        ELSE false END) THEN
        RAISE EXCEPTION 'Missing, unbalanced or misclassified journal' USING ERRCODE = '23514';
    END IF;
    RETURN NULL;
END $$;
