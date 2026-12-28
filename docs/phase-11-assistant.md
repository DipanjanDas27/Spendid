# Phase 11 · Optional AI assistance

## Try it locally

1. Install [Ollama](https://ollama.com/download) on the backend computer. Start it with `OLLAMA_NO_CLOUD=1 ollama serve` on loopback if it isn't already running. In another terminal run `ollama pull qwen3:4b` once. No OpenAI key is needed. Spendid defaults to `SPENDID_AI_PROVIDER=OLLAMA` and `SPENDID_OLLAMA_MODEL=qwen3:4b`. The first suggestion may take longer while the model loads.
2. Add a few expense categories. Start a single-category expense with a description such as “Lunch”. Select **Preview AI category suggestion**. Check the description and category names, especially for personal details in imported descriptions. Cancel or choose **Send to AI**. **Use** fills the category field. Saving or confirming remains a separate step.
3. On the dashboard or monthly report, choose **Preview AI insight**. Check the INR totals that changed between the two months and the destination before sending. If no figures changed, Spendid skips the AI call. Otherwise the model selects one comparison. Spendid computes its change using exact decimal values. Partial months can appear lower than completed months.

## Operator notes

Ollama uses the native chat endpoint at `http://127.0.0.1:11434/api/chat` on the backend computer. Keep Ollama in local-only mode and use downloaded models. The local request omits authorization headers. If Ollama is unavailable, the request fails without contacting another provider. For an offline check, run `ollama list` and confirm the selected model is installed.

To disable AI, set `SPENDID_AI_PROVIDER=OFF`. To use OpenAI later, set `SPENDID_AI_PROVIDER=OPENAI` and supply `SPENDID_AI_KEY` privately in the ignored root `.env`. Restart the backend after changing settings. The external model and endpoint remain configurable with `SPENDID_AI_MODEL` and `SPENDID_AI_URL`. Review retention and billing before enabling external access. Every signed-in user can request assistance using this backend key. The client limits concurrent calls to four per process. Set usage controls before public deployment.

## Focused browser check

With Ollama, Qwen3 4B, Chrome, Docker and project dependencies available, run `(cd frontend && npm run build)` followed by `(cd backend && ./mvnw -Dspendid.ollama=true -Dtest=OllamaBrowserTests test)`. This uses an authenticated test session and disposable database. It checks cancellation, category choice, explicit save and the dashboard highlight. Google consent is outside this check.

Both authenticated POST routes under `/api/assistant` accept a preview request followed by the same request with the returned preview in `approved`. The server rechecks the destination, model and data. A mismatch returns 409. The category route accepts a description up to 500 characters and an income or expense kind. Only the description and up to 100 active category names for that kind are shared. The insights route accepts a month (YYYY-MM) and shares only monthly comparisons. No files, IDs, or other transaction fields are added.

The model receives fixed instructions and the reviewed data. Only a valid list position or zero for no suggestion is accepted. Provider errors and invalid responses yield no recommendation. No provider text is displayed. No database writes, new financial rules or schema changes are needed. See ADR-027.
