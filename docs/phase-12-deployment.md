# Phase 12 — Local release and future hosting

## Run the release on this computer

The release contains the React build and Spring backend in one JAR. It listens only on 127.0.0.1. Use [localhost](http://localhost:5173) so the Google callback matches. The separate Vite and Spring development commands still work when the release is stopped.

From the repository root, use JDK 25, Node 24, Docker Compose and the private root `.env` described in the [setup guide](../README.md). Register `http://localhost:5173/login/oauth2/code/google` for the local Google client. The release starts Flyway automatically. Back up existing data before launching a new version.

```sh
docker compose --env-file .env -f infra/docker-compose.yml up -d --wait
infra/backup-local.sh
(cd frontend && npm ci)
infra/build-release.sh
infra/run-local.sh
```

For an already built release, start the database and run `infra/run-local.sh`. Stop a foreground run with Ctrl+C. The initial installation uses a temporary user service. Stop it with `systemctl --user stop spendid-local`. To start in the background again use the following command from the project root.

```sh
systemd-run --user --collect --unit=spendid-local --working-directory="$PWD" "$PWD/infra/run-local.sh"
```

For [local AI](phase-11-assistant.md) start `OLLAMA_NO_CLOUD=1 ~/.local/bin/ollama serve` separately if the temporary Ollama service has stopped. Neither temporary service is configured to start at boot.

## Verify a deployment

Run `node frontend/tests/release.mjs` with Chrome installed. It checks the health response, page reloads, protected URLs, rejection of a request without a CSRF token and the Google redirect address. It never follows that redirect. Sign in with a test Google account to check consent, return to the dashboard and logout. When diagnosing startup use `journalctl --user -u spendid-local` privately. Keep tokens, cookies, personal details and request bodies out of shared logs.

## Backup and recovery

`infra/backup-local.sh` prints a private archive path outside the repository. It checks the archive contents list. The file contains sensitive data and is not encrypted by the script. Protect it with encrypted storage. Periodically confirm a full restore on a fresh database. Set `archive` to the printed path and choose an unused database name.

```sh
docker exec spendid-postgres sh -ec 'createdb -U "$POSTGRES_USER" spendid_recovery'
docker exec -i spendid-postgres sh -ec 'pg_restore --exit-on-error --single-transaction -U "$POSTGRES_USER" -d spendid_recovery' <"$archive"
POSTGRES_DB=spendid_recovery infra/run-local.sh
```

Stop the running app first to free port 5173. Check migration status, account and journal counts and expected balances on the copy. Preserve the original and archive until recovery is accepted. For a failed upgrade, stop writes, retain the failed database for diagnosis and pair the previous release with a restored pre-upgrade backup. Reconcile any writes since that backup before switching over. Never point an older release at an incompatible schema.

## Before hosting publicly

1. Choose a host and domain, decide who can sign in, and set an operating budget. Review open Google registration and AI usage limits. Keep AI off until the hosting environment and data handling are approved.
2. Use a separate database and fresh secrets from the host's secret manager. Separate migration rights from runtime access, restrict network access and rehearse migrations on a restored snapshot. Define encrypted backup retention and test recovery.
3. Run the JAR as an unprivileged service using profiles `google,release` behind a same-host HTTPS proxy. The local launcher fixes the callback to localhost. For hosting, launch the JAR directly. Set `GOOGLE_REDIRECT_URI` to the registered HTTPS origin plus `/login/oauth2/code/google`, `SERVER_SERVLET_SESSION_COOKIE_SECURE=true` and `SERVER_FORWARD_HEADERS_STRATEGY=framework` only behind a proxy that replaces client-supplied forwarding headers. Keep the backend port private.
4. Proxy the app, assets, API and sign-in paths on the same origin. Keep health monitoring private. Set upload limits, rate limits, timeouts and log redaction. Verify secure cookies, CSRF, ownership isolation, real Google sign-in, logout and rollback in staging.
5. Review dependency and image updates, monitor availability and failed backups, and assign an operator for alerts. Obtain approval before public cutover. No public endpoint or cloud resources were created in this phase.
