# Spendid — Domain Model

**Document version:** 1.0  
**Status:** Initial conceptual domain model  
**Parent:** [`../README.md`](../README.md)

## 1. Domain modelling principles

The domain model describes financial meaning independently of the database implementation.

Core principles:
1. One canonical financial transaction represents one actual financial movement or recognized financial event.
2. Domain-specific records may reference that transaction but must not duplicate its cash effect.
3. Personal finance, shared events, lending/borrowing and virtual funds have distinct responsibilities.
4. The accounting ledger is the authoritative record of posted financial effects.
5. Reports derive from posted ledger activity and domain-specific relationships, not from loosely interpreted labels.

Release one posts INR in whole paise only. Reject excess precision before posting (ADR-011).

## 2. Bounded contexts / domain modules

### 2.1 Identity and ownership

On first Google sign-in, create one internal owner per issuer and subject. Email does not link accounts. Each login issues a pair of JWTs tied to one revocable grant. CurrentOwner.requireId() resolves the verified internal UUID for authenticated requests. Scope each read and write to that owner.

Each user owns a private set of financial records in the shared deployment (ADR-013). An event participant or loan counterparty does not gain access to the owner's ledger by appearing in those records.

**Responsibility:** User identity, ownership boundaries and authorization context.

Core entity:
- `User`

Every user-owned aggregate must be scoped to an owner. External participants in a shared event do not automatically need application user accounts.

### 2.2 Accounts

**Responsibility:** User-facing financial accounts such as bank and cash accounts.

Core entity:
- `FinancialAccount`

A financial account maps to an asset ledger account. Accept zero or positive INR openings only. Zero creates no journal. For a positive opening, debit the account asset and credit Opening Balance Equity once. Derive balances solely from posted lines. Exclude openings from income, expenses and cash flow. Correct posted openings by audited reversal and replacement where needed.

### 2.3 Transactions and ledger

Under ADR-014, a category classifies ordinary income or expense independently of the general ledger account. A category has no balance of its own.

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

A posted transaction must have an associated balanced journal entry. Draft or pending records must not affect posted balances until posted according to the defined lifecycle.

### 2.4 Shared events — Option A

**Responsibility:** Track event participants, expense responsibility and settlements.

Core entities:
- `SharedEvent`
- `EventParticipant`
- `EventExpense`
- `EventExpenseAllocation`
- `EventSettlement`

An event expense references the canonical financial transaction that records the actual payment. Allocations describe how the expense is shared.

For a ₹3,000 expense shared equally by four people:
- The actual payment is recorded once.
- Each participant's allocation is ₹750.
- The owner-participant's own share is ₹750.
- The other participants collectively owe ₹2,250 to the payer, assuming the payer is the owner.

A single payment is a contribution for the debtor and a collection for the creditor. Deduct only unreversed payment allocations from each outstanding share. Reverse linked payments explicitly before correcting a bill (ADR-021).

The event domain must calculate participant-level net balances from allocations and settlements. A settlement references its canonical cash transaction and the event balance it reduces.

Do not create a second personal expense for the user's share if the original transaction already records the full payment. Reporting must distinguish gross cash paid, the user's allocated expense share and recoverable amounts.

### 2.5 Lending and borrowing

**Responsibility:** Track loans, counterparties, principal, repayments and interest.

Core entities:
- `Loan`
- `LoanParty` or counterparty reference
- `LoanRepayment`
- `LoanInterest`

A loan has a direction:
- `LENT`: the user has a receivable.
- `BORROWED`: the user has a liability.

A loan disbursement or borrowed-money receipt references a canonical financial transaction. Principal repayments and interest movements also reference their respective canonical transactions.

Principal changes receivables/liabilities; interest changes income/expense. These must not be conflated.

An individual loan payment records separate principal and interest components under one movement. Outstanding principal excludes interest. A zero principal balance means principal repaid and still allows manually recorded interest (ADR-022).

### 2.6 Virtual funds

**Responsibility:** Track logical allocation of existing money toward goals.

Core entities:
- `VirtualFund`
- `FundAllocationMovement`

A fund allocation movement changes the logical allocation balance only. It does not post a cash movement.

A reallocation between funds should be represented as one logical operation with source and destination allocation effects, or as a paired set of movements linked by a common operation identifier. It must be atomic and must not change actual cash.

Category budgets measure spending separately from virtual funds. A monthly expense-category limit includes descendant categories and uses net expense postings in that month. Overlapping limits must not be added together.

### 2.7 Imports

**Responsibility:** Stage external statement data and safely convert reviewed source rows into canonical transactions.

Core entities:
- `ImportBatch`
- `ImportedRecord`
- `DuplicateMatch`
- `ReviewItem`

An imported record is not a financial transaction until confirmed. A review can edit the normalized copy, ignore the record, link an existing movement or atomically post and link a new transaction. Each decision preserves the evidence and reason. Matching two transfer sides uses one transaction.

The staging batch belongs to one owner and account. Each nonblank source record retains its position, typed cells, normalized candidate and validation issues. Staging creates no cash flow, classification or journal.

Repeated import attempts must not create repeated transactions.

## 3. Core entity catalogue

| Entity | Domain | Responsibility |
|---|---|---|
| User | Identity | Data owner |
| FinancialAccount | Accounts | Bank, cash or other account |
| LedgerAccount | Ledger | Asset, liability, equity, income or expense account |
| FinancialTransaction | Transactions | Canonical user-facing financial event |
| JournalEntry | Ledger | Accounting event for a transaction |
| JournalLine | Ledger | Debit or credit posting |
| Category | Transactions | Income/expense classification |
| Payee | Transactions | Merchant/person/organization |
| TransactionAttachment | Transactions | Receipt or supporting file metadata |
| SharedEvent | Shared events | Event container |
| EventParticipant | Shared events | Participant in event |
| EventExpense | Shared events | Event association to a canonical expense |
| EventExpenseAllocation | Shared events | Participant's responsibility share |
| EventSettlement | Shared events | Settlement against event receivable/payable |
| Loan | Lending | Lending or borrowing agreement |
| LoanRepayment | Lending | Principal repayment |
| LoanInterest | Lending | Interest charge/payment/receipt |
| VirtualFund | Virtual funds | Logical allocation goal |
| FundAllocationMovement | Virtual funds | Allocation history |
| ImportBatch | Imports | One import operation |
| ImportedRecord | Imports | Parsed source row |
| DuplicateMatch | Imports | Possible duplicate candidate |
| ReviewItem | Imports | User review work item |

## 4. Relationship diagram

```mermaid
erDiagram
    USER ||--o{ FINANCIAL_ACCOUNT : owns
    USER ||--o{ LEDGER_ACCOUNT : owns
    USER ||--o{ FINANCIAL_TRANSACTION : owns

    FINANCIAL_ACCOUNT ||--|| LEDGER_ACCOUNT : maps_to
    FINANCIAL_TRANSACTION ||--|| JOURNAL_ENTRY : posts_as
    JOURNAL_ENTRY ||--|{ JOURNAL_LINE : contains
    LEDGER_ACCOUNT ||--o{ JOURNAL_LINE : receives

    CATEGORY o|--o{ JOURNAL_LINE : classifies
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

This is a conceptual diagram. It does not define every physical foreign key or optionality. The relational design must enforce tenant ownership and valid relationships.

## 5. Transaction lifecycle

Only posted transactions enter the core ledger. Stage imports and plans separately. A confirmed operation creates one canonical transaction and one balanced journal in a single commit. A correction appends one full inverse at the original effective date and an optional linked replacement atomically. Derive reversal status from the link while retaining both entries in balances. A real refund has its own effective date and linked expense adjustment (ADR-018). Reverse active refund records before correcting the expense, then re-enter valid refunds against the replacement.

For shared expenses, an event reversal cancels every allocation together and reverses the linked journal when present. Preserve all records for audit. Re-enter corrected expenses separately (ADR-021).

## 6. Accounting examples

### 6.1 Income

Salary ₹40,000 received in bank:

| Account | Debit | Credit |
|---|---:|---:|
| Bank asset | 40,000 | — |
| Salary income | — | 40,000 |

### 6.2 Expense

Purchase ₹2,000 paid from bank:

| Account | Debit | Credit |
|---|---:|---:|
| Expense | 2,000 | — |
| Bank asset | — | 2,000 |

### 6.3 Internal transfer

Transfer ₹5,000 from bank to cash:

| Account | Debit | Credit |
|---|---:|---:|
| Cash asset | 5,000 | — |
| Bank asset | — | 5,000 |

This is one logical transfer and does not create income or expense.

### 6.4 Loan disbursement

Lend ₹3,000 from bank:

| Account | Debit | Credit |
|---|---:|---:|
| Loan receivable | 3,000 | — |
| Bank asset | — | 3,000 |

### 6.5 Principal repayment received

Receive ₹1,000 principal:

| Account | Debit | Credit |
|---|---:|---:|
| Bank asset | 1,000 | — |
| Loan receivable | — | 1,000 |

### 6.6 Shared expense

Owner pays ₹3,000 for four equal participants:

- Bank credit: ₹3,000.
- Expense debit for owner's share: ₹750.
- Event/participant receivable debit: ₹2,250.

Use owner-level event receivable and payable ledger accounts. The event allocation records retain the participant-level breakdown. Do not also post the full ₹3,000 as an expense and then add a separate ₹2,250 asset without balancing the journal.

### 6.7 Virtual allocation

Allocate ₹10,000 from unallocated funds to an emergency fund:
- No journal entry affecting cash.
- Create a fund allocation movement.
- Reduce unallocated logical allocation by ₹10,000.
- Increase emergency fund allocation by ₹10,000.

## 7. Domain invariants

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

## 8. First-release scope

ADR-016 through ADR-025 govern account dates, category splits, lifecycle, retries, access, events, loans, pooled funds, imports and reporting. Event participants remain private contacts. Only payments affecting the owner's books enter the owner ledger. Reconcile explicit payment splits to the full amount. Loan principal and manually entered interest can share one transaction. Funds draw on the owner's pooled bank and cash position.
