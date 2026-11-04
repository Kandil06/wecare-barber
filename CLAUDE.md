# We Care – Barber Workshop

Spring Boot 3.5 API + web app (`src/`), Capacitor iOS/Android wrapper (`mobile/`). See README.md and mobile/STORE-SUBMISSION.md.

## Market: Egypt
- Defaults are EGP, Cairo, `Africa/Cairo`, `+20`, Arabic/English UI. They live in `app.region` in `src/main/resources/application.yml`; read them from there, never hardcode.
- Never assume Saudi (SAR, Riyadh) or any other market. If a new feature needs a locale decision the config doesn't cover, ask.

## Before starting work
- Before building, installing or deploying, list your assumptions (country, currency, language, payment methods, exactly what you'll install) and confirm them with me first.
- Before Android, GitHub or Railway work, check the prerequisites and tell me up front about anything that's missing, before writing code:
  - Android: `ANDROID_HOME` / Android SDK (not installed on this PC as of 2026-11-04).
  - GitHub: the `gh` CLI (not installed as of 2026-11-04) and that the remote repo exists (`git remote -v`, `git ls-remote`).
  - Railway: `railway whoami`.
- I have to run interactive logins myself (`gh auth login`, `railway login`, browser sign-ins, `claude --resume`). Give me the exact command and don't try to run it yourself.

## Environment
- Windows 11. Use PowerShell or Git Bash; `mvnw.cmd` / `./mvnw`.
- Java 25+. Docker Desktop runs PostgreSQL: `docker compose up -d db` → localhost:**5433**, db/user/password `wecare`. Port 5432 is a separate Windows install, not this app's database.
- DB settings come from env vars `DATABASE_URL`, `DATABASE_USER`, `DATABASE_PASSWORD` (they default to the Docker database). If the DB connection fails, check that the Docker container is up (`docker compose ps`) before touching passwords.
- If Docker isn't available, use the in-memory profile: `-Dspring-boot.run.profiles=h2`.

## Secrets
- Local secrets go in `wecare-secrets.bat` (gitignored; template: `wecare-secrets.example.bat`). Production secrets go in server env vars (`ADMIN_EMAIL`, `ADMIN_PASSWORD`, `APP_JWT_SECRET`, `DATABASE_*`).
- Never write real passwords, keystores or API keys into tracked files. Check `git diff --cached` for secrets before every commit.

## Testing and shipping
- After backend changes, run `./mvnw test` (it uses H2, no Docker needed). All tests must pass before committing or pushing.
- At the end of a multi-step session, update `NEXT_STEPS.md` with what's done, what's pending, the manual steps I need to do, and the exact commands to continue.
