#!/bin/sh
# Runs inside the "backup" container: one database dump at start-up, then every night at 03:00
# (Cairo time). Files land in /opt/wecare/backups on the server. Old ones are deleted after KEEP_DAYS.
KEEP_DAYS="${KEEP_DAYS:-14}"

dump() {
  f="/backups/wecare-$(date +%Y-%m-%d_%H%M).dump"
  # The dump only counts once pg_restore can read its table of contents (catches a truncated file).
  if pg_dump -h db -U wecare -d wecare -Fc -f "$f.part" && pg_restore -l "$f.part" > /dev/null; then
    mv "$f.part" "$f"
    echo "$(date) backup OK: $f ($(du -h "$f" | cut -f1))"
  else
    rm -f "$f.part"
    echo "$(date) BACKUP FAILED"
  fi
  find /backups -name 'wecare-*.dump' -mtime +"$KEEP_DAYS" -delete
}

mkdir -p /backups
dump
while true; do
  now=$(date +%s)
  next=$(date -d "$(date +%Y-%m-%d) 03:00" +%s 2>/dev/null || echo $((now + 86400)))
  [ "$next" -le "$now" ] && next=$((next + 86400))
  sleep $((next - now))
  dump
done
