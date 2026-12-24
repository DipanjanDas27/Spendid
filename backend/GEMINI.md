# Backend Rules — Java + Spring Boot

> Applies when working in `backend/`.
> Also inherits: root `GEMINI.md`, `.agents/rules/financial-correctness.md`, `.agents/rules/domains.md`,
> `.agents/rules/database.md`, `.agents/rules/architecture.md`.

---

## 1. Technology Stack

- **Language:** Java
- **Framework:** Spring Boot (modular monolith)
- **Database access:** JPA/Hibernate or jOOQ — choose one consistently per module
- **Database:** PostgreSQL (via Docker Compose locally)
- **API style:** REST/JSON
- **Migrations:** One tool only — Flyway **or** Liquibase (resolve before implementation)

---

## 2. Module Structure

Organize the backend as domain modules reflecting the bounded contexts in `docs/domain-model.md`:

```
backend/
├── src/main/java/com/spendid/
│   ├── identity/            ← User, authentication context
│   ├── accounts/            ← FinancialAccount, LedgerAccount
│   ├── transactions/        ← FinancialTransaction, JournalEntry, JournalLine, Category, Payee
│   ├── sharedevents/        ← SharedEvent, EventParticipant, EventExpense, EventExpenseAllocation, EventSettlement
│   ├── lending/             ← Loan, LoanRepayment, LoanInterest
│   ├── virtualfunds/        ← VirtualFund, FundAllocationMovement
│   ├── imports/             ← ImportBatch, ImportedRecord, DuplicateMatch, ReviewItem
│   └── reporting/           ← Report queries derived from posted ledger activity
```

**Rules:**
- Modules must **not** directly access another module's tables or repositories.
- Cross-domain operations must go through the canonical `FinancialTransaction` reference — never by directly manipulating another domain's persistence layer.
- Shared kernel types (e.g., `UserId`, `Money`) may live in a `common` or `shared` package.

---

## 3. Service Layer Rules

- All financial posting operations must be wrapped in a **single `@Transactional` database transaction**.
- Services must validate all invariants **inside** the transaction — never trust a value read before the transaction started.
- No service may post or modify a `FinancialTransaction` or `JournalEntry` based on input from an external LLM or unvalidated external system without an authorized human confirmation step.
- Posting services must enforce journal balancing before committing. Do not rely solely on a database trigger; validate in the application layer as well.

---

## 4. API and Controller Rules

- **Never trust frontend-supplied ownership IDs.** Always resolve the authenticated user's identity from the security context server-side.
- Validate all inputs at the API boundary before passing them to the service layer.
- Use separate request/response DTOs — do not expose JPA entities directly in API responses.
- LLM/AI credentials must never be included in API responses or made accessible to the frontend.
- Use idempotency keys on mutation endpoints for financial operations to support safe retries.

---

## 5. Database and Persistence Rules

- Use `NUMERIC(19,4)` mapped to `java.math.BigDecimal` — **never** `Double` or `Float` for monetary amounts.
- Use `UUID` for all primary keys.
- Use `OffsetDateTime` or `Instant` mapped to `TIMESTAMPTZ` for timestamps; `LocalDate` for date-only fields.
- Repository methods must always scope queries to the authenticated `user_id` — never return data across users.
- Do not issue balance-modifying queries outside of the posting service transaction.

---

## 6. Financial Operation Atomicity Requirements

The following operations must each commit as a **single atomic database transaction**:

| Operation | What must be atomically committed |
|---|---|
| Post income/expense | `FinancialTransaction` + `JournalEntry` + `JournalLine`s |
| Internal transfer | `FinancialTransaction` + both account `JournalLine`s |
| Loan disbursement | `FinancialTransaction` + `Loan` + `JournalEntry` + `JournalLine`s |
| Loan repayment | `FinancialTransaction` + `LoanRepayment` + principal balance update + `JournalEntry` + `JournalLine`s |
| Event expense creation | `EventExpense` + all `EventExpenseAllocation`s + `JournalEntry` + `JournalLine`s |
| Event settlement | `EventSettlement` + `FinancialTransaction` + `JournalEntry` + `JournalLine`s |
| Fund reallocation | Paired `FundAllocationMovement`s (source + destination) under the same `operation_id` |
| Import confirmation | `FinancialTransaction` + `JournalEntry` + `JournalLine`s + `ImportedRecord.matched_transaction_id` update |

---

## 7. What Must NOT Be Implemented Yet (Backend Scope)

Do **not** implement any of the following until explicitly approved:

- AI/LLM-based categorization or insights endpoints.
- Automatic statement parsing logic.
- Direct bank connectivity or payment initiation APIs.
- Microservices extraction or a second backend application.
- Custom ML model integration.
- Production deployment configuration or cloud infrastructure setup.
