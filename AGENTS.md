# Spendid — Agent Rules (Root)

> **Financial correctness takes priority over convenience, shortcuts, UI simplicity, or speed.**
> Read this file when working on the repository. Domain-specific, database, and architecture rules live in `.agents/rules/`.

---

## 1. Project Identity

- **Product:** Spendid — Personal Financial Management System
- **Stack:** React + TypeScript (frontend), Java + Spring Boot (backend), PostgreSQL (database)
- **Architecture:** Modular monolith — one Spring Boot application, one PostgreSQL database
- **API style:** REST/JSON
- **Local DB development:** Docker Compose
- **Future AI:** External LLM API, later phase only — not in current scope

Monorepo layout:
```
spendid/
├── frontend/       ← React + TypeScript
├── backend/        ← Java + Spring Boot
├── infra/          ← Docker Compose, infrastructure
├── docs/           ← Governing specification
├── README.md
└── .gitignore
```

---

## 2. Governing Documents — Read Before Any Implementation

These four documents are the **authoritative but evolving specification**. Changes to financial and architectural decisions require discussion and approval. Always read them before proposing any implementation, schema change, or business logic.

| Document | Responsibility |
|---|---|
| [`docs/requirements.md`](docs/requirements.md) | Product scope, functional requirements, financial rules, acceptance criteria |
| [`docs/domain-model.md`](docs/domain-model.md) | Domain entities, responsibilities, relationships, accounting workflows |
| [`docs/database-design.md`](docs/database-design.md) | PostgreSQL schema, ledger model, constraints, indexes, integrity rules |
| [`docs/architecture-decisions.md`](docs/architecture-decisions.md) | ADRs, guardrails, unresolved decisions |

Additional agent rules (always check these):

| Rule File | Covers |
|---|---|
| [`.agents/rules/financial-correctness.md`](.agents/rules/financial-correctness.md) | Financial principles, transaction classification, accounting rules per domain |
| [`.agents/rules/domains.md`](.agents/rules/domains.md) | Bounded contexts, entity catalogue, domain invariants, accounting examples |
| [`.agents/rules/database.md`](.agents/rules/database.md) | Full PostgreSQL schema reference, constraints, indexes, ledger model |
| [`.agents/rules/architecture.md`](.agents/rules/architecture.md) | All ADRs, implementation guardrails, unresolved decisions |

---

## 3. Mandatory Pre-Implementation Checklist

Before implementing **any** financial operation, explicitly identify and document:

1. The real-world event being represented.
2. Whether actual cash moves.
3. Which financial accounts are affected.
4. Which ledger accounts are affected.
5. Whether the operation changes income, expense, receivable, liability, or only an allocation.
6. Which domain records reference the canonical financial transaction.
7. The idempotency and duplicate-prevention strategy.
8. The atomicity and audit requirements.

> If the correct accounting treatment is not defined in the docs, **stop and document the unresolved decision in `docs/architecture-decisions.md`**. Do not guess or silently create a new rule.

---

## 4. Review Sequence — Do Not Skip Steps

| Step | Status |
|---|---|
| 1. Review requirements and confirm scope | Baseline documented; review ongoing |
| 2. Review domain boundaries and accounting workflows | Baseline documented; review ongoing |
| 3. Confirm chart of accounts and posting rules | ⬜ Required |
| 4. Resolve open decisions affecting initial schema | ⬜ Required |
| 5. Review PostgreSQL tables, FKs, constraints, indexes | ⬜ Required |
| 6. Create and review DDL/migration scripts | ⬜ Required |
| 7. Add database integration tests for all invariants | ⬜ Required |
| 8. Begin implementing financial application services | ⬜ Blocked on above |

---

## 5. What Is Currently Out of Scope

Do **not** implement any of the following without explicit approval:

- UI/UX screens and detailed React components (beyond foundational project setup).
- AI assistant, LLM prompts, AI-generated insights, or ML models.
- Automatic statement parsing implementation.
- Direct bank connectivity or payment initiation.
- Microservices extraction.
- Production deployment configuration.

---

## 6. Document Synchronization

When any approved architectural decision changes:
- Update `docs/architecture-decisions.md` immediately.
- Keep `docs/requirements.md`, `docs/domain-model.md`, and `docs/database-design.md` synchronized.
- Do not silently change finalized financial semantics.
- Clearly label all proposed refinements and unresolved questions.

## 7. Working and learning preferences

- Propose a concise plan before substantive implementation; work incrementally and explain important changes and trade-offs.
- The owner knows MERN/PERN and backend engineering but is learning Java and Spring Boot through this project. Explain Java concepts and request-to-database flow using relevant comparisons, without assuming prior Java expertise.
- Discuss significant architectural and financial decisions; keep unresolved decisions open until the relevant feature is designed.
- Preserve existing working code, maintain tests and documentation, and avoid unnecessary infrastructure.
- For backend or frontend work also consult `backend/GEMINI.md` or `frontend/GEMINI.md`, respectively; these remain in use until reconciled.
- At the start of a new session inspect repository state and relevant documentation rather than assuming conversation history or runtime verification.
