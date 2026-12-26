# Accounts and catalog API

Use the authenticated owner's access cookie. Send the CSRF header and a fresh UUID in `Idempotency-Key` with each new write. Retry the same request with the same key. POST returns 201 and PUT returns 200, both with `{"id":"<uuid>"}`. A replay returns the original ID. Reusing a key for a different payload within the same owner and operation returns 409.

| Collection (GET) | Create (POST to collection) | Update (PUT to collection/{id}) |
|---|---|---|
| `/api/accounts` | name, kind, openedOn, currency, openingBalance | name, active |
| `/api/categories` | name, kind, optional parentId | name, active |
| `/api/payees` | name, optional type | name, active, optional type |

## Opening an account

```json
{
  "name": "Wallet",
  "kind": "CASH",
  "openedOn": "2026-01-01",
  "currency": "INR",
  "openingBalance": "750.50"
}
```

Use BANK or CASH and a date through today in the owner's timezone. Supply a nonnegative decimal string with up to 15 integer digits and two fractional digits. Extra precision is rejected.

An opening records existing money. A positive amount creates one OPENING transaction debiting the asset and crediting opening equity without affecting income or expenses. Zero creates no journal entry. The account, chart provisioning, posting and retry receipt commit together. Metadata edits cannot change opening history. Corrections belong to the Phase 5 reversal workflow.

GET `/api/accounts/{id}` returns one account with a decimal-string balance and a negativeBalance flag. The collection returns accounts, currency and totalBalance from one ledger snapshot. Inactive accounts remain in the total so archiving cannot make money disappear.

## Categories and payees

Category kind is INCOME or EXPENSE. A parent must be active, have the same owner and match the category kind. Set active to false to archive a record. Catalog changes never post cash.
