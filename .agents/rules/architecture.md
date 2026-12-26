# Architecture Decisions and Guardrails

> Source: `docs/architecture-decisions.md` (all sections)
> Load this when making architectural choices, evaluating trade-offs, or checking implementation guardrails.

---

## 1. Architecture Decision Records (ADRs)

> Source: `docs/architecture-decisions.md §1`

### ADR-001: Use a Modular Monolith

**Status:** Accepted under delegated authority, 2026-12-25

**Decision:** Build one Spring Boot application organized into domain modules.

**Reasoning:**
- The initial product does not require independently deployable services.
- Financial operations often span multiple domains and need strong transactional consistency.
- A modular monolith is simpler to develop, test, deploy, and operate.
- Clear module boundaries preserve the option to extract services later if justified.

**Trade-off:** Modules share one runtime and database. Enforce boundaries in code and avoid unrestricted cross-module table access.

---

### ADR-002: Use PostgreSQL as the Primary Relational Database

**Status:** Accepted under delegated authority, 2026-12-25

**Decision:** Use one PostgreSQL database for the initial application.

**Reasoning:**
- Strong relational constraints and transactional guarantees.
- Suitable for financial records, ledger entries, and audit history.
- Supports indexes, JSONB for staged raw import data, and advanced constraint mechanisms.

**Trade-off:** Schema design and migrations require discipline. **Do not use JSONB as a substitute for relational modelling of core financial relationships.**

---

### ADR-003: Use a Double-Entry Ledger

**Status:** Accepted under delegated authority, 2026-12-25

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

**Status:** Accepted under delegated authority, 2026-12-25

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

**Status:** Accepted under delegated authority, 2026-12-25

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

### ADR-011 and ADR-012 (approved 2026-12-25)

Release one posts INR only and rejects excess precision before rounding. JPA/Hibernate validates the schema and Flyway exclusively manages migrations.

### ADR-013 (approved 2026-12-25)

Support multiple isolated owners on one deployment from day one. Apply authenticated owner scoping and same-owner foreign keys even during personal use.

### ADR-014 (approved 2026-12-25)

Use General Income and General Expense per owner for ordinary postings. Categories are independent classification records.

### ADR-015 (approved 2026-12-25)

Accept zero or positive INR openings only. Zero creates no journal. For a positive opening, debit the account asset and credit Opening Balance Equity once. Derive balances solely from posted lines. Exclude openings from income, expenses and cash flow. Correct posted openings by audited reversal and replacement where needed.

## 2. First-release decisions

Accepted under delegated authority on 2026-12-25. Deferrals preserve future scope. Implementation follows the phased roadmap.

### ADR-016: Accounts and dates

Track bank accounts and physical cash separately. Allow multiple accounts of each type. Warn on negative running balances after opening so incomplete history does not block recording real payments. Flag them for reconciliation. Defer dedicated overdraft products. Use an owner-selected time zone defaulting to Asia/Kolkata, a local effective date for reports and a separate UTC audit instant. Allow backdating from the account opening date through today. Keep future plans outside posted balances.

### ADR-017: Categories and precision

Support nested categories and exact amount splits on income and expense lines. Allow uncategorized amounts and include them in reports. Splits must sum to the classified amount. Archive used categories. Validate decimal strings and BigDecimal before conversion. Use a PostgreSQL domain over unconstrained NUMERIC with explicit finite range, at most 15 integer digits and at most two fractional digits. Reject excess precision, including trailing fractional digits beyond two. Defer automatic calculations requiring other rounding rules.

### ADR-018: Posting and corrections

Post confirmed manual transactions immediately. Keep imports in review and defer pending bank authorizations. Require one balanced journal per posted transaction. Reverse an error once in full on its original effective date, preserving the current audit timestamp. Link any replacement atomically. This restates historical totals. Record real full or partial merchant refunds as linked movements on receipt, reducing the original expense categories up to their remaining amounts. Defer disputed chargebacks.

### ADR-019: Retries and integrity

Use owner UUIDs and same-owner composite references. Retain operation keys with the financial history, scoped by owner and operation. Return the original result for identical retries and HTTP 409 for changed input. Serialize competing updates to affected records and check balancing at commit in PostgreSQL as well as in the service.

### ADR-020: Identity and access

Revised by the owner on 2026-12-25. Open Google OpenID Connect sign-in automatically provisions an isolated owner by issuer and subject. No invitation, email matching or domain restriction. Use signed access and rotating refresh JWTs in HttpOnly SameSite=Lax cookies with CSRF validation. Only the Google redirect handshake temporarily uses a servlet session. Keep a revocable grant per login in PostgreSQL and revoke it on refresh replay. This trades one indexed lookup per API request for immediate logout and suspension. Defer row-level security until the connection pool isolation design is validated.

### ADR-021: Events

Owner-only visibility with named participants who need no login. Support equal, custom amount and percentage splits. Allocate leftover paise by largest fractional remainder, breaking ties by stable participant order. One payer and one event per payment. Use owner-level event receivable and payable accounts with participant details in the event module. Track third-party payments in the event, posting only the owner's expense and payable when applicable. No owner ledger entry for third-party-only activity. Track paid contributions and partial settlements against existing obligations. Allow explicit settlement allocations across obligations for the same pair and event. Reject overpayments. Defer advance pools, multiple payers per payment, event refunds and cross-event splits.

### ADR-022: Loans

Link each loan to its originating transaction. Record manually entered interest separately when paid or received. Support optional scheduled installments, due dates and partial payments. Apply each payment to one loan with explicit principal and interest amounts. Defer automated interest, fees, penalties, forgiveness and write-offs.

### ADR-023: Funds and budgets

Pool posted bank and cash balances per owner. Block new allocations above available money and negative fund balances. Keep real expenses recordable even if they cause a shortfall. Show the shortfall and require manual release or reallocation. Audit releases and paired reallocations. Use monthly category budgets with alerts at 80% and 100%, no rollover and no spending block.

### ADR-024: Imports and reconciliation

Start with bank-neutral configurable CSV and XLSX mapping and manual statement reconciliation. Defer PDF and bank-specific parsers. Reopen identical batches for the same owner and account. Preserve raw rows and audit normalized edits. Use source IDs where available plus account, amount, direction, date and reference evidence. Review overlapping imports, manual matches and paired transfer sides. Link existing movements without reposting. Show unresolved differences.

### ADR-025: Reports

Show posted balances, external flows, net income and expenses, transfers, outstanding obligations and virtual allocations separately. Provide chronological and category views with daily, calendar month and year comparisons. Show gross event payments separately from the owner's expense share. Keep opening entries out of period flows.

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
