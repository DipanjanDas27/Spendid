# Spendid — Architecture Decisions and Release Scope

**Document version:** 1.0  
**Status:** First-release decisions accepted<br>
**Parent:** [`../README.md`](../README.md)

The owner delegated the remaining first-release decisions on 2026-12-25. Deferred features remain on the roadmap.

## 1. Architecture decision records

### ADR-001: Use a modular monolith

**Status:** Accepted under delegated authority, 2026-12-25

**Decision:** Build one Spring Boot application organized into domain modules.

**Reasoning:**
- The initial product does not require independently deployable services.
- Financial operations often span multiple domains and need strong transactional consistency.
- A modular monolith is simpler to develop, test, deploy and operate.
- Clear module boundaries preserve the option to extract services later if justified.

**Trade-off:** Modules share one runtime and database. Enforce boundaries in code and avoid unrestricted cross-module table access.

### ADR-002: Use PostgreSQL as the primary relational database

**Status:** Accepted under delegated authority, 2026-12-25

**Decision:** Use one PostgreSQL database for the initial application.

**Reasoning:**
- Strong relational constraints and transactional guarantees.
- Suitable for financial records, ledger entries and audit history.
- Supports indexes, JSONB for staged raw import data, and advanced constraint mechanisms.

**Trade-off:** Schema design and migrations require discipline. Do not use JSONB as a substitute for relational modelling of core financial relationships.

### ADR-003: Use a double-entry ledger

**Status:** Accepted under delegated authority, 2026-12-25

**Decision:** Represent posted financial effects using journal entries and journal lines that balance.

**Reasoning:**
- Prevents treating every cash inflow as income or every outflow as expense.
- Supports transfers, receivables, liabilities, income and expenses consistently.
- Makes balances derivable and auditable.
- Provides a stable basis for reporting and reconciliation.

**Trade-off:** More concepts and validation are required than a simple transaction table with signed amounts. This complexity is justified for financial correctness.

**Mandatory invariant:** Every posted journal entry must satisfy total debits equal total credits. Enforce through a trusted posting workflow and robust database-level protection, such as a deferred constraint trigger.

### ADR-004: Keep financial domains logically separate

**Status:** Approved product principle

**Decision:** Personal finance, shared events, lending/borrowing and virtual fund allocation remain separate domain modules and record groups.

**Reasoning:** Their financial meanings differ, but their actual cash movements may need to appear in a consolidated view.

**Trade-off:** Domain records need explicit references to canonical transactions and ledger effects. Reporting must avoid double counting.

### ADR-005: Use one canonical financial transaction per actual movement

**Status:** Approved product principle

**Decision:** A real-world cash movement is recorded once. Domain associations reference it.

**Examples:**
- Event expense references the actual expense transaction.
- Loan disbursement references the actual cash movement.
- Event settlement references the actual incoming/outgoing cash transaction.
- Internal transfer is one logical transaction with both account postings.

**Trade-off:** Domain-specific views require joins/projections rather than duplicating transactions.

### ADR-006: Derive balances from ledger activity

**Status:** Accepted under delegated authority, 2026-12-25

**Decision:** Account balances derive from opening-balance postings and subsequent posted journal lines.

**Reasoning:** Independent mutable balances can drift from transaction history.

**Trade-off:** Balance queries may require aggregation. Add caches or materialized projections only after measuring performance and retaining reconciliation capability.

### ADR-007: Keep virtual funds outside actual cash accounting

**Status:** Approved product principle

**Decision:** Virtual fund allocation movements do not post to cash/bank ledger accounts.

**Reasoning:** A fund is a logical allocation of existing money, not another asset.

**Trade-off:** The system must separately calculate allocated and unallocated portions of money.

### ADR-008: Stage imports before creating posted transactions

**Status:** Approved product principle

**Decision:** Imported statement rows are staged and reviewed before confirmation into canonical transactions.

**Reasoning:** Imports can contain duplicates, ambiguous descriptions, incorrect dates or parsing errors.

**Trade-off:** Requires staging, duplicate candidate and review records, but protects the ledger from accidental duplication.

### ADR-009: Use a monorepo with independently organized applications

**Status:** Accepted under delegated authority, 2026-12-25

**Decision:** Keep frontend, backend, infrastructure and documentation in one repository.

Suggested root:
```text
spendid/
├── frontend/
├── backend/
├── infra/
├── docs/
├── README.md
└── .gitignore
```

**Reasoning:** One product and coordinated changes, while retaining independent build and deployment processes.

### ADR-010: Defer UI and AI implementation

**Status:** Approved for current phase

**Decision:** Do not implement UI/UX features or LLM workflows as part of requirements and database design.

**Reasoning:** Financial semantics and data integrity must be stable before adding user-facing workflows or AI suggestions.

**Trade-off:** AI-assisted classification and insight generation will be integrated later through controlled APIs and must never bypass accounting validation.

### ADR-011: INR postings

**Approved 2026-12-25.** Release one supports INR only. Reject posted amounts with fractional paise or excess precision before rounding or storage. This avoids exchange-rate handling. Physical storage, calculation rounding and split remainders require separate review.

### ADR-012: Persistence and migrations

**Approved 2026-12-25.** Retain JPA/Hibernate for persistence with schema validation only. Flyway exclusively manages migrations. Schema changes require reviewed scripts. This decision does not approve any individual migration.

### ADR-013: Multiple private financial ledgers per deployment

**Approved 2026-12-25.** One deployment and one PostgreSQL database support multiple users from the first release. Each user owns a private ledger. Initial personal use follows the same authorization rules as future public use. Resolve the owner from the authenticated principal, scope queries and commands to that owner and enforce same-owner relationships with composite foreign keys.

This adds ownership checks to every module and avoids a later conversion of single-user records. Event participation alone grants no access to private records. Login method, public registration, participant permissions and additional PostgreSQL row-level security remain separate decisions.

### ADR-014: General income and expense accounts with separate categories

**Approved 2026-12-25 (Option B).** Each owner uses General Income and General Expense for ordinary postings. Creating a category leaves the chart unchanged. Dedicated asset and liability accounts retain their distinct roles. Category reports group the relevant posted income or expense amounts by owner-scoped category and reconcile to ledger totals. This simplifies category management but requires reporting to join classification data.

### ADR-015: Ledger-only opening balances

**Approved 2026-12-25 (Option A).** Accept zero or positive INR openings only. Zero creates no journal. For a positive opening, debit the account asset and credit Opening Balance Equity once. Derive balances solely from posted lines. Exclude openings from income, expenses and cash flow. Correct posted openings by audited reversal and replacement where needed. Keep the equity account internal. The opening limit does not determine how subsequent overdrafts are handled.

## 2. First-release decisions

Accepted under delegated authority on 2026-12-25. Deferrals preserve future scope. Implementation follows the phased roadmap.

### ADR-016: Accounts and dates

Track bank accounts and physical cash separately. Allow multiple accounts of each type. Warn on negative running balances after opening so incomplete history does not block recording real payments. Flag them for reconciliation. Defer dedicated overdraft products. Use an owner-selected time zone defaulting to Asia/Kolkata, a local effective date for reports and a separate UTC audit instant. Allow backdating from the account opening date through today. Keep future plans outside posted balances.

### ADR-017: Categories and precision

Support nested categories and exact amount splits on income and expense lines. Allow uncategorized amounts and include them in reports. Splits must sum to the classified amount. Archive used categories. Validate decimal strings and BigDecimal before conversion. Use a PostgreSQL domain over unconstrained NUMERIC with explicit finite range, at most 15 integer digits and at most two fractional digits. Reject excess precision, including trailing fractional digits beyond two. Defer automatic calculations requiring other rounding rules.

### ADR-018: Posting and corrections

Post confirmed manual transactions immediately. Keep imports in review and defer pending bank authorizations. Require one balanced journal per posted transaction. Reverse an error once in full on its original effective date, preserving the current audit timestamp. Link any replacement atomically. This restates historical totals. Record real full or partial merchant refunds as linked movements on receipt, reducing the original expense categories up to their remaining amounts. Defer disputed chargebacks.

**Owner decision, 2026-12-26.** Before reversing or replacing an expense with active merchant refunds, reverse those refund records first. Correct the expense and re-enter valid refunds against the replacement. Do not automatically carry refunds forward. This preserves explicit audit links but requires extra steps, and totals temporarily exclude the reversed refunds.

### ADR-019: Retries and integrity

Use owner UUIDs and same-owner composite references. Retain operation keys with the financial history, scoped by owner and operation. Return the original result for identical retries and HTTP 409 for changed input. Serialize competing updates to affected records and check balancing at commit in PostgreSQL as well as in the service.

### ADR-020: Identity and access

Revised by the owner on 2026-12-25. Open Google OpenID Connect sign-in automatically provisions an isolated owner by issuer and subject. No invitation, email matching or domain restriction. Use signed access and rotating refresh JWTs in HttpOnly SameSite=Lax cookies with CSRF validation. Only the Google redirect handshake temporarily uses a servlet session. Keep a revocable grant per login in PostgreSQL and revoke it on refresh replay. This trades one indexed lookup per API request for immediate logout and suspension. Defer row-level security until the connection pool isolation design is validated.

### ADR-021: Events

Owner-only visibility with named participants who need no login. Support equal, custom amount and percentage splits. Allocate leftover paise by largest fractional remainder, breaking ties by stable participant order. One payer and one event per payment. Use owner-level event receivable and payable accounts with participant details in the event module. Track third-party payments in the event, posting only the owner's expense and payable when applicable. No owner ledger entry for third-party-only activity. Track paid contributions and partial settlements against existing obligations. Allow explicit settlement allocations across obligations for the same pair and event. Reject overpayments. Defer advance pools, multiple payers per payment, event refunds and cross-event splits.

**Owner decision, 2026-12-26.** Before settlements, reverse a shared expense in full through the event. Cancel every allocation and reverse any linked owner journal atomically. Retain the original history and re-enter the corrected expense separately. Standalone personal corrections cannot change an event journal.

**Owner decision, 2026-12-26.** Require explicit reversal of all active payment records linked to an expense before reversing that expense. A payment reversal reopens all its allocations and reverses its linked journal atomically. Re-enter valid payments separately after correcting the bill. No automatic cascading reversals.

### ADR-022: Loans

Link each loan to its originating transaction. Record manually entered interest separately when paid or received. Support optional scheduled installments, due dates and partial payments. Apply each payment to one loan with explicit principal and interest amounts. Defer automated interest, fees, penalties, forgiveness and write-offs.

**2026-12-27 owner decisions.** Allow interest-only payments even after principal reaches zero. Show principal as repaid at zero, without estimating outstanding interest. Block loan corrections until a separate design is approved. Use a stable private party ID so repeated loans can be grouped without merging namesakes.

**Installment policy delegated by the owner.** Schedule principal only. Require dated installments to sum to original principal. Apply payments to earliest due principal first, including early payments, so each installment shows a clear paid and remaining amount without manual allocation. The last installment is the final due date. Interest is always entered separately when it moves. A due date alone represents one principal installment. No schedule means no inferred due date.

### ADR-023: Funds and budgets

Pool posted bank and cash balances per owner. Block new allocations above available money and negative fund balances. Keep real expenses recordable even if they cause a shortfall. Show the shortfall and require manual release or reallocation. Audit releases and paired reallocations. Use monthly category budgets with alerts at 80% and 100%, no rollover and no spending block.

**2026-12-27 delegated fund policy.** Targets measure progress without capping savings. Movements take effect today in the owner’s time zone. A positive unallocated amount and a shortfall are mutually exclusive. During a shortfall, permit releases and paired reallocations without creating new allocations.

**2026-12-27 delegated budget policy.** Include descendant categories in each parent limit. Report overlapping budgets separately without aggregating them. Use net expense debits less credits on effective dates, including refunds when received, so spending may be negative. Evaluate thresholds exactly against the current month’s limit, without carrying balances forward.

### ADR-024: Imports and reconciliation

Start with bank-neutral configurable CSV and XLSX mapping and manual statement reconciliation. Defer PDF and bank-specific parsers. Reopen identical batches for the same owner and account. Preserve raw rows and audit normalized edits. Use source IDs where available plus account, amount, direction, date and reference evidence. Review overlapping imports, manual matches and paired transfer sides. Link existing movements without reposting. Show unresolved differences.

Part 1 implements [statement staging](phase-9-imports.md) with explicit debit and credit columns. Preserve selected raw records, headers, mapping, filename and SHA-256 provenance. No original binary is stored. Whole-file retention and single-column sign conventions remain open extensions. No direction is guessed.

On one account, a previously resolved bank source ID must link to the same transaction or be corrected before posting. Similar dates and amounts alone require explicit review and never prove identity. Part 2 shows nearby dates as review evidence. Explicit linking across dates requires a reason and matching owner, account, amount and direction. The ledger date remains unchanged. Statement outflows credit the ledger asset and inflows debit it. Each decision preserves its evidence and reason. Reconciliation compares active movements for an explicit period and shows unresolved differences.

### ADR-025: Reports

Show posted balances, external flows, net income and expenses, transfers, outstanding obligations and virtual allocations separately. Provide chronological and category views with daily, calendar month and year comparisons. Show gross event payments separately from the owner's expense share. Keep opening entries out of period flows.

## 3. Implementation guardrails

- Do not introduce microservices without a demonstrated operational or scaling need.
- Do not introduce FastAPI or a second backend.
- Do not introduce custom ML models.
- Do not allow an LLM to post or modify financial records directly.
- Do not use floating-point types for monetary amounts.
- Do not update balances independently of journal postings.
- Do not represent virtual funds as real bank accounts.
- Do not represent loan principal as income or expense.
- Do not represent event allocations as additional cash transactions.
- Do not classify every inflow as income or every outflow as expense.
- Do not use a single date/amount unique key to deduplicate financial transactions.
- Do not hard-delete posted financial history.
- Do not trust frontend-supplied ownership identifiers.
- Do not add infrastructure that is not justified by the current requirements.

## 4. Review sequence

Before business implementation:
1. Review requirements and confirm scope.
2. Review domain boundaries and example accounting workflows.
3. Confirm the double-entry chart of accounts and posting rules.
4. Resolve decisions that affect the initial schema.
5. Review PostgreSQL tables, foreign keys, constraints and indexes.
6. Create and review DDL/migrations.
7. Add database integration tests for the invariants.
8. Only then begin implementing financial application services.

### ADR-026 — Frontend data and navigation

Use Redux Toolkit Query for shared API data and cache invalidation, React Hook Form for local form state, Axios for same-origin requests and React Router DOM for navigation. Keep authentication cookies under server control. Use the backend's INR decimal strings for amounts and totals. Reuse the same command key when retrying an unchanged submission.

## ADR-027 — Review each AI request before sharing (accepted)

The owner chose a preview before every send. Category help may share the description and relevant category names only. Monthly insights may share monthly totals only. No account identifiers, transaction lists, statement rows or personal profiles are added. Free text can contain private details, so the user can cancel. Rebuild the preview from owner-scoped data on confirmation and reject changes. The model may select a category or highlight a comparison. Spendid supplies the numbers and wording. Applying a suggestion changes a draft only. The existing save or import confirmation remains mandatory.

Start with OpenAI, disabled until the backend has a key. Allow an operator to replace the model and compatible HTTPS endpoint. Show the destination and model in the preview. No AI result is stored as a financial record.

### ADR-027 update — Local inference (2026-12-28)

The owner chose Ollama locally with OpenAI available later. Default to loopback Ollama with a local model, no API credentials and no automatic fallback. Use the same approval and response validation for both. Require an explicit provider change to enable external calls.

## ADR-028 — Local release first (accepted 2026-12-28)

The owner selected a local deployment and a guide for future hosting. Use the existing localhost Google callback and a loopback-only release of the React build and Spring application. Keep the separate development servers available. Back up the original PostgreSQL database and verify its upgrade on a restored copy before upgrading it in place. No public hosting or external publication is authorized.

## ADR-029 — Separate cloud services

The owner requested a Vercel frontend, Render backend, Neon PostgreSQL database and hosted AI. This supersedes the local-only deployment scope of ADR-028. Keep the local installation available. Build the cloud backend without frontend resources. Route browser requests and Google callbacks through the frontend origin to preserve host-only cookies. Provision a new database without transferring local financial records.

The owner chose Groq's free tier for hosted inference. Use a dedicated backend key with no fallback to another provider. Keep Ollama as the local default. Confirm the destination, model and minimized request with the user as in ADR-027.
