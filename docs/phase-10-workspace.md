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

## Phase 10.4–10.6 · Shared money, planning and statements

- Open Shared events to create a group, add people and record a bill. Choose who paid, include the people sharing it and preview how much each person owes. Record payments against specific bills. A payment can cover several bills. To fix a paid bill, reverse the affected payment first.
- Loans shows how much you owe and how much others owe you separately. Choose an existing person when borrowing from someone you have also lent to. Set a single date or add installments. Record the amount returned separately from interest, including payments that cover interest alone.
- Funds & budgets shows how much cash is set aside and how much remains available. Set aside, release or move money between funds. Choose a calendar month and expense category for a budget. Spending includes subcategories. Alerts come from the backend.
- Statements accepts CSV and XLSX with separate columns for money in and money out. Match the header names and choose the date order. Review original values and possible matches before confirming. Link both sides of a transfer to one transaction. For a match outside the suggested dates, copy the transaction ID from the expanded transaction in history. Correcting a row still requires a separate decision. Compare statement and recorded activity over the same dates and check unresolved rows even if the difference is zero.

These routes load on demand. Server responses supply all totals and allocations. The integrated workspace test uses a simulated browser and a test-only multipart adapter. It exercises CSV upload, matching, confirmation, repeated upload and account comparison. Excel parsing is covered separately by the backend import tests.

## Phase 10.7 · Dashboard and reports

The dashboard opens after sign-in. It shows the current balance, this month's activity, recent entries, categories, amounts owed and funds set aside. Reports compares a selected day, calendar month or year with the preceding period. Choose a date within the period. Select a named category or View transactions to open filtered history. Bar lengths show magnitude and the amounts retain their signs. All amounts come from the backend.

For browser verification, install Google Chrome, run `npm ci` and `npm run build` in frontend, then run `POSTGRES_PORT=1 ./mvnw -o -Dspendid.ui=true -Dspendid.browser=true -Dtest=LiveUiTests test` in backend with Docker and cached Maven dependencies. The Chrome test uses the temporary database populated by the React test. It checks the built app through a loopback proxy, runs automated accessibility checks, exercises the Excel file picker and saves screenshots in backend/target. This test uses a local test identity. Live Google consent remains a separate check.
