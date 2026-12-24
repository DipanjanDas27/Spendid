# Domain Model Rules

> Source: `docs/domain-model.md` (all sections); `docs/requirements.md §3`
> Load this when working on domain entities, service boundaries, relationships, or business logic.

---

## 1. Domain Modelling Principles

> Source: `docs/domain-model.md §1`

The domain model describes financial meaning independently of the database implementation.

1. One canonical financial transaction represents one actual financial movement or recognized financial event.
2. Domain-specific records may reference that transaction but must not duplicate its cash effect.
3. Personal finance, shared events, lending/borrowing and virtual funds have distinct responsibilities.
4. The accounting ledger is the authoritative record of posted financial effects.
5. Reports derive from posted ledger activity and domain-specific relationships, not from loosely interpreted labels.

---

## 2. Bounded Contexts / Domain Modules

> Source: `docs/domain-model.md §2`

### 2.1 Identity and Ownership
**Responsibility:** User identity, ownership boundaries and authorization context.

Core entity: `User`

Every user-owned aggregate must be scoped to an owner. External participants in a shared event do **not** automatically need application user accounts.

---

### 2.2 Accounts
**Responsibility:** User-facing financial accounts such as bank and cash accounts.

Core entity: `FinancialAccount`

A financial account maps to an asset ledger account. Its displayed balance is **derived** from opening balance and posted ledger lines. The account is **not** an independently mutable balance number.

---

### 2.3 Transactions and Ledger
**Responsibility:** Record canonical financial movements and their accounting effects.

Core entities:
- `FinancialTransaction`
- `JournalEntry`
- `JournalLine`
- `LedgerAccount`
- `Category`
- `Payee`
- `TransactionAttachment`

A `FinancialTransaction` represents the user-recognizable event. Its journal entry records the balanced accounting effect. A transaction may have multiple journal lines.

A posted transaction must have an associated balanced journal entry. Draft or pending records must **not** affect posted balances until posted according to the defined lifecycle.

---

### 2.4 Shared Events — Option A
**Responsibility:** Track event participants, expense responsibility and settlements.

Core entities:
- `SharedEvent`
- `EventParticipant`
- `EventExpense`
- `EventExpenseAllocation`
- `EventSettlement`

An event expense **references** the canonical financial transaction that records the actual payment. Allocations describe how the expense is shared.

For a ₹3,000 expense shared equally by four people:
- The actual payment is recorded once.
- Each participant's allocation is ₹750.
- The owner-participant's own share is ₹750.
- The other participants collectively owe ₹2,250 to the payer (assuming the payer is the owner).

The event domain must calculate participant-level net balances from allocations and settlements. A settlement references its canonical cash transaction and the event balance it reduces.

**Do not** create a second personal expense for the user's share if the original transaction already records the full payment. Reporting must distinguish gross cash paid, the user's allocated expense share, and recoverable amounts.

---

### 2.5 Lending and Borrowing
**Responsibility:** Track loans, counterparties, principal, repayments, and interest.

Core entities:
- `Loan`
- `LoanParty` (or counterparty reference)
- `LoanRepayment`
- `LoanInterest`

A loan has a direction:
- `LENT`: the user has a receivable.
- `BORROWED`: the user has a liability.

A loan disbursement or borrowed-money receipt references a canonical financial transaction. Principal repayments and interest movements also reference their respective canonical transactions.

**Principal changes receivables/liabilities; interest changes income/expense. These must not be conflated.**

---

### 2.6 Virtual Funds
**Responsibility:** Track logical allocation of existing money toward goals.

Core entities:
- `VirtualFund`
- `FundAllocationMovement`

A fund allocation movement changes the logical allocation balance only. It **does not** post a cash movement.

A reallocation between funds should be represented as one logical operation with source and destination allocation effects, or as a paired set of movements linked by a common operation identifier. It must be atomic and must not change actual cash.

---

### 2.7 Imports
**Responsibility:** Stage external statement data and safely convert reviewed source rows into canonical transactions.

Core entities:
- `ImportBatch`
- `ImportedRecord`
- `DuplicateMatch`
- `ReviewItem`

An imported record is **not** a financial transaction until confirmed. On confirmation, create the canonical transaction and its journal entry atomically and link the imported record to the resulting transaction.

Repeated import attempts must **not** create repeated transactions.

---

## 3. Core Entity Catalogue

> Source: `docs/domain-model.md §3`

| Entity | Domain | Responsibility |
|---|---|---|
| `User` | Identity | Data owner |
| `FinancialAccount` | Accounts | Bank, cash or other account |
| `LedgerAccount` | Ledger | Asset, liability, equity, income or expense account |
| `FinancialTransaction` | Transactions | Canonical user-facing financial event |
| `JournalEntry` | Ledger | Accounting event for a transaction |
| `JournalLine` | Ledger | Debit or credit posting |
| `Category` | Transactions | Income/expense classification |
| `Payee` | Transactions | Merchant/person/organization |
| `TransactionAttachment` | Transactions | Receipt or supporting file metadata |
| `SharedEvent` | Shared events | Event container |
| `EventParticipant` | Shared events | Participant in event |
| `EventExpense` | Shared events | Event association to a canonical expense |
| `EventExpenseAllocation` | Shared events | Participant's responsibility share |
| `EventSettlement` | Shared events | Settlement against event receivable/payable |
| `Loan` | Lending | Lending or borrowing agreement |
| `LoanRepayment` | Lending | Principal repayment |
| `LoanInterest` | Lending | Interest charge/payment/receipt |
| `VirtualFund` | Virtual funds | Logical allocation goal |
| `FundAllocationMovement` | Virtual funds | Allocation history |
| `ImportBatch` | Imports | One import operation |
| `ImportedRecord` | Imports | Parsed source row |
| `DuplicateMatch` | Imports | Possible duplicate candidate |
| `ReviewItem` | Imports | User review work item |

---

## 4. Relationship Diagram

> Source: `docs/domain-model.md §4`
> This is a conceptual diagram. It does not define every physical foreign key or optionality. The relational design must enforce tenant ownership and valid relationships.

```mermaid
erDiagram
    USER ||--o{ FINANCIAL_ACCOUNT : owns
    USER ||--o{ LEDGER_ACCOUNT : owns
    USER ||--o{ FINANCIAL_TRANSACTION : owns

    FINANCIAL_ACCOUNT ||--|| LEDGER_ACCOUNT : maps_to
    FINANCIAL_TRANSACTION ||--o| JOURNAL_ENTRY : posts_as
    JOURNAL_ENTRY ||--|{ JOURNAL_LINE : contains
    LEDGER_ACCOUNT ||--o{ JOURNAL_LINE : receives

    CATEGORY ||--o{ FINANCIAL_TRANSACTION : classifies
    PAYEE ||--o{ FINANCIAL_TRANSACTION : identifies

    USER ||--o{ SHARED_EVENT : owns
    SHARED_EVENT ||--o{ EVENT_PARTICIPANT : includes
    SHARED_EVENT ||--o{ EVENT_EXPENSE : contains
    FINANCIAL_TRANSACTION ||--o{ EVENT_EXPENSE : referenced_by
    EVENT_EXPENSE ||--|{ EVENT_EXPENSE_ALLOCATION : split_into
    EVENT_PARTICIPANT ||--o{ EVENT_EXPENSE_ALLOCATION : allocated_to
    SHARED_EVENT ||--o{ EVENT_SETTLEMENT : records
    FINANCIAL_TRANSACTION ||--o{ EVENT_SETTLEMENT : cash_effect

    USER ||--o{ LOAN : owns
    LOAN ||--o{ LOAN_REPAYMENT : has
    LOAN ||--o{ LOAN_INTEREST : has
    FINANCIAL_TRANSACTION ||--o{ LOAN_REPAYMENT : records
    FINANCIAL_TRANSACTION ||--o{ LOAN_INTEREST : records

    USER ||--o{ VIRTUAL_FUND : owns
    VIRTUAL_FUND ||--o{ FUND_ALLOCATION_MOVEMENT : records

    USER ||--o{ IMPORT_BATCH : starts
    IMPORT_BATCH ||--o{ IMPORTED_RECORD : contains
    IMPORTED_RECORD ||--o| FINANCIAL_TRANSACTION : confirmed_as
    IMPORTED_RECORD ||--o{ DUPLICATE_MATCH : candidates
```

---

## 5. Transaction Lifecycle

> Source: `docs/domain-model.md §5`

```
DRAFT → PENDING_REVIEW → POSTED → REVERSED
```

- `DRAFT`: entered but not posted.
- `PENDING_REVIEW`: requires review before posting.
- `POSTED`: accounting effect committed; must have a balanced `JournalEntry`.
- `REVERSED`: original posted transaction has been reversed through an explicit correction process.

A posted transaction must **not** be silently edited in a way that changes historical accounting. Corrections must create a reversal and, where needed, a replacement transaction.

`DRAFT` / `PENDING_REVIEW` records must **not** affect posted balances.

---

## 6. Accounting Examples

> Source: `docs/domain-model.md §6`

### 6.1 Income — Salary ₹40,000 received in bank

| Account | Debit | Credit |
|---|---:|---:|
| Bank asset | 40,000 | — |
| Salary income | — | 40,000 |

### 6.2 Expense — Purchase ₹2,000 paid from bank

| Account | Debit | Credit |
|---|---:|---:|
| Expense | 2,000 | — |
| Bank asset | — | 2,000 |

### 6.3 Internal Transfer — ₹5,000 from bank to cash

| Account | Debit | Credit |
|---|---:|---:|
| Cash asset | 5,000 | — |
| Bank asset | — | 5,000 |

This is one logical transfer. It **does not** create income or expense.

### 6.4 Loan Disbursement — Lend ₹3,000 from bank

| Account | Debit | Credit |
|---|---:|---:|
| Loan receivable | 3,000 | — |
| Bank asset | — | 3,000 |

### 6.5 Principal Repayment Received — Receive ₹1,000 principal

| Account | Debit | Credit |
|---|---:|---:|
| Bank asset | 1,000 | — |
| Loan receivable | — | 1,000 |

### 6.6 Shared Expense — Owner pays ₹3,000 for four equal participants

- Bank credit: ₹3,000.
- Expense debit for owner's share: ₹750.
- Event/participant receivable debit: ₹2,250.

The precise chart-of-accounts representation for participant receivables must be designed consistently. The event allocation records retain the participant-level breakdown. **Do not** also post the full ₹3,000 as an expense and then add a separate ₹2,250 asset without balancing the journal.

### 6.7 Virtual Allocation — ₹10,000 to emergency fund

- **No journal entry affecting cash.**
- Create a `FundAllocationMovement`.
- Reduce unallocated logical allocation by ₹10,000.
- Increase emergency fund allocation by ₹10,000.

---

## 7. Domain Invariants

> Source: `docs/domain-model.md §7`

All thirteen invariants must be enforced at both the service and database levels:

1. A canonical financial transaction must not be duplicated because it is associated with multiple domains.
2. Every posted financial transaction must have a balanced journal entry.
3. Every journal line must belong to the same user's ledger as its journal entry.
4. Every financial account must map to the correct asset ledger account.
5. An internal transfer must affect at least two distinct financial accounts and must not be classified as income/expense.
6. Event allocations must reconcile to the event expense amount, including an explicitly defined rounding policy.
7. Event settlements must not exceed the valid outstanding amount unless an explicit overpayment/refund workflow is approved.
8. Loan principal outstanding must not become negative.
9. Principal and interest must be separately represented.
10. Virtual fund movements must not affect actual cash or ledger balances.
11. Imported records must not create posted transactions before confirmation.
12. A source record must not be confirmed more than once.
13. Posted financial history must be corrected through auditable reversals/corrections.

---

## 8. Open Domain Questions — Must Be Resolved Before Implementation

> Source: `docs/domain-model.md §8`

The following questions must be answered before the affected functionality is implemented:

- INR-only initially or multi-currency from the first release?
- Are pending transactions and bank reconciliation in the first release?
- Can an event participant also be another Spendid user?
- Are event splits equal-only initially, or do they support custom amounts/percentages?
- How are rounding remainders allocated (across which participants)?
- Can event expenses include multiple payers?
- How are refunds, chargebacks, and cancellations represented?
- Are virtual fund allocations user-level or tied to specific financial accounts?
- Which loan interest methods and repayment schedules are required?
- Can one repayment settle multiple loans or one loan only?
- What are the exact import idempotency and duplicate-review rules?
