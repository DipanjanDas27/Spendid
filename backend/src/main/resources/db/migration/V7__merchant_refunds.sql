ALTER TABLE financial_transactions
    DROP CONSTRAINT financial_transactions_kind_check,
    ADD CHECK (kind IN ('OPENING','INCOME','EXPENSE','TRANSFER','REVERSAL','REFUND')),
    ADD COLUMN refund_of uuid,
    ADD CHECK ((kind = 'REFUND') = (refund_of IS NOT NULL)),
    ADD FOREIGN KEY (user_id, refund_of) REFERENCES financial_transactions(user_id, id);

CREATE INDEX refunds_by_expense ON financial_transactions(user_id, refund_of)
    WHERE refund_of IS NOT NULL;

-- Net only expense-side lines. NULL is one uncategorized bucket.
CREATE FUNCTION refundable_amounts(owner_id uuid, expense_id uuid)
RETURNS TABLE(category_id uuid, remaining numeric) LANGUAGE sql STABLE AS $$
    SELECT l.category_id, sum(l.debit_amount - l.credit_amount)
    FROM financial_transactions t
    JOIN journal_lines l ON (l.user_id,l.journal_entry_id) = (t.user_id,t.id)
    JOIN ledger_accounts a ON (a.user_id,a.id) = (l.user_id,l.ledger_account_id)
    WHERE t.user_id = owner_id AND a.kind = 'GENERAL_EXPENSE'
      AND ((t.id = expense_id AND t.kind = 'EXPENSE') OR t.refund_of = expense_id)
      AND NOT EXISTS (SELECT FROM financial_transactions r
                      WHERE r.user_id = owner_id AND r.reversal_of = t.id)
    GROUP BY l.category_id
$$;

CREATE FUNCTION has_active_refunds(owner_id uuid, expense_id uuid)
RETURNS boolean LANGUAGE sql STABLE AS $$
    SELECT EXISTS (
        SELECT FROM financial_transactions f
        WHERE f.user_id = owner_id AND f.refund_of = expense_id
          AND NOT EXISTS (SELECT FROM financial_transactions r
                          WHERE r.user_id = owner_id AND r.reversal_of = f.id)
    )
$$;

-- Serialize writers before deferred validation, including direct SQL inserts.
CREATE FUNCTION lock_refund_source() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.kind IN ('REFUND','REVERSAL') THEN
        PERFORM FROM financial_transactions
        WHERE user_id = NEW.user_id AND id = coalesce(NEW.refund_of, NEW.reversal_of)
        FOR NO KEY UPDATE;
    END IF;
    RETURN NEW;
END $$;

CREATE TRIGGER serialize_refund BEFORE INSERT ON financial_transactions
    FOR EACH ROW EXECUTE FUNCTION lock_refund_source();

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

    -- Require an exact inverse including category attribution and effective date.
    IF t.kind = 'REVERSAL' THEN
        SELECT * INTO STRICT original FROM financial_transactions WHERE id = t.reversal_of;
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
        WHERE o.id = t.replaces AND o.user_id = t.user_id AND o.kind <> 'REVERSAL'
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
