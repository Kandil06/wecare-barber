# Publish We Care on wecarebarber.com

This puts the app on a Hetzner server at **https://wecarebarber.com** with free HTTPS.
Everything on the server is already set up in the `deploy` folder. You only do the parts
that need your account, your card or your password. Plan about 45 minutes.

**Cost:** domain about 165 EGP the first year (then about 570 EGP/year), server about 380 EGP/month,
plus about 75 EGP/month if you turn on Hetzner backups (recommended).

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

## Step 1. Buy the domain (Spaceship)

1. Go to https://www.spaceship.com and search **wecarebarber.com**.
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
   * **Backups:** turn on (about 75 EGP/month; a full copy of the server every day)
   * **Name:** wecare
3. Click **Create & Buy now**. After a few seconds you see the server's **IPv4 address**,
   for example `91.98.12.34`. Copy it; you need it next.

## Step 4. Point the domain to the server (Spaceship DNS)

In Spaceship: **Domains > wecarebarber.com > DNS > Add record**. Add two records:

| Type | Host | Value | TTL |
|---|---|---|---|
| A | `@` | your server IP | 30 min (or default) |
| A | `www` | your server IP | 30 min (or default) |

Delete any other A record or "parking" record for `@` or `www` if Spaceship added one.
It usually works within 10 to 30 minutes. To check, run in PowerShell:
```
nslookup wecarebarber.com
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
   * **Your domain:** `wecarebarber.com`
   * **Admin email:** the email you'll log in with as admin
   * **Admin password:** at least 12 characters, or press Enter and it makes one and shows it to you.
     Write it down.
5. Wait 5 to 10 minutes for the first build. At the end it says
   **Done. Open https://wecarebarber.com**.

The database password and the login secret are made randomly and kept only on the server in
`/opt/wecare/deploy/.env`. They're never uploaded and never in git.
On your PC, your local admin password stays in `wecare-secrets.bat` (also not in git).

**Updating later:** after you change the code, double-click `deploy\publish.bat` again.
It remembers the IP, rebuilds and restarts. Your data stays.

## Step 7. Get an alert if it goes down (free)

1. Sign up at https://uptimerobot.com (free plan).
2. **New monitor > HTTP(s)**
   * URL: `https://wecarebarber.com/api/config/app`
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
  the server yet. Check `nslookup wecarebarber.com`, wait, then run `docker restart wecare-caddy-1`.
* **publish.bat says "Upload failed":** check the IP, and that `ssh root@IP` works (step 5).
* **"The app hasn't reported healthy yet":** run `docker logs --tail 100 wecare-app-1` and send
  me the last lines.
* **Demo accounts for App Store / Play review:** set `SEED_DEMO_DATA=true` and a `DEMO_PASSWORD` in
  `.env`, run publish once, then set `SEED_DEMO_DATA` back to `false`. This creates
  `customer@wecare.app`, `barber@wecare.app` and `salon@wecare.app` with that password (no admin
  account in production). Give the reviewers `customer@wecare.app` and the password.

## Later

* The iOS and Android apps need the server address `https://wecarebarber.com` set as their API
  URL before you build them for the stores.
* Real AdMob IDs and a payment provider (for example Paymob) go in `.env` when you have them.
* An easier but more expensive option is Railway (about 450 to 650 EGP/month). The project
  already has `railway.json` for it.
