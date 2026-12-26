ALTER TABLE ledger_accounts DROP CONSTRAINT ledger_accounts_kind_check,
    ADD CHECK (kind IN ('BANK','CASH','GENERAL_INCOME','GENERAL_EXPENSE','OPENING_EQUITY',
                        'EVENT_RECEIVABLE','EVENT_PAYABLE'));
CREATE UNIQUE INDEX event_system_accounts ON ledger_accounts(user_id,kind)
    WHERE kind IN ('EVENT_RECEIVABLE','EVENT_PAYABLE');
ALTER TABLE financial_transactions DROP CONSTRAINT financial_transactions_kind_check,
    ADD CHECK (kind IN ('OPENING','INCOME','EXPENSE','TRANSFER','REVERSAL','REFUND','EVENT_EXPENSE'));
ALTER TABLE command_receipts DROP CONSTRAINT command_receipts_operation_check,
    ADD CHECK (operation IN ('CREATE_ACCOUNT','UPDATE_ACCOUNT','CREATE_CATEGORY','UPDATE_CATEGORY',
        'CREATE_PAYEE','UPDATE_PAYEE','POST_TRANSACTION','CREATE_EVENT','ADD_PARTICIPANT',
        'RECORD_EVENT_EXPENSE','REVERSE_EVENT_EXPENSE'));

CREATE TABLE event_expenses (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL,
    event_id uuid NOT NULL,
    payer_id uuid NOT NULL,
    effective_date date NOT NULL CHECK (isfinite(effective_date)),
    description text NOT NULL CHECK (btrim(description) <> ''),
    amount inr_amount NOT NULL CHECK (amount > 0),
    method text NOT NULL CHECK (method IN ('EQUAL','CUSTOM','PERCENTAGE')),
    financial_transaction_id uuid UNIQUE CHECK (financial_transaction_id = id),
    created_at timestamptz NOT NULL DEFAULT now(),
    posting_xid xid8 NOT NULL,
    UNIQUE (user_id,event_id,id),
    FOREIGN KEY (user_id,event_id,payer_id) REFERENCES event_participants(user_id,event_id,id),
    FOREIGN KEY (user_id,financial_transaction_id) REFERENCES financial_transactions(user_id,id)
);

CREATE TABLE event_expense_allocations (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL,
    event_id uuid NOT NULL,
    expense_id uuid NOT NULL,
    participant_id uuid NOT NULL,
    allocated_amount inr_amount NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (user_id,event_id,expense_id,participant_id),
    FOREIGN KEY (user_id,event_id,expense_id) REFERENCES event_expenses(user_id,event_id,id),
    FOREIGN KEY (user_id,event_id,participant_id) REFERENCES event_participants(user_id,event_id,id)
);

CREATE TABLE event_expense_reversals (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL,
    event_id uuid NOT NULL,
    expense_id uuid NOT NULL UNIQUE,
    reason text NOT NULL CHECK (btrim(reason) <> ''),
    financial_transaction_id uuid UNIQUE CHECK (financial_transaction_id = id),
    created_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (user_id,event_id,expense_id) REFERENCES event_expenses(user_id,event_id,id),
    FOREIGN KEY (user_id,financial_transaction_id) REFERENCES financial_transactions(user_id,id)
);

CREATE TRIGGER stamp_expense BEFORE INSERT ON event_expenses FOR EACH ROW EXECUTE FUNCTION stamp_journal();
CREATE TRIGGER immutable_expenses BEFORE UPDATE OR DELETE ON event_expenses FOR EACH ROW EXECUTE FUNCTION reject_history_change();
CREATE TRIGGER immutable_allocations BEFORE UPDATE OR DELETE ON event_expense_allocations FOR EACH ROW EXECUTE FUNCTION reject_history_change();
CREATE TRIGGER immutable_event_reversals BEFORE UPDATE OR DELETE ON event_expense_reversals FOR EACH ROW EXECUTE FUNCTION reject_history_change();
CREATE TRIGGER fixed_event_participant BEFORE UPDATE OF id,user_id,event_id,participant_type,position
    ON event_participants FOR EACH ROW EXECUTE FUNCTION reject_history_change();

CREATE FUNCTION require_new_expense() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (SELECT FROM event_expenses WHERE id=NEW.expense_id AND posting_xid=pg_current_xact_id()) THEN
        RAISE EXCEPTION 'Cannot extend posted allocations' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER guard_allocation BEFORE INSERT ON event_expense_allocations
    FOR EACH ROW EXECUTE FUNCTION require_new_expense();

CREATE FUNCTION check_event_expense(eid uuid) RETURNS void LANGUAGE plpgsql AS $$
DECLARE
    e event_expenses%ROWTYPE;
    paid boolean;
    total numeric;
    own numeric;
    j record;
BEGIN
    SELECT * INTO STRICT e FROM event_expenses WHERE id=eid;
    SELECT participant_type='OWNER' INTO STRICT paid FROM event_participants WHERE id=e.payer_id;
    SELECT sum(a.allocated_amount),coalesce(sum(a.allocated_amount) FILTER (WHERE p.participant_type='OWNER'),0)
      INTO total,own FROM event_expense_allocations a JOIN event_participants p ON p.id=a.participant_id
      WHERE a.user_id=e.user_id AND a.event_id=e.event_id AND a.expense_id=e.id;
    IF total IS DISTINCT FROM e.amount OR (paid OR own>0) <> (e.financial_transaction_id IS NOT NULL)
        OR e.effective_date > (CURRENT_TIMESTAMP AT TIME ZONE (SELECT time_zone FROM users WHERE id=e.user_id))::date THEN
        RAISE EXCEPTION 'Invalid event allocations or owner link' USING ERRCODE='23514';
    END IF;
    IF e.financial_transaction_id IS NULL THEN RETURN; END IF;
    IF NOT EXISTS (SELECT FROM financial_transactions t JOIN journal_entries h ON h.id=t.id
            WHERE t.id=e.id AND t.kind='EVENT_EXPENSE' AND t.effective_date=e.effective_date
            AND t.replaces IS NULL AND h.posting_xid=e.posting_xid) THEN
        RAISE EXCEPTION 'Invalid event journal link' USING ERRCODE='23514';
    END IF;
    SELECT sum(l.debit_amount) dr, sum(l.credit_amount) cr,
        coalesce(sum(l.debit_amount) FILTER (WHERE k.kind='GENERAL_EXPENSE'),0) personal,
        coalesce(sum(l.debit_amount) FILTER (WHERE k.kind='EVENT_RECEIVABLE'),0) due,
        coalesce(sum(l.credit_amount) FILTER (WHERE k.kind='EVENT_PAYABLE'),0) owed,
        coalesce(sum(l.credit_amount) FILTER (WHERE f.opened_on<=e.effective_date),0) cash,
        count(*) FILTER (WHERE f.id IS NOT NULL) assets,
        bool_or(l.category_id IS NOT NULL AND (k.kind<>'GENERAL_EXPENSE' OR c.kind<>'EXPENSE')) bad_category
    INTO j FROM journal_lines l JOIN ledger_accounts k ON k.id=l.ledger_account_id
    LEFT JOIN financial_accounts f ON f.ledger_account_id=k.id LEFT JOIN categories c ON c.id=l.category_id
    WHERE l.journal_entry_id=e.id AND l.user_id=e.user_id;
    IF j.dr IS NULL OR j.dr<>j.cr OR j.personal<>own OR j.bad_category OR
       (paid AND (j.assets<>1 OR j.cash<>e.amount OR j.due<>e.amount-own OR j.dr<>e.amount)) OR
       (NOT paid AND (j.owed<>own OR j.dr<>own)) THEN
        RAISE EXCEPTION 'Event journal does not match allocations' USING ERRCODE='23514';
    END IF;
END $$;

CREATE FUNCTION validate_event_record() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    original uuid;
BEGIN
    IF TG_TABLE_NAME='event_expenses' THEN
        PERFORM check_event_expense(NEW.id);
    ELSIF TG_TABLE_NAME='event_expense_allocations' THEN
        PERFORM check_event_expense(NEW.expense_id);
    ELSE
        SELECT financial_transaction_id INTO STRICT original FROM event_expenses WHERE id=NEW.expense_id;
        IF (original IS NULL) <> (NEW.financial_transaction_id IS NULL) OR
           (original IS NOT NULL AND NOT EXISTS (SELECT FROM financial_transactions
                WHERE id=NEW.financial_transaction_id AND reversal_of=original)) THEN
            RAISE EXCEPTION 'Event reversal must reverse its journal' USING ERRCODE='23514';
        END IF;
    END IF;
    RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER event_complete AFTER INSERT ON event_expenses
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION validate_event_record();
CREATE CONSTRAINT TRIGGER allocations_complete AFTER INSERT ON event_expense_allocations
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION validate_event_record();
CREATE CONSTRAINT TRIGGER event_reversed AFTER INSERT ON event_expense_reversals
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION validate_event_record();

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
        WHERE o.id = t.replaces AND o.user_id = t.user_id AND o.kind NOT IN ('REVERSAL','EVENT_EXPENSE')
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
