# Architecture Decisions and Guardrails

> Source: `docs/architecture-decisions.md` (all sections)
> Load this when making architectural choices, evaluating trade-offs, or checking implementation guardrails.

---

## 1. Architecture Decision Records (ADRs)

> Source: `docs/architecture-decisions.md §1`

### ADR-001: Use a Modular Monolith

**Status:** Proposed baseline

**Decision:** Build one Spring Boot application organized into domain modules.

**Reasoning:**
- The initial product does not require independently deployable services.
- Financial operations often span multiple domains and need strong transactional consistency.
- A modular monolith is simpler to develop, test, deploy, and operate.
- Clear module boundaries preserve the option to extract services later if justified.

**Trade-off:** Modules share one runtime and database. Enforce boundaries in code and avoid unrestricted cross-module table access.

---

### ADR-002: Use PostgreSQL as the Primary Relational Database

**Status:** Proposed baseline

**Decision:** Use one PostgreSQL database for the initial application.

**Reasoning:**
- Strong relational constraints and transactional guarantees.
- Suitable for financial records, ledger entries, and audit history.
- Supports indexes, JSONB for staged raw import data, and advanced constraint mechanisms.

**Trade-off:** Schema design and migrations require discipline. **Do not use JSONB as a substitute for relational modelling of core financial relationships.**

---

### ADR-003: Use a Double-Entry Ledger

**Status:** Proposed baseline; detailed posting rules require approval

**Decision:** Represent posted financial effects using journal entries and journal lines that balance.

**Reasoning:**
- Prevents treating every cash inflow as income or every outflow as expense.
- Supports transfers, receivables, liabilities, income and expenses consistently.
- Makes balances derivable and auditable.
- Provides a stable basis for reporting and reconciliation.

**Trade-off:** More concepts and validation are required than a simple transaction table with signed amounts. This complexity is justified for financial correctness.

**Mandatory invariant:** Every posted journal entry must satisfy `SUM(debits) = SUM(credits)`. Enforce through a trusted posting workflow and a deferred constraint trigger or another robust database-level posting mechanism.

---

### ADR-004: Keep Financial Domains Logically Separate

**Status:** Approved product principle

**Decision:** Personal finance, shared events, lending/borrowing and virtual fund allocation remain separate domain modules and record groups.

**Reasoning:** Their financial meanings differ, but their actual cash movements may need to appear in a consolidated view.

**Trade-off:** Domain records need explicit references to canonical transactions and ledger effects. Reporting must avoid double counting.

---

### ADR-005: Use One Canonical Financial Transaction Per Actual Movement

**Status:** Approved product principle

**Decision:** A real-world cash movement is recorded once. Domain associations reference it.

**Examples:**
- Event expense references the actual expense transaction.
- Loan disbursement references the actual cash movement.
- Event settlement references the actual incoming/outgoing cash transaction.
- Internal transfer is one logical transaction with both account postings.

**Trade-off:** Domain-specific views require joins/projections rather than duplicating transactions.

---

### ADR-006: Derive Balances from Ledger Activity

**Status:** Proposed baseline

**Decision:** Account balances derive from opening-balance postings and subsequent posted journal lines.

**Reasoning:** Independent mutable balances can drift from transaction history.

**Trade-off:** Balance queries may require aggregation. Add caches or materialized projections only after measuring performance and retaining reconciliation capability. A cache must never become an independent source of truth.

---

### ADR-007: Keep Virtual Funds Outside Actual Cash Accounting

**Status:** Approved product principle

**Decision:** Virtual fund allocation movements do not post to cash/bank ledger accounts.

**Reasoning:** A fund is a logical allocation of existing money, not another asset.

**Trade-off:** The system must separately calculate allocated and unallocated portions of money.

---

### ADR-008: Stage Imports Before Creating Posted Transactions

**Status:** Approved product principle

**Decision:** Imported statement rows are staged and reviewed before confirmation into canonical transactions.

**Reasoning:** Imports can contain duplicates, ambiguous descriptions, incorrect dates, or parsing errors.

**Trade-off:** Requires staging, duplicate candidate, and review records — but protects the ledger from accidental duplication.

---

### ADR-009: Use a Monorepo with Independently Organized Applications

**Status:** Proposed baseline

**Decision:** Keep frontend, backend, infrastructure, and documentation in one repository.

```
spendid/
├── frontend/
├── backend/
├── infra/
├── docs/
├── README.md
└── .gitignore
```

**Reasoning:** One product and coordinated changes, while retaining independent build and deployment processes.

---

### ADR-010: Defer UI and AI Implementation

**Status:** Approved for current phase

**Decision:** Do not implement UI/UX features or LLM workflows as part of requirements and database design.

**Reasoning:** Financial semantics and data integrity must be stable before adding user-facing workflows or AI suggestions.

**Trade-off:** AI-assisted classification and insight generation will be integrated later through controlled APIs and must never bypass accounting validation.

---

## 2. Decisions Requiring Product-Owner Confirmation

> Source: `docs/architecture-decisions.md §2`

**Do not implement the affected area until the relevant questions below are answered and the decision is recorded.**

### 2.1 Currency and Precision
- Is the first release INR-only, or must multi-currency work from day one?
- If multi-currency is supported, how are exchange rates sourced and stored?
- What precision and rounding rules apply to each currency?
- How are rounding remainders assigned in shared-event splits?

### 2.2 Transaction Lifecycle and Reconciliation
- Are pending transactions in the first release?
- Is bank statement reconciliation in the first release?
- Can a posted transaction be edited through a reversal-and-replacement workflow only?
- How are refunds, chargebacks, and partial reversals represented?

### 2.3 Shared Events
- Are event participants allowed to be other Spendid users?
- Are equal splits, custom amounts, and percentages all required initially?
- Can an expense have multiple payers?
- Can one canonical transaction be allocated across multiple events?
- Can one settlement pay multiple outstanding participant obligations?
- How are overpayments and refunds handled?

### 2.4 Lending and Borrowing
- Which interest methods are required: simple interest, compound interest, flat interest, or manually entered interest?
- Are repayment schedules required in the first release?
- Can one repayment settle multiple loans?
- Are fees/penalties separate from principal and interest?
- How are loan write-offs and forgiven balances represented?

### 2.5 Virtual Funds
- Are virtual funds allocated at user level or tied to specific financial accounts?
- Can a fund have a negative balance? (Recommended default: no.)
- Can allocations be funded from any asset account or only selected accounts?
- How are releases and reallocations audited?

### 2.6 Imports
- Which banks and statement formats are first priority?
- Are identical file hashes blocked, warned, or allowed as a new processing attempt?
- What fields define a strong duplicate candidate?
- Can a user confirm a record after editing normalized fields?
- How are statement rows matched to manually entered transactions?

### 2.7 Identity and Security
- Local email/password authentication or external identity provider?
- Is the initial product strictly single-user per installation, or multi-user from day one?
- Are shared events visible only to the owner, or will participants eventually have accounts and access?
- Is PostgreSQL Row-Level Security required, or will ownership be enforced through application authorization and composite foreign keys initially?

---

## 3. Implementation Guardrails (Absolute Prohibitions)

> Source: `docs/architecture-decisions.md §3`

Do **NOT** do any of the following under any circumstances:

- Introduce microservices without a demonstrated operational or scaling need.
- Introduce FastAPI or a second backend.
- Introduce custom ML models.
- Allow an LLM to post or modify financial records directly.
- Use floating-point types (`FLOAT`, `DOUBLE PRECISION`, `REAL`) for monetary amounts.
- Update balances independently of journal postings.
- Represent virtual funds as real bank accounts.
- Represent loan principal as income or expense.
- Represent event allocations as additional cash transactions.
- Classify every inflow as income or every outflow as expense.
- Use a single `(date, amount)` unique key to deduplicate financial transactions.
- Hard-delete posted financial history.
- Trust frontend-supplied ownership identifiers.
- Add infrastructure that is not justified by the current requirements.
- Use JSONB as a substitute for relational modelling of core financial relationships.
- Create duplicate `FinancialTransaction` records for the same real-world event.
- Allow an `ImportedRecord` to be confirmed into more than one `FinancialTransaction`.
- Let principal outstanding on a loan become negative.
- Let event settlements exceed the valid outstanding amount without an explicit overpayment workflow.
- Expose LLM/API credentials in frontend code.
