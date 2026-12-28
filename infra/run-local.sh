#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
test -f .env || { echo 'Missing root .env' >&2; exit 1; }
exec java -jar .release/spendid.jar --spring.profiles.active=google,release \
  --server.address=127.0.0.1 --server.port=5173 \
  --spring.security.oauth2.client.registration.google.redirect-uri=http://localhost:5173/login/oauth2/code/google
