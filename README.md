# Spendid — Engineering Specification

**Specification version:** 1.0  
**Status:** Initial domain and database baseline for engineering review  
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
| [`docs/architecture-decisions.md`](docs/architecture-decisions.md) | Architectural decisions, trade-offs, unresolved decisions and implementation guardrails |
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
- Future AI integration: external LLM API, added in a later phase.
- Future UI and AI capabilities are intentionally outside the current implementation scope.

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

## 5. Scope boundary for the initial engineering work

The immediate work is limited to:
- Requirements clarification.
- Domain modelling.
- Accounting model design.
- PostgreSQL schema design.
- Database constraints and indexes.
- Architecture decision records.
- A reviewable implementation plan.

Do not begin implementing UI features, AI features, statement parsing, business workflows or the full application until the domain and database design have been reviewed and approved.

The React and Spring Boot foundation can be established separately. No business feature implementation should be inferred from the existence of the technology stack.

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
