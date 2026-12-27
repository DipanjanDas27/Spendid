# Spendid — PostgreSQL Database Design

**Document version:** 1.0  
**Status:** Core schema accepted. Later feature tables are conceptual.<br>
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
- JPA/Hibernate validates the schema. Flyway exclusively manages backend migrations (ADR-012).
- Release one posts INR only. Reject excess precision before coercion. Apply ADR-017 for exact scale checks.
- No separate database per financial domain.

Domain separation should initially be implemented through table ownership, foreign keys, service boundaries and package boundaries, not separate databases.

## 3. Core ledger schema

The authoritative physical definitions are in backend/src/main/resources/db/migration. V1 creates relations and indexes. V2 enforces immutable postings at commit. Later sections describe future feature tables. Do not create them until the corresponding phase.

- V3 introduced external identities. V4 makes the legacy invitation reference optional and preserves existing owners. New users are provisioned by Google issuer and subject with concurrent first logins serialized. login_grants holds an owner, grant UUID, current refresh identifier and expiry/revocation times. No raw JWT is stored. Conditional rotation permits one use per refresh identifier. Replay revokes the grant. Disabling an identity revokes every grant for that owner.
- ledger_accounts uses owner-scoped codes. BANK and CASH are debit-normal assets. Each financial_accounts row links uniquely to a matching asset kind and owner. GENERAL_INCOME and OPENING_EQUITY are credit-normal, GENERAL_EXPENSE debit-normal. Each system kind is unique per owner. Creating the first financial account provisions these system accounts atomically.
- categories supports nested same-kind, same-owner parents. Each categorized income or expense line carries one category. Exact splits are multiple lines. Unclassified lines remain visible in totals.
- financial_transactions stores posted events only. Keep original and inverse, derive reversed status from reversal_of and link a replacement through replaces. No editable balance or status. Actor equals owner for current operations. Store a canonical request fingerprint and a unique owner, kind and idempotency key combination. V5 command_receipts stores a request fingerprint and result UUID per owner, operation and request key in the same transaction as each account or catalog write. This also covers zero openings without a financial transaction. V6 extends receipts to POST_TRANSACTION and adds the optional same-owner payee_id reference on financial_transactions.
- V7 adds the REFUND kind with a same-owner refund_of foreign key and partial index. refundable_amounts groups unreversed General Expense postings by category, including the uncategorized group. Refunds must fit those amounts. Active refunds prevent reversal of the expense (ADR-018).
- journal_entries shares the transaction UUID. Insert the transaction, journal and journal_lines within one database transaction, in that order. The database stamps the inserting transaction ID to prevent later appends. Deferred checks require a nonempty balanced journal and enforce posting shapes. Reversals match the original multiset of lines with debit and credit exchanged. Replacement and reversal commit together.
- Positive openings link to the financial account once on its opening date. Zero requires no journal. Amounts use the inr_amount domain over NUMERIC with scale and range checks. No automatic rounding. All monetary rows are INR.
- Effective dates follow the owner's time zone. Audit timestamps use TIMESTAMPTZ. Financial transaction, journal and line history is append-only. Restrict production runtime privileges to necessary DML, excluding TRUNCATE and DDL.
- Core postings cover OPENING, INCOME, EXPENSE, TRANSFER and REVERSAL. Extend the controlled kinds and validation together for later workflows. See ADR-016 through ADR-025.

## 4. Additional transaction metadata

### 4.4 `payees` and metadata (V5)

Payees have a UUID primary key, owner, nonblank name, optional payee_type (up to 30 characters), is_active flag and creation/update timestamps. The unique (user_id, id) pair supports same-owner references. V5 also tracks updated_at on financial accounts and categories. Attachments remain future scope.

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

ADR-021 requires a payer and an event amount. Require a linked owner transaction for owner accounting effects and omit the link for purely third-party activity. Settlements against multiple obligations require explicit allocations.

### 5.1 `shared_events`

V8 implements event setup. Status starts at OPEN. The unique (user_id, id) pair scopes participant references.

- `id UUID PRIMARY KEY`
- `user_id UUID NOT NULL REFERENCES users(id)`
- `name VARCHAR(200) NOT NULL`
- `description TEXT`
- `event_date DATE`
- `status VARCHAR(20) NOT NULL`
- `created_at TIMESTAMPTZ NOT NULL`
- `updated_at TIMESTAMPTZ NOT NULL`

### 5.2 `event_participants`

V8 also requires user_id and position. The composite foreign key (user_id, event_id) enforces event ownership. Position is unique per event, with zero reserved for OWNER and positive positions for EXTERNAL participants. The unique (user_id, event_id, id) tuple supports future allocation references.

- `id UUID PRIMARY KEY`
- `event_id UUID NOT NULL`
- `name VARCHAR(150) NOT NULL`
- `contact_reference VARCHAR(255)`
- `participant_type VARCHAR(20) NOT NULL`
- `created_at TIMESTAMPTZ NOT NULL`

Participants may be external people. If linking to application users is later supported, add a nullable user reference with explicit ownership/authorization rules.

### 5.3 `event_expenses`

V9 stores user_id, payer_id, effective_date, description, amount, method and posting_xid alongside the fields below. Composite foreign keys constrain the payer and allocations to the same owner and event. Linked EVENT_EXPENSE transactions share their expense ID and posting transaction. The owner chart adds EVENT_RECEIVABLE and EVENT_PAYABLE as needed. Deferred checks reconcile allocations, the owner share and the exact journal. Event expenses and allocations are append-only.

The event_expense_reversals table stores one reversal per expense with owner, event, reason, creation time and a matching journal reversal when applicable. Exclude canceled expenses from obligations by checking this link. See ADR-021.

- `id UUID PRIMARY KEY`
- `event_id UUID NOT NULL`
- `financial_transaction_id UUID NULL`
- `created_at TIMESTAMPTZ NOT NULL`

A financial transaction should not be attached twice as the same event expense. Add an appropriate unique constraint, normally on `(event_id, financial_transaction_id)`. If product rules permit one transaction to be allocated across multiple events, the association and allocation model must explicitly support that case.

### 5.4 `event_expense_allocations`

- `id UUID PRIMARY KEY`
- `expense_id UUID NOT NULL`
- `participant_id UUID NOT NULL`
- `allocated_amount inr_amount NOT NULL CHECK (allocated_amount >= 0)`
- `created_at TIMESTAMPTZ NOT NULL`

V9 enforces unique `(user_id, event_id, expense_id, participant_id)`.

Allocation totals must reconcile with the event expense amount. This is a cross-row invariant and cannot be enforced by a simple row-level `CHECK`; enforce it in the posting workflow and with a deferred database trigger or equivalent robust mechanism. Use the INR split policy in ADR-021.

### 5.5 `event_settlements` (V10)

One actual payment has one owner-scoped record with UUID id, event_id, payer_id, payee_id, effective_date (DATE), positive INR amount, optional financial_transaction_id, creation timestamp and posting transaction ID. Composite foreign keys enforce membership in the same event. The debt's original payer receives the payment.

Each `event_settlement_allocations` row references one distinct expense within that payment's event and owner. Amounts are positive and must sum to the payment total. The `event_paid_shares` view aggregates unreversed payments for each debtor and expense. Deferred validation checks eligibility, remaining amounts, dates and journal shape. Writers lock the event before checking outstanding shares.

An owner payment has one matching EVENT_SETTLEMENT transaction. A collection debits the receiving asset and credits EVENT_RECEIVABLE. A contribution debits EVENT_PAYABLE and credits the paying asset. Guest-only payments do not post to the owner's ledger. All payment records and allocation rows are append-only.

A unique `event_settlement_reversals` record cancels all allocations of a payment and references the matching inverse when applicable. Active payments block expense reversals under ADR-021.

## 6. Lending and borrowing tables

Require an owner-matched origination transaction reference on every loan and distinct principal and interest components (ADR-022).

### 6.1 Loan movements (V11)

Private loan_parties have a UUID and name. Each loan references a party under the same owner and stores LENT or BORROWED, original principal, INR currency, issue date and creation timestamp. Its UUID references the canonical LOAN_ORIGINATION transaction. Each loan_repayments UUID references one LOAN_REPAYMENT transaction and links one same-owner loan. Principal and manually entered interest are separate nonnegative columns with a positive combined amount. This supports one cash movement for a mixed payment.

The loan_totals view derives outstanding principal and cumulative payments. Lock the loan before checking remaining principal. Immutable records, same-owner keys, transaction linkage and deferred checks enforce principal limits and matching journal amounts, dates and direction. See [loan API](phase-7-loans.md) and ADR-022.

### 6.2 Loan schedules (V12)

Optional loan_installments rows store a same-owner loan reference, due date and positive principal amount. Unique dates, a loan lock and deferred validation ensure that a schedule starts no earlier than issue and covers original principal exactly. A single due date uses one row. Once set, the schedule is immutable.

The loan_installment_balances view subtracts total principal paid from cumulative scheduled principal in date order, bounding each remainder between zero and the installment amount. This derives earliest-due-first allocation without duplicating a payment. Summaries keep receivables and liabilities separate by party ID. Schedule rows have no cash effect.

## 7. Virtual fund tables

### 7.1 Virtual funds (V13)

virtual_funds stores a private name and optional positive INR target. The fund_balances view derives balances from append-only fund_allocation_movements. Each movement records an operation UUID, owner, fund, type, amount, local effective date, optional notes and recording time. Same-owner keys and deferred checks enforce solitary allocations and releases or equal opposite reallocation legs between distinct funds.

Fund mutations lock the owner pool exclusively. Journal inserts take the corresponding shared transaction lock. PostgreSQL checks available posted assets on allocation and prevents negative fund balances. Real spending never depends on the allocation total. See [fund operations](phase-8-funds.md).

### 7.2 Category budgets (V14)

category_budgets stores immutable positive monthly INR limit revisions. A same-owner expense-category foreign key and month-start check protect scope. Writes lock the category before inserting a revision. Reads select the newest revision for each category and month. The transactions module sums signed expense lines and rolls each categorized total up the hierarchy. No budget balance or alert is independently stored.

## 8. Import and review tables

Batch identity includes the owner, financial account and file fingerprint. Reopen an identical batch for the same account (ADR-024).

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

ADR-013 requires multi-user isolation from the first migration. For example, carry owner identity on journal lines and reference both the entry and ledger account through same-owner keys. Independent references to their UUIDs alone permit a line to join different owners. Scope business uniqueness such as ledger codes to the owner.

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
| `financial_transactions` | `(user_id, effective_date DESC)` |
| `financial_transactions` | `(user_id, kind, effective_date)` |
| `journal_entries` | `(user_id, id)` |
| `journal_lines` | `(ledger_account_id, journal_entry_id)` |
| `categories` | `(user_id, category_type)` |
| `shared_events` | `(user_id, status)` |
| `event_expenses` | `(event_id, financial_transaction_id)` |
| `event_expense_allocations` | `(event_expense_id, participant_id)` |
| `loans` | `(user_id, party_id, direction)` |
| `loan_repayments` | `(user_id, loan_id, repayment_date)` |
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

## 14. Migration discipline

Use the accepted ADRs, review each Flyway script before applying it, and run a clean PostgreSQL install, repeat migration, commit failure and concurrency tests. Never modify an already deployed version. Future feature sketches require corresponding owner keys, currency, audit and validation constraints.
