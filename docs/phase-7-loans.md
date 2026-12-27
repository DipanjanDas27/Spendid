# Phase 7 lending and borrowing

All operations are private to the authenticated owner. Writes require CSRF protection and a UUID Idempotency-Key. Repeating the same command returns its original ID. Changed input under the same key returns 409. Amounts are INR decimal strings with up to two fractional digits.

## Issue a loan

POST to `/api/loans` when money moves. Use LENT when you give someone money and BORROWED when you receive a loan. Supply either a new counterpartyName or an existing partyId. Names are display labels and do not merge people.

```json
{
  "direction": "LENT",
  "counterpartyName": "Sam",
  "accountId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
  "issueDate": "2025-02-01",
  "currency": "INR",
  "principal": "3000.00"
}
```

The returned loan ID also identifies its canonical transaction. Lending debits LOAN_RECEIVABLE and credits the selected asset. Borrowing debits the asset and credits LOAN_PAYABLE. Neither affects income or expense.

## Record an actual payment

POST to `/api/loans/{id}/repayments`. Include both amounts explicitly. Use "0" for a component that does not apply. The payment must be positive and the date must be on or after issue and account opening, through today in the owner's time zone.

```json
{
  "accountId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
  "repaymentDate": "2025-03-01",
  "currency": "INR",
  "principal": "1000.00",
  "interest": "25.00"
}
```

One transaction moves INR 1,025. For money lent, the bank or cash debit is matched by INR 1,000 receivable reduction and INR 25 income. For borrowing, the asset credit is matched by a liability reduction and interest expense. Cash-flow fields loanPrincipalIn, loanPrincipalOut, interestReceived and interestPaid break down the totals. Only actual interest affects income or expense.

The loan lock serializes payments. The payment, ledger, components and retry receipt commit together. Principal above the remaining amount returns 409. Interest-only payments remain valid after principal payoff. Corrections are blocked under ADR-022. Interest is never estimated.

## Optional due dates and installments

Include a `schedule` object when creating a loan or POST the object itself to `/api/loans/{id}/schedule` once for an unscheduled loan. A successful separate POST returns the loan ID. Retry with the same key and input. A different attempt to replace an existing plan returns 409.

Use `{"dueDate":"2027-03-31"}` for one due date. For a principal of INR 3,000 you can instead provide the following plan.

```json
{
  "installments": [
    {"dueDate":"2027-01-31","principal":"1000.00"},
    {"dueDate":"2027-02-28","principal":"1000.00"},
    {"dueDate":"2027-03-31","principal":"1000.00"}
  ]
}
```

Dates must be distinct and on or after issue. The last installment determines the final due date. Principal amounts must be positive and sum to the original loan, including when a plan is added after payments. Schedules create no journal. An early INR 1,200 principal payment covers January and INR 200 of February, leaving INR 800 for February and INR 1,000 for March. Interest never fills an installment.

## Balances and payment history

- GET `/api/loans` lists the owner's loans with party IDs, principal and interest totals, next unpaid due date, final due date and outstanding and overdue principal.
- GET `/api/loans/{id}` returns the loan, dated installments and repayment history. The repayment ID links to the canonical transaction. A missing or inaccessible loan returns 404.
- GET `/api/loans/summary` returns outstanding and overdue receivables and liabilities by party and in total. The two directions remain separate even when one person is both lender and borrower.

An installment is PAID, OVERDUE, DUE_TODAY or UPCOMING. Only remaining amounts dated before today in the owner's time zone are overdue. Loan status is ACTIVE, OVERDUE or PRINCIPAL_REPAID. The last status says nothing about future interest. Unscheduled balances have no inferred due date.
