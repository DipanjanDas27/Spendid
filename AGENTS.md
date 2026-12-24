# Spendid — Engineering Agent Instructions

> Financial correctness takes priority over shortcuts, convenience, UI simplicity, or speed.

## 1. Objective and working agreement

Build and ship the complete Spendid personal financial management application as efficiently as possible, with production-oriented engineering and reliable financial data.

- Current priority: implementation and completion. Defer Java/Spring Boot lessons and tutorial-style explanations until the owner requests them or the project is complete.
- Work in small, coherent, testable increments. Propose a concise plan before substantive changes, then execute routine implementation, fixes, and verification without unnecessary approval cycles.
- Use sound, current industry conventions. Preserve working code and avoid speculative architecture or dependencies.
- The specification is authoritative but evolving. Discuss material product, accounting, security, or architectural decisions with the owner, explain the trade-offs briefly, and record approved changes before implementing the affected behavior. Never silently assume an unresolved financial rule. Continue independent work when a decision blocks only one area.
- Report what changed, what was tested, what remains unverified, and the next actionable step. Do not claim a feature is complete without evidence.
- Keep commits focused; do not overwrite unrelated user changes, credentials, or local working data.

## 2. Project architecture and source of truth

- React + TypeScript (strict), Vite, ESLint frontend in `frontend/`.
- Java + Spring Boot modular monolith, REST/JSON backend in `backend/`.
- PostgreSQL, with Docker Compose for local database development in `infra/`.
- External LLM API for later AI integration. No second backend, microservices, custom ML, or unnecessary infrastructure.
- No direct bank connectivity or payment execution. Credit card integration is deferred unless approved.

Read the following at the beginning of a development session and consult them before implementing affected behavior:

| File | Purpose |
|---|---|
| [README.md](README.md) | Product and governing financial principles |
| [docs/development-progress.md](docs/development-progress.md) | Actual progress, verification, blockers, and next task |
| [docs/requirements.md](docs/requirements.md) | Functional scope, rules, acceptance criteria |
| [docs/domain-model.md](docs/domain-model.md) | Entities, domain boundaries, workflows and accounting |
| [docs/database-design.md](docs/database-design.md) | Proposed relational design, ledger, constraints and indexes |
| [docs/architecture-decisions.md](docs/architecture-decisions.md) | ADRs, approved and unresolved decisions |
| [.agents/rules/financial-correctness.md](.agents/rules/financial-correctness.md) | Detailed accounting invariants and classification |
| [.agents/rules/domains.md](.agents/rules/domains.md) | Domain rules and examples |
| [.agents/rules/database.md](.agents/rules/database.md) | Persistence rules and schema reference |
| [.agents/rules/architecture.md](.agents/rules/architecture.md) | Architecture and implementation guardrails |

This is the canonical agent instruction file for the entire repository. The previous Gemini instruction files are superseded. Detailed specifications and rules remain in their own files; resolve conflicts openly rather than treating an unapproved proposal as final. Read current repository state and the progress file instead of relying on previous chat history.

## 3. Financial rules and pre-implementation checklist

- One canonical financial transaction per real movement; all views/domain records reference it rather than duplicating its cash effect.
- Keep personal finances, shared-event accounting, lending/borrowing, and virtual allocations separate while providing consolidated visibility. Internal transfers and ATM withdrawals are not income or expense. Loan principal and interest are distinct. Event expense allocations and settlements must not inflate personal income or expense. Virtual allocations do not create cash.
- Use the double-entry ledger baseline: posted journal entries must balance; posted balances derive from journal activity with a single authoritative opening balance treatment. Correct posted history through auditable reversals/corrections, never silent edits or deletion.
- Preserve import provenance, stage and review imported rows, prevent duplicate confirmation, and reconcile possible duplicates with existing canonical movements. Never let AI bypass validation or authorized confirmation.

For every financial operation, explicitly identify:

1. The real-world event and whether actual cash moves.
2. Affected financial accounts and ledger accounts.
3. Income, expense, asset/receivable, liability, equity, or allocation effect.
4. Domain records referencing the canonical financial transaction.
5. Idempotency and duplicate prevention.
6. Atomicity, audit requirements, and applicable database constraints.

If treatment is undefined, document the question in the architecture decisions file and seek a decision before implementing that behavior.

## 4. Backend engineering

### Structure

Organize domain modules under `backend/src/main/java/com/spendid/`: `identity`, `accounts`, `transactions`, `sharedevents`, `lending`, `virtualfunds`, `imports`, and `reporting`. Introduce additional justified modules as required by the approved design. Shared kernel types such as Money or UserId may live in `common` or `shared`; avoid generic catch-all packages.

Modules must not access another module's repositories or directly manipulate its tables. Use explicit module interfaces/services for coordinated operations and canonical FinancialTransaction references for financial effects. Reporting read models must have explicit ownership and query boundaries.

### API, security and persistence

- Use Spring MVC, Spring Security, request/response DTOs and boundary validation. Never expose persistence entities directly.
- Resolve ownership from the authenticated security context; do not trust client-supplied owner IDs. Scope repositories and financial queries to the authenticated owner. Enforce same-owner relationships in the database.
- Keep secrets out of version control, frontend, logs and API responses. Use environment-based configuration; maintain safe examples.
- The existing scaffold uses JPA/Hibernate and Flyway. Prefer retaining them as the proposed baseline; confirm the migration/persistence choices before creating business migrations. Use exactly one migration tool. No automatic schema mutation by Hibernate.
- Use UUID primary keys, NUMERIC(19,4) mapped to BigDecimal as the proposed monetary storage baseline (confirm currency precision and rounding before the first affected schema), and never Float/Double for money. Use Instant/OffsetDateTime for TIMESTAMPTZ and LocalDate for DATE.
- Use idempotency keys for retryable financial mutation endpoints. Validate financial invariants inside a single service-level @Transactional boundary. Use locking or other appropriate concurrency controls and database constraints. Validate balanced journals in both the application and database. Do not mutate balances outside the posting workflow.
- Do not create or modify financial transactions/journal entries solely from external or LLM input without the approved confirmation workflow.

### Atomic posting requirements

Each operation must commit its associated records together or roll back together:

| Operation | Records/effects |
|---|---|
| Income/expense | Canonical transaction + journal entry + journal lines |
| Internal transfer | Canonical transaction + journal entry + both financial account postings |
| Loan origination | Canonical transaction + loan/disbursement reference + journal entry/lines |
| Loan repayment | Canonical transaction + repayment principal/interest components + journal entry/lines + consistent outstanding principal |
| Event expense | Canonical transaction + event expense + allocations + journal entry/lines when owner accounting is affected |
| Event settlement | Canonical transaction + settlement + journal entry/lines for actual owner cash movement |
| Virtual fund reallocation | Paired allocation movements under one operation ID, with no cash posting |
| Import confirmation | Canonical transaction + journal entry/lines + imported record linkage (or link existing transaction without reposting) |

Exact posting semantics and exceptions, including third-party-only event activity, must be settled in the domain design. Do not implement speculative cases. Derived balances must not become independent sources of truth.

## 5. Frontend engineering

- React, TypeScript strict mode, Vite, ESLint. Keep reusable UI, feature modules and typed API clients separate; do not add a state library without a demonstrated need.
- Consume REST/JSON APIs; no direct database access or server credentials. Resolve ownership server-side; do not send owner identity claims as trusted authorization. Use secure token/session storage and review the security design before using localStorage or sessionStorage for sensitive tokens.
- Backend owns all financial computation, classifications, balances, allocations and aggregations. Display server-supplied decimal strings or another approved decimal-safe representation, never binary floating-point amounts for financial values. Include currency code; do not independently round or infer transaction type from sign.
- Use typed API models without any for financial data, clear error/loading states, and idempotency-safe mutation requests. Keep business rules and API calls out of presentation components.
- Build routing, basic shell and authentication interface as needed after foundation/security design. Detailed UI, dashboards, imports UI and AI features follow the approved domain and database foundation.

## 6. Implementation sequence and scope

Follow [docs/development-progress.md](docs/development-progress.md). First verify the existing scaffold end to end. Before financial business implementation, confirm the relevant chart of accounts, posting rules, open decisions, reviewed schema and migrations, and database integration tests. Then incrementally implement identity/ownership, accounts, core ledger, shared events, lending, virtual funds/budgets, imports, reporting, UI and AI, followed by deployment readiness.

UI, AI, automatic statement parsing and production deployment configuration are planned for later phases, not prohibited permanently. Begin them when preceding foundations and feature-specific decisions are ready; do not introduce them prematurely. Direct banking/payment initiation, microservices, a second backend and custom ML remain outside scope unless the owner explicitly revises the project.

## 7. Verification and continuity

- Run relevant build, lint, unit, and PostgreSQL integration checks for every meaningful change; verify rollback, idempotency, authorization, balancing and concurrent financial operations as appropriate. Test database constraints against PostgreSQL, not only mocks.
- Update `docs/development-progress.md` after each completed milestone or material change in status. Capture actual verification results, unresolved blockers, what is next, and any relevant commit/branch references. Do not put passwords or personal financial data in progress notes.
- Record approved architecture decisions in `docs/architecture-decisions.md` and keep requirements, domain model, database design, and applicable detailed rules synchronized. Do not copy evolving progress into this instruction file.
- Before ending a task, ensure the next session can resume from the repository itself.
