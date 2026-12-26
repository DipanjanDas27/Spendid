ALTER TABLE financial_transactions DROP CONSTRAINT financial_transactions_kind_check,
    ADD CHECK (kind IN ('OPENING','INCOME','EXPENSE','TRANSFER','REVERSAL','REFUND','EVENT_EXPENSE','EVENT_SETTLEMENT'));
ALTER TABLE command_receipts DROP CONSTRAINT command_receipts_operation_check,
    ADD CHECK (operation IN ('CREATE_ACCOUNT','UPDATE_ACCOUNT','CREATE_CATEGORY','UPDATE_CATEGORY',
        'CREATE_PAYEE','UPDATE_PAYEE','POST_TRANSACTION','CREATE_EVENT','ADD_PARTICIPANT',
        'RECORD_EVENT_EXPENSE','REVERSE_EVENT_EXPENSE','SETTLE_EVENT','REVERSE_SETTLEMENT'));

CREATE TABLE event_settlements (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL,
    event_id uuid NOT NULL,
    payer_id uuid NOT NULL,
    payee_id uuid NOT NULL CHECK (payee_id <> payer_id),
    effective_date date NOT NULL CHECK (isfinite(effective_date)),
    amount inr_amount NOT NULL CHECK (amount > 0),
    financial_transaction_id uuid UNIQUE CHECK (financial_transaction_id = id),
    created_at timestamptz NOT NULL DEFAULT now(),
    posting_xid xid8 NOT NULL,
    UNIQUE (user_id,event_id,id),
    FOREIGN KEY (user_id,event_id,payer_id) REFERENCES event_participants(user_id,event_id,id),
    FOREIGN KEY (user_id,event_id,payee_id) REFERENCES event_participants(user_id,event_id,id),
    FOREIGN KEY (user_id,financial_transaction_id) REFERENCES financial_transactions(user_id,id)
);

CREATE TABLE event_settlement_allocations (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL,
    event_id uuid NOT NULL,
    settlement_id uuid NOT NULL,
    expense_id uuid NOT NULL,
    amount inr_amount NOT NULL CHECK (amount > 0),
    UNIQUE (user_id,event_id,settlement_id,expense_id),
    FOREIGN KEY (user_id,event_id,settlement_id) REFERENCES event_settlements(user_id,event_id,id),
    FOREIGN KEY (user_id,event_id,expense_id) REFERENCES event_expenses(user_id,event_id,id)
);
CREATE INDEX settlement_by_expense ON event_settlement_allocations(user_id,event_id,expense_id);

CREATE TABLE event_settlement_reversals (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL,
    event_id uuid NOT NULL,
    settlement_id uuid NOT NULL UNIQUE,
    reason text NOT NULL CHECK (btrim(reason) <> ''),
    financial_transaction_id uuid UNIQUE CHECK (financial_transaction_id = id),
    created_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (user_id,event_id,settlement_id) REFERENCES event_settlements(user_id,event_id,id),
    FOREIGN KEY (user_id,financial_transaction_id) REFERENCES financial_transactions(user_id,id)
);

CREATE VIEW event_paid_shares AS
    SELECT s.user_id,s.event_id,a.expense_id,s.payer_id participant_id,sum(a.amount) paid
    FROM event_settlements s JOIN event_settlement_allocations a
      ON (a.user_id,a.event_id,a.settlement_id)=(s.user_id,s.event_id,s.id)
    WHERE NOT EXISTS (SELECT FROM event_settlement_reversals r WHERE r.settlement_id=s.id)
    GROUP BY s.user_id,s.event_id,a.expense_id,s.payer_id;

CREATE TRIGGER stamp_settlement BEFORE INSERT ON event_settlements FOR EACH ROW EXECUTE FUNCTION stamp_journal();
CREATE TRIGGER immutable_settlements BEFORE UPDATE OR DELETE ON event_settlements FOR EACH ROW EXECUTE FUNCTION reject_history_change();
CREATE TRIGGER immutable_settlement_allocations BEFORE UPDATE OR DELETE ON event_settlement_allocations FOR EACH ROW EXECUTE FUNCTION reject_history_change();
CREATE TRIGGER immutable_settlement_reversals BEFORE UPDATE OR DELETE ON event_settlement_reversals FOR EACH ROW EXECUTE FUNCTION reject_history_change();

-- Serialize competing payments and corrections within an event before checking remaining shares.
CREATE FUNCTION lock_payment_event() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    PERFORM FROM shared_events WHERE user_id=NEW.user_id AND id=NEW.event_id FOR NO KEY UPDATE;
    RETURN NEW;
END $$;
CREATE TRIGGER lock_payment BEFORE INSERT ON event_settlements FOR EACH ROW EXECUTE FUNCTION lock_payment_event();
CREATE TRIGGER lock_payment_reversal BEFORE INSERT ON event_settlement_reversals FOR EACH ROW EXECUTE FUNCTION lock_payment_event();
CREATE TRIGGER lock_bill_reversal BEFORE INSERT ON event_expense_reversals FOR EACH ROW EXECUTE FUNCTION lock_payment_event();

CREATE FUNCTION require_new_settlement() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (SELECT FROM event_settlements WHERE id=NEW.settlement_id AND posting_xid=pg_current_xact_id()) THEN
        RAISE EXCEPTION 'Cannot extend posted settlement' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER guard_payment_allocations BEFORE INSERT ON event_settlement_allocations
    FOR EACH ROW EXECUTE FUNCTION require_new_settlement();

CREATE FUNCTION check_settlement(sid uuid) RETURNS void LANGUAGE plpgsql AS $$
DECLARE
    s event_settlements%ROWTYPE;
    incoming boolean;
    outgoing boolean;
    j record;
BEGIN
    SELECT * INTO STRICT s FROM event_settlements WHERE id=sid;
    SELECT participant_type='OWNER' INTO STRICT incoming FROM event_participants WHERE id=s.payee_id;
    SELECT participant_type='OWNER' INTO STRICT outgoing FROM event_participants WHERE id=s.payer_id;
    IF s.effective_date > (CURRENT_TIMESTAMP AT TIME ZONE (SELECT time_zone FROM users WHERE id=s.user_id))::date
       OR (incoming OR outgoing) <> (s.financial_transaction_id IS NOT NULL)
       OR s.amount IS DISTINCT FROM (SELECT sum(amount) FROM event_settlement_allocations
           WHERE user_id=s.user_id AND event_id=s.event_id AND settlement_id=s.id)
       OR EXISTS (
           SELECT FROM event_settlement_allocations a
           JOIN event_expenses e ON e.id=a.expense_id
           LEFT JOIN event_expense_allocations x ON (x.user_id,x.event_id,x.expense_id,x.participant_id)
               =(s.user_id,s.event_id,e.id,s.payer_id)
           LEFT JOIN event_paid_shares p ON (p.user_id,p.event_id,p.expense_id,p.participant_id)
               =(s.user_id,s.event_id,e.id,s.payer_id)
           WHERE a.user_id=s.user_id AND a.event_id=s.event_id AND a.settlement_id=s.id
             AND (e.payer_id<>s.payee_id OR e.effective_date>s.effective_date OR x.id IS NULL
               OR p.paid>x.allocated_amount OR EXISTS (SELECT FROM event_expense_reversals WHERE expense_id=e.id))
       ) THEN
        RAISE EXCEPTION 'Invalid payment allocation or overpayment' USING ERRCODE='23514';
    END IF;
    IF s.financial_transaction_id IS NULL THEN RETURN; END IF;
    IF NOT EXISTS (SELECT FROM financial_transactions t JOIN journal_entries h ON h.id=t.id
            WHERE t.id=s.id AND t.kind='EVENT_SETTLEMENT' AND t.effective_date=s.effective_date
            AND t.replaces IS NULL AND h.posting_xid=s.posting_xid) THEN
        RAISE EXCEPTION 'Invalid settlement journal link' USING ERRCODE='23514';
    END IF;
    SELECT count(*) n, count(l.category_id) categories,
        count(*) FILTER (WHERE f.opened_on<=s.effective_date AND
            ((incoming AND l.debit_amount=s.amount) OR (outgoing AND l.credit_amount=s.amount))) assets,
        count(*) FILTER (WHERE (incoming AND k.kind='EVENT_RECEIVABLE' AND l.credit_amount=s.amount)
            OR (outgoing AND k.kind='EVENT_PAYABLE' AND l.debit_amount=s.amount)) controls
    INTO j FROM journal_lines l JOIN ledger_accounts k ON k.id=l.ledger_account_id
    LEFT JOIN financial_accounts f ON f.ledger_account_id=k.id
    WHERE l.journal_entry_id=s.id AND l.user_id=s.user_id;
    IF j.n<>2 OR j.categories<>0 OR j.assets<>1 OR j.controls<>1 THEN
        RAISE EXCEPTION 'Invalid event settlement journal' USING ERRCODE='23514';
    END IF;
END $$;

CREATE FUNCTION validate_settlement_record() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    original uuid;
BEGIN
    IF TG_TABLE_NAME='event_settlements' THEN
        PERFORM check_settlement(NEW.id);
    ELSIF TG_TABLE_NAME='event_settlement_allocations' THEN
        PERFORM check_settlement(NEW.settlement_id);
    ELSIF TG_TABLE_NAME='event_expense_reversals' THEN
        IF EXISTS (SELECT FROM event_paid_shares WHERE user_id=NEW.user_id AND event_id=NEW.event_id
                   AND expense_id=NEW.expense_id) THEN
            RAISE EXCEPTION 'Reversed expense has active payments' USING ERRCODE='23514';
        END IF;
    ELSE
        SELECT financial_transaction_id INTO STRICT original FROM event_settlements WHERE id=NEW.settlement_id;
        IF (original IS NULL) <> (NEW.financial_transaction_id IS NULL) OR
           (original IS NOT NULL AND NOT EXISTS (SELECT FROM financial_transactions
                WHERE id=NEW.financial_transaction_id AND reversal_of=original)) THEN
            RAISE EXCEPTION 'Payment reversal must reverse its journal' USING ERRCODE='23514';
        END IF;
    END IF;
    RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER settlement_complete AFTER INSERT ON event_settlements
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION validate_settlement_record();
CREATE CONSTRAINT TRIGGER payment_allocations_complete AFTER INSERT ON event_settlement_allocations
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION validate_settlement_record();
CREATE CONSTRAINT TRIGGER payment_reversed AFTER INSERT ON event_settlement_reversals
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION validate_settlement_record();
CREATE CONSTRAINT TRIGGER expense_without_payments AFTER INSERT ON event_expense_reversals
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION validate_settlement_record();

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
