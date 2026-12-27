# Phase 9, part 1 — Statement staging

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

All rows remain PENDING_REVIEW. Identical-looking rows are preserved. Part 2 must handle overlapping files, existing transactions, transfer pairs, auditable review, reconciliation and retry-safe confirmation before any ledger effect.
