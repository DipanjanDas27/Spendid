# Phase 5 manual transactions

## Income and expenses
An authenticated POST to `/api/transactions` confirms one actual receipt or payment. Supply the usual CSRF token and a UUID in `Idempotency-Key`. Example request for a payment with a categorized portion and an uncategorized remainder follows.

```json
{
  "kind": "EXPENSE",
  "accountId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
  "effectiveDate": "2025-01-01",
  "currency": "INR",
  "amount": "10.01",
  "description": "Travel",
  "splits": [
    {"categoryId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb", "amount": "10"},
    {"amount": "0.01"}
  ]
}
```

Use real active account and category IDs. An optional top-level `payeeId` links an active payee. Omit description to use the kind. For a wholly uncategorized posting, send one split with just the full amount. Positive decimal strings must sum exactly, with at most two fractional digits each. Dates run from opening through today in the owner's time zone.

- EXPENSE credits the bank or cash asset once and debits General Expense per split.
- INCOME debits the asset once and credits General Income per split.

The account lock, catalog checks, owner and actor, canonical transaction, journal, lines and retry receipt share one database transaction. PostgreSQL checks same-owner links and enforces the balanced posting shape at commit. The response is HTTP 201 with the canonical transaction ID in `id`. Replay the same request and key to recover it. Changed input with that key returns 409, including a change of kind. Use a fresh key for a separate real payment.

## Internal transfers and ATM withdrawals

POST to `/api/transfers` with the same authentication, CSRF and idempotency headers. A withdrawal uses the bank account as source and a tracked cash account as destination. Reverse those roles for a cash deposit. A transfer between bank accounts uses the same endpoint.

```json
{
  "sourceAccountId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
  "destinationAccountId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
  "effectiveDate": "2025-01-01",
  "currency": "INR",
  "amount": "200.01",
  "description": "ATM withdrawal"
}
```

Both accounts must be distinct, active, owned by the caller and open on the effective date. The service locks them in UUID order. One TRANSFER transaction credits the source asset and debits the destination asset by the same positive amount. The two ledger accounts identify the affected financial accounts. No payee, category, income, expense or external cash flow is recorded. Spending the withdrawn cash later is a separate expense.

The receipt, transaction and both journal lines commit together. Transfers share the POST_TRANSACTION retry scope with manual income and expense. An identical retry returns HTTP 201 with the original transaction ID even after an account is archived. Reusing the key with changed input returns HTTP 409.

## Reversals and corrections

POST to `/api/transactions/{id}/corrections` with the original transaction UUID and a fresh idempotency key. Use this for recording errors. A real merchant refund is a separate movement.

To cancel an erroneous entry, including a positive opening that should have been zero, send

```json
{"action":"REVERSE","reason":"Entered twice"}
```

To correct an entry in one request, supply a reason and exactly one complete replacement. Use `posting` for the income or expense body above, `transfer` for a transfer body, or `openingBalance` for a positive INR decimal string on an existing opening. For example,

```json
{
  "action": "REPLACE",
  "reason": "Withdrawal amount was entered incorrectly",
  "transfer": {
    "sourceAccountId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
    "destinationAccountId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
    "effectiveDate": "2025-01-01",
    "currency": "INR",
    "amount": "100.00"
  }
}
```

The service locks the owner's original transaction. It preserves that record and appends a linked inverse on its original effective date, swapping each debit and credit and retaining categories, payee and accounts. The reason, authenticated actor and new recording time remain in the audit history. An opening replacement retains its opening date and account. Other replacements use the submitted effective date and normal posting checks. Any failure rolls back the inverse, replacement and receipt together.

HTTP 201 returns the inverse ID for REVERSE or the replacement ID for REPLACE. Retry with the same key, target and body to recover that ID. A changed request under the same key, a second reversal or reversing an inverse returns 409. For a subsequent correction, target the replacement ID. Another owner's target returns 404.
