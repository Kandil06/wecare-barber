#!/usr/bin/env bash
# Puts a backup back into the database. Everything currently in the database is REPLACED.
#   bash /opt/wecare/deploy/restore-backup.sh                         -> lists the backups
#   bash /opt/wecare/deploy/restore-backup.sh wecare-2026-11-05_0300.dump
set -euo pipefail
DEPLOY=/opt/wecare/deploy
COMPOSE=(docker compose -f "$DEPLOY/docker-compose.prod.yml" --env-file "$DEPLOY/.env")

if [ $# -eq 0 ]; then
  echo "Backups (newest last):"; ls -1 /opt/wecare/backups/ | grep '\.dump$' || echo "  none yet"
  echo; echo "Run again with one of the file names to restore it."; exit 0
fi
FILE="/opt/wecare/backups/$(basename "$1")"
[ -f "$FILE" ] || { echo "Not found: $FILE" >&2; exit 1; }

read -rp "This REPLACES all current data with $(basename "$FILE"). Type YES to continue: " ok
[ "$ok" = "YES" ] || { echo "Cancelled."; exit 1; }

"${COMPOSE[@]}" exec -T db pg_restore -l < "$FILE" > /dev/null || { echo "That backup file is damaged; nothing was changed." >&2; exit 1; }

"${COMPOSE[@]}" stop app
# Keep a copy of the data as it is right now, in case the wrong file was picked.
SAFETY="/opt/wecare/backups/before-restore-$(date +%Y-%m-%d_%H%M%S).dump"
"${COMPOSE[@]}" exec -T db pg_dump -U wecare -d wecare -Fc > "$SAFETY"
echo "Current data saved to $SAFETY"
"${COMPOSE[@]}" exec -T db pg_restore -U wecare -d wecare --clean --if-exists --no-owner < "$FILE"
"${COMPOSE[@]}" start app
echo "Restored. The app is starting again."
