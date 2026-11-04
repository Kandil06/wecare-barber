#!/usr/bin/env bash
# Runs ON THE SERVER (Ubuntu 24.04). publish.bat on your PC uploads the app and starts this.
# Safe to run again and again: the first time it sets the server up, after that it just
# rebuilds and restarts the app with the new code. Your data and passwords are kept.
set -euo pipefail

APP_DIR=/opt/wecare
DEPLOY="$APP_DIR/deploy"
ENV_FILE="$DEPLOY/.env"
cd "$APP_DIR"

# Files edited on Windows may have Windows line endings, which break shell scripts.
sed -i 's/\r$//' "$DEPLOY"/*.sh "$DEPLOY"/Caddyfile 2>/dev/null || true

say() { printf '\n\033[1;32m==> %s\033[0m\n' "$*"; }

# ---------- 1. One-time server setup ----------
if ! command -v docker >/dev/null 2>&1; then
  say "Installing Docker (first run only, takes 1-2 minutes)"
  apt-get update -qq
  apt-get install -y -qq ca-certificates curl ufw fail2ban unattended-upgrades openssl >/dev/null
  curl -fsSL https://get.docker.com | sh
  systemctl enable --now docker

  say "Firewall: only SSH (22), HTTP (80) and HTTPS (443) are open"
  ufw allow OpenSSH >/dev/null
  ufw allow 80/tcp >/dev/null
  ufw allow 443/tcp >/dev/null
  ufw allow 443/udp >/dev/null
  ufw --force enable

  say "Automatic security updates (with a restart at 04:00 when one is needed)"
  cat > /etc/apt/apt.conf.d/52wecare-upgrades <<'CONF'
APT::Periodic::Update-Package-Lists "1";
APT::Periodic::Unattended-Upgrade "1";
Unattended-Upgrade::Automatic-Reboot "true";
Unattended-Upgrade::Automatic-Reboot-Time "04:00";
CONF
  systemctl enable --now fail2ban >/dev/null 2>&1 || true
  timedatectl set-timezone Africa/Cairo || true
fi

if [ ! -f /swapfile ]; then
  say "Adding 2 GB swap so the server doesn't crash if memory runs low"
  fallocate -l 2G /swapfile && chmod 600 /swapfile && mkswap /swapfile >/dev/null && swapon /swapfile
  grep -q '^/swapfile' /etc/fstab || echo '/swapfile none swap sw 0 0' >> /etc/fstab
fi

# ---------- 2. Settings and passwords (asked once, kept in deploy/.env) ----------
if [ ! -f "$ENV_FILE" ]; then
  say "First-time settings"
  read -rp "Your domain (for example wecareworkshop.com, without www): " DOMAIN
  DOMAIN="${DOMAIN#http://}"; DOMAIN="${DOMAIN#https://}"; DOMAIN="${DOMAIN#www.}"; DOMAIN="${DOMAIN%%/*}"
  read -rp "Admin email (your login as platform admin): " ADMIN_EMAIL
  read -rsp "Admin password (12+ characters, or press Enter to generate one): " ADMIN_PASSWORD; echo
  GENERATED=""
  if [ -z "$ADMIN_PASSWORD" ]; then ADMIN_PASSWORD="$(openssl rand -base64 12 | tr -d '/+=')"; GENERATED=1; fi
  if [ ${#ADMIN_PASSWORD} -lt 12 ]; then echo "Password is shorter than 12 characters. Run again." >&2; exit 1; fi
  umask 077
  cat > "$ENV_FILE" <<CONF
DOMAIN=$DOMAIN
DATABASE_PASSWORD=$(openssl rand -hex 24)
APP_JWT_SECRET=$(openssl rand -hex 48)
ADMIN_EMAIL=$ADMIN_EMAIL
ADMIN_PASSWORD=$ADMIN_PASSWORD
SEED_DEMO_DATA=false
BACKUP_KEEP_DAYS=14
CONF
  chmod 600 "$ENV_FILE"
  if [ -n "$GENERATED" ]; then
    printf '\n\033[1;33mYour admin password is: %s\nWrite it down now. You can change it later in the app (Account > Change password).\033[0m\n' "$ADMIN_PASSWORD"
  fi
fi

mkdir -p "$APP_DIR/backups"

# ---------- 3. Build and start ----------
say "Building and starting We Care (the first build takes 3-6 minutes)"
docker compose -f "$DEPLOY/docker-compose.prod.yml" --env-file "$ENV_FILE" up -d --build --remove-orphans
docker image prune -f >/dev/null 2>&1 || true

say "Waiting for the app to answer"
for i in $(seq 1 60); do
  status="$(docker inspect -f '{{.State.Health.Status}}' wecare-app-1 2>/dev/null || echo starting)"
  [ "$status" = "healthy" ] && break
  sleep 5
done

DOMAIN="$(grep '^DOMAIN=' "$ENV_FILE" | cut -d= -f2)"
docker compose -f "$DEPLOY/docker-compose.prod.yml" --env-file "$ENV_FILE" ps
if [ "${status:-}" = "healthy" ]; then
  say "Done. Open https://$DOMAIN  (the HTTPS certificate can take a minute the first time)"
else
  echo
  echo "The app hasn't reported healthy yet. See what it says with:"
  echo "  docker compose -f $DEPLOY/docker-compose.prod.yml logs --tail 100 app"
fi
