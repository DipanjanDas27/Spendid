ALTER TABLE command_receipts DROP CONSTRAINT command_receipts_operation_check,
    ADD CHECK (operation IN ('CREATE_ACCOUNT','UPDATE_ACCOUNT','CREATE_CATEGORY','UPDATE_CATEGORY',
        'CREATE_PAYEE','UPDATE_PAYEE','POST_TRANSACTION','CREATE_EVENT','ADD_PARTICIPANT',
        'RECORD_EVENT_EXPENSE','REVERSE_EVENT_EXPENSE','SETTLE_EVENT','REVERSE_SETTLEMENT',
        'CREATE_LOAN','REPAY_LOAN','SCHEDULE_LOAN','CREATE_FUND','MOVE_FUNDS','SET_BUDGET','IMPORT_STATEMENT','REVIEW_STATEMENT'));

CREATE TABLE statement_reviews (
    sequence_id bigint GENERATED ALWAYS AS IDENTITY UNIQUE,
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL,
    record_id uuid NOT NULL,
    action text NOT NULL CHECK (action IN ('EDIT','IGNORE','LINK','INCOME','EXPENSE','TRANSFER')),
    transaction_id uuid,
    normalized_data jsonb NOT NULL CHECK (jsonb_typeof(normalized_data)='object'),
    evidence jsonb NOT NULL CHECK (jsonb_typeof(evidence)='object'),
    reason text NOT NULL CHECK (btrim(reason)<>''),
    reviewed_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (user_id,record_id) REFERENCES imported_records(user_id,id),
    FOREIGN KEY (user_id,transaction_id) REFERENCES financial_transactions(user_id,id),
    CHECK ((action IN ('EDIT','IGNORE'))=(transaction_id IS NULL))
);
CREATE UNIQUE INDEX one_final_review ON statement_reviews(user_id,record_id) WHERE action<>'EDIT';
CREATE INDEX review_history ON statement_reviews(user_id,record_id,sequence_id DESC);
CREATE TRIGGER immutable_review BEFORE UPDATE OR DELETE ON statement_reviews
    FOR EACH ROW EXECUTE FUNCTION reject_history_change();

CREATE VIEW statement_rows AS
SELECT r.id,r.user_id,r.batch_id,b.account_id,r.source_row,r.raw_data,
       coalesce(v.normalized_data,r.normalized_data) normalized_data,
       CASE WHEN v.action='EDIT' OR v.transaction_id IS NOT NULL THEN '[]'::jsonb ELSE r.issues END issues,
       CASE WHEN v.action='IGNORE' THEN 'IGNORED' WHEN v.action='LINK' THEN 'LINKED'
            WHEN v.transaction_id IS NOT NULL THEN 'CONFIRMED' ELSE r.processing_status END processing_status,
       v.id revision,v.transaction_id
FROM imported_records r JOIN import_batches b ON (b.user_id,b.id)=(r.user_id,r.batch_id)
LEFT JOIN LATERAL (
    SELECT * FROM statement_reviews s WHERE s.user_id=r.user_id AND s.record_id=r.id
    ORDER BY sequence_id DESC LIMIT 1
) v ON true;

-- One bank identifier may appear on overlapping statements but identifies one movement per account.
CREATE TABLE statement_identifiers (
    user_id uuid NOT NULL,
    account_id uuid NOT NULL,
    source_id text NOT NULL CHECK (btrim(source_id)<>''),
    transaction_id uuid NOT NULL,
    PRIMARY KEY (user_id,account_id,source_id),
    FOREIGN KEY (user_id,account_id) REFERENCES financial_accounts(user_id,id),
    FOREIGN KEY (user_id,transaction_id) REFERENCES financial_transactions(user_id,id) DEFERRABLE INITIALLY DEFERRED
);
CREATE TRIGGER immutable_identifier BEFORE UPDATE OR DELETE ON statement_identifiers
    FOR EACH ROW EXECUTE FUNCTION reject_history_change();
