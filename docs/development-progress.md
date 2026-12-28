# Spendid — Development Progress

**Last updated:** 2026-12-28<br>
**Current phase:** Phase 12 started. Local release running. Live Google consent and callback remain unverified.<br>
**Current working preference:** Run checks affected by the current change and expand coverage when shared behavior changes.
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
| Database | Verified locally | infra/docker-compose.yml uses PostgreSQL 18 with persistent storage |
| Backend configuration | Verified locally | application.yml has datasource, Flyway and Hibernate validation settings |
| Frontend | [Personal workspace](phase-10-workspace.md) | Protected personal workspace, shared events, loans, funds, budgets and statements |
| Database migrations | Implemented | Flyway V1 core ledger, V2 posting constraints, V3 identity, V4 login grants, V5 payees and command receipts, V6 manual postings, V7 merchant refunds, V8 shared events, V9 event expenses, V10 settlements, V11 loan movements, V12 loan schedules, V13 funds, V14 category budgets, V15 statement staging and V16 review, tested on disposable PostgreSQL 18 |
| Services and API | Identity, accounts, catalog, posting, refunds and transaction queries implemented | Open Google sign-in, access and refresh JWTs, revocation and owner resolution. [Account balances, opening postings, categories and payees](phase-4-accounts.md). |
| Tests | Backend suite | PostgreSQL ledger integrity, rollback, concurrency, architecture and HTTP smoke tests |
| Deployment | Local release verified | [Runbook](phase-12-deployment.md). Separate cloud builds prepared. Live deployment pending. |

At the initial handover, the owner had reported that Maven was installed and Docker daemon responded on their Ubuntu machine. The takeover used a static repository inspection; at that time no backend startup, frontend build, PostgreSQL health check, migration, or end-to-end connectivity was executed in this handover.

## 2. Foundation verification record

Verified on main after c743ee2. See README section 8 for commands.

- [x] Sync local checkout with GitHub and check for uncommitted user changes.
- [x] Check JDK 25, Maven Wrapper, Node/npm and Docker Compose; validate declared dependency versions by resolving/building them.
- [x] Externalize committed development credentials, add a safe environment example and complete ignore rules; ensure credentials used outside local development are not reused.
- [x] Add PostgreSQL health check and restrict host binding as appropriate for local development; preserve existing volumes/data.
- [x] Verify database startup, readiness and connection from Spring Boot.
- [x] Run backend build/tests, start the server, verify a health endpoint with appropriate security configuration.
- [x] Generate frontend dependency lockfile, then run frontend build and lint.
- [x] Verify a minimal frontend-to-backend connectivity path with development proxy or appropriate CORS policy; keep actual financial features out of this checkpoint.
- [x] Document reproducible startup and test commands and record real outcomes here.

Flyway applies pending versions at application startup. The integration suite runs against a separate disposable PostgreSQL instance.

## 3. Delivery roadmap

| Phase | Work | Status / completion gate |
|---|---|---|
| 0 | Verify and harden foundation | Verified locally |
| 1 | Backend structure, configuration and testing infrastructure | Verified locally with ArchUnit and isolated PostgreSQL 18 tests |
| 2 | Finalize core chart of accounts, posting rules, schema, Flyway and integration tests | Database foundation implemented. See verification log. |
| 3 | Identity, ownership and authentication | Local OIDC flow passed. Live Google authorization reached sign-in. User consent and code exchange unverified. |
| 4 | Accounts, categories and basic metadata | Verified on isolated PostgreSQL 18 with authenticated HTTP requests |
| 5 | Transactions, ledger, transfers, corrections and cash-flow queries | Verified on PostgreSQL 18. [Posting, corrections, refunds, history and cash flow](phase-5-transactions.md). |
| 6 | Shared-event accounting | Verified on PostgreSQL 18. [Events, shared expenses, contributions, settlements and outstanding balances](phase-6-shared-events.md). |
| 7 | Lending and borrowing | [Loan posting, repayments, schedules and party balances](phase-7-loans.md) verified on PostgreSQL 18. |
| 8 | Virtual funds and category budgets | [Virtual funds and monthly category budgets](phase-8-funds.md) verified on PostgreSQL 18. |
| 9 | Statement imports and duplicate review | [Staging, duplicate review, reconciliation and confirmation](phase-9-imports.md) verified |
| 10.1 | Reporting APIs | Verified calendar comparisons, category totals, cash and bank balances, transfers, refunds and owner isolation. |
| 10.2 | React foundation and authentication | Protected routes, sign-in screen, refresh, logout and API errors implemented. Live Google callback deferred. |
| 10.3 | Accounts and transactions | Account, category and payee management, history, split entries, transfers, corrections and refunds implemented. Browser checks completed in 10.7. |
| 10.4 | Shared events and loans | Implemented. Verified equal shares, custom and percentage previews, partial settlement, lending, borrowing, due date and repayment. |
| 10.5 | Virtual funds and budgets | Implemented. Verified allocation, unchanged cash, budget changes and spending alert. |
| 10.6 | Statement imports | Implemented. Verified CSV mapping, linking, confirmation, repeated upload and account comparison. Excel upload verified in Chrome. |
| 10.7 | Dashboards, reports and final UI verification | Verified dashboard, comparisons, category drill-down, navigation and Excel staging in Chrome. |
| 11 | External LLM-assisted classification and insights | [Implemented](phase-11-assistant.md) with preview and explicit confirmation. Local Qwen3 verified in Chrome |
| 12 | Production readiness and deployment | Local deployment and recovery rehearsal verified. Cloud deployment requested under ADR-029. |

Build in small increments and adjust sequencing when justified. Test and secure each phase as it is implemented. Do not defer all testing until phase 12. The scope is the full approved product, not just the current checkpoint.

## 4. Decisions and remaining work

[ADR-001 through ADR-029](architecture-decisions.md) are accepted. Deferred cases remain future scope. Follow the [posting matrix](phase-2-ledger-review.md) for service-level validation and the migration scripts for database constraints. See [Google sign-in](../README.md#10-google-sign-in-and-jwt-authentication) for live verification. The first account provisions the chart. Phase 5 implements transaction services, application-side validation, retry responses and linked refunds. Test authorization using distinct authenticated users before exposing financial endpoints.

## 5. Handover log

- Repository foundation and original financial specification were established before Codex handover.
- 2026-12-24: GitHub source and existing agent instructions inspected; root/backend/frontend Gemini rules consolidated under AGENTS.md; standalone Java lessons deferred; progress checkpoint established. No functional code changes or runtime test results in this documentation task.

- 2026-12-24: Phase 0 verified locally on main. Initially no backend listener. JDK 25, Maven Wrapper 3.10.1, Node 24, npm 11 and Compose 5 verified. Fresh PostgreSQL 17 volume healthy on loopback. Root ignored .env with new local password, safe example, health proxy and npm lockfile added. Retire the former committed password wherever reused. Maven now ignores transitive repository declarations after Flyway metadata requests stalled. Clean verify passed (2 tests), npm install/build/lint passed. Direct and proxied health returned UP and anonymous JSON request to /api/private returned 401. Phase 1 started with real HTTP and PostgreSQL smoke tests. No business migrations or product authentication yet. Next establish backend module boundaries and isolated PostgreSQL test configuration before schema decisions.
- 2026-12-24: Local Compose moved to PostgreSQL 18.7. Cleanup mistakenly removed both volumes. The current PostgreSQL 18 volume was recreated empty. Prior data was not restored.
- 2026-12-25: Phase 1 on main. Established eight domain packages and test-only ArchUnit and Testcontainers checks. Clean verify passed six tests including PostgreSQL 18 isolation with POSTGRES_PORT=1, rollback, health, anonymous denial and module rules. A temporary lending reference to an internal accounts type correctly failed verification and was removed. Live backend and Vite health returned UP. No business migrations or authentication design implemented. Next review currency, precision, chart of accounts, posting lifecycle, ownership and persistence choices with the owner before migrations.

- 2026-12-25: Started [Phase 2 review](phase-2-ledger-review.md) on main. Added open core decisions to the ADR register. A read-only PostgreSQL 18.7 probe confirmed fixed-scale coercion before precision checks. No DDL or business code changes. Next confirm currency, persistence and ownership, then chart and lifecycle before drafting migrations.

- 2026-12-25: Approved INR-only postings with excess precision rejected (ADR-011) and JPA/Hibernate validation with Flyway only (ADR-012). Ownership remains open. Next clarify whether one deployment serves multiple private ledgers. Participant access and login method remain separate decisions. Documentation only, no migration or runtime changes.

- 2026-12-25: ADR-013 approved multiple private ledgers from day one, initially for personal use with a future public launch. Added two-owner acceptance cases to the Phase 2 review. No migration or runtime changes. Next confirm the chart of accounts and opening balance treatment. Registration, login method, participant access and additional row-level security remain open.

- 2026-12-25: ADR-014 approved Option B for ordinary income and expenses. Added a two-payment reporting acceptance case. Documentation only. Next confirm opening balances, then resolve category splits and posting lifecycle before schema review.

- 2026-12-25: ADR-015 approved ledger-only openings, zero or positive. Added acceptance cases and [consolidated remaining proposals](phase-2-ledger-review.md#release-decisions) for owner review. No migrations or runtime changes. Next record approved choices and review the resulting schema before implementation.

- 2026-12-25: Phase 2 on main, committed as 164ddf3. Finalized the remaining ADRs under delegated authority. Implemented Flyway V1 and V2. An initial reversal test exposed line-order dependence, corrected by matching inverse lines with multiplicity. Final `POSTGRES_PORT=1 ./mvnw -B -ntp clean verify` in backend passed all 27 tests (21 ledger/migration, 3 HTTP/database, 3 architecture). Verified fresh PostgreSQL 18 install, repeat migration, precision, owner constraints, category splits, atomic rollback, corrections and concurrent retries. The persistent development database was not migrated during this work. No live authentication or financial API tested. Next implement Phase 3 using ADR-020.

- 2026-12-25: Original Phase 3 design (superseded below). ADR-020 implemented through V3 and Spring Security. Private single-use invitations expire after seven days. First admission requires verified Gmail or Google Workspace. Signed local test tokens exercised the OAuth callback, invite races, replay, revoked and expired invites, owner-specific reads, session suspension and CSRF-protected logout. Backend clean verify passed 31 tests with POSTGRES_PORT=1 and disposable PostgreSQL 18. Frontend build and lint passed. No live Google credentials present. No migration applied to persistent development storage by these tests. Next verify live login when configured and proceed to Phase 4 account provisioning and owner-scoped APIs.

- 2026-12-25: Owner revised ADR-020. Open Google sign-in provisions by issuer and subject. V4 preserves older identity links and adds rotating, revocable JWT grants. Replaced the starter screen with sign-in and logout. Backend clean verify passed 33 tests on isolated PostgreSQL 18, including local signed Google callbacks, concurrent provisioning, JWT expiry, invalid signatures, token substitution, refresh replay and logout. Frontend build, lint and a mocked client refresh/logout check passed. Live Google verification requires client credentials. Next verify live login and continue Phase 4.

- 2026-12-26: Started the Google profile on loopback with local credentials. Confirmed Flyway V1–V4 successful in the persistent Compose database. The backend matched the configured client ID and callback, included state and nonce, and Google redirected to sign-in. Anonymous session access returned HTTP 401. No credentials recorded here. Live sign-in requires the account holder and the registered localhost:5173 callback. No frontend work or suite reruns. Next confirm the live callback and JWT issuance with the account holder before closing live verification.

- 2026-12-26: Phase 3 backend committed as 78ae022. Owner deferred live Google login until project completion. Phase 4 implemented owner-scoped accounts, ledger-derived INR balances, atomic opening postings, categories, payees and retry receipts. All 6 AccountApiTests and 3 ModuleBoundaryTests passed. Coverage includes owner isolation, precision, zero and positive openings, concurrent retries and recovery after a forced database failure. Fixed the failure response so it returns 500 without exposing SQL. Used disposable PostgreSQL 18 only. V5 will apply on the next development backend startup. Frontend and unrelated suites untouched. Next implement Phase 5 income and expense postings against the approved matrix.

- 2026-12-26: Phase 5 started on main under ADR-014 and ADR-016 through ADR-019. Implemented manual income and expenses with exact splits, optional payee and atomic command receipts. Backend Maven verify passed all 41 tests on disposable PostgreSQL 18 including concurrent replay, changed payload conflict, ownership checks, date and amount rejection and rollback. Persistent database and frontend untouched. Next implement internal transfers, then corrections, linked refunds and cash-flow queries.

- 2026-12-26: Following fb6db8e on main, added POST /api/transfers for internal transfers, ATM withdrawals and cash deposits using the approved posting matrix. Full backend Maven verify passed 43 tests on disposable PostgreSQL 18. Verified concurrent retries and opposite directions, unchanged consolidated assets, asset-only postings, owner isolation, date and archive checks, and retry after rejection. Frontend and persistent database untouched. Next implement full reversals and linked corrections, followed by refunds and cash-flow queries.

- 2026-12-26: Following c9bd2ee on main, implemented ADR-018 and ADR-019 full reversals and atomic linked replacements for posted openings, manual postings and transfers. Backend Maven verify passed all 46 tests against disposable PostgreSQL 18, including competing corrections, rollback after invalid replacement, owner isolation, replay, split attribution and correction to zero. Frontend and persistent database untouched. Next implement linked merchant refunds, then transaction history and cash-flow queries.

- 2026-12-26: Phase 5 full and partial merchant refunds implemented on main after 4c88819. ADR-018 requires reversing active refunds before correcting the expense and re-entering valid receipts. V7 and POST /api/refunds tested on disposable PostgreSQL 18. After a class-loading failure on incremental verification, clean verify passed all 50 backend tests including category limits, simultaneous full refunds, retries, owner isolation and refund corrections. Persistent database and frontend untouched. Grouped with the history and cash-flow work below.

- 2026-12-26: Phase 5 complete on main following 4c88819. Added owner-scoped transaction history, detail and cash-flow reads alongside V7 merchant refunds. Backend Maven clean verify passed all 52 tests on disposable PostgreSQL 18. Checked split pagination, filters, private and archived accounts, date boundaries, cross-period refunds, transfers and restated flows after corrections. No persistent database or frontend changes made during verification. Next review ADR-021 and the shared-event posting matrix for Phase 6, extending transaction queries as new journal kinds are introduced.

- 2026-12-26: Java diagnostics fixes committed as fbdc69c. Started Phase 6 under ADR-021 with V8, private event creation, ordered participant rosters and owner-scoped reads. Backend clean verify passed 55 tests on disposable PostgreSQL 18 including three event tests covering retries, concurrent additions, isolation, database ownership and no ledger effects. Persistent database and frontend untouched. Next implement exact equal, custom and percentage allocations with stable largest-remainder tie-breaking, then event postings and settlements.

- 2026-12-26: Implemented ADR-021 equal, custom and percentage split previews with exact paise and stable largest-remainder ordering. Backend clean verify passed all 57 tests on disposable PostgreSQL 18, including five shared-event tests. Confirmed no cash effects, wrong-event rejection, subset selection, tied remainders and precision boundaries. Next implement atomic event expense recording with server-recalculated splits and owner ledger effects. No expense records or obligations are saved by previews.

- 2026-12-26: Phase 6 after 52eeec9. Added V9 event expenses, owner and guest payer accounting, event history, separate gross payments and personal shares in cash flow, and atomic full event reversals per updated ADR-021. Clean verify passed all 63 tests on disposable PostgreSQL 18, including concurrent retries, cross-owner denial, direct database reconciliation, guest-only activity and rollback after a forced allocation failure. No persistent database or frontend changes. Next derive active pairwise obligations, then implement contributions and partial settlements with reversal safeguards.
- 2026-12-26: Added owner-scoped GET /api/events/{event}/balances with participant totals, net positions and direct debts from unreversed allocations. Ran only EventExpenseApiTests and SharedEventApiTests on disposable PostgreSQL 18. All 13 passed, including reciprocal debts, reversals, participants without expenses, guest-only activity and event isolation. Next implement contributions and settlements against specific obligations and deduct settled amounts from this view.

- 2026-12-26: Phase 6 after a7ca308. Added V10 and event settlement recording, history, explicit payment reversals, balance and cash-flow integration. ADR-021 requires reversing linked payments before bill corrections. Targeted PostgreSQL 18 checks passed 15 tests (5 settlements, 8 event expenses, one cash-flow regression and repeat migration). Verified owner and guest payments, competing overpayments, rollback, same-key replay and multi-bill reversals. Full suite and frontend not run. Next add settlement summaries and per-obligation outstanding amounts.

- 2026-12-26: Phase 6 complete on main following a7ca308. Added GET /api/events/{event}/settlements/summary with event, expense and debtor totals and statuses. Ran only EventSettlementApiTests on disposable PostgreSQL 18. All 7 passed, including one-paisa remaining, multi-bill reversals, opposite debts and owner isolation. No frontend or persistent database changes. Next review ADR-022 and the loan posting matrix for Phase 7.

- 2026-12-27: Following 99558d8, implemented ADR-022 loan origination and payments with separate principal and interest under V11. Targeted PostgreSQL 18 checks passed 12 tests (six loan HTTP, two migration and constraint checks, cash flow and three module boundaries). Verified atomic rollback, concurrent overpayment rejection, interest after payoff and blocked corrections. Next implement installment dates and outstanding balances.

- 2026-12-27: Phase 7 complete after 280faa9. Added V12 optional principal schedules, oldest-due-first allocation, loan detail and separate party-level outstanding and overdue balances. Targeted PostgreSQL 18 checks passed 11 tests (four schedule, six loan and repeat migration). Verified namesake isolation, early payments and overdue amounts, schedule rollback, interest after payoff and no schedule cash effect. Corrections deferred by owner. No frontend or persistent database changes. Next review ADR-023 for Phase 8 virtual funds and category budgets.

- 2026-12-27: After 2e43b51, implemented V13 pooled funds, targets, allocation history, releases, paired reallocations and shortfalls under ADR-023. Five FundApiTests and repeat migration passed on disposable PostgreSQL 18. Covered concurrent over-allocation, forced rollback, direct constraints, owner isolation and real spending. Next add category budgets.

- 2026-12-27: Phase 8 backend complete after b555dd8. Added V14 monthly category limits, descendant rollups, net refund treatment and live 80% and 100% API alerts. Targeted verification passed four budget HTTP tests, one repeat migration and three module checks. No full suite, frontend tests or persistent database changes. Next review ADR-024 for Phase 9 staged statement imports and duplicate review.

- 2026-12-27: Phase 9 part 1 after 0d70ab4. Added owner-scoped CSV and Excel staging and paged review. Five ImportApiTests, one migration repeatability test and three module checks passed using disposable PostgreSQL 18 for integration tests. Covered concurrent retries, ownership, invalid data, formula handling, rollback and unchanged journals. Persistent database and UI untested. Next implement part 2 review and confirmation.

- 2026-12-27: Phase 9 backend complete after d75991b. V16 adds audited review, account-scoped source IDs, nearby matches, explicit links, confirmation and reconciliation. Ten import API tests, three module checks and migration repeatability passed. PostgreSQL 18 integration coverage includes rollback, concurrent retries, manual matches and transfer pairs. Persistent database and frontend untested. Next build reporting APIs under ADR-025.

- 2026-12-27: Phase 10.1–10.3 after e2ee223. [Reporting and React workspace](phase-10-workspace.md) built on the existing sign-in scaffold. Verified one reporting API test, three module checks, nine focused frontend tests, lint and production build. A simulated browser with a test identity exercised account, category and payee creation, expense, refund, transfer and correction against Spring and disposable PostgreSQL 18. Split requests were checked separately. Live Google consent, visual browser review and persistent database testing remain deferred. Next implement Phase 10.4 shared events and loans.

- 2026-12-27: Phase 10.4–10.6 after b02ee29. Added [four workspace screens](phase-10-workspace.md) with on-demand loading. Frontend build, lint, four App tests and the extended LiveUiTests workflow passed with Spring and disposable PostgreSQL 18. Confirming a new expense once and re-uploading the file preserved the expected balance. Browser layout, native Excel upload and live Google sign-in remain unverified. Next implement 10.7 dashboards, reports and final UI verification.

- 2026-12-27: Reorganized the [frontend source layout](../frontend/README.md) after 26cccc3 and updated the LiveUiTests path. Lint, production build, nine frontend tests and the Spring/PostgreSQL workspace test passed. Phase 10.7 remains next.

- 2026-12-27: Phase 10 complete after 26cccc3. [Dashboard and reports](phase-10-workspace.md) and the frontend folder reorganization ship together. Five focused App and Reports tests, build, lint and LiveUiTests passed. Chrome verified ten signed-in routes at 360 and 1280 pixels, automated accessibility checks, keyboard navigation to Reports, comparisons against server data, category filtering and XLSX upload without changing balances. Live Google consent, other browsers and the persistent database were outside this run. Next is Phase 11.

- 2026-12-28: Phase 11 on main after fab1591. [AI assistance](phase-11-assistant.md) for drafts, statement review and monthly comparisons follows ADR-027. Two PostgreSQL API tests with a loopback provider, three boundary checks, eight focused frontend tests, lint and production build passed. Next verify a live request with synthetic data after private key setup and review usage controls for Phase 12.

- 2026-12-28: After a53ac9a on main, Ollama became the default under ADR-027. Verified Qwen3 4B in Chrome with an authenticated test user and disposable PostgreSQL. Preview cancellation, applying a grocery suggestion, one explicit save and the correct monthly change passed. Two assistant API tests, three frontend assistant tests, focused lint and production build passed. OpenAI remains optional and mock-tested only. Next address Phase 12 readiness and live Google consent.

- 2026-12-28: Phase 12 after e913186 on main. ADR-028 local-only release built and launched on localhost port 5173. Restored a private V4 backup into a temporary database, rehearsed V5–V16, then upgraded the original with approval. Existing account, user, transaction and journal counts preserved. Chrome release checks passed on both databases. Two targeted Spring tests passed for session logout, CSRF, protected routes and health details. Post-upgrade backup archive list verified. Temporary database removed. Next verify live Google consent, callback and logout with the owner. See [deployment guide](phase-12-deployment.md) for restart, recovery and future hosting tasks.

- 2026-12-28: Following 5e05f4b, prepared [separate cloud services](cloud-deployment.md) under ADR-029. Render Docker build succeeded. Five focused Groq, assistant and cloud API tests passed with synthetic data and disposable PostgreSQL. Vercel routing checks and focused lint passed. Owner will push the commit. Pending live Neon, Render, Vercel, Google callback and Groq verification. No local records copied.

## 6. Update format for later sessions

Append a concise dated entry when a meaningful milestone changes: **completed work**, **tests and outcomes** (or explicitly not run), **decision references**, **blockers**, **next action**, and relevant commit/branch if available. Keep the current-phase label and roadmap statuses accurate. Avoid recording secrets or private financial records.
