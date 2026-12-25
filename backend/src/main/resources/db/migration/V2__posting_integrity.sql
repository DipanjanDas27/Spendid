CREATE FUNCTION reject_history_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Immutable ledger record' USING ERRCODE = '23514';
END $$;

CREATE TRIGGER immutable_transactions BEFORE UPDATE OR DELETE ON financial_transactions
    FOR EACH ROW EXECUTE FUNCTION reject_history_change();
CREATE TRIGGER immutable_entries BEFORE UPDATE OR DELETE ON journal_entries
    FOR EACH ROW EXECUTE FUNCTION reject_history_change();
CREATE TRIGGER immutable_lines BEFORE UPDATE OR DELETE ON journal_lines
    FOR EACH ROW EXECUTE FUNCTION reject_history_change();
CREATE TRIGGER fixed_ledger_identity BEFORE UPDATE OF id, user_id, kind, code ON ledger_accounts
    FOR EACH ROW EXECUTE FUNCTION reject_history_change();
CREATE TRIGGER fixed_account_mapping BEFORE UPDATE OF id, user_id, kind, ledger_account_id, opened_on
    OR DELETE ON financial_accounts FOR EACH ROW EXECUTE FUNCTION reject_history_change();
CREATE TRIGGER fixed_category_identity BEFORE UPDATE OF id, user_id, kind, parent_id ON categories
    FOR EACH ROW EXECUTE FUNCTION reject_history_change();

-- With immutable parent links, requiring the parent first rules out cycles
-- even in a single multi-row INSERT.
CREATE FUNCTION require_category_parent() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.parent_id IS NOT NULL AND NOT EXISTS (
        SELECT FROM categories WHERE id = NEW.parent_id AND user_id = NEW.user_id
    ) THEN
        RAISE EXCEPTION 'Create the parent category first' USING ERRCODE = '23503';
    END IF;
    RETURN NEW;
END $$;

CREATE TRIGGER category_parent BEFORE INSERT ON categories
    FOR EACH ROW EXECUTE FUNCTION require_category_parent();

CREATE FUNCTION stamp_journal() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    NEW.posting_xid := pg_current_xact_id();
    RETURN NEW;
END $$;

CREATE TRIGGER stamp_entry BEFORE INSERT ON journal_entries
    FOR EACH ROW EXECUTE FUNCTION stamp_journal();

-- Even a balanced pair of new lines must never extend a committed journal.
CREATE FUNCTION require_new_journal() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (SELECT FROM journal_entries WHERE user_id = NEW.user_id
        AND id = NEW.journal_entry_id AND posting_xid = pg_current_xact_id()) THEN
        RAISE EXCEPTION 'Lines require a journal created in this transaction' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END $$;

CREATE TRIGGER guard_line_insert BEFORE INSERT ON journal_lines
    FOR EACH ROW EXECUTE FUNCTION require_new_journal();

CREATE FUNCTION validate_posting() RETURNS trigger LANGUAGE plpgsql AS $$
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
        WHEN 'EXPENSE' THEN stats.asset_cr = 1 AND stats.expense = stats.n - 1
        ELSE false END) THEN
        RAISE EXCEPTION 'Missing, unbalanced or misclassified journal' USING ERRCODE = '23514';
    END IF;
    RETURN NULL;
END $$;

-- Header check catches absent journals. Line checks also cover a caller forcing
-- constraints immediate mid-posting and then appending additional lines.
CREATE CONSTRAINT TRIGGER complete_posting AFTER INSERT ON financial_transactions
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION validate_posting();
CREATE CONSTRAINT TRIGGER balanced_lines AFTER INSERT ON journal_lines
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION validate_posting();
