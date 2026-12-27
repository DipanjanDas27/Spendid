# Phase 8 virtual funds and budgets

## Virtual funds

Use authenticated requests with CSRF protection and a fresh UUID Idempotency-Key per mutation. Identical retries return the original ID. Changed input with the same operation key returns 409.

- POST `/api/funds` with `{"name":"Emergency","currency":"INR","target":"10000.00"}`. A target is optional and may be exceeded.
- GET `/api/funds` shows the posted bank and cash pool, total allocated, available unallocated cash, shortfall and each fund's allocation, target and amount remaining to target.
- POST `/api/funds/movements` to allocate unallocated money, release it or move it between funds. Use ALLOCATE or RELEASE without destinationId. For REALLOCATE supply a different destination as shown below.
- GET `/api/funds/movements` returns the audit history. A reallocation has two legs sharing one operation ID. The movement date is today in the owner's time zone.

```json
{
  "action": "REALLOCATE",
  "fundId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
  "destinationId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
  "currency": "INR",
  "amount": "250.00",
  "notes": "Move part of the travel allocation to emergency savings"
}
```

All amounts are positive INR decimal strings. No fund action posts cash, income or expense. Insufficient money returns 409. Real spending may reduce pooled cash below allocations. The shortfall is the excess of allocations over posted cash. A release reduces allocations. Moving money between funds preserves the total and cannot by itself clear a shortfall.

## Monthly category budgets

PUT `/api/budgets/2026-12/{categoryId}` with `{"currency":"INR","amount":"1000.00"}` to set a limit on an active expense category. Supply a fresh idempotency key for each change. The response identifies the revision. Replaying an older key returns the original revision ID without changing the current limit.

GET `/api/budgets?month=2026-12` for the selected month or omit month for the current owner-local month. Each limit applies only to its calendar month. A parent includes spending in descendant categories. Read overlapping limits separately. Summing them would count some expenses more than once.

Each row shows limit, net spent, remaining, overBudget and the highest current alert. The API returns NONE below 80%, AT_80_PERCENT from 80% up to 100%, and AT_100_PERCENT at or above 100%. Comparisons are exact, without rounding a displayed percentage. These are live API alerts, with no external notifications. Expenses remain recordable at every threshold.

Only classified personal expense postings count. A shared bill contributes the owner's categorized share. Refunds reduce usage in the month received. For instance, an INR 10 refund in a month with no other spending shows spent of -10.00 and remaining of 60.00 on a 50.00 budget. This does not create cash or increase any later month's limit. Archived categories retain history. Corrections restate the original period.
