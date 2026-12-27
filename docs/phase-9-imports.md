# Phase 9 — Statement staging and review

Send an authenticated multipart POST to `/api/imports?accountId=<uuid>` with CSRF token, UUID Idempotency-Key, a `file` part and an application/json `mapping` part. Example mapping for a statement with separate debit and credit columns

```json
{
  "date": "Posted",
  "description": "Narration",
  "dateFormat": "DAY_FIRST",
  "debit": "Withdrawal",
  "credit": "Deposit",
  "reference": "Reference",
  "headerRow": 1
}
```

- Column names are case-sensitive after trimming and must identify distinct, unambiguous columns. Optional columns are reference, sourceId and currency. Omitted currency uses INR. A different currency is flagged.
- UTF-8 CSV accepts a BOM and quoted multiline records. Set delimiter to COMMA (default), SEMICOLON or TAB. Row numbers start at one and count logical records. For XLSX specify sheet by name when there are multiple sheets. Use worksheet row numbers. The header defaults to row one.
- Use ISO (yyyy-MM-dd), DAY_FIRST or MONTH_FIRST with four-digit years and slash or dash separators for the latter two. Numeric Excel dates use the workbook calendar and discard time of day.
- Enter one positive amount with up to 15 whole digits and two decimal places. Use blank or zero for the other side. No grouping separators or currency symbols. Invalid values stay visible for review. Formulas are flagged and never evaluated.
- Limits per upload are 1 MiB, 10,000 rows including headers, 128 columns, 200,000 cells and four million characters. XLSX archives may contain up to 256 entries and 12 MiB expanded. Legacy XLS and macros are unsupported.

A successful request returns HTTP 201 with the batch id. Repeating the same bytes, account and mapping returns that id even after renaming the file or changing the retry key. Conflicting mappings return 409. A workbook contributes one selected sheet per account and fingerprint.

GET `/api/imports` lists the owner's batches. GET `/api/imports/{id}?offset=0&limit=50` returns the mapping, headers, counts, ordered raw and normalized rows, issues and hasMore. Limit ranges from 1 to 100. Raw data covers nonblank records after the header. The original file, preamble and other sheets are discarded.

## Review and confirmation

Rows start PENDING_REVIEW. GET `/api/imports/rows/{id}` returns version, evidence and chronological history. Statement candidates include equal bank IDs or references within the account, equal amounts in the same direction within three calendar days and possible opposite transfer sides in other accounts within three days. Ledger suggestions match the account and signed amount within three days. Openings, reversals and reversed transactions are excluded.

POST to the same row URL with CSRF, a fresh UUID Idempotency-Key and the version from GET. For example

```json
{"action":"EXPENSE","version":"<version>","reviewedMatches":true,"reason":"Distinct lunch receipts checked"}
```

- Every decision needs a reason. Replay the same key and body to recover the review id. Refresh on stale evidence. GET the row for its transactionId. Originals and decision history are immutable.
- EDIT requires a complete correction object with date (ISO), description, amount (positive decimal string), direction (DEBIT or CREDIT), currency (INR), and any sourceId and reference to retain. Check against the original and preserve the bank ID unless correcting it. Review again before posting. IGNORE excludes a row from reconciliation without posting.
- LINK supplies transactionId. Match the exact asset, direction and amount. A reason can explain a date difference even outside the suggestion window. No second posting occurs. The same account and bank sourceId must always resolve to one transaction. Correct a mistaken identifier before posting. Identifiers over 512 characters require review.
- INCOME and EXPENSE accept optional categoryId and payeeId. TRANSFER requires otherAccountId. Direction determines the account side. Create a transfer once and LINK its other statement side. Use domain workflows for loans, events, refunds or complex splits and LINK the result.
- New postings with candidates require reviewedMatches set to true. A shared amount and date do not establish identity. Successful posting commits the journal, row decision, identifier and receipt together. LINK, IGNORE and new postings are terminal.

GET `/api/imports/reconciliation?accountId=<uuid>&from=2025-02-01&to=2025-02-28` compares signed INR activity across batches for an inclusive period. Difference equals statement net less active ledger net. Pending valid rows count provisionally. Multiple links to the same movement count once. Ignored and flagged rows do not contribute. Inspect unresolvedRows, undatedRows (account-wide) and unmatchedLedger even when the difference is zero. Links crossing period boundaries or subsequently reversed movements can leave differences. This compares movements and does not certify a closing balance.
