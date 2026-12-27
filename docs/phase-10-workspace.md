# Phase 10.1–10.3 · Reporting and personal finance

Run the backend and frontend as described in the README. Use the same browser origin through the Vite proxy for Google sign-in and API calls. Google sign-in must be configured to open the workspace.

## Reporting

GET `/api/reports?date=2025-02-01&period=MONTH` accepts DAY, MONTH or YEAR. The selected and preceding calendar periods each include exact INR cash flows and direct category totals, including uncategorized amounts. Refunds reduce spending on their effective date. Reversed entries and their reversals drop out of period activity. Opening entries affect balances only. Transfers are separate from external flows. Event payments and personal shares are distinct.

Current balances and allocated funds are a present-day snapshot independent of the comparison dates. Use GET `/api/accounts` for individual balances and GET `/api/transactions` for chronological detail. All queries resolve the signed-in owner.

## Workspace

React Router DOM provides accounts, transactions, categories and payees. Redux Toolkit Query shares server data and refreshes affected views after writes. React Hook Form manages unsaved input locally. Axios uses the server's cookies and CSRF header. Each unchanged retry in an open form reuses its request key. Recheck history before resubmitting after closing a form during a network failure.

Add a bank or cash account first. Use the pencil to rename or archive it. Record an ATM withdrawal as a transfer from a bank to a cash wallet. Expand a transaction to see its details, correct it, reverse it or record a refund. For partial refunds, enter the amount returned and adjust any splits. Reverse existing refunds before changing their purchase.

Run `npm test`, `npm run lint` and `npm run build` in frontend. Backend reporting checks use ReportApiTests and ModuleBoundaryTests. Live Google sign-in and browser acceptance checks remain separate.

For the integrated React test, install frontend dependencies, then run `POSTGRES_PORT=1 ./mvnw -Dspendid.ui=true -Dtest=LiveUiTests test` from backend with Docker available. This launches a local test identity and a disposable database. The simulated browser uses an HTTP adapter that keeps updated cookies. It does not contact Google.
