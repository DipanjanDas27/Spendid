ALTER TABLE command_receipts DROP CONSTRAINT command_receipts_operation_check,
    ADD CHECK (operation IN ('CREATE_ACCOUNT','UPDATE_ACCOUNT','CREATE_CATEGORY','UPDATE_CATEGORY',
        'CREATE_PAYEE','UPDATE_PAYEE','POST_TRANSACTION','CREATE_EVENT','ADD_PARTICIPANT',
        'RECORD_EVENT_EXPENSE','REVERSE_EVENT_EXPENSE','SETTLE_EVENT','REVERSE_SETTLEMENT',
        'CREATE_LOAN','REPAY_LOAN','SCHEDULE_LOAN'));

CREATE TABLE loan_installments (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL,
    loan_id uuid NOT NULL,
    due_date date NOT NULL CHECK (isfinite(due_date)),
    principal_amount inr_amount NOT NULL CHECK (principal_amount>0),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (user_id,loan_id,due_date),
    FOREIGN KEY(user_id,loan_id) REFERENCES loans(user_id,id)
);
CREATE TRIGGER serialize_schedule BEFORE INSERT ON loan_installments
    FOR EACH ROW EXECUTE FUNCTION lock_loan();
CREATE TRIGGER immutable_installments BEFORE UPDATE OR DELETE ON loan_installments
    FOR EACH ROW EXECUTE FUNCTION reject_history_change();

-- A loan may have no plan. Once present, the positive rows must cover the full principal.
CREATE FUNCTION check_loan_schedule() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (
        SELECT FROM loans l JOIN loan_installments i ON (i.user_id,i.loan_id)=(l.user_id,l.id)
        WHERE l.user_id=NEW.user_id AND l.id=NEW.loan_id
        GROUP BY l.id HAVING min(i.due_date)>=l.issue_date AND sum(i.principal_amount)=l.principal_amount
    ) THEN
        RAISE EXCEPTION 'Invalid principal schedule' USING ERRCODE='23514';
    END IF;
    RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER balanced_schedule AFTER INSERT ON loan_installments
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION check_loan_schedule();

-- Past and early principal payments fill earlier installments first. Interest never enters this view.
CREATE VIEW loan_installment_balances AS
SELECT i.user_id,i.loan_id,i.due_date,i.principal_amount,
       least(i.principal_amount, greatest(0, sum(i.principal_amount) OVER (
           PARTITION BY i.user_id,i.loan_id ORDER BY i.due_date ROWS UNBOUNDED PRECEDING
       ) - t.principal_paid)) AS remaining
FROM loan_installments i JOIN loan_totals t ON (t.user_id,t.loan_id)=(i.user_id,i.loan_id);
