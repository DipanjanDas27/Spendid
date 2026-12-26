# Phase 6 shared events

## Private event setup

[ADR-021](architecture-decisions.md) limits visibility to the signed-in owner. A participant is a private event record. Adding one grants no access and sends no invitation.

All writes require the normal CSRF header and a UUID `Idempotency-Key`. HTTP 201 returns the created ID. An identical retry returns that same ID. Reusing a key for changed input within the same operation returns 409.

- `POST /api/events` creates an open event and its owner participant atomically. Supply `name` and `ownerName` as display names. Optional fields are `description` and `eventDate` (YYYY-MM-DD). The authenticated user determines ownership.
- `POST /api/events/{id}/participants` adds an external participant with a required `name` and optional `contactReference`. Use distinct keys for different people with the same name.
- `GET /api/events` lists the owner's events and ordered rosters. `GET /api/events/{id}` returns one event. Unknown and inaccessible events return 404 on detail reads and participant additions.

The owner occupies position zero. Concurrent additions serialize on the event row and receive distinct positions for stable tie-breaking during later allocations. A position does not determine whether a participant owes a share.

## Accounting boundary

These operations only change event metadata and command receipts. No money moves, no ledger accounts or journals are created, and no balances change. Expense posting, allocations, contributions, settlements and outstanding balances remain separate Phase 6 milestones.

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
