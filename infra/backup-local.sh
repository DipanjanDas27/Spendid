#!/usr/bin/env bash
set -euo pipefail
umask 077
directory="${XDG_DATA_HOME:-$HOME/.local/share}/spendid/backups"
mkdir -p "$directory"
tmp=$(mktemp "$directory/spendid-$(date +%Y%m%d-%H%M%S)-XXXXXX")
trap 'rm -f "$tmp"' EXIT
docker exec spendid-postgres sh -ec 'pg_dump -Fc -U "$POSTGRES_USER" "$POSTGRES_DB"' >"$tmp"
docker exec -i spendid-postgres pg_restore --list <"$tmp" >/dev/null
mv "$tmp" "$tmp.dump"
printf '%s\n' "$tmp.dump"
