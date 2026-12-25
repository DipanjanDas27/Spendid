# Financial Correctness Rules

> Source: `docs/requirements.md` §3–4, §5, §7; `docs/domain-model.md` §6; `README.md` §4, §6
> Always active when working on any financial operation, service, or business logic.

---

## 1. Governing Financial Principles (Non-Negotiable)

Derived from `README.md §4` and `docs/requirements.md §3`. Every one of these applies at all times:

1. **One real-world cash movement → one canonical `financial_transaction`.** Domain associations, allocations, settlements, and reports must not create duplicate cash movements.
2. **Internal transfers are not income or expenses.** They move value between accounts and must be represented as one logical transfer with balanced postings.
3. **Personal finance, shared-event accounting, lending/borrowing and virtual fund allocation are distinct domains.** They may reference the same canonical financial movement, but must not duplicate it.
4. **Cash-flow visibility must be consolidated.** The user must be able to view actual cash movements across accounts and domains without internal transfers being counted as income or expense.
5. **Use double-entry accounting internally.** Every posted journal entry must balance: total debits equal total credits.
6. **Principal is not income or expense.** Loan disbursement and principal repayment affect assets/liabilities; interest is classified separately.
7. **Shared-event allocations are not additional cash transactions.** They describe responsibility for an expense and amounts receivable/payable between participants.
8. **Virtual funds are allocations of existing money, not additional money.** Allocation and release must not change actual cash balances.
9. **Imported statement rows are untrusted source records until reviewed and confirmed.** Re-imports must be idempotent and duplicates must be handled safely.
10. **Confirmed financial history must be auditable.** Correct mistakes using reversal/correction records; do not silently overwrite or delete posted financial history.
11. **Financial operations must be atomic.** Multi-record operations must commit fully or roll back fully.
12. **Security and ownership are mandatory.** Every user-owned record and relationship must be protected against cross-user access and references.

---

Release one supports INR only. Reject excess precision including fractional paise before posting. Never silently round incoming amounts (ADR-011).

## 2. Transaction Type Classification

> Source: `docs/requirements.md §4.2`

**Never classify a transaction by cash direction alone.** Always use this table:

| Operation | Cash impact | Income/Expense treatment |
|---|---|---|
| Income | Inflow | Income |
| Expense | Outflow | Expense |
| Internal transfer | Between accounts | Neither |
| ATM withdrawal | Bank → cash | Neither |
| Cash deposit | Cash → bank | Neither |
| Loan disbursement (lent to another) | Outflow | Neither — receivable increases |
| Principal repayment received | Inflow | Neither — receivable decreases |
| Borrowed money received | Inflow | Neither — liability increases |
| Borrowing principal repaid | Outflow | Neither — liability decreases |
| Interest received | Inflow | Income |
| Interest paid | Outflow | Expense |
| Shared-event settlement received | Inflow | Settlement of receivable, **not** income |
| Virtual fund allocation | No cash movement | Neither |
| Virtual fund release | No cash movement | Neither |

---

## 3. Personal Finance and Accounts

> Source: `docs/requirements.md §4.1`

- Support multiple financial accounts: bank, cash, and extensible other-account types.
- Accept zero or positive INR openings only. Zero creates no journal. For a positive opening, debit the account asset and credit Opening Balance Equity once. Derive balances solely from posted lines. Exclude openings from income, expenses and cash flow. Correct posted openings by audited reversal and replacement where needed.
- Record income, expenses, and categorize transactions.
- Associate optional payees and descriptions.
- Support transaction dates, notes, and supporting attachments.
- Provide account-wise balances and consolidated views.
- Support active/inactive account status.
- **Account balances include the opening posting exactly once.** Users and application services must not independently alter a current balance without corresponding financial records.

---

## 4. Shared Event Accounting Rules

> Source: `docs/requirements.md §4.3`, `docs/domain-model.md §2.4, §6.6`

### Core rules
- Allow a user to create a shared event.
- Allow participants including people who do **not** have Spendid accounts.
- Record event expenses by **referencing canonical financial transactions** — never by duplicating them.
- Record who paid and how an expense is allocated among participants.
- Calculate each participant's share and outstanding balance.
- Track contributions and settlements.
- Show event-level balances and settlement status.

### Accounting treatment — Example: ₹3,000 paid by owner for 4 equal participants

| Account | Debit | Credit |
|---|---:|---:|
| Owner's expense (expense account) | 750 | — |
| Other participants' share (event receivable) | 2,250 | — |
| Bank asset | — | 3,000 |

- Actual cash outflow: ₹3,000 — recorded **once** as a canonical `financial_transaction`.
- Owner's own expense share: ₹750.
- Amount recoverable from other participants: ₹2,250 (a **receivable**, not an expense).
- **Do NOT** post the full ₹3,000 as an expense and separately add a ₹2,250 asset without balancing the journal.

### Settlement rules
- When another participant pays ₹750 to the user, that is a **new actual cash inflow** linked to settlement of the event receivable.
- Settlements reference a canonical cash transaction; they **do not create income**.
- The model must support partial settlements.
- Settlements must be prevented from exceeding the outstanding amount unless an **explicitly designed overpayment/refund workflow** is approved.
- Do not create a second personal expense for the user's share if the original transaction already records the full payment.

### Precise chart-of-accounts representation for participant receivables
- Use owner-level event receivable and payable accounts with participant details in the event module.
- Event allocation records retain the participant-level breakdown.

---

## 5. Lending and Borrowing Rules

> Source: `docs/requirements.md §4.4`, `docs/domain-model.md §2.5, §6.4, §6.5`

### What must be tracked
- Money lent to another person.
- Money borrowed from another person.
- Original principal, outstanding principal, counterparty, dates, and status.
- Principal repayments.
- Interest separately from principal.
- Due dates and repayment schedules when specified.
- Person-wise receivables and liabilities.

### Accounting treatment

**Money lent (direction = LENT):**
- Cash/bank asset decreases.
- Loan receivable asset increases.
- **No expense is recognized.**

| Account | Debit | Credit |
|---|---:|---:|
| Loan receivable | 3,000 | — |
| Bank asset | — | 3,000 |

**Principal repayment received:**
- Cash/bank asset increases.
- Loan receivable decreases.
- **No income is recognized.**

| Account | Debit | Credit |
|---|---:|---:|
| Bank asset | 1,000 | — |
| Loan receivable | — | 1,000 |

**Interest received:**
- Cash/bank asset increases.
- Interest income increases.

**Money borrowed (direction = BORROWED):**
- Cash/bank asset increases.
- Borrowing liability increases.
- **No income is recognized.**

**Principal repayment paid:**
- Cash/bank asset decreases.
- Borrowing liability decreases.
- **No expense is recognized.**

**Interest paid:**
- Cash/bank asset decreases.
- Interest expense increases.

### Key invariants
- Principal and interest must **always** be separately represented.
- Loan principal outstanding must **never** become negative.
- A loan disbursement or borrowed-money receipt references a canonical financial transaction.
- Principal repayments and interest movements also reference their respective canonical transactions.

---

## 6. Virtual Fund Rules

> Source: `docs/requirements.md §4.5`, `docs/domain-model.md §2.6, §6.7`

### What virtual funds are
- Named virtual funds or savings goals — logical allocations of **existing** money.
- Virtual funds are **not** bank accounts and do **not** represent additional money.

### Example
- User has ₹50,000 in a bank account, allocates ₹10,000 to an emergency fund:
  - Actual bank balance: ₹50,000 (unchanged).
  - Emergency fund allocation: ₹10,000.
  - Unallocated amount: ₹40,000.
  - Consolidated actual cash: ₹50,000.

### Accounting treatment — Virtual allocation (₹10,000 to emergency fund)
- **No journal entry affecting cash.**
- Create a `FundAllocationMovement`.
- Reduce unallocated logical allocation by ₹10,000.
- Increase emergency fund allocation by ₹10,000.

### Firm rules
- A `FundAllocationMovement` creates **no** `JournalEntry` or `JournalLine`.
- Allocation, release, and reallocation must **not** create income or expense or change actual cash/bank balances.
- Reallocation between funds: create paired source/destination movements under the same `operation_id`, committed atomically.
- Fund balances are **derived** from `fund_allocation_movements` history — never stored as an independent mutable number.
- Pool bank and cash per owner and flag shortfalls after spending (ADR-023).

---

## 7. Statement Import Workflow Rules

> Source: `docs/requirements.md §4.6`, `docs/domain-model.md §2.7`

### Confirmed import sequence
1. Upload statement → create `ImportBatch`.
2. Parse source rows → create `ImportedRecord` per row (status: `PENDING_REVIEW`).
3. Normalize dates, descriptions, amounts, and other available fields.
4. Identify possible duplicate records → create `DuplicateMatch` records.
5. Categorize only where a deterministic rule or sufficiently reliable suggestion exists.
6. Send ambiguous or conflicting records to `ReviewItem`.
7. User reviews and confirms.
8. On confirmation: atomically create `FinancialTransaction` + `JournalEntry` + `JournalLines`, link `ImportedRecord.matched_transaction_id`.

### Firm rules
- **Imported rows must not automatically become posted financial transactions.**
- Preserve source file and source-row references.
- Re-importing the same source must be **idempotent**.
- **Amount + date equality alone is not proof of duplication.**
- Duplicate matches must be reviewable and must preserve why a match was proposed.
- Do not create a second transaction when a user manually entered the same movement and later imports the statement.
- One `ImportedRecord` → at most one `FinancialTransaction` (enforce with a `UNIQUE` constraint or idempotency guard).
- AI categorization is deferred; when introduced, suggestions must **never** modify posted accounting records without an authorized confirmation workflow.

---

## 8. Reporting Rules

> Source: `docs/requirements.md §4.7`

### Reports that must eventually be supported
- Total income, total expenses, net cash flow.
- Account-wise balances.
- Category-wise expenses.
- Monthly and yearly comparisons.
- Cash versus bank balances.
- Shared-event outstanding balances.
- Lending receivables, borrowing liabilities.
- Virtual fund allocations.
- Consolidated financial overview.

### Classification rules for all reports
Under ADR-014, reconcile category totals to the relevant posted income or expense amounts. Count each amount once and exclude its bank or cash counterpart.

Reports must use correct accounting classifications and derive from **posted ledger activity**:
- **Internal transfers do not inflate income or expenses.**
- **Loan principal movements do not appear as income or expense.**
- **Event allocations do not appear as additional cash transactions.**
- **Virtual fund movements do not appear as cash inflows/outflows.**
- **Event settlement inflows are not classified as income.**

---

## 9. Security, Audit, and Data Integrity Requirements

> Source: `docs/requirements.md §5`

- All user-owned data must be isolated by authenticated user identity.
- Every user-owned financial record must carry ownership or be reachable only through an ownership-validated parent.
- Cross-user foreign-key relationships must be prevented.
- **Ownership must be validated server-side, not trusted from frontend-supplied IDs.**
- Financial records must not be silently deleted or overwritten.
- Posted financial activity must be corrected through reversal/correction records.
- Creation and modification timestamps must be maintained on all financial records.
- Important financial changes must be auditable.
- Multi-record financial operations must be atomic.
- Imported files and sensitive financial data must be protected.
- **LLM/API credentials must never be exposed in frontend code.**
- Authentication, authorization, password storage, and account recovery must follow a separately reviewed security design.

---

## 10. Non-Functional Requirements

> Source: `docs/requirements.md §6`

### Integrity
The database and backend must prevent: unbalanced journal entries, invalid references, negative principal balances where prohibited, duplicate import confirmation, and partial financial operations.

### Maintainability
Use a modular monolith with clear domain ownership. Avoid premature microservices and cross-domain direct table manipulation.

### Auditability
A financial event must be traceable from its canonical transaction to journal postings and associated domain records.

### Reliability
Use database transactions, idempotency, and appropriate concurrency controls for retryable and multi-record operations.

### Extensibility
The model should permit additional account types, transaction classifications, import formats, and currencies without redesigning the entire application.

---

## 11. Acceptance Criteria

> Source: `docs/requirements.md §7`

The design is only acceptable when it demonstrates that:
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
