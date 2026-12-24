# Spendid — PostgreSQL Database Design

**Document version:** 1.0  
**Status:** Proposed relational design; requires review before migrations  
**Parent:** [`../README.md`](../README.md)

## 1. Database objectives

The PostgreSQL design must:
- Preserve the domain distinctions defined in `domain-model.md`.
- Use a double-entry ledger as the authoritative record of posted financial effects.
- Prevent duplicate cash movements and invalid cross-domain references.
- Enforce user ownership and relational integrity.
- Support atomic financial operations and auditable corrections.
- Avoid storing independently editable balances that can diverge from ledger history.

## 2. Database architecture

Initial architecture:
- One PostgreSQL database.
- One application schema, initially `public` unless a dedicated schema is explicitly chosen.
- UUID primary keys.
- Relational foreign keys.
- `NUMERIC` for monetary amounts.
- `TIMESTAMPTZ` for instants and `DATE` for date-only concepts.
- Backend-owned migrations (for example, Flyway or Liquibase; choose one before implementation).
- No separate database per financial domain.

Domain separation should initially be implemented through table ownership, foreign keys, service boundaries and package boundaries, not separate databases.

## 3. Double-entry ledger model

### 3.1 Why use a ledger?

A transaction-type label and a mutable account balance are not sufficient to guarantee financial correctness.

A double-entry ledger records the complete accounting effect of each posted event. Every journal entry must satisfy:

`SUM(debit amounts) = SUM(credit amounts)`

The ledger supports:
- Account balance derivation.
- Transfers.
- Receivables and liabilities.
- Income and expense classification.
- Reconciliation and audit.
- Future reporting without guessing the meaning of cash inflows/outflows.

### 3.2 Core ledger tables

#### `ledger_accounts`

Suggested columns:
- `id UUID PRIMARY KEY`
- `user_id UUID NOT NULL REFERENCES users(id)`
- `code VARCHAR(50) NOT NULL`
- `name VARCHAR(150) NOT NULL`
- `account_type VARCHAR(20) NOT NULL`
- `normal_balance VARCHAR(6) NOT NULL`
- `currency_code CHAR(3) NOT NULL`
- `is_system BOOLEAN NOT NULL DEFAULT FALSE`
- `is_active BOOLEAN NOT NULL DEFAULT TRUE`
- `created_at TIMESTAMPTZ NOT NULL`
- `updated_at TIMESTAMPTZ NOT NULL`

Allowed `account_type` values:
- `ASSET`
- `LIABILITY`
- `EQUITY`
- `INCOME`
- `EXPENSE`

Allowed `normal_balance` values:
- `DEBIT`
- `CREDIT`

Use a unique constraint on `(user_id, code)`.

#### `journal_entries`

Suggested columns:
- `id UUID PRIMARY KEY`
- `user_id UUID NOT NULL REFERENCES users(id)`
- `financial_transaction_id UUID NOT NULL`
- `entry_date TIMESTAMPTZ NOT NULL`
- `status VARCHAR(20) NOT NULL`
- `description TEXT`
- `reversal_of_entry_id UUID NULL REFERENCES journal_entries(id)`
- `created_at TIMESTAMPTZ NOT NULL`

A posted transaction should have one canonical journal entry unless a specifically documented multi-entry accounting case requires otherwise. Enforce the intended cardinality with a unique constraint on `financial_transaction_id` if one journal entry per transaction is the chosen model.

#### `journal_lines`

Suggested columns:
- `id UUID PRIMARY KEY`
- `journal_entry_id UUID NOT NULL REFERENCES journal_entries(id)`
- `ledger_account_id UUID NOT NULL REFERENCES ledger_accounts(id)`
- `line_number SMALLINT NOT NULL`
- `debit_amount NUMERIC(19,4) NOT NULL DEFAULT 0`
- `credit_amount NUMERIC(19,4) NOT NULL DEFAULT 0`
- `description TEXT`

Constraints:
- `debit_amount >= 0`
- `credit_amount >= 0`
- Exactly one of debit or credit must be positive for each line.
- Unique `(journal_entry_id, line_number)`.

A normal SQL `CHECK` constraint cannot validate that sums across multiple journal lines balance. Enforce journal balancing in a trusted posting service and through a deferred constraint trigger or another robust database-level posting mechanism. Do not assume application validation alone is sufficient for a production ledger.

Prevent mutation of posted journal lines except through a controlled reversal/correction mechanism.

### 3.3 Financial account mapping

#### `financial_accounts`

Suggested columns:
- `id UUID PRIMARY KEY`
- `user_id UUID NOT NULL REFERENCES users(id)`
- `ledger_account_id UUID NOT NULL`
- `name VARCHAR(150) NOT NULL`
- `account_type VARCHAR(30) NOT NULL`
- `currency_code CHAR(3) NOT NULL`
- `opening_balance NUMERIC(19,4) NOT NULL`
- `is_active BOOLEAN NOT NULL DEFAULT TRUE`
- `created_at TIMESTAMPTZ NOT NULL`
- `updated_at TIMESTAMPTZ NOT NULL`

Each financial account maps to exactly one asset ledger account. Enforce:
- Unique `ledger_account_id`.
- Composite ownership relationship so the financial account and mapped ledger account belong to the same user.
- Currency consistency between financial account and ledger account.

Opening balances must be represented in the accounting model. Prefer an opening-balance journal entry against an opening-balance equity account rather than adding an untracked amount outside the ledger. Do not count both the stored opening balance and an opening journal posting.

The final schema should decide whether `opening_balance` remains as immutable source metadata or is removed after opening-balance journal creation. There must be one authoritative source for calculated balances.

## 4. Core transaction tables

### 4.1 `users`

Suggested columns:
- `id UUID PRIMARY KEY`
- `email VARCHAR(255) NOT NULL UNIQUE`
- `password_hash VARCHAR(255) NOT NULL` (only if local password authentication is selected)
- `created_at TIMESTAMPTZ NOT NULL`
- `updated_at TIMESTAMPTZ NOT NULL`

Authentication design is not finalized. Do not assume password authentication if an external identity provider is selected.

### 4.2 `financial_transactions`

Suggested columns:
- `id UUID PRIMARY KEY`
- `user_id UUID NOT NULL REFERENCES users(id)`
- `transaction_type VARCHAR(40) NOT NULL`
- `transaction_date TIMESTAMPTZ NOT NULL`
- `description TEXT NOT NULL`
- `status VARCHAR(20) NOT NULL`
- `category_id UUID NULL`
- `payee_id UUID NULL`
- `source_type VARCHAR(30) NOT NULL`
- `notes TEXT NULL`
- `created_at TIMESTAMPTZ NOT NULL`
- `updated_at TIMESTAMPTZ NOT NULL`

Suggested statuses:
- `DRAFT`
- `PENDING_REVIEW`
- `POSTED`
- `REVERSED`

The exact transaction type catalogue must be defined as a controlled enum/reference table or constrained value set. Do not use an unconstrained free-text type.

`financial_transactions` is the canonical user-facing financial event. The journal is the authoritative accounting effect. Avoid storing redundant amount/direction fields if they can be derived unambiguously from journal lines; if stored for search/display, enforce consistency.

### 4.3 `categories`

Suggested columns:
- `id UUID PRIMARY KEY`
- `user_id UUID NOT NULL REFERENCES users(id)`
- `name VARCHAR(100) NOT NULL`
- `category_type VARCHAR(20) NOT NULL`
- `parent_id UUID NULL`
- `is_active BOOLEAN NOT NULL DEFAULT TRUE`

Use a composite unique key or ownership-aware foreign keys to prevent cross-user parent/category references. Category type should distinguish income and expense categories. Transfers and principal movements should not be forced into ordinary income/expense categories.

### 4.4 `payees`

Suggested columns:
- `id UUID PRIMARY KEY`
- `user_id UUID NOT NULL REFERENCES users(id)`
- `name VARCHAR(200) NOT NULL`
- `payee_type VARCHAR(30) NULL`
- `created_at TIMESTAMPTZ NOT NULL`

### 4.5 `transaction_attachments`

Suggested columns:
- `id UUID PRIMARY KEY`
- `user_id UUID NOT NULL REFERENCES users(id)`
- `financial_transaction_id UUID NOT NULL`
- `storage_key TEXT NOT NULL`
- `file_name VARCHAR(255) NOT NULL`
- `content_type VARCHAR(150)`
- `file_size_bytes BIGINT`
- `created_at TIMESTAMPTZ NOT NULL`

Store file metadata and protected storage references, not public unrestricted file URLs.

## 5. Shared-event tables

### 5.1 `shared_events`

- `id UUID PRIMARY KEY`
- `user_id UUID NOT NULL REFERENCES users(id)`
- `name VARCHAR(200) NOT NULL`
- `description TEXT`
- `event_date DATE`
- `status VARCHAR(20) NOT NULL`
- `created_at TIMESTAMPTZ NOT NULL`
- `updated_at TIMESTAMPTZ NOT NULL`

### 5.2 `event_participants`

- `id UUID PRIMARY KEY`
- `event_id UUID NOT NULL`
- `name VARCHAR(150) NOT NULL`
- `contact_reference VARCHAR(255)`
- `participant_type VARCHAR(20) NOT NULL`
- `created_at TIMESTAMPTZ NOT NULL`

Participants may be external people. If linking to application users is later supported, add a nullable user reference with explicit ownership/authorization rules.

### 5.3 `event_expenses`

- `id UUID PRIMARY KEY`
- `event_id UUID NOT NULL`
- `financial_transaction_id UUID NOT NULL`
- `created_at TIMESTAMPTZ NOT NULL`

A financial transaction should not be attached twice as the same event expense. Add an appropriate unique constraint, normally on `(event_id, financial_transaction_id)`. If product rules permit one transaction to be allocated across multiple events, the association and allocation model must explicitly support that case.

### 5.4 `event_expense_allocations`

- `id UUID PRIMARY KEY`
- `event_expense_id UUID NOT NULL`
- `participant_id UUID NOT NULL`
- `allocated_amount NUMERIC(19,4) NOT NULL CHECK (allocated_amount >= 0)`
- `created_at TIMESTAMPTZ NOT NULL`

Use unique `(event_expense_id, participant_id)` unless multiple allocation components per participant are explicitly required.

Allocation totals must reconcile with the event expense amount. This is a cross-row invariant and cannot be enforced by a simple row-level `CHECK`; enforce it in the posting workflow and with a deferred database trigger or equivalent robust mechanism. Define currency and rounding rules before implementation.

### 5.5 `event_settlements`

- `id UUID PRIMARY KEY`
- `event_id UUID NOT NULL`
- `payer_participant_id UUID NOT NULL`
- `payee_participant_id UUID NOT NULL`
- `financial_transaction_id UUID NOT NULL`
- `amount NUMERIC(19,4) NOT NULL CHECK (amount > 0)`
- `settlement_date TIMESTAMPTZ NOT NULL`
- `created_at TIMESTAMPTZ NOT NULL`

A settlement references the canonical cash transaction. The event settlement record describes which event balance it reduces; it must not create a second cash transaction.

If a settlement covers multiple obligations, model settlement allocations explicitly rather than relying on an ambiguous free-text note.

## 6. Lending and borrowing tables

### 6.1 `loans`

- `id UUID PRIMARY KEY`
- `user_id UUID NOT NULL REFERENCES users(id)`
- `direction VARCHAR(20) NOT NULL CHECK (direction IN ('LENT','BORROWED'))`
- `counterparty_name VARCHAR(150) NOT NULL`
- `principal_amount NUMERIC(19,4) NOT NULL CHECK (principal_amount > 0)`
- `currency_code CHAR(3) NOT NULL`
- `issue_date DATE NOT NULL`
- `due_date DATE`
- `status VARCHAR(20) NOT NULL`
- `created_at TIMESTAMPTZ NOT NULL`
- `updated_at TIMESTAMPTZ NOT NULL`

For a more normalized design, introduce a `loan_parties` table. Do not duplicate counterparty identity inconsistently across loans if reusable party records are required.

### 6.2 `loan_repayments`

- `id UUID PRIMARY KEY`
- `loan_id UUID NOT NULL`
- `financial_transaction_id UUID NOT NULL`
- `principal_amount NUMERIC(19,4) NOT NULL CHECK (principal_amount > 0)`
- `repayment_date DATE NOT NULL`
- `created_at TIMESTAMPTZ NOT NULL`

A repayment must reference a canonical financial transaction and the corresponding loan. Principal outstanding must not become negative. Concurrent repayments require locking or equivalent concurrency control.

### 6.3 `loan_interest`

- `id UUID PRIMARY KEY`
- `loan_id UUID NOT NULL`
- `financial_transaction_id UUID NOT NULL`
- `interest_amount NUMERIC(19,4) NOT NULL CHECK (interest_amount > 0)`
- `interest_date DATE NOT NULL`
- `created_at TIMESTAMPTZ NOT NULL`

Interest must be posted to income or expense ledger accounts according to loan direction and actual cash movement. Do not include interest in principal repayment amounts.

## 7. Virtual fund tables

### 7.1 `virtual_funds`

- `id UUID PRIMARY KEY`
- `user_id UUID NOT NULL REFERENCES users(id)`
- `name VARCHAR(150) NOT NULL`
- `target_amount NUMERIC(19,4)`
- `currency_code CHAR(3) NOT NULL`
- `status VARCHAR(20) NOT NULL`
- `created_at TIMESTAMPTZ NOT NULL`
- `updated_at TIMESTAMPTZ NOT NULL`

### 7.2 `fund_allocation_movements`

A movement should support allocation, release and reallocation without posting cash.

Suggested columns:
- `id UUID PRIMARY KEY`
- `user_id UUID NOT NULL REFERENCES users(id)`
- `operation_id UUID NOT NULL`
- `fund_id UUID NOT NULL`
- `movement_type VARCHAR(20) NOT NULL`
- `amount NUMERIC(19,4) NOT NULL CHECK (amount > 0)`
- `effective_date DATE NOT NULL`
- `notes TEXT`
- `created_at TIMESTAMPTZ NOT NULL`

For a reallocation, create paired source/destination movements under the same `operation_id` and commit them atomically, or use a dedicated reallocation parent record. Do not permit a reallocation to alter actual cash ledger accounts.

The decision whether allocation is user-level or tied to a financial account remains open. If account-specific, include and validate the relevant account reference.

## 8. Import and review tables

### 8.1 `import_batches`

- `id UUID PRIMARY KEY`
- `user_id UUID NOT NULL REFERENCES users(id)`
- `file_name VARCHAR(255) NOT NULL`
- `file_hash VARCHAR(128) NOT NULL`
- `source_format VARCHAR(30) NOT NULL`
- `status VARCHAR(30) NOT NULL`
- `imported_at TIMESTAMPTZ NOT NULL`

A unique constraint on `(user_id, file_hash)` can help detect identical files, but must not block a legitimate re-import/reprocessing workflow without explicit batch lifecycle rules.

### 8.2 `imported_records`

- `id UUID PRIMARY KEY`
- `batch_id UUID NOT NULL`
- `source_row_reference VARCHAR(255) NOT NULL`
- `raw_data JSONB NOT NULL`
- `normalized_data JSONB`
- `processing_status VARCHAR(30) NOT NULL`
- `matched_transaction_id UUID NULL`
- `created_at TIMESTAMPTZ NOT NULL`

Enforce unique `(batch_id, source_row_reference)`.

### 8.3 `duplicate_matches`

- `id UUID PRIMARY KEY`
- `imported_record_id UUID NOT NULL`
- `existing_transaction_id UUID NOT NULL`
- `confidence_score NUMERIC(5,4)`
- `review_status VARCHAR(20) NOT NULL`
- `created_at TIMESTAMPTZ NOT NULL`

A confidence score is a matching aid, not proof. Preserve why a match was proposed and allow a user review outcome.

### 8.4 `review_items`

- `id UUID PRIMARY KEY`
- `imported_record_id UUID NOT NULL`
- `review_reason VARCHAR(100) NOT NULL`
- `status VARCHAR(20) NOT NULL`
- `reviewed_at TIMESTAMPTZ`
- `created_at TIMESTAMPTZ NOT NULL`

Confirmation must be idempotent. A single imported record must not be confirmed into multiple canonical transactions.

## 9. Ownership and tenant integrity

Every user-owned table must be protected from cross-user references.

Recommended strategy:
- Include `user_id` on root-owned records.
- Use composite unique constraints such as `(user_id, id)` where necessary.
- Use composite foreign keys `(user_id, parent_id)` for relationships that must remain within the same user.
- For child records that derive ownership from a parent, ensure all access paths validate the parent owner.
- Enforce ownership in backend authorization as well as database relationships.
- Consider PostgreSQL Row-Level Security only after its operational model, connection pooling and session context are explicitly designed.

Do not rely only on UUID unpredictability for authorization.

## 10. Constraints and invariants

### Monetary values
- Use `NUMERIC`, never `FLOAT` or `DOUBLE PRECISION`, for money.
- Store currency explicitly.
- Amount sign and direction must be unambiguous.
- Use positive magnitudes with debit/credit or explicit direction fields.
- Define currency-specific precision and rounding before multi-currency implementation.

### Ledger
- Each journal line has exactly one positive side: debit or credit.
- Journal entries must balance.
- Posted journal lines are immutable except through controlled reversal/correction.
- Journal lines and ledger accounts must belong to the same user as their journal entry.
- A financial account maps to exactly one appropriate asset ledger account.

### Transfers
- One logical transfer transaction.
- At least two account postings.
- Both sides commit or roll back together.
- No income or expense posting for a pure internal transfer.

### Shared events
- Event expense references an existing canonical transaction.
- Allocations reconcile to expense amount.
- Settlements reference actual cash transactions.
- Settlements reduce outstanding event balances and do not become income.
- Prevent invalid participant/event cross-references.

### Lending
- Principal and interest are separate.
- Repayment must reference the correct loan.
- Principal outstanding cannot become negative.
- Loan and transaction ownership must match.

### Virtual funds
- Allocation movements do not create journal cash postings.
- Reallocation source and destination effects are atomic.
- Fund balances derive from movement history.

### Imports
- Source rows are unique within an import batch.
- Confirmation is idempotent.
- Duplicate candidates are reviewable.
- Similarity matching must not rely on amount alone.

## 11. Indexing strategy

Initial indexes to validate against actual query patterns:

| Table | Index |
|---|---|
| `financial_accounts` | `(user_id, is_active)` |
| `financial_transactions` | `(user_id, transaction_date DESC)` |
| `financial_transactions` | `(user_id, transaction_type, transaction_date)` |
| `journal_entries` | `(user_id, entry_date DESC)` |
| `journal_lines` | `(ledger_account_id, journal_entry_id)` |
| `categories` | `(user_id, category_type)` |
| `shared_events` | `(user_id, status)` |
| `event_expenses` | `(event_id, financial_transaction_id)` |
| `event_expense_allocations` | `(event_expense_id, participant_id)` |
| `loans` | `(user_id, direction, status)` |
| `loan_repayments` | `(loan_id, repayment_date)` |
| `virtual_funds` | `(user_id, status)` |
| `fund_allocation_movements` | `(fund_id, effective_date)` |
| `imported_records` | `(batch_id, processing_status)` |
| `duplicate_matches` | `(imported_record_id, review_status)` |

Foreign-key columns used for joins and deletes should be indexed where PostgreSQL does not create an index automatically. PostgreSQL does not automatically index every referencing foreign-key column.

Use `EXPLAIN (ANALYZE, BUFFERS)` with representative data before adding speculative indexes.

## 12. Transactions, concurrency and idempotency

Use database transactions for:
- Posting a financial transaction and its journal entry/lines.
- Internal transfers.
- Loan disbursement.
- Loan principal repayment.
- Event expense creation and allocations.
- Event settlements.
- Fund reallocation.
- Import record confirmation.

Requirements:
- Atomic commit/rollback.
- Appropriate row locking or optimistic concurrency control.
- Idempotency keys or unique operation identifiers for retryable API commands.
- No lost updates to loan principal or event outstanding balances.
- Re-check invariants inside the transaction.
- Never trust a balance calculated earlier outside the transaction when validating a concurrent operation.

A balance cache may be introduced later for performance, but it must be reconcilable against the ledger and must not become an independent source of truth.

## 13. Deletion, correction and audit

- Do not hard-delete posted financial transactions or journal history.
- Use reversal entries and replacement entries for corrections.
- Preserve import provenance and source records.
- Use timestamps and actor identity for important changes.
- Define retention and archival rules before production.
- Draft/unposted records may have a separate deletion policy.

## 14. Migration and implementation guidance

Before implementation:
1. Resolve the open decisions in `architecture-decisions.md`.
2. Confirm the chart of accounts and posting rules.
3. Confirm transaction lifecycle and reversal semantics.
4. Confirm currency and rounding policy.
5. Choose one migration tool (Flyway or Liquibase).
6. Produce reviewed PostgreSQL DDL and migration scripts.
7. Add database integration tests for all invariants.

Do not create migrations directly from this conceptual table list without resolving ownership, composite foreign keys, check constraints, deferred balancing enforcement and lifecycle semantics.
