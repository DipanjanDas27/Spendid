# Spendid — Development Progress

**Last updated:** 2026-12-24  
**Current phase:** 0 — Foundation verification and Codex handover  
**Priority:** Complete the application efficiently. Learning sessions are deferred.  
**Baseline inspected:** `main` at `f01577110a07eccf02306825eb47e538d075cfdb` (before this documentation consolidation).

This is the live implementation checkpoint. It is not a replacement for the requirements or ADRs. Read it with [AGENTS.md](../AGENTS.md), inspect the actual working tree, and update it after each meaningful milestone. Distinguish scaffolded, implemented, and verified work.

## 1. Current repository state

| Area | Status | Evidence |
|---|---|---|
| Monorepo | Established | frontend/, backend/, infra/, docs/ |
| Specification | Baseline available | README and four specification documents; detailed rules in .agents/rules/ |
| Agent handover | Consolidated in this change | Root AGENTS.md supersedes the three GEMINI.md files |
| Backend | Scaffolded | pom.xml targets Java 25 / Spring Boot 4.2.0; Maven Wrapper and main application class exist |
| Backend dependencies | Declared | Web MVC, JPA, Security, Validation, Actuator, Flyway, PostgreSQL driver |
| Database | Configured, not verified | infra/docker-compose.yml uses PostgreSQL 17 with persistent storage |
| Backend configuration | Configured, not verified | application.yml has datasource, Flyway and Hibernate validation settings |
| Frontend | Scaffolded | React + TypeScript + Vite starter; no application screens or API integration yet |
| Database migrations | Not implemented | No migration files in inspected tree |
| Business services and API | Not implemented | No domain Java modules/controllers/entities in inspected tree |
| Tests | Scaffolded only | Spring Boot context-load test exists; no demonstrated passing test run |
| CI/CD, production deployment | Not implemented | No workflow/deployment setup in inspected tree |

The owner previously reported that Maven was installed and Docker daemon responded on their Ubuntu machine. The takeover used a static repository inspection; no backend startup, frontend build, PostgreSQL health check, migration, or end-to-end connectivity was executed in this handover.

## 2. Immediate next task — verify and harden foundation

Start here on a fresh Codex session. Review existing configuration and preserve the scaffold.

- [ ] Sync local checkout with GitHub and check for uncommitted user changes.
- [ ] Check JDK 25, Maven Wrapper, Node/npm and Docker Compose; validate declared dependency versions by resolving/building them.
- [ ] Externalize committed development credentials, add a safe environment example and complete ignore rules; ensure credentials used outside local development are not reused.
- [ ] Add PostgreSQL health check and restrict host binding as appropriate for local development; preserve existing volumes/data.
- [ ] Verify database startup, readiness and connection from Spring Boot.
- [ ] Run backend build/tests, start the server, verify a health endpoint with appropriate security configuration.
- [ ] Generate/commit frontend dependency lockfile if missing, then run frontend build and lint.
- [ ] Verify a minimal frontend-to-backend connectivity path with development proxy or appropriate CORS policy; keep actual financial features out of this checkpoint.
- [ ] Document reproducible startup and test commands and record real outcomes here.

After foundation: resolve initial accounting/schema decisions with owner before implementing affected business models and migrations. Use the existing JPA/Hibernate and Flyway scaffold as the recommended starting point, subject to verification and decision review.

## 3. Delivery roadmap

| Phase | Work | Status / completion gate |
|---|---|---|
| 0 | Verify and harden foundation | Current; reproducible startup and checks pass |
| 1 | Backend structure, configuration and testing infrastructure | Pending; consistent module boundaries and verified configuration |
| 2 | Finalize core chart of accounts, posting rules, schema, Flyway and integration tests | Pending; relevant decisions approved, migrations and integrity tests pass |
| 3 | Identity, ownership and authentication | Pending; security and access isolation verified |
| 4 | Accounts, categories and basic metadata | Pending; correct ownership and opening-balance behavior |
| 5 | Transactions, ledger, transfers, corrections and cash-flow queries | Pending; atomic balanced postings, idempotency, audit and concurrency tests |
| 6 | Shared-event accounting | Pending; approved contribution/collection, allocation and settlement semantics tested |
| 7 | Lending and borrowing | Pending; correct receivable/liability, principal/interest and settlement behavior |
| 8 | Virtual funds and category budgets | Pending; allocation versus spending rules and alerts verified |
| 9 | Statement imports and duplicate review | Pending; provenance, matching, confirmation and safe retry tested |
| 10 | Reporting and complete React application | Pending; required views, workflows and API integration tested |
| 11 | External LLM-assisted classification and insights | Pending; authorized confirmation and privacy boundaries enforced |
| 12 | Production readiness and deployment | Pending; operational, security and regression checks; deployment plan |

Build in small increments and adjust sequencing when justified. Test and secure each phase as it is implemented. Do not defer all testing until phase 12. The scope is the full approved product, not just the current checkpoint.

## 4. Open decisions and requirements to reconcile

The authoritative open-question register is [architecture-decisions.md](architecture-decisions.md). The following are reminders, not approvals.

- Before core schema: INR-only or multi-currency; exact monetary scale/rounding; chart of accounts; opening balances; posting/reversal lifecycle; pending transactions; migration tool; user ownership/auth model; cash tracking scope.
- Shared events: pooled collections and owner contribution (e.g. event fund) versus post-expense splitting; participant access, payers, allocation rounding, settlements, overpayments/refunds, and third-party activity.
- Lending/borrowing: interest calculation, repayment schedules, principal versus interest components, fees and write-offs.
- Virtual funds/budgets: user-level versus account-level allocations, category spending limits and alerts, and preventing allocated money from exceeding the approved available-funds model.
- Imports: supported sources, identity/fingerprint strategy, repeated/overlapping statements, transfer-side matching and manual-entry deduplication.
- Reporting: distinguish external cash flow, income/expense, transfers and outstanding receivables/liabilities, with both chronological and category-based views.

Do not settle these implicitly. Record decisions at the point they are needed, update the relevant specifications, and proceed with independent tasks while awaiting owner input.

## 5. Handover log

- Repository foundation and original financial specification were established before Codex handover.
- 2026-12-24: GitHub source and existing agent instructions inspected; root/backend/frontend Gemini rules consolidated under AGENTS.md; standalone Java lessons deferred; progress checkpoint established. No functional code changes or runtime test results in this documentation task.

## 6. Update format for later sessions

Append a concise dated entry when a meaningful milestone changes: **completed work**, **tests and outcomes** (or explicitly not run), **decision references**, **blockers**, **next action**, and relevant commit/branch if available. Keep the current-phase label and roadmap statuses accurate. Avoid recording secrets or private financial records.
