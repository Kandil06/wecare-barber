# Publish We Care on wecareworkshop.com

This puts the app on a Hetzner server at **https://wecareworkshop.com** with free HTTPS.
Everything on the server is already set up in the `deploy` folder. You only do the parts
that need your account, your card or your password. Plan about 45 minutes.

**Cost:** domain about 165 EGP the first year (then about 570 EGP/year). Server (CX23) about
€6/month with IPv4, plus 20% of that (about €1.20/month) for Hetzner backups (recommended).
Hetzner raised prices twice in 2026, so check the price shown before you click "Create & Buy now".
If CX23 can't be ordered, pick the cheapest shared x86 type with at least 4 GB RAM.

## What keeps it from going down

| Problem | What happens automatically |
|---|---|
| The app crashes | Docker starts it again within seconds |
| The app freezes but doesn't crash | A health check asks it every 30 seconds; after 3 failed answers it's restarted |
| The server reboots (updates, Hetzner maintenance) | Every part starts again by itself |
| Memory runs low | Java is capped at 60% of its share, and the server has 2 GB swap |
| Logs fill the disk | Logs are capped at 50 MB per part |
| HTTPS certificate expires | Caddy renews it by itself |
| Data loss or a bad change | A database backup every night at 03:00, kept for 14 days |
| Security holes | Ubuntu installs security updates every night; only ports 22, 80 and 443 are open |
| It's down and you don't know | UptimeRobot emails you within 5 minutes (step 7) |

---

## Step 1. Buy the domain (Spaceship) — done: wecareworkshop.com

1. Go to https://www.spaceship.com and search **wecareworkshop.com**.
2. Buy it for 1 year. Keep auto-renew **on**, so you never lose it.
3. Leave the DNS on Spaceship's default. You'll add two records in step 4.

## Step 2. Make an SSH key on your PC (once)

This is your login key for the server, safer than a password.

1. Open **PowerShell** and run:
   ```
   ssh-keygen -t ed25519
   ```
   Press Enter three times (default place, no passphrase is OK).
2. Show the public key and copy the whole line:
   ```
   type $env:USERPROFILE\.ssh\id_ed25519.pub
   ```

## Step 3. Create the Hetzner server

1. Sign up at https://console.hetzner.com (they may ask for ID or a small card check).
2. Make a new project, then **Add Server**:
   * **Location:** Falkenstein or Nuremberg (Germany), the closest to Egypt.
   * **Image:** Ubuntu 24.04
   * **Type:** Shared vCPU, x86, **CX23** (2 vCPU, 4 GB RAM)
   * **Networking:** keep Public IPv4 on
   * **SSH keys:** Add SSH key, paste the line from step 2
   * **Backups:** turn on (20% of the server price, about €1.20/month; a full copy of the server every day)
   * **Name:** wecare
3. Click **Create & Buy now**. After a few seconds you see the server's **IPv4 address**,
   for example `91.98.12.34`. Copy it; you need it next.

## Step 4. Point the domain to the server (Spaceship DNS)

You need the server IP from step 3 first.

In Spaceship: **wecareworkshop.com > Advanced DNS > DNS Records tab > Add record**. Add two records:

| Type | Host | Value | TTL |
|---|---|---|---|
| A | `@` | your server IP | 30 min (or default) |
| A | `www` | your server IP | 30 min (or default) |

Delete any other A record or "parking" record for `@` or `www` if Spaceship added one.
Don't use the **URL Redirect** tab. A redirect sends visitors away instead of to your server,
and it would block the HTTPS certificate. Leave the nameservers on **Spaceship nameservers**.
It usually works within 10 to 30 minutes. To check, run in PowerShell:
```
nslookup wecareworkshop.com
```
When it shows your server IP, go on.

## Step 5. Test the login to the server

In PowerShell:
```
ssh root@YOUR_SERVER_IP
```
Type `yes` the first time. You should see `root@wecare:~#`. Type `exit` to leave.

## Step 6. Publish

1. Make sure step 4 shows your IP (HTTPS needs the domain to point to the server first).
2. In the `wecare-barber` folder, double-click **`deploy\publish.bat`**.
3. Type the server IP when asked. It uploads the app and sets up the server.
4. The first time it asks three questions on the server:
   * **Your domain:** `wecareworkshop.com`
   * **Admin email:** the email you'll log in with as admin
   * **Admin password:** at least 12 characters, or press Enter and it makes one and shows it to you.
     Write it down.
5. Wait 5 to 10 minutes for the first build. At the end it says
   **Done. Open https://wecareworkshop.com**.

The database password and the login secret are made randomly and kept only on the server in
`/opt/wecare/deploy/.env`. They're never uploaded and never in git.
On your PC, your local admin password stays in `wecare-secrets.bat` (also not in git).

**Updating later:** after you change the code, double-click `deploy\publish.bat` again.
It remembers the IP, rebuilds and restarts. Your data stays.

## Step 7. Get an alert if it goes down (free)

1. Sign up at https://uptimerobot.com (free plan).
2. **New monitor > HTTP(s)**
   * URL: `https://wecareworkshop.com/api/config/app`
   * Interval: 5 minutes
   * Alert: your email (you can add Telegram too)
3. Save. If the site stops answering, you get an email.

## Step 8. Keep a copy of the backups on your PC

The server keeps 14 days of nightly backups. Once a week or so, double-click
**`deploy\download-backups.bat`**. It copies them to `Documents\wecare-backups`.
With Hetzner backups (step 3) too, you have three copies.

---

## Handy commands (on the server, after `ssh root@YOUR_SERVER_IP`)

| What | Command |
|---|---|
| Is everything OK? | `bash /opt/wecare/deploy/status.sh` |
| See the app's log | `docker logs --tail 100 wecare-app-1` |
| Restart the app | `docker restart wecare-app-1` |
| List backups | `bash /opt/wecare/deploy/restore-backup.sh` |
| Restore a backup (replaces all data) | `bash /opt/wecare/deploy/restore-backup.sh wecare-2026-11-05_0300.dump` |
| Change a setting (domain, admin) | `nano /opt/wecare/deploy/.env`, then run `deploy\publish.bat` again |

## If something goes wrong

* **The site doesn't open, or shows a certificate error:** the domain probably doesn't point to
  the server yet. Check `nslookup wecareworkshop.com`, wait, then run `docker restart wecare-caddy-1`.
* **publish.bat says "Upload failed":** check the IP, and that `ssh root@IP` works (step 5).
* **"The app hasn't reported healthy yet":** run `docker logs --tail 100 wecare-app-1` and send
  me the last lines.
* **Demo accounts for App Store / Play review:** set `SEED_DEMO_DATA=true` and a `DEMO_PASSWORD` in
  `.env`, run publish once, then set `SEED_DEMO_DATA` back to `false`. This creates
  `customer@wecare.app`, `barber@wecare.app` and `salon@wecare.app` with that password (no admin
  account in production). Give the reviewers `customer@wecare.app` and the password.

## Later

* The iOS and Android apps need the server address `https://wecareworkshop.com` set as their API
  URL before you build them for the stores.
* Real AdMob IDs and a payment provider (for example Paymob) go in `.env` when you have them.
* Hetzner is the chosen host. `railway.json` is kept only as a fallback: Railway costs more
  (metered RAM, roughly $10 to $20/month) and has no Caddy in front, so HTTPS headers and static
  caching from the `Caddyfile` don't apply there. If you ever use it, set `APP_JWT_SECRET` first,
  or the app refuses to start.


## Email login codes (Brevo)

After the password, every login asks for a 6-digit code that is emailed to the user (valid 10 minutes, 5 tries). A device ticked "trust this device" skips the code for 30 days. The app sends these emails through Brevo's SMTP server.

**Where the settings live:** on the server, in `/opt/wecare/deploy/.env`:
```
MAIL_HOST=smtp-relay.brevo.com
MAIL_PORT=587
MAIL_USERNAME=<the Login shown on Brevo's SMTP tab>
MAIL_PASSWORD=<your Brevo SMTP key>
MAIL_FROM=We Care <noreply@wecareworkshop.com>
```
Never put these in the chat or in a tracked file.

**SMTP key, not API key:** the app needs the SMTP key (Brevo, account name top right, SMTP & API, SMTP tab, Generate a new SMTP key). An API key (starts with `xkeysib-`) does not work here.

**Brevo domain records** (add them in Spaceship DNS; Brevo shows the exact values on Settings, Senders, Domains & Dedicated IPs):
- TXT on `@`: the Brevo code (`brevo-code:...`)
- CNAME `brevo1._domainkey` and CNAME `brevo2._domainkey` (DKIM)
- TXT `_dmarc`: `v=DMARC1; p=none; rua=mailto:rua@dmarc.brevo.com`

Keep the existing A records for `@` and `www`. The domain shows as "Authenticated" in Brevo when all four are found.

**If MAIL_HOST is empty, nobody can log in.** The server cannot send codes, so every login answers "try again later". Always fill in the MAIL_* lines before deploying.

**Emergency off switch:** if mail breaks and people are locked out, turn the codes off:
1. `ssh root@<server IP>`
2. Add `TWO_FACTOR_ENABLED=false` to `/opt/wecare/deploy/.env`
3. `cd /opt/wecare/deploy && docker compose -f docker-compose.prod.yml up -d app`

Remove the line (or set it to `true`) and run the same command again once mail works.

**Accounts that skip the code:** put their emails, comma-separated, in `TWO_FACTOR_EXEMPT_EMAILS` in `.env` (for example the demo logins for App Store / Play reviewers), then run the same `up -d app` command. Leave it empty otherwise.

Note: `TWO_FACTOR_ENABLED`, `TWO_FACTOR_VERIFY_SIGNUP` and the `MAIL_*` names are passed to the app by `docker-compose.prod.yml`. If `TWO_FACTOR_ENABLED` is not listed there, add `TWO_FACTOR_ENABLED: ${TWO_FACTOR_ENABLED:-true}` under the app's `environment:` before relying on the off switch.

### Email check at sign-up

New accounts also have to confirm their email: after the sign-up form, a 6-digit code is emailed (same limits as the login code: 10 minutes, 5 wrong tries then a 30 minute lock, a new email at most every 60 seconds, 5 emails per sign-up). The account is only created once the code is typed in, so nobody can register an address they don't own. Signing up again with the same email while a code is pending replaces the form details (so a typo can be corrected).

- It uses the same MAIL_* settings and only works while `TWO_FACTOR_ENABLED` is not `false`.
- **Turn only the sign-up check off:** add `TWO_FACTOR_VERIFY_SIGNUP=false` to `/opt/wecare/deploy/.env`, then `cd /opt/wecare/deploy && docker compose -f docker-compose.prod.yml up -d app`. Sign-up then creates the account straight away, as before.
- Emails in `TWO_FACTOR_EXEMPT_EMAILS` skip the sign-up code too.
- Old app versions that don't know the code screen can't finish sign-up while this is on (they get an answer without a token); release the new app build first or set `TWO_FACTOR_VERIFY_SIGNUP=false` until then.
- Endpoints: `POST /api/auth/register` (returns `twoFactorRequired` + `challengeId` instead of a token), `POST /api/auth/register/verify`, `POST /api/auth/register/resend`.
