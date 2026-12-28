# Spendid cloud deployment

The hosted app uses two independent builds from the same Git commit. Only the frontend runs on Vercel. Only Spring runs on Render. Neon stores cloud records. Groq runs the hosted AI model. The local release and its database are independent.

## First deployment

1. Push the deployment commit to GitHub. Create a new Neon project on the free plan near the Render service. Select a direct PostgreSQL endpoint for the single backend instance. Keep credentials private. Flyway needs permission to create the schema objects on first start.
2. Reserve a Vercel project and its stable production domain. Set the project root to `frontend`. Use Node 24. The deployment requires `RENDER_ORIGIN` before building.
3. Register `https://<production-domain>/login/oauth2/code/google` in a Google web OAuth client. Keep the local callback if sharing a client. Use the production domain for login, not a preview URL.
4. Use the repository's `render.yaml` Blueprint with a free web service. Set the values below in Render's private environment settings. For a manual service use root `backend`, Dockerfile `./Dockerfile`, health path `/actuator/health` and `SPENDID_AI_PROVIDER=GROQ`.
5. In Vercel set `RENDER_ORIGIN` to the actual Render HTTPS origin such as `https://spendid-api.onrender.com` without a trailing slash. Build with `npm run build` and publish `dist`. Redeploy after changes to this setting. Do not put any secrets in Vercel.
6. Check the Render health response and Vercel sign-in screen, then verify Google sign-in and logout, a direct report reload, a synthetic transaction and its AI preview. Verify an anonymous request to `/api/accounts` returns 401. Confirm that the preview names `api.groq.com`. Test a category choice and monthly highlight before using personal data.

## Private Render settings

| Setting | Value |
| --- | --- |
| POSTGRES_HOST | Direct Neon hostname only |
| POSTGRES_DB | Neon database name |
| POSTGRES_USER | Neon role |
| POSTGRES_PASSWORD | Neon role password |
| FRONTEND_HOST | Vercel production hostname without scheme or path |
| GOOGLE_CLIENT_ID and GOOGLE_CLIENT_SECRET | Web OAuth client credentials |
| SPENDID_JWT_KEY | Fresh production signing secret generated privately with `openssl rand -base64 32` |
| GROQ_API_KEY | Dedicated key from [Groq Console](https://console.groq.com/keys) |

The cloud uses Groq's hosted GPT-OSS 20B. The free allowance is shared by signed-in users. A missing key disables assistance. A failed request never falls back to another provider. Review [Groq data handling](https://console.groq.com/docs/your-data) and [limits](https://console.groq.com/docs/rate-limits) before enabling the key. Render's free service may need time to wake up. Keep one backend instance because the temporary Google sign-in session lives in that instance.

Before wider use, verify backup retention, recovery, per-user usage controls and provider limits. Never upload the local database dump or root environment file as part of the build.
