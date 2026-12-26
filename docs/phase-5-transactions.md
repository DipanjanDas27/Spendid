# Phase 5 manual income and expenses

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
