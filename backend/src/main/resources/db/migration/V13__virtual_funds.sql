ALTER TABLE command_receipts DROP CONSTRAINT command_receipts_operation_check,
    ADD CHECK (operation IN ('CREATE_ACCOUNT','UPDATE_ACCOUNT','CREATE_CATEGORY','UPDATE_CATEGORY',
        'CREATE_PAYEE','UPDATE_PAYEE','POST_TRANSACTION','CREATE_EVENT','ADD_PARTICIPANT',
        'RECORD_EVENT_EXPENSE','REVERSE_EVENT_EXPENSE','SETTLE_EVENT','REVERSE_SETTLEMENT',
        'CREATE_LOAN','REPAY_LOAN','SCHEDULE_LOAN','CREATE_FUND','MOVE_FUNDS'));

CREATE TABLE virtual_funds (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES users(id),
    name varchar(150) NOT NULL CHECK (btrim(name)<>''),
    target_amount inr_amount CHECK (target_amount>0),
    currency_code text NOT NULL DEFAULT 'INR' CHECK (currency_code='INR'),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (user_id,id)
);

CREATE TABLE fund_allocation_movements (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL,
    operation_id uuid NOT NULL,
    fund_id uuid NOT NULL,
    movement_type text NOT NULL CHECK (movement_type IN ('ALLOCATE','RELEASE','TRANSFER_OUT','TRANSFER_IN')),
    amount inr_amount NOT NULL CHECK (amount>0),
    effective_date date NOT NULL CHECK (isfinite(effective_date)),
    notes text,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE(user_id,operation_id,movement_type),
    UNIQUE(user_id,operation_id,fund_id),
    FOREIGN KEY(user_id,fund_id) REFERENCES virtual_funds(user_id,id)
);
CREATE INDEX fund_history ON fund_allocation_movements(user_id,fund_id,created_at DESC);
CREATE TRIGGER immutable_fund_history BEFORE UPDATE OR DELETE ON fund_allocation_movements
    FOR EACH ROW EXECUTE FUNCTION reject_history_change();

CREATE VIEW fund_balances AS
SELECT f.user_id,f.id,f.name,f.target_amount,f.created_at,
       coalesce(sum(CASE WHEN m.movement_type IN ('ALLOCATE','TRANSFER_IN') THEN m.amount ELSE -m.amount END),0) allocated
FROM virtual_funds f LEFT JOIN fund_allocation_movements m ON (f.user_id,f.id)=(m.user_id,m.fund_id)
GROUP BY f.id;

-- Serialize the availability check with other allocations and real postings for this owner.
-- Only fund allocations check available cash. Actual payments remain possible during shortfalls.
CREATE FUNCTION lock_fund_pool(owner_id uuid) RETURNS void LANGUAGE sql AS $$
    SELECT pg_advisory_xact_lock(hashtextextended(owner_id::text, 823))
$$;
CREATE FUNCTION serialize_fund_pool() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_TABLE_NAME='journal_entries' THEN
        PERFORM pg_advisory_xact_lock_shared(hashtextextended(NEW.user_id::text, 823));
    ELSE
        PERFORM lock_fund_pool(NEW.user_id);
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER lock_pool_movement BEFORE INSERT ON fund_allocation_movements
    FOR EACH ROW EXECUTE FUNCTION serialize_fund_pool();
CREATE TRIGGER lock_pool_journal BEFORE INSERT ON journal_entries
    FOR EACH ROW EXECUTE FUNCTION serialize_fund_pool();

CREATE FUNCTION check_fund_operation() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    legs record;
    cash numeric;
BEGIN
    IF NEW.effective_date <> (CURRENT_TIMESTAMP AT TIME ZONE (SELECT time_zone FROM users WHERE id=NEW.user_id))::date THEN
        RAISE EXCEPTION 'Fund operation must use owner local date' USING ERRCODE='23514';
    END IF;
    SELECT count(*) n, count(*) FILTER (WHERE movement_type IN ('TRANSFER_IN','TRANSFER_OUT')) transfers,
           min(amount)=max(amount) equal_amounts, min(effective_date)=max(effective_date) same_date
    INTO legs FROM fund_allocation_movements WHERE user_id=NEW.user_id AND operation_id=NEW.operation_id;
    IF NOT ((legs.n=1 AND legs.transfers=0) OR
            (legs.n=2 AND legs.transfers=2 AND legs.equal_amounts AND legs.same_date)) THEN
        RAISE EXCEPTION 'Invalid fund operation' USING ERRCODE='23514';
    END IF;
    IF EXISTS (SELECT FROM fund_balances WHERE user_id=NEW.user_id AND id=NEW.fund_id AND allocated<0) THEN
        RAISE EXCEPTION 'Negative fund allocation' USING ERRCODE='23514';
    END IF;
    IF NEW.movement_type='ALLOCATE' THEN
        SELECT coalesce(sum(l.debit_amount-l.credit_amount),0) INTO cash
        FROM journal_lines l JOIN ledger_accounts a ON (l.user_id,l.ledger_account_id)=(a.user_id,a.id)
        WHERE l.user_id=NEW.user_id AND a.kind IN ('BANK','CASH');
        IF (SELECT sum(allocated) FROM fund_balances WHERE user_id=NEW.user_id)>cash THEN
            RAISE EXCEPTION 'Insufficient unallocated money' USING ERRCODE='23514';
        END IF;
    END IF;
    RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER balanced_fund_operation AFTER INSERT ON fund_allocation_movements
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION check_fund_operation();
