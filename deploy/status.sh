#!/usr/bin/env bash
# Quick health report:  bash /opt/wecare/deploy/status.sh
DEPLOY=/opt/wecare/deploy
docker compose -f "$DEPLOY/docker-compose.prod.yml" --env-file "$DEPLOY/.env" ps
echo; echo "Disk:"; df -h / | tail -1
echo; echo "Memory:"; free -h | head -2
echo; echo "Last backups:"; ls -lh /opt/wecare/backups | tail -3
echo; echo "Last app log lines:"
docker compose -f "$DEPLOY/docker-compose.prod.yml" --env-file "$DEPLOY/.env" logs --tail 15 app
