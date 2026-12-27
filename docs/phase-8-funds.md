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
