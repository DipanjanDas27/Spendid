ALTER TABLE command_receipts DROP CONSTRAINT command_receipts_operation_check,
    ADD CHECK (operation IN ('CREATE_ACCOUNT','UPDATE_ACCOUNT','CREATE_CATEGORY','UPDATE_CATEGORY',
        'CREATE_PAYEE','UPDATE_PAYEE','POST_TRANSACTION','CREATE_EVENT','ADD_PARTICIPANT',
        'RECORD_EVENT_EXPENSE','REVERSE_EVENT_EXPENSE','SETTLE_EVENT','REVERSE_SETTLEMENT',
        'CREATE_LOAN','REPAY_LOAN','SCHEDULE_LOAN','CREATE_FUND','MOVE_FUNDS','SET_BUDGET'));

-- Keep revisions for audit. Writers serialize on the category before assigning the revision.
CREATE TABLE category_budgets (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL,
    category_id uuid NOT NULL,
    category_kind text NOT NULL DEFAULT 'EXPENSE' CHECK (category_kind='EXPENSE'),
    month_start date NOT NULL CHECK (isfinite(month_start) AND extract(day FROM month_start)=1),
    limit_amount inr_amount NOT NULL CHECK (limit_amount>0),
    currency_code text NOT NULL DEFAULT 'INR' CHECK (currency_code='INR'),
    revision bigint GENERATED ALWAYS AS IDENTITY,
    created_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY(user_id,category_id,category_kind) REFERENCES categories(user_id,id,kind)
);
CREATE UNIQUE INDEX budget_month_revisions ON category_budgets(user_id,month_start,category_id,revision DESC);
CREATE TRIGGER immutable_budget_history BEFORE UPDATE OR DELETE ON category_budgets
    FOR EACH ROW EXECUTE FUNCTION reject_history_change();
