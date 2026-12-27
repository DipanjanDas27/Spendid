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
