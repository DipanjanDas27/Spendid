# Spendid — Product and Financial Requirements

**Document version:** 1.0  
**Status:** Initial requirements baseline  
**Parent:** [`../README.md`](../README.md)

## 1. Product objective

Spendid will initially serve one person and is intended for public launch. From the first release, multiple users can maintain independent private financial records on one deployment. Usability reviews should cover first-time setup, everyday entry and understanding balances without accounting expertise.

Spendid is a personal financial management system that provides a consolidated view of a person's financial life while maintaining logically separate financial domains.

It must support personal income and expense tracking, multiple accounts, internal transfers, cash withdrawals, shared-event expenses, lending and borrowing, virtual fund allocations, reporting, and manual or imported financial records.

The system records and organizes financial information. It does not directly connect to banks, initiate payments, or execute financial transactions.

Release one supports INR only. Reject excess precision on posted amounts, including fractional paise, without rounding.

The [first-release decisions](architecture-decisions.md#2-first-release-decisions) specify account dates, split categories, exact-paise handling, reversals, idempotency, open Google sign-in with JWT access and rotating refresh tokens, event splits, manual interest, budget alerts, imports and reporting. These are requirements for the owning phases. Pending bank authorizations, disputed chargebacks, automatic interest, pooled event advances, PDF and bank-specific parsing are future scope.

## 2. Technology and architectural context

- React + TypeScript frontend.
- Java + Spring Boot backend.
- PostgreSQL database.
- JPA/Hibernate with schema validation and Flyway as the sole migration tool.
- Docker Compose for local PostgreSQL development.
- REST/JSON API.
- Modular monolith backend.
- Optional AI defaults to local Ollama. External calls require explicit configuration under ADR-027.

The present requirements document focuses on financial and data requirements.

## 3. Core product principles

### 3.1 Canonical financial movement

One real-world cash movement must have one canonical financial transaction. Multiple domain relationships must not create duplicate cash transactions.

Examples:
- One purchase may be a personal expense and be associated with a shared event.
- One ATM withdrawal moves money from a bank account to a cash account.
- One loan disbursement is a cash outflow and a lending-domain event.
- One virtual fund allocation changes the allocation of existing money without moving cash.

### 3.2 Domain separation with consolidated visibility

The following domains remain logically distinct:
- Personal finance.
- Shared-event accounting (Option A).
- Lending and borrowing.
- Virtual fund allocation.

They must still contribute correctly to consolidated financial reporting.

### 3.3 Accounting correctness

Cash inflow/outflow alone does not determine income/expense classification. Transfers, loan principal, event settlements and virtual allocations must retain their proper accounting meaning.

## 4. Functional requirements

### 4.1 Personal finance and accounts

The system shall:
- Support multiple financial accounts.
- Initially support bank accounts, cash accounts and an extensible other-account type.
- Full and partial merchant refunds reduce the original expense categories on receipt. Prevent over-refunding per category. Require reversal of active refunds before correcting the expense, then re-enter valid receipts against its replacement (ADR-018).
- Accept zero or positive INR openings only. Zero creates no journal. For a positive opening, debit the account asset and credit Opening Balance Equity once. Derive balances solely from posted lines. Exclude openings from income, expenses and cash flow. Correct posted openings by audited reversal and replacement where needed.
- Use General Income and General Expense for ordinary postings. Users can create categories independently of the ledger chart. Category totals must reconcile to posted amounts (ADR-014).
- Record income and expenses.
- Categorize transactions.
- Associate optional payees and descriptions.
- Support transaction dates, notes and supporting attachments.
- Provide account-wise balances and consolidated views.
- Support active/inactive account status.

Account balances include the opening posting exactly once. Users and application services must not independently alter a current balance without corresponding financial records.

### 4.2 Transaction types and classification

The system must distinguish at least the following:

| Operation | Cash impact | Income/expense treatment |
|---|---|---|
| Income | Inflow | Income |
| Expense | Outflow | Expense |
| Internal transfer | Between accounts | Neither |
| ATM withdrawal | Bank to cash | Neither |
| Cash deposit | Cash to bank | Neither |
| Loan disbursement to another person | Outflow | Neither; receivable increases |
| Principal repayment received | Inflow | Neither; receivable decreases |
| Borrowed money received | Inflow | Neither; liability increases |
| Borrowing principal repaid | Outflow | Neither; liability decreases |
| Interest received | Inflow | Income |
| Interest paid | Outflow | Expense |
| Shared-event settlement received | Inflow | Settlement of receivable, not income |
| Virtual fund allocation | No cash movement | Neither |
| Virtual fund release | No cash movement | Neither |

See the [posting matrix](phase-2-ledger-review.md) and the database design for posting and line constraints.

### 4.3 Shared events — Option A

The system shall:
- Allow a user to create a shared event.
- Allow participants to be added, including people who do not have Spendid accounts.
- Record event expenses by referencing canonical financial transactions.
- Record who paid and how an expense is allocated among participants.
- Calculate each participant's share and outstanding balance.
- Track contributions and settlements.
- Show event-level balances and settlement status.

**Example:**

The user pays ₹3,000 for a dinner shared equally by four participants.

- Actual cash outflow: ₹3,000.
- User's own expense share: ₹750.
- Other participants' combined share: ₹2,250.
- Amount recoverable from other participants: ₹2,250.

The actual expense must be represented once. Allocations describe each participant's responsibility; they are not additional cash expenses.

When another participant later pays ₹750 to the user, that is a new actual cash inflow linked to settlement of the event receivable. It is not income.

Reverse active payment records explicitly before correcting a shared expense. Reversing a payment restores every share it covered. Re-enter valid payments after correcting the expense.

Reverse an incorrect shared expense through its event, canceling every share and reversing any linked owner journal in one transaction. Re-enter the corrected expense separately.

The model must support partial settlements and must prevent settlements from exceeding the outstanding amount, subject to an explicitly designed overpayment/refund workflow.

### 4.4 Lending and borrowing

The system shall:
- Record money lent to another person.
- Record money borrowed from another person.
- Track original principal, outstanding principal, counterparty, dates and status.
- Record principal repayments.
- Record interest separately.
- Allow interest-only payments even after principal is repaid. Never infer interest due. Block loan corrections pending a separate design (ADR-022).
- Support optional due dates and principal schedules. Apply principal payments earliest due first and show remaining and overdue amounts using the owner’s local date (ADR-022).
- Show person-wise receivables and liabilities.

Accounting treatment:

**Money lent**
- Cash/bank asset decreases.
- Loan receivable asset increases.
- No expense is recognized.

**Principal repayment received**
- Cash/bank asset increases.
- Loan receivable decreases.
- No income is recognized.

**Interest received**
- Cash/bank asset increases.
- Interest income increases.

**Money borrowed**
- Cash/bank asset increases.
- Borrowing liability increases.
- No income is recognized.

**Principal repayment paid**
- Cash/bank asset decreases.
- Borrowing liability decreases.
- No expense is recognized.

**Interest paid**
- Cash/bank asset decreases.
- Interest expense increases.

### 4.5 Virtual fund allocation

The system shall:
- Allow creation of named virtual funds or savings goals.
- Record allocations to funds.
- Record releases/withdrawals from funds.
- Record reallocations between funds.
- Show each fund's allocated balance and target progress.
- Show unallocated money where the allocation model supports it.

Virtual funds are not bank accounts and do not represent additional money.

Example: if a user has ₹50,000 in a bank account and allocates ₹10,000 to an emergency fund:
- Actual bank balance remains ₹50,000.
- Emergency fund allocation is ₹10,000.
- Unallocated amount is ₹40,000.
- Consolidated actual cash remains ₹50,000.

Allocation, release and reallocation must not create income or expense or change actual cash/bank balances.

Pool posted bank and cash per owner. Prevent negative allocations and over-allocation. Report shortfalls after actual spending. Monthly category budgets warn at 80% and 100% without blocking payments or carrying limits forward.
Parent limits include descendant spending. Compare each budget independently against monthly net expense postings. Refunds reduce spending in their receipt month. Alerts are calculated when budgets are read (ADR-023).

### 4.6 Statement import and duplicate prevention

[CSV and XLSX staging](phase-9-imports.md) must preserve flagged rows for authenticated review and reopen identical uploads without duplicating records.

The planned system shall support manual entry and statement imports, including CSV, Excel and supported bank-specific formats.

Import workflow:
1. Upload a statement.
2. Parse source rows into staging records.
3. Preserve original source data and provenance.
4. Normalize dates, descriptions, amounts and other available fields.
5. Identify possible duplicate records.
6. Categorize only where a deterministic rule or sufficiently reliable suggestion exists.
7. Send ambiguous or conflicting records to review.
8. Confirm accepted records.
9. Link an existing movement or create a canonical transaction, journal and link atomically.
10. Compare statement and ledger activity by account and period and show unresolved differences. Enforce one transaction per account and bank source ID. Require a reason for cross-date links.

Requirements:
- Imported rows must not automatically become posted financial transactions.
- Preserve source file and source-row references.
- Re-importing the same source must be idempotent.
- Amount/date equality alone must not be treated as proof of duplication.
- Duplicate matches must be reviewable.
- Do not create a second transaction when a user manually entered the same movement and later imports the statement.
- AI can suggest an active income or expense category for a draft. Only the description and applicable category names may be shared after preview and confirmation. The user must apply and save separately.
- Monthly AI highlights require explicit approval of the displayed totals. All figures come from Spendid. AI cannot post transactions or change records.

### 4.7 Reporting

The system must eventually support:
- Total income.
- Total expenses.
- Net cash flow.
- Account-wise balances.
- Category-wise expenses.
- Monthly and yearly comparisons.
- Cash versus bank balances.
- Shared-event outstanding balances.
- Lending receivables.
- Borrowing liabilities.
- Virtual fund allocations.
- Consolidated financial overview.

Reports must use correct accounting classifications. Internal transfers, principal movements and virtual allocations must not inflate income or expenses.

## 5. Security, audit and data integrity requirements

- All user-owned data must be isolated by authenticated user identity.
- Every user-owned financial record must carry ownership or be reachable only through an ownership-validated parent.
- Cross-user foreign-key relationships must be prevented.
- Ownership must be validated server-side, not trusted from frontend-supplied IDs.
- Financial records must not be silently deleted or overwritten.
- Posted financial activity must be corrected through reversal/correction records.
- Creation and modification timestamps must be maintained.
- Important financial changes must be auditable.
- Multi-record financial operations must be atomic.
- Imported files and sensitive financial data must be protected.
- LLM/API credentials must never be exposed in frontend code.
- Authentication, authorization, password storage and account recovery must follow a separately reviewed security design.

## 6. Non-functional requirements

### 6.1 Integrity
The database and backend must prevent unbalanced journal entries, invalid references, negative principal balances where prohibited, duplicate import confirmation and partial financial operations.

### 6.2 Maintainability
Use a modular monolith with clear domain ownership. Avoid premature microservices and cross-domain direct table manipulation.

### 6.3 Auditability
A financial event must be traceable from its canonical transaction to journal postings and associated domain records.

### 6.4 Reliability
Use database transactions, idempotency and appropriate concurrency controls for retryable and multi-record operations.

### 6.5 Extensibility
The model should permit additional account types, transaction classifications, import formats and currencies without redesigning the entire application.

## 7. Acceptance criteria

The requirements are satisfied only when the design demonstrates that:
- One actual movement cannot be duplicated by attaching it to multiple domains.
- Internal transfers do not inflate income or expenses.
- ATM withdrawals move value between bank and cash accounts.
- Shared-event allocations distinguish the user's share from recoverable amounts.
- Event settlements do not become income.
- Loan principal does not become income or expense.
- Loan interest is separately classified.
- Virtual allocations do not change actual cash balances.
- Imported rows can be reviewed before posting.
- Re-imports are idempotent.
- Financial records are protected by ownership constraints and server-side authorization.
- Multi-record operations are atomic and auditable.

## 8. Out of scope for this phase

- UI/UX design and detailed React screens.
- Autonomous AI changes to financial records.
- Automatic statement parsing implementation.
- Direct bank connectivity and payment initiation.
- Microservices.
- Custom ML models.
- Public deployment is deferred. Local deployment and recovery follow ADR-028.

These can be planned after the financial domain and database foundation are approved.
