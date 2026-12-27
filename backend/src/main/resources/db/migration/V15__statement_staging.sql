ALTER TABLE command_receipts DROP CONSTRAINT command_receipts_operation_check,
    ADD CHECK (operation IN ('CREATE_ACCOUNT','UPDATE_ACCOUNT','CREATE_CATEGORY','UPDATE_CATEGORY',
        'CREATE_PAYEE','UPDATE_PAYEE','POST_TRANSACTION','CREATE_EVENT','ADD_PARTICIPANT',
        'RECORD_EVENT_EXPENSE','REVERSE_EVENT_EXPENSE','SETTLE_EVENT','REVERSE_SETTLEMENT',
        'CREATE_LOAN','REPAY_LOAN','SCHEDULE_LOAN','CREATE_FUND','MOVE_FUNDS','SET_BUDGET','IMPORT_STATEMENT'));

CREATE TABLE import_batches (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL,
    account_id uuid NOT NULL,
    file_name varchar(255) NOT NULL CHECK (btrim(file_name)<>''),
    file_hash bytea NOT NULL CHECK (octet_length(file_hash)=32),
    source_format text NOT NULL CHECK (source_format IN ('CSV','XLSX')),
    sheet_name text,
    headers jsonb NOT NULL CHECK (jsonb_typeof(headers)='array'),
    mapping jsonb NOT NULL CHECK (jsonb_typeof(mapping)='object'),
    imported_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (user_id,id),
    UNIQUE (user_id,account_id,file_hash),
    FOREIGN KEY (user_id,account_id) REFERENCES financial_accounts(user_id,id),
    CHECK ((source_format='XLSX')=(sheet_name IS NOT NULL))
);

CREATE TABLE imported_records (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL,
    batch_id uuid NOT NULL,
    source_row integer NOT NULL CHECK (source_row>0),
    raw_data jsonb NOT NULL CHECK (jsonb_typeof(raw_data)='array'),
    normalized_data jsonb NOT NULL CHECK (jsonb_typeof(normalized_data)='object'),
    issues jsonb NOT NULL CHECK (jsonb_typeof(issues)='array'),
    processing_status text NOT NULL DEFAULT 'PENDING_REVIEW' CHECK (processing_status='PENDING_REVIEW'),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (user_id,id),
    UNIQUE (user_id,batch_id,source_row),
    FOREIGN KEY (user_id,batch_id) REFERENCES import_batches(user_id,id)
);
CREATE INDEX imports_by_date ON import_batches(user_id,imported_at DESC);
CREATE TRIGGER immutable_import_source BEFORE UPDATE OR DELETE ON import_batches
    FOR EACH ROW EXECUTE FUNCTION reject_history_change();
CREATE TRIGGER immutable_staged_rows BEFORE UPDATE OR DELETE ON imported_records
    FOR EACH ROW EXECUTE FUNCTION reject_history_change();
