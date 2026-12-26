CREATE TABLE payees (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES users(id),
    name text NOT NULL CHECK (btrim(name) <> ''),
    payee_type varchar(30),
    is_active boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (user_id, id)
);

ALTER TABLE financial_accounts ADD COLUMN updated_at timestamptz;
UPDATE financial_accounts SET updated_at = created_at;
ALTER TABLE financial_accounts ALTER COLUMN updated_at SET DEFAULT now(),
    ALTER COLUMN updated_at SET NOT NULL;
ALTER TABLE categories ADD COLUMN updated_at timestamptz;
UPDATE categories SET updated_at = created_at;
ALTER TABLE categories ALTER COLUMN updated_at SET DEFAULT now(),
    ALTER COLUMN updated_at SET NOT NULL;

CREATE INDEX categories_by_parent ON categories(user_id, parent_id);

-- Also covers zero openings and metadata commands that have no journal entry.
-- Receipts are inserted in the same transaction as the resource mutation.
CREATE TABLE command_receipts (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL REFERENCES users(id),
    operation text NOT NULL CHECK (operation IN (
        'CREATE_ACCOUNT','UPDATE_ACCOUNT','CREATE_CATEGORY','UPDATE_CATEGORY','CREATE_PAYEE','UPDATE_PAYEE'
    )),
    request_key uuid NOT NULL,
    fingerprint bytea NOT NULL CHECK (octet_length(fingerprint) = 32),
    resource_id uuid NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (user_id, operation, request_key)
);
