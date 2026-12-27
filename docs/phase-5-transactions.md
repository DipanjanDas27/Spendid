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

## Full and partial merchant refunds

POST to `/api/refunds` with the same CSRF and idempotency headers. Each request confirms one actual receipt. Supply the original expense ID, receiving bank or cash account, receipt date and exact split amounts. For example, a merchant returning INR 200 against groceries could be recorded as follows.

```json
{
  "expenseId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
  "accountId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
  "effectiveDate": "2025-02-01",
  "currency": "INR",
  "amount": "200.00",
  "splits": [
    {"categoryId": "cccccccc-cccc-4ccc-8ccc-cccccccccccc", "amount": "200.00"}
  ]
}
```

Use the full outstanding category amounts for a complete refund. For partial receipts specify exactly which categories were refunded. Omit categoryId for originally uncategorized amounts. The original payee is retained. Archived categories remain eligible. The receipt cannot predate the purchase or the receiving account. Each refund debits the receiving asset and credits General Expense on the receipt date. This reduces net expenses without adding income.

The expense lock serializes competing refunds and corrections. PostgreSQL validates the owner, source, date, journal and remaining amount per category at commit. HTTP 201 returns the refund ID. Reuse the key to retry the same receipt. An exhausted category or reversed original returns 409.

Use the corrections endpoint with REVERSE to undo an incorrect refund record, or REPLACE with a complete `refund` body to correct one. Before correcting a purchase, reverse all active refund records, correct the expense, then re-enter valid refunds against its replacement using fresh keys. Reversing a record corrects the ledger only. It never initiates a payment.

## History and cash flow

All reads use the authenticated owner. Both list endpoints accept optional inclusive `from` and `to` effective dates (YYYY-MM-DD) and an optional `accountId`, including archived accounts. Omit dates for all posted history. Invalid ranges return 400. Unknown or inaccessible accounts return 404.

- `GET /api/transactions?limit=50&offset=0` returns `items` and `hasMore`. Limit is 1–100 and offset starts at zero. Optional exact filters include `kind`, `categoryId` and `payeeId`. Newest effective dates come first, then newest recording times, then UUID. Each matching transaction includes its full journal, even when only one line matched. Page boundaries can shift if new transactions are posted between requests.
- `GET /api/transactions/{id}` returns one history item or 404. History retains openings, original transactions, refunds, reversals and replacements. The amount is the total of one side of the journal. Account IDs and category IDs on the lines identify the affected assets and splits. The links `refundOf`, `reversalOf`, `reversedBy`, `replaces` and `replacedBy` trace changes without editing history.
- `GET /api/cash-flow?from=2025-01-01&to=2025-01-31` reports INR decimal strings. The query counts asset legs once, excluding openings and both members of each canceled pair. Replacements count on their own effective dates.

| Field | Current Phase 5 meaning |
|---|---|
| income | External income received |
| refunds | Merchant refunds received during the period |
| inflow | Income plus refunds and event collections |
| outflow | Gross personal and owner-paid event payments plus contributions |
| expenses | Personal expense debits including owner event shares, less refunds |
| netCashFlow | External inflow less external outflow |
| transfersIn, transfersOut | Separate internal movements. Consolidated totals match. For one account add incoming transfers and subtract outgoing transfers from net cash flow to obtain movement excluding openings. |

See [shared expenses](phase-6-shared-events.md) for eventPayments and eventExpenseShare. Settlement contributions and collections affect cash only. See [loan movements](phase-7-loans.md) for loan principal cash flows and interest classification. Their cash movements and income or expense effects can differ.
