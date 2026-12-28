# Spendid — Engineering Specification

**Specification version:** 1.0  
**Status:** First-release decisions accepted, core database migrations implemented<br>
**Product:** Personal Financial Management System  
**Implementation stack:** React + TypeScript, Java + Spring Boot, PostgreSQL  
**Architecture:** Modular monolith  
**Initial scope:** Requirements, financial domain model, accounting model, database design and integrity rules

## 1. Purpose

This repository is the governing engineering reference for Spendid's initial implementation.

The purpose of this specification is to establish the financial requirements, domain boundaries, accounting semantics, and database integrity model before application features are implemented.

The system is intended to provide a reliable consolidated view of a person's financial life while keeping distinct financial domains logically separated.

## 2. Documents in this specification

| Document | Responsibility |
|---|---|
| [`docs/requirements.md`](docs/requirements.md) | Product scope, functional requirements, financial rules and acceptance criteria |
| [`docs/domain-model.md`](docs/domain-model.md) | Domain entities, responsibilities, relationships and accounting workflows |
| [`docs/database-design.md`](docs/database-design.md) | PostgreSQL relational design, ledger model, constraints, indexes and integrity |
| [`docs/architecture-decisions.md`](docs/architecture-decisions.md) | Accepted decisions, trade-offs, deferred scope and guardrails |
| [`AGENTS.md`](AGENTS.md) | Canonical engineering agent instructions |
| [`docs/development-progress.md`](docs/development-progress.md) | Current checkpoint, verification, blockers and next task |

Read the documents together. The requirements define what the system must do; the domain model defines the meaning and relationships of financial concepts; the database design defines how those concepts are persisted and protected; the architecture decisions explain why the design is structured this way.

## 3. Product and technology context

- Frontend: React + TypeScript.
- Backend: Java + Spring Boot.
- Database: PostgreSQL.
- Local database development: Docker Compose.
- Architecture: modular monolith.
- API style: REST/JSON.
- [Optional AI assistance](docs/phase-11-assistant.md) suggests categories and highlights monthly changes after a preview. Runs locally with Ollama by default.

The application tracks financial information. It does not directly connect to banks, initiate payments, or execute financial transactions.

## 4. Governing financial principles

1. **One real-world cash movement must have one canonical financial transaction.** Domain associations, allocations, settlements and reports must not create duplicate cash movements.
2. **Internal transfers are not income or expenses.** They move value between accounts and must be represented as one logical transfer with balanced postings.
3. **Personal finance, shared-event accounting, lending/borrowing and virtual fund allocation are distinct domains.** They may reference the same canonical financial movement when appropriate, but must not duplicate it.
4. **Cash-flow visibility must be consolidated.** The user must be able to view actual cash movements across accounts and domains without counting internal transfers as external income or expenses.
5. **Use double-entry accounting internally.** Every posted journal entry must balance: total debits equal total credits.
6. **Principal is not income or expense.** Loan disbursement and principal repayment affect assets/liabilities; interest is classified separately.
7. **Shared-event allocations are not additional cash transactions.** They describe responsibility for an expense and amounts receivable/payable between participants.
8. **Virtual funds are allocations of existing money, not additional money.** Allocation and release must not change actual cash balances.
9. **Imported statement rows are untrusted source records until reviewed and confirmed.** Re-imports must be idempotent and duplicates must be handled safely.
10. **Confirmed financial history must be auditable.** Correct mistakes using reversal/correction records; do not silently overwrite or delete posted financial history.
11. **Financial operations must be atomic.** Multi-record operations must commit fully or roll back fully.
12. **Security and ownership are mandatory.** Every user-owned record and relationship must be protected against cross-user access and references.

## 5. Implementation scope

Follow the [delivery roadmap](docs/development-progress.md). [ADR-011 through ADR-025](docs/architecture-decisions.md#adr-011-inr-postings) define the first release. PostgreSQL enforces the [ledger rules](docs/phase-2-ledger-review.md) through [versioned migrations](backend/src/main/resources/db/migration). Google sign-in and automatic account creation are available with the Google profile. The [accounts and catalog API](docs/phase-4-accounts.md) provisions bank and cash accounts and posts opening balances. General transaction posting follows in Phase 5.

Starting Spring Boot applies pending Flyway migrations to the configured database. Check the target before startup. Use the isolated test suite for migration verification.

## 6. Mandatory implementation rule for engineering agents

> **Do not invent, simplify, merge, or reinterpret financial concepts to make implementation easier. Financial correctness takes priority over convenience, shortcuts, UI simplicity, or speed.**
>
> Before implementing any financial operation, identify:
> - the real-world event being represented;
> - whether actual cash moves;
> - which financial accounts are affected;
> - which ledger accounts are affected;
> - whether the operation changes income, expense, receivable, liability or only an allocation;
> - which domain records reference the canonical financial transaction;
> - the idempotency and duplicate-prevention strategy;
> - the atomicity and audit requirements.
>
> If the correct accounting treatment is not defined, stop and document the unresolved decision. Do not guess or silently create a new rule.

## 7. Instructions for engineering agents

When using Codex or another coding agent, follow [AGENTS.md](AGENTS.md) and resume from [docs/development-progress.md](docs/development-progress.md):

- Treat these documents as the governing specification.
- Review for contradictions, missing cases and implementation risks.
- Do not silently change finalized financial semantics.
- Clearly label proposed refinements and unresolved questions.
- Do not generate business code before the domain and database design are approved.
- Keep the four documents synchronized when an approved decision changes.
- Record material architectural changes in `docs/architecture-decisions.md`.

## 8. Local development

Use JDK 25, Node 24 with npm, and Docker Compose with PostgreSQL 18. Run from the repository root.
For a fresh checkout, create the ignored local configuration once.

```sh
(umask 077 && cp -n .env.example .env)
```

Set POSTGRES_PASSWORD in .env to a unique random hexadecimal value before starting.
Use plain unquoted KEY=value lines shared by Compose and Spring. Shell environment
variables override file values. PostgreSQL initializes credentials on first startup
only. For an existing volume, use its matching credentials or rotate the database
role password separately. Keep the volume when stopping services.

```sh
docker compose --env-file .env -f infra/docker-compose.yml up -d --wait
(cd backend && ./mvnw clean verify)
(cd frontend && npm ci && npm run build && npm run lint)
```

Run each server in its own terminal.

```sh
(cd backend && ./mvnw spring-boot:run)
(cd frontend && npm run dev -- --strictPort)
```

With default ports, check both paths for an UP response.

```sh
curl -fsS http://localhost:8080/actuator/health
curl -fsS http://localhost:5173/actuator/health
```

Vite reads SERVER_PORT for the development health, API and sign-in proxies.
Keep secrets out of VITE_ variables. With the Google profile off, health is
public and there is no interactive login or fallback password.
Stop each server with Ctrl+C and stop the database with
`docker compose --env-file .env -f infra/docker-compose.yml stop`.

## 9. Backend modules and tests

Each domain owns its package under `com.spendid`. Expose cross-module service
interfaces and their data contracts in the owning module's `api` subpackage.
Keep repositories, entities and implementations internal. Reporting uses
explicit query contracts. ArchUnit checks compiled dependencies and cycles.
Review SQL separately for access across module boundaries.

Run `./mvnw clean verify` in `backend/` with Docker available. The integration
suite activates the test profile, skips local dotenv imports and starts a
disposable PostgreSQL 18 container on a random port. It needs neither the
Compose database nor a local .env. Use `@ActiveProfiles("test")` and
`@Import(PostgresTestConfiguration.class)` for new Spring integration tests.
Run `./mvnw -Dtest=ModuleBoundaryTests test` for architecture checks alone.

## 10. Google sign-in and JWT authentication

First sign-in creates an isolated account. Returning users are matched by Google issuer and subject. No invitation or email allowlist is required by Spendid.

1. Register a Google OAuth web client with the exact callback `http://localhost:5173/login/oauth2/code/google`. Google may limit access to test users while the client is in testing mode.
2. Set GOOGLE_CLIENT_ID and GOOGLE_CLIENT_SECRET in the ignored root .env. Set SPENDID_JWT_KEY to a separate Base64-encoded random secret of at least 32 bytes. For a fresh setup generate it once with `openssl rand -base64 32`. Use different keys for development and production. Changing this key invalidates existing tokens.
3. Start the database as in section 8. Run `(cd backend && ./mvnw spring-boot:run -Dspring-boot.run.profiles=google)` and `(cd frontend && npm run dev -- --strictPort)` in separate terminals. Open [Spendid](http://localhost:5173) and select **Continue with Google**. For a different origin, also change GOOGLE_REDIRECT_URI and register the matching callback.
4. Use HTTPS and a trusted proxy configuration for deployment. Set SERVER_SERVLET_SESSION_COOKIE_SECURE=true for the temporary OAuth handshake. Only the redirect round trip uses a short servlet session. The application discards it at the callback.

The API authenticates signed JWTs in host-only HttpOnly SameSite=Lax cookies scoped to /api. Token cookies require HTTPS outside loopback development. Google tokens never become Spendid access credentials. Access lasts up to ten minutes. Refresh rotates both cookies within a fixed 14-day window. Replaying a consumed refresh token revokes that login, including its access JWT. Other devices keep their own login grants. Coordinate refresh requests between tabs. A lost refresh response may require a fresh sign-in.

- GET /api/auth/status reports login availability and refresh cookie presence only.
- GET /api/session returns the authenticated owner and CSRF details.
- GET /api/csrf returns the CSRF header name and value even after access expiry. Send the header on all mutations.
- POST /api/refresh rotates cookies and POST /api/logout revokes the current login and clears cookies. Success returns 204.

Setting external_identities.disabled_at suspends the owner and revokes all existing grants. Authentication requires an active grant on each request. Production operations should periodically purge expired grants. Keep signing keys, cookies and OAuth credentials out of logs and version control.

## Local release

See [Phase 12 deployment and recovery](docs/phase-12-deployment.md) for the packaged app, local backups, Chrome checks and future hosting checklist.

## Hosted deployment

See [separate Render and Vercel builds](docs/cloud-deployment.md) for Neon, Google sign-in and Groq configuration.
