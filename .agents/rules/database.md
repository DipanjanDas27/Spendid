# Database Design Rules

> Source: `docs/database-design.md` (all sections)
> Load this when working on schema design, migrations, queries, constraints, or any database layer.

---

## 1. Database Objectives

> Source: `docs/database-design.md §1`

The PostgreSQL design must:
- Preserve the domain distinctions defined in `domain-model.md`.
- Use a double-entry ledger as the authoritative record of posted financial effects.
- Prevent duplicate cash movements and invalid cross-domain references.
- Enforce user ownership and relational integrity.
- Support atomic financial operations and auditable corrections.
- Avoid storing independently editable balances that can diverge from ledger history.

---

## 2. Database Architecture

> Source: `docs/database-design.md §2`

- **One PostgreSQL database.**
- **One application schema**, initially `public` unless a dedicated schema is explicitly chosen.
- **UUID primary keys** for all tables.
- **Relational foreign keys** — no JSONB as a substitute for relational modelling of core financial relationships.
- **`NUMERIC(19,4)`** for all monetary amounts — never `FLOAT`, `DOUBLE PRECISION`, or `REAL`.
- **`TIMESTAMPTZ`** for all instants/timestamps; **`DATE`** for date-only concepts.
- **Backend-owned migrations** — choose one tool (Flyway or Liquibase) before implementation; do not mix.
- **No separate database per financial domain.** Domain separation is through table ownership, foreign keys, service boundaries, and package boundaries.

---

## 3. Double-Entry Ledger Model

> Source: `docs/database-design.md §3`

### 3.1 Why use a ledger?

A transaction-type label and a mutable account balance are not sufficient to guarantee financial correctness.

A double-entry ledger records the complete accounting effect of each posted event. Every journal entry must satisfy:

```
SUM(debit amounts) = SUM(credit amounts)
```

The ledger supports: account balance derivation, transfers, receivables and liabilities, income and expense classification, reconciliation and audit, future reporting without guessing the meaning of cash inflows/outflows.

### 3.2 `ledger_accounts` table

```sql
id              UUID PRIMARY KEY
user_id         UUID NOT NULL REFERENCES users(id)
code            VARCHAR(50) NOT NULL
name            VARCHAR(150) NOT NULL
account_type    VARCHAR(20) NOT NULL   -- ASSET | LIABILITY | EQUITY | INCOME | EXPENSE
normal_balance  VARCHAR(6) NOT NULL    -- DEBIT | CREDIT
currency_code   CHAR(3) NOT NULL
is_system       BOOLEAN NOT NULL DEFAULT FALSE
is_active       BOOLEAN NOT NULL DEFAULT TRUE
created_at      TIMESTAMPTZ NOT NULL
updated_at      TIMESTAMPTZ NOT NULL

UNIQUE (user_id, code)
```

### 3.3 `journal_entries` table

```sql
id                        UUID PRIMARY KEY
user_id                   UUID NOT NULL REFERENCES users(id)
financial_transaction_id  UUID NOT NULL
entry_date                TIMESTAMPTZ NOT NULL
status                    VARCHAR(20) NOT NULL
description               TEXT
reversal_of_entry_id      UUID NULL REFERENCES journal_entries(id)
created_at                TIMESTAMPTZ NOT NULL
```

> A posted transaction should have one canonical journal entry unless a specifically documented multi-entry accounting case requires otherwise. Enforce intended cardinality with a `UNIQUE` constraint on `financial_transaction_id` if one journal entry per transaction is the chosen model.

### 3.4 `journal_lines` table

```sql
id                UUID PRIMARY KEY
journal_entry_id  UUID NOT NULL REFERENCES journal_entries(id)
ledger_account_id UUID NOT NULL REFERENCES ledger_accounts(id)
line_number       SMALLINT NOT NULL
debit_amount      NUMERIC(19,4) NOT NULL DEFAULT 0 CHECK (debit_amount >= 0)
credit_amount     NUMERIC(19,4) NOT NULL DEFAULT 0 CHECK (credit_amount >= 0)
description       TEXT

UNIQUE (journal_entry_id, line_number)
-- Exactly one of debit_amount or credit_amount must be positive per line
```

> A normal SQL `CHECK` constraint cannot validate that sums across multiple journal lines balance. Enforce journal balancing in a **trusted posting service** AND through a **deferred constraint trigger** or another robust database-level posting mechanism. Do not assume application validation alone is sufficient for a production ledger.

> Posted journal lines are **immutable** except through a controlled reversal/correction mechanism.

### 3.5 `financial_accounts` table

```sql
id                UUID PRIMARY KEY
user_id           UUID NOT NULL REFERENCES users(id)
ledger_account_id UUID NOT NULL   -- UNIQUE: one financial account per ledger account
name              VARCHAR(150) NOT NULL
account_type      VARCHAR(30) NOT NULL
currency_code     CHAR(3) NOT NULL
opening_balance   NUMERIC(19,4) NOT NULL
is_active         BOOLEAN NOT NULL DEFAULT TRUE
created_at        TIMESTAMPTZ NOT NULL
updated_at        TIMESTAMPTZ NOT NULL
```

**Opening balance rules:**
- Prefer an opening-balance journal entry against an opening-balance equity account rather than adding an untracked amount outside the ledger.
- Do not count both the stored `opening_balance` and an opening journal posting.
- Final schema must decide whether `opening_balance` remains as immutable source metadata or is removed after opening-balance journal creation.
- There must be **one authoritative source** for calculated balances.

**Constraints:**
- `UNIQUE (ledger_account_id)` — one financial account maps to exactly one ledger account.
- Composite ownership: financial account and mapped ledger account must belong to the same user.
- Currency consistency between financial account and ledger account.

---

## 4. Core Transaction Tables

> Source: `docs/database-design.md §4`

### 4.1 `users` table

```sql
id             UUID PRIMARY KEY
email          VARCHAR(255) NOT NULL UNIQUE
password_hash  VARCHAR(255) NOT NULL   -- only if local password auth is chosen
created_at     TIMESTAMPTZ NOT NULL
updated_at     TIMESTAMPTZ NOT NULL
```

> Authentication design is not finalized. Do not assume password authentication if an external identity provider is selected.

### 4.2 `financial_transactions` table

```sql
id                UUID PRIMARY KEY
user_id           UUID NOT NULL REFERENCES users(id)
transaction_type  VARCHAR(40) NOT NULL   -- constrained enum/reference table, never free text
transaction_date  TIMESTAMPTZ NOT NULL
description       TEXT NOT NULL
status            VARCHAR(20) NOT NULL   -- DRAFT | PENDING_REVIEW | POSTED | REVERSED
category_id       UUID NULL
payee_id          UUID NULL
source_type       VARCHAR(30) NOT NULL
notes             TEXT NULL
created_at        TIMESTAMPTZ NOT NULL
updated_at        TIMESTAMPTZ NOT NULL
```

> `financial_transactions` is the canonical user-facing financial event. The journal is the authoritative accounting effect. Avoid storing redundant amount/direction fields if they can be derived unambiguously from journal lines; if stored for search/display, enforce consistency.

> The exact transaction type catalogue must be defined as a controlled enum/reference table or constrained value set. **Never use unconstrained free-text.**

### 4.3 `categories` table

```sql
id             UUID PRIMARY KEY
user_id        UUID NOT NULL REFERENCES users(id)
name           VARCHAR(100) NOT NULL
category_type  VARCHAR(20) NOT NULL   -- distinguish income vs expense categories
parent_id      UUID NULL
is_active      BOOLEAN NOT NULL DEFAULT TRUE
```

> Use composite unique key or ownership-aware foreign keys to prevent cross-user parent/category references. Transfers and principal movements should **not** be forced into ordinary income/expense categories.

### 4.4 `payees` table

```sql
id           UUID PRIMARY KEY
user_id      UUID NOT NULL REFERENCES users(id)
name         VARCHAR(200) NOT NULL
payee_type   VARCHAR(30) NULL
created_at   TIMESTAMPTZ NOT NULL
```

### 4.5 `transaction_attachments` table

```sql
id                        UUID PRIMARY KEY
user_id                   UUID NOT NULL REFERENCES users(id)
financial_transaction_id  UUID NOT NULL
storage_key               TEXT NOT NULL
file_name                 VARCHAR(255) NOT NULL
content_type              VARCHAR(150)
file_size_bytes           BIGINT
created_at                TIMESTAMPTZ NOT NULL
```

> Store file metadata and **protected storage references**, not public unrestricted file URLs.

---

## 5. Shared-Event Tables

> Source: `docs/database-design.md §5`

### 5.1 `shared_events` table

```sql
id           UUID PRIMARY KEY
user_id      UUID NOT NULL REFERENCES users(id)
name         VARCHAR(200) NOT NULL
description  TEXT
event_date   DATE
status       VARCHAR(20) NOT NULL
created_at   TIMESTAMPTZ NOT NULL
updated_at   TIMESTAMPTZ NOT NULL
```

### 5.2 `event_participants` table

```sql
id                  UUID PRIMARY KEY
event_id            UUID NOT NULL
name                VARCHAR(150) NOT NULL
contact_reference   VARCHAR(255)
participant_type    VARCHAR(20) NOT NULL
created_at          TIMESTAMPTZ NOT NULL
```

> Participants may be external people. If linking to application users is later supported, add a nullable user reference with explicit ownership/authorization rules.

### 5.3 `event_expenses` table

```sql
id                        UUID PRIMARY KEY
event_id                  UUID NOT NULL
financial_transaction_id  UUID NOT NULL
created_at                TIMESTAMPTZ NOT NULL

UNIQUE (event_id, financial_transaction_id)
```

> A financial transaction should not be attached twice as the same event expense. If product rules permit one transaction to be allocated across multiple events, the association and allocation model must explicitly support that case.

### 5.4 `event_expense_allocations` table

```sql
id                UUID PRIMARY KEY
event_expense_id  UUID NOT NULL
participant_id    UUID NOT NULL
allocated_amount  NUMERIC(19,4) NOT NULL CHECK (allocated_amount >= 0)
created_at        TIMESTAMPTZ NOT NULL

UNIQUE (event_expense_id, participant_id)
```

> Allocation totals must reconcile with the event expense amount. This is a cross-row invariant — enforce in the posting workflow and with a deferred database trigger. Define currency and rounding rules before implementation.

### 5.5 `event_settlements` table

```sql
id                    UUID PRIMARY KEY
event_id              UUID NOT NULL
payer_participant_id  UUID NOT NULL
payee_participant_id  UUID NOT NULL
financial_transaction_id UUID NOT NULL
amount                NUMERIC(19,4) NOT NULL CHECK (amount > 0)
settlement_date       TIMESTAMPTZ NOT NULL
created_at            TIMESTAMPTZ NOT NULL
```

> A settlement references the canonical cash transaction. The event settlement record describes which event balance it reduces; it must **not** create a second cash transaction. If a settlement covers multiple obligations, model settlement allocations explicitly rather than relying on ambiguous free-text notes.

---

## 6. Lending and Borrowing Tables

> Source: `docs/database-design.md §6`

### 6.1 `loans` table

```sql
id                UUID PRIMARY KEY
user_id           UUID NOT NULL REFERENCES users(id)
direction         VARCHAR(20) NOT NULL CHECK (direction IN ('LENT','BORROWED'))
counterparty_name VARCHAR(150) NOT NULL
principal_amount  NUMERIC(19,4) NOT NULL CHECK (principal_amount > 0)
currency_code     CHAR(3) NOT NULL
issue_date        DATE NOT NULL
due_date          DATE
status            VARCHAR(20) NOT NULL
created_at        TIMESTAMPTZ NOT NULL
updated_at        TIMESTAMPTZ NOT NULL
```

> For a more normalized design, introduce a `loan_parties` table. Do not duplicate counterparty identity inconsistently across loans if reusable party records are required.

### 6.2 `loan_repayments` table

```sql
id                        UUID PRIMARY KEY
loan_id                   UUID NOT NULL
financial_transaction_id  UUID NOT NULL
principal_amount          NUMERIC(19,4) NOT NULL CHECK (principal_amount > 0)
repayment_date            DATE NOT NULL
created_at                TIMESTAMPTZ NOT NULL
```

> A repayment must reference a canonical financial transaction and the corresponding loan. **Principal outstanding must not become negative.** Concurrent repayments require locking or equivalent concurrency control.

### 6.3 `loan_interest` table

```sql
id                        UUID PRIMARY KEY
loan_id                   UUID NOT NULL
financial_transaction_id  UUID NOT NULL
interest_amount           NUMERIC(19,4) NOT NULL CHECK (interest_amount > 0)
interest_date             DATE NOT NULL
created_at                TIMESTAMPTZ NOT NULL
```

> Interest must be posted to income or expense ledger accounts according to loan direction and actual cash movement. **Do not** include interest in principal repayment amounts.

---

## 7. Virtual Fund Tables

> Source: `docs/database-design.md §7`

### 7.1 `virtual_funds` table

```sql
id             UUID PRIMARY KEY
user_id        UUID NOT NULL REFERENCES users(id)
name           VARCHAR(150) NOT NULL
target_amount  NUMERIC(19,4)
currency_code  CHAR(3) NOT NULL
status         VARCHAR(20) NOT NULL
created_at     TIMESTAMPTZ NOT NULL
updated_at     TIMESTAMPTZ NOT NULL
```

### 7.2 `fund_allocation_movements` table

```sql
id              UUID PRIMARY KEY
user_id         UUID NOT NULL REFERENCES users(id)
operation_id    UUID NOT NULL
fund_id         UUID NOT NULL
movement_type   VARCHAR(20) NOT NULL
amount          NUMERIC(19,4) NOT NULL CHECK (amount > 0)
effective_date  DATE NOT NULL
notes           TEXT
created_at      TIMESTAMPTZ NOT NULL
```

> For a reallocation, create paired source/destination movements under the same `operation_id` and commit them atomically, or use a dedicated reallocation parent record. **Do not permit a reallocation to alter actual cash ledger accounts.**

> The decision whether allocation is user-level or tied to a financial account remains open. If account-specific, include and validate the relevant account reference.

---

## 8. Import and Review Tables

> Source: `docs/database-design.md §8`

### 8.1 `import_batches` table

```sql
id             UUID PRIMARY KEY
user_id        UUID NOT NULL REFERENCES users(id)
file_name      VARCHAR(255) NOT NULL
file_hash      VARCHAR(128) NOT NULL
source_format  VARCHAR(30) NOT NULL
status         VARCHAR(30) NOT NULL
imported_at    TIMESTAMPTZ NOT NULL
```

> A unique constraint on `(user_id, file_hash)` can help detect identical files, but must not block a legitimate re-import/reprocessing workflow without explicit batch lifecycle rules.

### 8.2 `imported_records` table

```sql
id                      UUID PRIMARY KEY
batch_id                UUID NOT NULL
source_row_reference    VARCHAR(255) NOT NULL
raw_data                JSONB NOT NULL
normalized_data         JSONB
processing_status       VARCHAR(30) NOT NULL
matched_transaction_id  UUID NULL
created_at              TIMESTAMPTZ NOT NULL

UNIQUE (batch_id, source_row_reference)
```

### 8.3 `duplicate_matches` table

```sql
id                      UUID PRIMARY KEY
imported_record_id      UUID NOT NULL
existing_transaction_id UUID NOT NULL
confidence_score        NUMERIC(5,4)
review_status           VARCHAR(20) NOT NULL
created_at              TIMESTAMPTZ NOT NULL
```

> A confidence score is a matching aid, **not proof**. Preserve why a match was proposed and allow a user review outcome.

### 8.4 `review_items` table

```sql
id                  UUID PRIMARY KEY
imported_record_id  UUID NOT NULL
review_reason       VARCHAR(100) NOT NULL
status              VARCHAR(20) NOT NULL
reviewed_at         TIMESTAMPTZ
created_at          TIMESTAMPTZ NOT NULL
```

> Confirmation must be idempotent. A single imported record must **not** be confirmed into multiple canonical transactions.

---

## 9. Ownership and Tenant Integrity

> Source: `docs/database-design.md §9`

Every user-owned table must be protected from cross-user references. Required strategy:

- Include `user_id` on root-owned records.
- Use composite unique constraints such as `(user_id, id)` where necessary.
- Use composite foreign keys `(user_id, parent_id)` for relationships that must remain within the same user.
- For child records that derive ownership from a parent, ensure all access paths validate the parent owner.
- **Enforce ownership in backend authorization as well as database relationships.**
- Consider PostgreSQL Row-Level Security **only** after its operational model, connection pooling, and session context are explicitly designed.
- **Do not rely only on UUID unpredictability for authorization.**

---

## 10. Constraints and Invariants

> Source: `docs/database-design.md §10`

### Monetary values
- Use `NUMERIC`, **never** `FLOAT` or `DOUBLE PRECISION`, for money.
- Store currency explicitly on every money-carrying table.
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
- **No income or expense posting for a pure internal transfer.**

### Shared events
- Event expense references an existing canonical transaction.
- Allocations reconcile to expense amount.
- Settlements reference actual cash transactions.
- Settlements reduce outstanding event balances and do **not** become income.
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

---

## 11. Indexing Strategy

> Source: `docs/database-design.md §11`

Initial indexes — validate against actual query patterns before adding speculative indexes:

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

> Foreign-key columns used for joins and deletes should be indexed where PostgreSQL does not create an index automatically. PostgreSQL does **not** automatically index every referencing foreign-key column.
> Use `EXPLAIN (ANALYZE, BUFFERS)` with representative data before adding speculative indexes.

---

## 12. Transactions, Concurrency, and Idempotency

> Source: `docs/database-design.md §12`

**Use a database transaction for all of the following — no exceptions:**
- Posting a financial transaction and its journal entry/lines.
- Internal transfers.
- Loan disbursement.
- Loan principal repayment.
- Event expense creation and allocations.
- Event settlements.
- Fund reallocation.
- Import record confirmation.

**Requirements:**
- Atomic commit/rollback.
- Appropriate row locking or optimistic concurrency control.
- Idempotency keys or unique operation identifiers for retryable API commands.
- No lost updates to loan principal or event outstanding balances.
- Re-check invariants inside the transaction.
- **Never trust a balance calculated earlier outside the transaction when validating a concurrent operation.**

> A balance cache may be introduced later for performance, but it must be reconcilable against the ledger and must not become an independent source of truth.

---

## 13. Deletion, Correction, and Audit

> Source: `docs/database-design.md §13`

- **Do not hard-delete posted financial transactions or journal history.**
- Use reversal entries and replacement entries for corrections.
- Preserve import provenance and source records.
- Use timestamps and actor identity for important changes.
- Define retention and archival rules before production.
- Draft/unposted records may have a separate deletion policy (define explicitly).

---

## 14. Migration and Implementation Guidance

> Source: `docs/database-design.md §14`

Before creating any migrations:

1. Resolve the open decisions in `docs/architecture-decisions.md`.
2. Confirm the chart of accounts and posting rules.
3. Confirm transaction lifecycle and reversal semantics.
4. Confirm currency and rounding policy.
5. Choose **one** migration tool — Flyway or Liquibase — before implementation.
6. Produce reviewed PostgreSQL DDL and migration scripts.
7. Add database integration tests for all invariants.

> **Do not create migrations directly from this conceptual table list without resolving ownership, composite foreign keys, check constraints, deferred balancing enforcement, and lifecycle semantics.**
