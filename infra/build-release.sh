#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
(cd frontend && npm run build)
test -s frontend/dist/index.html
(cd backend && ./mvnw -Prelease -DskipTests clean package)
install -d -m 700 .release
install -m 600 backend/target/release/spendid-backend-*.jar .release/spendid.jar.new
mv .release/spendid.jar.new .release/spendid.jar
