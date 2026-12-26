# Phase 6 shared events

## Private event setup

[ADR-021](architecture-decisions.md) limits visibility to the signed-in owner. A participant is a private event record. Adding one grants no access and sends no invitation.

All writes require the normal CSRF header and a UUID `Idempotency-Key`. HTTP 201 returns the created ID. An identical retry returns that same ID. Reusing a key for changed input within the same operation returns 409.

- `POST /api/events` creates an open event and its owner participant atomically. Supply `name` and `ownerName` as display names. Optional fields are `description` and `eventDate` (YYYY-MM-DD). The authenticated user determines ownership.
- `POST /api/events/{id}/participants` adds an external participant with a required `name` and optional `contactReference`. Use distinct keys for different people with the same name.
- `GET /api/events` lists the owner's events and ordered rosters. `GET /api/events/{id}` returns one event. Unknown and inaccessible events return 404 on detail reads and participant additions.

The owner occupies position zero. Concurrent additions serialize on the event row and receive distinct positions for stable tie-breaking during later allocations. A position does not determine whether a participant owes a share.

## Accounting boundary

These operations only change event metadata and command receipts. No money moves, no ledger accounts or journals are created, and no balances change. Expense posting is described below. Contributions and settlements remain separate Phase 6 milestones.

## Expense split preview

Send an authenticated POST to `/api/events/{id}/split-preview` with the usual CSRF token. This read-only calculation needs no idempotency key. Choose one or more distinct participants from the event. Only selected people share the expense.

```json
{
  "currency": "INR",
  "amount": "10.00",
  "method": "PERCENTAGE",
  "shares": [
    {"participantId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa", "value": "33.333"},
    {"participantId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb", "value": "66.667"}
  ]
}
```

| Method | What to supply for each share |
|---|---|
| EQUAL | Just the participant ID |
| CUSTOM | A nonnegative INR amount in `value`. The sum must equal the total exactly. |
| PERCENTAGE | A nonnegative decimal percentage in `value`. Percentages must sum to exactly 100. |

Amounts and percentages are decimal strings. INR accepts up to 15 integer digits and two fractional digits. The expense total must be positive. HTTP 200 returns currency, amount, method and an ordered list of allocations with participant ID and INR amount. In the example the two amounts are 3.33 and 6.67.

For equal and percentage splits, the server distributes whole paise first. Remaining paise go to the largest fractional remainders, with ties resolved by ascending roster position. A participant may receive zero when the expense has fewer paise than participants. Invalid inputs return 400 and inaccessible events return 404.

Previewing does not save an expense, create a debt or change the ledger. The posting workflow must recalculate from validated inputs before persisting allocations.

## Record a shared expense

POST to `/api/events/{event}/expenses` with a fresh idempotency key. The nested split uses the preview format. Replace the example IDs with participants from this event and an active owner account.

```json
{
  "payerId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
  "accountId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
  "effectiveDate": "2025-02-01",
  "description": "Dinner",
  "split": {
    "method": "EQUAL",
    "currency": "INR",
    "amount": "3000.00",
    "shares": [
      {"participantId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"},
      {"participantId": "cccccccc-cccc-4ccc-8ccc-cccccccccccc"}
    ]
  }
}
```

Include an account only when the owner paid. An optional top-level `categoryId` classifies a positive owner share. The payer need not have a share. The server recalculates all allocations and saves them with the expense, any journal and the command receipt in one transaction. An identical retry returns the same expense ID. A changed payload under that key returns 409.

| Who paid | Debit | Credit | Cash flow |
|---|---|---|---|
| Owner | Personal expense share plus the amount receivable from others | Full payment from the selected asset | Full external outflow |
| Guest, owner owes a share | Owner expense share | Event payable for that share | None |
| Guest, owner owes nothing | No journal | No journal | None |

Zero-value lines are omitted. GET the same path for expense history, including original allocations, the optional transaction ID and any reversal ID and reason. The owner transaction ID equals the expense ID when present. Cash flow includes `eventPayments` within gross outflow and `eventExpenseShare` within expenses. These fields are breakdowns and must not be added again. Account-filtered results exclude guest-paid expenses because they have no owner cash leg.

## Reverse a shared expense

POST to `/api/events/{event}/expenses/{expense}/reversals` with a fresh key and a body such as `{"reason":"Wrong bill"}`. The reversal cancels all shares together. The original allocations remain visible for audit and no longer contribute to obligations. A linked journal receives an exact inverse on the original effective date. A second reversal with a different key or a personal correction targeting the journal returns 409. Enter the corrected bill separately. This operation records a correction and moves no real money.

## Outstanding balances and who owes whom

GET `/api/events/{event}/balances` returns the owner's private event in INR. Missing or inaccessible events return 404. The read uses a consistent snapshot of the roster and unreversed expense allocations. It creates no financial transactions or settlement records.

- `totalExpenses` counts every active bill once, including guest-only bills.
- `participants` lists everyone in roster order, including people with no activity. Each row shows the participant ID, name, gross amount paid, allocated share, amount others owe them, amount they owe others and net balance. A positive net balance means the participant is owed money overall. A negative value means they owe money overall.
- `debts` groups positive shares by debtor and original payer, using participant IDs from the roster. A payer's own share creates no debt. Reversing an expense removes its shares from the calculation.

For example, if Sam owes Alex INR 700 and Alex owes Sam INR 300, Alex's net balance is INR 400. Both original directions remain visible for later settlement against specific obligations. A zero net balance alone does not mean every obligation has been settled.
