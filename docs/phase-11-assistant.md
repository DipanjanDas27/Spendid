# Phase 11 · Optional AI assistance

## Try it locally

1. Set `SPENDID_AI_KEY` privately in the ignored root `.env` file and restart the backend. Leave it empty to turn AI off. Never put this key in a frontend setting. Calls can incur charges.
2. Add a few expense categories. Start a single-category expense with a description such as “Lunch”. Select **Preview AI category suggestion**. Check the description and category names, especially for personal details in imported descriptions. Cancel or choose **Send to AI**. **Use** fills the category field. Saving or confirming remains a separate step.
3. On the dashboard or monthly report, choose **Preview AI insight**. Check the two months of INR totals and the destination before sending. The model selects one comparison. Spendid computes its change using exact decimal values. Partial months can appear lower than completed months.

## Operator notes

OpenAI is the default. To switch, replace the key, `SPENDID_AI_MODEL` and `SPENDID_AI_URL` together, then restart. Use a trusted HTTPS Chat Completions endpoint supporting bearer authentication, system and user messages, store=false, reasoning_effort=none and max_completion_tokens. Plain HTTP is allowed only on 127.0.0.1 for local testing. Check provider retention and billing before enabling access. Every signed-in user can request assistance using this backend key. The client limits concurrent calls to four per process. Set usage controls before public deployment.

Both authenticated POST routes under `/api/assistant` accept a preview request followed by the same request with the returned preview in `approved`. The server rechecks the destination, model and data. A mismatch returns 409. The category route accepts a description up to 500 characters and an income or expense kind. Only the description and up to 100 active category names for that kind are shared. The insights route accepts a month (YYYY-MM) and shares only monthly comparisons. No files, IDs, or other transaction fields are added.

The model receives fixed instructions and the reviewed data. Only a valid list position or zero for no suggestion is accepted. Provider errors and invalid responses yield no recommendation. No provider text is displayed. No database writes, new financial rules or schema changes are needed. See ADR-027.
