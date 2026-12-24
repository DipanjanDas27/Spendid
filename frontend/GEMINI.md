# Frontend Rules — React + TypeScript

> Applies when working in `frontend/`.
> Also inherits: root `GEMINI.md`.

---

## 1. Technology Stack

- **Language:** TypeScript (strict mode)
- **Framework:** React
- **API communication:** REST/JSON (backend at `backend/`)
- **State management:** To be decided — do not introduce a state library without justification
- **Build tooling:** Vite + React + TypeScript + ESLint

---

## 2. Security Rules (Non-Negotiable)

- **Never expose LLM API keys, backend service credentials, or any secrets in frontend code, environment variables committed to VCS, or API responses.**
- **Never trust the frontend to supply ownership or user identity.** All ownership validation happens on the backend via the authenticated session/token.
- Do not send raw user IDs, ownership claims, or authorization decisions from the frontend — the backend resolves these from the authenticated context.
- Store tokens securely (e.g., HTTP-only cookies); do not store sensitive tokens in `localStorage` or `sessionStorage` without explicit security review.

---

## 3. Financial Data Display Rules

- **Never perform financial calculations on the frontend.** All amounts, balances, allocations, and aggregations must come from the backend/API.
- Display monetary values using server-supplied amounts only — do not recompute or round amounts independently on the frontend.
- Always display the currency code alongside monetary amounts.
- Do not classify or label transactions (income/expense/transfer) based on sign or amount alone — use the `transaction_type` supplied by the backend.

---

## 4. API Consumption Rules

- Consume REST/JSON APIs from the backend only — no direct database access.
- Use typed API response models (TypeScript interfaces/types) — do not use `any` for financial data structures.
- Handle API errors gracefully; never silently swallow errors on financial operations.
- Use idempotency-safe request patterns for mutation operations (the backend provides idempotency keys).

---

## 5. Scope Boundary — What Is Out of Scope Now

> Source: `docs/requirements.md §8`, `docs/architecture-decisions.md ADR-010`

The following are **explicitly deferred** and must not be implemented until the financial domain and database foundation are approved:

- Detailed UI/UX screens beyond foundational project setup (routing, shell, layout).
- AI assistant, LLM chat interface, or AI-generated insights UI.
- Automatic statement parsing UI (the import workflow UI comes later).
- Direct bank connectivity or payment initiation UI.
- Complex data visualization or reporting dashboards (planned for a later phase).

**Foundational setup that is allowed:**
- Project scaffolding (React + TypeScript + build tooling).
- Routing structure reflecting the domain modules.
- Authentication shell (login/logout flow, token handling).
- Basic layout components.

---

## 6. Code Quality Rules

- Use TypeScript strict mode — no `any` on financial types.
- Financial amount fields must always be typed as `string` or a decimal-safe representation — never `number` for display of server-supplied monetary values (to avoid floating-point rendering artifacts).
- Keep components focused; do not embed business logic or financial rules inside React components.
- API calls must be isolated in service/API client layers, not scattered in components.
