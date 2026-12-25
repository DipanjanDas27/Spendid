-- Keep input scale until validation. A fixed-scale numeric would round before CHECK.
CREATE DOMAIN inr_amount AS numeric
    CHECK (VALUE >= 0 AND VALUE < 1000000000000000 AND scale(VALUE) <= 2);

CREATE TABLE users (
    id uuid PRIMARY KEY,
    time_zone text NOT NULL DEFAULT 'Asia/Kolkata',
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE ledger_accounts (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES users,
    code text NOT NULL CHECK (btrim(code) <> ''),
    kind text NOT NULL CHECK (kind IN ('BANK','CASH','OPENING_EQUITY','GENERAL_INCOME','GENERAL_EXPENSE')),
    currency_code text NOT NULL DEFAULT 'INR' CHECK (currency_code = 'INR'),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (user_id, code),
    UNIQUE (user_id, id),
    UNIQUE (user_id, id, kind)
);

CREATE UNIQUE INDEX one_system_account_per_owner ON ledger_accounts (user_id, kind)
    WHERE kind IN ('OPENING_EQUITY','GENERAL_INCOME','GENERAL_EXPENSE');

CREATE TABLE financial_accounts (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES users,
    ledger_account_id uuid NOT NULL UNIQUE,
    kind text NOT NULL CHECK (kind IN ('BANK','CASH')),
    name text NOT NULL CHECK (btrim(name) <> ''),
    opened_on date NOT NULL CHECK (isfinite(opened_on)),
    is_active boolean NOT NULL DEFAULT true,
    currency_code text NOT NULL DEFAULT 'INR' CHECK (currency_code = 'INR'),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (user_id, id),
    FOREIGN KEY (user_id, ledger_account_id, kind) REFERENCES ledger_accounts(user_id, id, kind)
);

CREATE TABLE categories (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES users,
    kind text NOT NULL CHECK (kind IN ('INCOME','EXPENSE')),
    name text NOT NULL CHECK (btrim(name) <> ''),
    parent_id uuid,
    is_active boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (user_id, id),
    UNIQUE (user_id, id, kind),
    CHECK (parent_id IS DISTINCT FROM id),
    FOREIGN KEY (user_id, parent_id, kind) REFERENCES categories(user_id, id, kind)
);

-- Every row represents a posting. Review items and scheduled plans live outside this table.
CREATE TABLE financial_transactions (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES users,
    actor_id uuid NOT NULL CHECK (actor_id = user_id),
    kind text NOT NULL CHECK (kind IN ('OPENING','INCOME','EXPENSE','TRANSFER','REVERSAL')),
    effective_date date NOT NULL CHECK (isfinite(effective_date)),
    description text NOT NULL CHECK (btrim(description) <> ''),
    idempotency_key uuid NOT NULL,
    request_fingerprint bytea NOT NULL CHECK (octet_length(request_fingerprint) = 32),
    opening_account_id uuid,
    reversal_of uuid,
    replaces uuid,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (user_id, id),
    UNIQUE (user_id, kind, idempotency_key),
    UNIQUE (user_id, reversal_of),
    UNIQUE (user_id, replaces),
    CHECK ((kind = 'OPENING') = (opening_account_id IS NOT NULL)),
    CHECK ((kind = 'REVERSAL') = (reversal_of IS NOT NULL)),
    CHECK (kind <> 'REVERSAL' OR replaces IS NULL),
    CHECK (id IS DISTINCT FROM reversal_of AND id IS DISTINCT FROM replaces),
    FOREIGN KEY (user_id, opening_account_id) REFERENCES financial_accounts(user_id, id),
    FOREIGN KEY (user_id, reversal_of) REFERENCES financial_transactions(user_id, id),
    FOREIGN KEY (user_id, replaces) REFERENCES financial_transactions(user_id, id)
);

CREATE UNIQUE INDEX one_initial_opening ON financial_transactions (user_id, opening_account_id)
    WHERE opening_account_id IS NOT NULL AND replaces IS NULL;
CREATE INDEX transactions_by_date ON financial_transactions (user_id, effective_date DESC, id);

-- Shared primary key makes a second journal for the same movement impossible.
CREATE TABLE journal_entries (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL,
    posting_xid xid8 NOT NULL,
    UNIQUE (user_id, id),
    FOREIGN KEY (user_id, id) REFERENCES financial_transactions(user_id, id)
);

CREATE TABLE journal_lines (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL,
    journal_entry_id uuid NOT NULL,
    line_number integer NOT NULL CHECK (line_number > 0),
    ledger_account_id uuid NOT NULL,
    category_id uuid,
    currency_code text NOT NULL DEFAULT 'INR' CHECK (currency_code = 'INR'),
    debit_amount inr_amount NOT NULL DEFAULT 0,
    credit_amount inr_amount NOT NULL DEFAULT 0,
    CHECK ((debit_amount > 0) <> (credit_amount > 0)),
    UNIQUE (user_id, journal_entry_id, line_number),
    FOREIGN KEY (user_id, journal_entry_id) REFERENCES journal_entries(user_id, id),
    FOREIGN KEY (user_id, ledger_account_id) REFERENCES ledger_accounts(user_id, id),
    FOREIGN KEY (user_id, category_id) REFERENCES categories(user_id, id)
);
CREATE INDEX lines_by_ledger ON journal_lines (user_id, ledger_account_id, journal_entry_id);
CREATE INDEX lines_by_category ON journal_lines (user_id, category_id) WHERE category_id IS NOT NULL;
