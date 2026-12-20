# Next steps – We Care

Last updated: 2026-12-20

## Barber appointments: all upcoming by default, filter by day (2026-12-20): DEPLOYED
- My shop > Appointments: filters Upcoming (default, a year ahead) / Past (last year, newest first) / All, a Day
  picker and a Status filter, with a count; grouped under a heading per day. Web only, no server change.
- Checked in a browser at phone size with the demo data. Index.html version tag bumped to `?v=2026-12-20`.
- Deployed 2026-12-20 (commit `ba079e3`; tests: 130, 0 failures). Live files match the commit, no errors in the app log.
  Not tried live with a barber login. The phone apps need `npm run sync` in `mobile/` and a new build to get it.
  - Database backup: `/opt/wecare/backups/wecare-before-appointment-filters-2026-12-20.dump` (the nightly job deletes
    `wecare-*.dump` files older than about 14 days, this one included).
  - Previous version, if you need to go back:
    ```
    ssh root@2.31.136.164 "docker tag wecare-app:before-appointment-filters wecare-app:latest && cd /opt/wecare && docker compose -f deploy/docker-compose.prod.yml --env-file deploy/.env up -d --no-build app"
    ```

## Phones kept old app code for up to an hour (2026-12-05): DEPLOYED 2026-12-20
- Caddy lets browsers keep .js/.css for an hour, so right after a deploy phones could still run the old page
  (Omar's iPhone didn't show the new map). `index.html` now loads `app.js`, `i18n.js` and `app.css` with
  `?v=2026-12-05`. **On every release that changes these files, change that date in index.html** so phones fetch
  the new files at once.

## Barber sign-up map to choose the shop's spot (2026-12-05): DEPLOYED
- Under the address boxes there is now an OpenStreetMap map: tap to drop the pin, drag it to adjust. "Use my current
  location" moves the pin too. Each new pin fills the city/area/street boxes; a box the barber typed in is never changed.
- Map library: Leaflet 1.9.4, kept in `src/main/resources/static/vendor/leaflet/` (BSD licence, no outside scripts).
  Tiles come from tile.openstreetmap.org (free for light use, credit shown on the map); the CSP `img-src` allows it.
  If the site gets busy, switch to a paid tile provider. If the map can't load, the form still works without it.
- Tests: 130, 0 failures. Checked in a browser at phone size in Arabic and English (tiles not visible in the test
  sandbox, which can't reach OpenStreetMap; check the live site on a phone).
- Phone app gets it only after `npm run sync` in `mobile/` and a new build.

## Barber sign-up fills in the address from the pin (2026-12-04): DEPLOYED
- After "Use my current location" pins the spot, the city, area and street boxes fill themselves in (Arabic or
  English, following the app language). Boxes the barber already typed in are never changed. The barber still adds
  the building and floor.
- The server asks OpenStreetMap's free Nominatim service (`GET /api/geo/reverse`, `ReverseGeocoder`): at most one
  request per second for the whole server, results cached, 30 lookups per 10 minutes per network, credit to
  OpenStreetMap shown in the message. If the service is slow or down, the boxes just stay empty.
- Off switch: `GEOCODE_ENABLED=false` in the server's `deploy/.env`. If the site ever gets many sign-ups a day,
  move to a paid geocoder (Nominatim's free service is for light use).
- Tests: 130, 0 failures (new `GeoLookupTest` uses a fake Nominatim). Checked in a browser in Arabic and English.

## Barber sign-up "Use my current location" (2026-12-04): DEPLOYED
- The button now says why it failed (location blocked for the site/app, or location/GPS switched off) instead of one
  generic message, shows "Finding your location…", and retries once with GPS and more time when the quick try fails.
  The live server headers already allow location (`geolocation=(self)`), so nothing changes on the server side.
- Checked in a browser with the in-memory database: allowed -> pinned; blocked -> the "blocked" message.
- Website: deploy as usual from a fresh clone. Phone app: the app carries its own copy of the web pages, so it only
  gets this after `npm run sync` in `mobile/` and a new build (raise `versionCode` first).

## Ads off, new Play Store file (2026-12-01): website DEPLOYED, app NOT uploaded
- Deployed commit `9f33c13` to wecareworkshop.com (tests: 126, 0 failures). Checked live: ads off, payments off, main
  files match, no errors in the server log.
  - Database backup: `/opt/wecare/backups/wecare-before-ads-off-2026-12-01_0152.dump`
  - Previous version, if you need to go back:
    ```
    ssh root@2.31.136.164 "docker tag wecare-app:before-ads-off wecare-app:latest && cd /opt/wecare && docker compose -f deploy/docker-compose.prod.yml --env-file deploy/.env up -d --no-build app"
    ```
- AdMob, the advertising ID permission and the iPhone tracking prompt are gone from the apps. "Sponsored" is now
  "Featured". If shops ever pay to be featured, label them as ads and change the Play Console ads answer first.
- The privacy text changed, so have a lawyer read it. `docs/CODE_EXPLAINED.md` still describes the old ads code.
- In the project Library: `WeCare-1.0-code2-play-store.aab` (4.4 MB, signed with the upload key; **upload this one**, not
  the code 1 file), `WeCare-test-no-ads.apk` (to try on a phone) and `WeCare-store-pictures.zip` (icon, banner and six
  screenshots). Not tried on a phone or in Play Console yet.
- The screenshots show demo data (a demo shop, review and customer). Replace them with real ones before going public.
- Manual steps, in order:
  1. Open a Play Console account: pay the fee, pass the ID checks and accept Google's terms.
  2. Create the app, then upload the code 2 file to internal testing.
  3. Fill in the store page and forms from `mobile/STORE-SUBMISSION.md`. Check every answer before you submit.
  4. Get at least one real barber live, then decide about reviewer logins and demo data. Demo shops on the live site
     could be seen by real customers.
  5. If your account needs it, run the closed test (the guide says 12+ testers for 14 days), then apply to go public.
- Before every new upload, raise `versionCode` in `mobile/android/app/build.gradle`.
- iPhone: still needs a Mac with Xcode, a paid Apple Developer account, and Apple push key setup.

## No payments in the app, WhatsApp and call links (2026-11-30): DEPLOYED to wecareworkshop.com
- Branch `claude/project-thread-fynzlg` (on top of `claude/project-thread-nr3kw3`). `./mvnw test`: 126 tests, 0 failures.
  Also checked in a browser at phone size with the in-memory database. The Arabic check covered My appointments only.
  Not checked with PostgreSQL or on a real phone.
- Deleted: Paymob, the payment link, demo payments, the booking fee and the pay screens. This replaces the older
  Paymob, payment-link and deposit notes below. Ignore their switch-on steps.
- The barber accepts the booking in the app first. After that, the customer contacts them by WhatsApp or phone and
  sends any deposit directly to them. The app tells customers not to send one earlier, and doesn't record deposits.
  Bookings the barber doesn't accept still expire after 12 hours or at their start time, whichever comes first.
- Shops need a valid +20 mobile number to be created or edited. Existing shops without one stay listed but show no
  contact buttons, and their owner sees a warning in My shop.
- The admin Contracts tab is hidden (its data and API are kept). The terms no longer mention the yearly contract.
  The terms and privacy text changed, so have a lawyer read them.
- No database tables or columns are dropped. Old fee records stay in Admin > Reports > Past payments, which only shows
  for dates that have some. If a fee is still Paid but its booking is cancelled, refund it by hand in Paymob.
  The app never marks it refunded.
- Deployed 2026-11-30 at 02:44 (Cairo). Before the deploy, the live database had no bookings, booking fees or Paymob
  checkouts. Afterwards: the app is healthy with no errors, payments are off, and the contact code is live. Contact
  buttons haven't been tried on a live shop because there are no shops yet.
- The first attempt stopped before restarting the app: Windows line endings broke `server-deploy.sh`. The site stayed
  up. The new `.gitattributes` keeps Linux line endings. Deploy from a fresh clone of this branch. Files already in
  an older folder keep their Windows line endings, even after switching to this branch, until they're checked out
  again. Check before deploying (all must show `w/lf`):
  ```
  git ls-files --eol deploy/*.sh mvnw Dockerfile deploy/Caddyfile
  ```
- Database backup: `/opt/wecare/backups/wecare-before-no-payments-2026-11-30_0242.dump`
- Previous app version, if you need to go back (this turns Paymob back on only if the `PAYMENT_*` and `PAYMOB_*`
  settings are also put back in `docker-compose.prod.yml`; without them it runs with payments off):
  ```
  ssh root@2.31.136.164 "docker tag wecare-app:before-no-payments wecare-app:latest && cd /opt/wecare && docker compose -f deploy/docker-compose.prod.yml --env-file deploy/.env up -d --no-build app"
  ```
- Optional: the server's `/opt/wecare/deploy/.env` still has unused `PAYMENT_PROVIDER` and `PAYMOB_*` lines. The app
  no longer gets them, so they can be removed.
- No shops on the live site: there are no barber accounts, shops or IDs waiting for approval (5 customers, 1 admin,
  1 moderator). Each barber signs up with their own location and ID, you approve the ID in Admin > Waiting, then the
  barber adds their shop, services and +20 mobile.
- Android test build: works (2026-11-30). `app-debug.apk` is 10.4 MB, not signed for the Play Store, and not tried on a
  phone yet. It uses the live site and has Google's test AdMob IDs.
  - Installed: JDK 21.0.13 (Android builds only; the server still uses the default Java 26), Android command-line
    tools 23.0, Platform-Tools 37.0.3, SDK Platform 36 and Build-Tools 36.0.0 in `C:\Users\moham\Android\Sdk`, and
    Gradle 8.14.3. Don't move the SDK to AppData: files Claude writes there are hidden from other programs.
  - Build it again from PowerShell in a clone of this branch. If the clone doesn't have
    `mobile\android\app\google-services.json`, copy yours there first. Without it, push doesn't work and the app may
    crash after login. Don't commit it unless you decide to track it.
    ```
    cd mobile; npm ci; npm run sync; cd android
    $env:JAVA_HOME = "C:\Program Files\Microsoft\jdk-21.0.13.103-hotspot"
    $env:ANDROID_HOME = "C:\Users\moham\Android\Sdk"
    .\gradlew.bat assembleDebug "-Pandroid.builder.sdkDownload=false"
    ```
  - To set `ANDROID_HOME` for your account, run this yourself in PowerShell, then open a new terminal:
    ```
    [Environment]::SetEnvironmentVariable('ANDROID_HOME', "$env:USERPROFILE\Android\Sdk", 'User')
    ```
  - Release build set up: `bundleRelease` signs with an upload key kept outside the project. Tested with a throwaway
    key, since deleted. Steps: `mobile/STORE-SUBMISSION.md`, "Android release build".
  - Signed file built 2026-12-01: `WeCare-1.0-play-store.aab` (version 1.0, code 1) from commit `9077c4e`, signed with
    the upload key in `C:\Users\moham\WeCare-keys` (certificate valid until 2054). It's in the project Library and
    hasn't been uploaded to Play Console yet. It has Google's test AdMob app ID, so use it for internal testing only.
    Build a new one with a higher `versionCode` after the ads decision. Never put `WeCare-keys` in git or a chat.
  - The live site has no shops. The store reviewers need demo accounts and something to see (see STORE-SUBMISSION.md).
  - Still needed for the Play Store: a Play Console account, real AdMob IDs (the app ID in `mobile/app.config.json`,
    (no longer needed: ads are off). The upload keystore is done. Keep it out of git and back it up.
- iOS still needs a Mac with Xcode and an Apple developer account.
- Phone apps get the new screens after `cd mobile; npm run sync` and a new store build (needs the Android SDK).

## Working-tree check (2026-11-20)
- Committed: `.gitignore` now ignores `.ua/` (local Understand-Anything graph). `./mvnw test`: 133 tests, 0 failures.
  Not pushed yet: `git push origin claude/project-thread-nr3kw3`
- Still uncommitted on purpose (decide these yourself):
  - `mobile/android/gradle/wrapper/gradle-wrapper.properties` (Gradle 8.14.3-all → 9.7.1-bin). Untested: no Android SDK
    on this PC yet. Keep it out until an Android build passes, or revert:
    `git checkout -- mobile/android/gradle/wrapper/gradle-wrapper.properties`
  - `mobile/android/app/google-services.json`: track it or keep it local (it's backed up in `4-secrets`).
  - Personal files in the repo root (GUC_*.pdf, `WeCare_Launch_Tracker.xlsx`, `qr-code-modal-*.png`) and the
    `.claude-tmp/` backup bundles: not project code, move them out of the repo folder.

## Removed the colour palette section (2026-11-18) — DEPLOYED to wecareworkshop.com
- Deployed together with the Paymob payment-link code below. DB backup taken first:
  `/opt/wecare/backups/wecare-predeploy-2026-11-18_2017.dump`. Server still has `PAYMENT_PROVIDER=paymob`
  (link mode NOT switched on).
- Branch `claude/project-thread-nr3kw3` (on top of `claude/project-thread-ch1thm`, so it includes the Paymob link work).
- The Account page no longer shows the "Theme" palette swatches. The app keeps its one brand look.
  `/api/config/theme` is kept (the mobile apps can still read the brand colours). `./mvnw test`: 0 failures.
- Phone apps pick it up on the next `cd mobile; npm run sync` and store build.
- To deploy: back up the database, then run `deploy\publish.bat` from PowerShell on this branch.

## Paymob payment link for the booking fee (2026-11-12) — built and tested, NOT deployed
- Branch `claude/project-thread-ch1thm` (on top of `claude/prelaunch-fixes`). `./mvnw test`: 133 tests, 0 failures.
- New `PAYMENT_PROVIDER=link` mode: after the barber confirms, the customer's pay page shows the fee, their booking
  number and a "Pay on Paymob" button that opens `PAYMENT_LINK_URL` (https://accept.paymob.com/payme/we-care).
- The link page doesn't tell the server anything, so the fee stays "due" until you mark it paid: Admin > Reports >
  bookings table > "Mark paid" (asks for the Paymob transaction id, optional). It then shows in the payments list.
- Refunds (customer cancels early, or the shop cancels) are NOT automatic in this mode: the app marks the fee
  refunded and logs it; refund the money yourself in the Paymob dashboard (see the payments list for which ones).
- Not checked in a browser or on a phone yet. On the phone apps the link should open in the system browser.
- To switch it on, back up the database, then add to `/opt/wecare/deploy/.env` on the server:
  `PAYMENT_PROVIDER=link` and `PAYMENT_LINK_URL=https://accept.paymob.com/payme/we-care`, then deploy with
  `deploy\publish.bat` from PowerShell.
- Open question: does the Paymob page let the customer type the amount and a note? If it has a fixed amount,
  the fee varies per booking, so this needs a different page per amount or a page with an open amount.

## Booking notifications + "Workshop" title (2026-11-06) — DEPLOYED to wecareworkshop.com
- Branch `claude/booking-notifications` pushed to GitHub. Backup first: `/opt/wecare/backups/wecare-before-booking-notifications.dump`.
- Header subtitle and page title now say "Workshop" / "ورشة" (was "Barber Workshop"). Checked live.
- Brevo free plan = 300 emails/day; each booking can send up to 3 emails, so roughly 100 bookings/day before emails stop.
- Not committed on purpose: `mobile/android/gradle/wrapper/gradle-wrapper.properties` change, `WeCare_Launch_Tracker.xlsx`,
  `mobile/android/app/google-services.json` (decide whether the Firebase config should be tracked).
- Pending: merge into `main` (`git checkout main && git merge claude/booking-notifications && git push`).
- Note: run `deploy\publish.bat` from PowerShell or cmd, not Git Bash (Git Bash's tar can't pack the Windows paths).
## Launch gaps (2026-11-05) — DEPLOYED to wecareworkshop.com (backup: backups/wecare-before-launch-gaps.dump). Paymob code is live too but payments stay off (PAYMENT_PROVIDER not set)
Branch `claude/launch-gaps` (on top of `claude/project-thread-62itfx`). `./mvnw test`: 124 tests, 0 failures.
- Deposit: 20% of the booking, at least 20 EGP and at most 75 EGP; bookings under 60 EGP have no deposit
  (`app.booking.deposit-min/-max/-from-total` in application.yml). Only matters once Paymob is switched on.
- Terms and Conditions page `/terms.html` (EN/AR), linked at sign-up and on the Account screen. Have a lawyer read it.
- Reschedule: customers can change the time up to 2 times while still inside the free-cancellation window.
- Favourite shops: heart on shop cards and shop page, `#/favorites` page.
- Admin (not moderator) tabs Reports and Contracts: platform numbers, all bookings, payments + CSV for Excel,
  yearly barber contracts (add, edit, mark paid, expiring soon).
- Push notifications + 2-hour booking reminder. OFF until Firebase is set up. To switch on:
  1. console.firebase.google.com: create a project, add Android app `com.wecare.barber` (and iOS later).
  2. Put `google-services.json` in `mobile/android/app/`. Then `cd mobile && npm install && npm run sync`.
  3. Firebase > Project settings > Service accounts > Generate new private key. On the server:
     `base64 -w0 key.json` and put the result in `/opt/wecare/deploy/.env` as `FIREBASE_SERVICE_ACCOUNT_JSON=...`.
     Never commit the key or paste it in chat.
  4. iOS later needs an APNs key uploaded to Firebase and the FirebaseMessaging pod (see the push code comments).
- New tables are created automatically on deploy (favorites, device_tokens, barber_contracts; new nullable booking
  columns). Take a backup first as usual:
  ```
  ssh root@2.31.136.164 "cd /opt/wecare && docker compose -f deploy/docker-compose.prod.yml --env-file deploy/.env exec -T db pg_dump -U wecare -d wecare -Fc > backups/wecare-before-launch-gaps.dump"
  deploy\publish.bat
  ```
- Not tested on a real phone yet: push, the reschedule picker, CSV download inside the app.

## Phone layout + return policy (2026-11-05) — DEPLOYED
- Branch `claude/project-thread-62itfx` (on top of `claude/project-thread-9e6hnr`), tests pass.
- Moderation tabs wrap instead of running off screen; header name truncates; Explore Date/Within no longer overlap.
- Pay-at-shop policy (EN/AR): no-show or more than 10 minutes late loses the booking. Deposit policy text
  (used only if Paymob is switched on): deposit not refunded for late cancel, no-show, or 10+ minutes late.
- Deployed to wecareworkshop.com. DB backup first: `/opt/wecare/backups/wecare-before-mobile-layout.dump`.
- Pending: merge the branch into `main` (`git checkout main && git merge claude/project-thread-62itfx && git push`).

## Git backup (2026-11-05)
- GitHub: private repo `Kandil06/wecare-barber`. `main` is the last tested version (commit `0af370a`).
- Today's uncommitted work (moderator role, security fixes, account deletion fix, Paymob, barber sign-up in
  progress) is backed up on branch `backup/2026-11-05` (commit `82ed81a`). At the time 91 of 92 tests passed.
  Your local `main` and working files were not changed.
- Later the same day the Paymob work (with 2FA, rate limits, moderator role) was committed and pushed on branch
  `claude/project-thread-9e6hnr` (commit `a98ec27`, 93 tests pass). That branch supersedes the backup branch.
- Pending: once the barber sign-up change is done and `./mvnw test` is green, commit it on that branch, push,
  then merge it into `main` (on GitHub, or `git checkout main && git merge claude/project-thread-9e6hnr && git push`).

## Paymob payments (2026-11-05) — built and tested, NOT deployed yet
- Done: `PaymobGateway` (Intention API + Unified Checkout), webhook `POST /api/payments/paymob/webhook`
  (HMAC-SHA512, constant-time, 401 on a bad/missing hmac, marks the deposit paid once, refunds payments that
  arrive for an already-cancelled booking), return page `GET /payments/paymob/return`, refunds through Paymob.
  `./mvnw test`: 93 tests, 0 failures.
- Off by default: `PAYMENT_PROVIDER` stays `none` until you set it. Don't set it until all keys are in.
- Not deployed: the session that built it wasn't allowed to write to the server. Deploy yourself:
  ```
  ssh root@2.31.136.164 "cd /opt/wecare && docker compose -f deploy/docker-compose.prod.yml --env-file deploy/.env exec -T db pg_dump -U wecare -d wecare -Fc > backups/wecare-before-paymob.dump && ls -la backups/wecare-before-paymob.dump"
  deploy\publish.bat
  curl -s -o NUL -w "%{http_code}\n" -X POST "https://wecareworkshop.com/api/payments/paymob/webhook?hmac=bad" -H "Content-Type: application/json" -d "{\"type\":\"TRANSACTION\",\"obj\":{\"id\":1}}"
  ```
  The last command must print `401`.
- Later, to switch payments on, add to `/opt/wecare/deploy/.env` on the server (values from the Paymob
  dashboard, never in chat or git), then run `deploy\publish.bat` again:
  `PAYMENT_PROVIDER=paymob`, `PAYMOB_SECRET_KEY`, `PAYMOB_PUBLIC_KEY`, `PAYMOB_HMAC_SECRET`,
  `PAYMOB_INTEGRATION_IDS` (comma list), optional `PAYMOB_BASE_URL` (default https://accept.paymob.com) and
  `APP_PUBLIC_URL` (default https://$DOMAIN). If any required key is missing the app refuses to start and names it.
- In the Paymob dashboard set the transaction processed callback to
  `https://wecareworkshop.com/api/payments/paymob/webhook` and the response callback to
  `https://wecareworkshop.com/payments/paymob/return` (the app also sends both with each payment).
- Test with Paymob test-mode keys first, then live keys.
- Mobile apps: not tested on a device. Capacitor may open the Paymob page outside the app (system browser);
  check on a phone that the customer can get back to the app and sees the deposit as paid.

## Decision
**Production host: Hetzner Cloud CX23** (2 vCPU, 4 GB, Germany) with the `deploy/` stack
(Caddy HTTPS, PostgreSQL 17, nightly backups, autoheal). About €6/month for the server plus €1.20 for backups.
Railway (`railway.json`) is kept only as a fallback and isn't hardened.

## Done (not committed yet, `./mvnw test` passes: 28 tests)
- **Deploy unblocked:** restored `.dockerignore` (it was deleted, and `deploy/publish.bat` packs it by name).
  It now also keeps `wecare-secrets.bat`, `deploy/.env`, `deploy/server-ip.txt`, `.env*` and `backups/` out of the image.
- **Prod secret guard:** the `prod` profile has no default for `APP_JWT_SECRET`, and `JwtService` refuses
  the public `dev-only-…` secret when `prod` is active.
- **H2 console** is only reachable when it's enabled (`h2` profile). Frames are denied otherwise. Prod CORS
  allows only the iOS and Android app origins.
- **Booking races:** cancel, review, pay, the owner's status change and account deletion now lock the booking
  row (`findByIdForUpdate` and the new `…ForUpdate` queries). This prevents lost updates and double refunds.
- **Errors:** duplicate rows give 409 (not 500), oversized uploads 413, missing params and parts 400.
  Unexpected errors give a generic 500, with details logged on the server only. Parser messages aren't echoed.
- **DB:** `hibernate.default_batch_fetch_size: 50` (removes most N+1 queries) and Hikari `connection-timeout: 10s`.
- **Time zone:**
  - The owner calendar's default "today" uses the shop's zone.
  - The web `today()` uses `REGION.timeZone`, not UTC.
  - No hardcoded `"UTC"` or `"Africa/Cairo"` remains in Java or JS. Everything comes from `app.region.time-zone`.
- **Server:**
  - Docker:
    - The app runs as a non-root user.
    - JVM memory flags are in the image.
    - A 40 s stop grace period lets requests finish on a redeploy.
  - Caddy:
    - 12 MB body limit.
    - Retries for 15 s while the app restarts.
    - HSTS with includeSubDomains, X-Frame-Options and Permissions-Policy headers.
    - 1-hour cache on JS and CSS.
  - Backups:
    - Each dump is checked with `pg_restore -l`.
    - A restore refuses damaged files and saves a `before-restore-*.dump` copy first.
- `deploy/PUBLISH-GUIDE.md` costs updated in euros (Hetzner raised prices in 2026).

## Not verified here
- **Docker image build and the `Caddyfile`:** Docker Desktop wasn't running. Check them before publishing (commands below).
- **Gradle wrapper 8.14.3 → 9.7.1** (`mobile/android/gradle/wrapper/gradle-wrapper.properties`) is still
  uncommitted and untested, because no Android SDK is installed. Don't commit it until an Android build passes, or revert it:
  `git checkout -- mobile/android/gradle/wrapper/gradle-wrapper.properties`

## Manual steps (you)
1. Start Docker Desktop, then check the image and the Caddy config:
   ```
   docker build -t wecare-app:test .
   docker run --rm -e DOMAIN=example.com -v "%CD%\deploy\Caddyfile:/etc/caddy/Caddyfile:ro" caddy:2-alpine caddy validate --config /etc/caddy/Caddyfile --adapter caddyfile
   ```
2. Review and commit (no secrets in the diff; checked):
   ```
   git add .dockerignore Dockerfile deploy src NEXT_STEPS.md
   git diff --cached
   git commit -m "Harden Hetzner deploy, lock booking changes, fix time zones and error handling"
   ```
3. Domain bought: **wecareworkshop.com** (Spaceship, 2026-11-04). Follow `deploy/PUBLISH-GUIDE.md` steps 2–8: SSH key, create the CX23, DNS, then `deploy\publish.bat`.
   `server-deploy.sh` generates `APP_JWT_SECRET` and `DATABASE_PASSWORD` on the server.
4. Set the iOS and Android API URL to `https://wecareworkshop.com` before store builds.

## Pending (from the optimization study, `00-SYNTHESIS.md` tiers)
Needs your decision first:
- Login rate-limit thresholds and the Arabic/English 429 message.
- The owner calendar's maximum date range (62 days proposed) and default page sizes.
- Payment provider for Egypt (e.g. Paymob or Fawry). Before enabling one, make refunds idempotent and run them after commit.
- Off-site backup location (Hetzner Storage Box?). Check Egypt's PDPL 151/2020 for the national ID images.
- ID document retention period after approve or reject.
- Arabic currency map in `i18n.js`: keep only EGP?

Planned work:
- Flyway baseline, then `ddl-auto: validate` (needs `pg_dump -s` from the server).
- FK indexes (`bookings.customer_id`, `shops.owner_id`, `service_offerings.shop_id`, `id_verifications.user_id`).
- Search: filter in SQL instead of in memory, and batch availability checks.
- Pagination for `/api/bookings/mine` and reviews, backward compatible.
- Token revocation (a `tokenVersion` claim).
- ID photo encryption.
- Actuator readiness health check.
- Upload magic-byte check.
- DTO size limits.
- Frontend: stale search responses, request timeout, offline text, pause polling when hidden, self-hosted fonts, accessibility.
- CI (`./mvnw -B test`) once the GitHub remote exists. `gh` isn't installed; run `gh auth login` yourself after installing it.

## Continue
```
cd C:\Users\moham\wecare-barber
mvnw.cmd test
mvnw.cmd spring-boot:run -Dspring-boot.run.profiles=h2
```


## Email two-factor login (2026-11-04) - DEPLOYED to wecareworkshop.com on 2026-11-04
Status: deployed with Omar's OK (publish steps run by hand, app healthy). Brevo domain wecareworkshop.com shows "Authenticated" (Brevo code, DKIM x2, DMARC); MAIL_* lines are in /opt/wecare/deploy/.env on the server. Steps 1 and 2 below are done; 3 to 5 are still open. See deploy/PUBLISH-GUIDE.md, "Email login codes (Brevo)", for the emergency off switch.
Done: after the password, everyone gets a 6-digit code by email (10 min, 5 tries, resend after 60 s, "trust this device" for 30 days). Server: `TwoFactorService`, `LoginCodeMailer`, `/api/auth/login/verify`, `/api/auth/login/resend`. Web: code screen in `app.js`. Tests: `TwoFactorLoginTest`, full `mvnw test` passes (39).
Not done / for you:
1. Create a mail account (Brevo free plan), verify wecareworkshop.com there and add its DNS records on Spaceship.
2. Put MAIL_HOST, MAIL_PORT, MAIL_USERNAME, MAIL_PASSWORD, MAIL_FROM in deploy/.env on the server BEFORE deploying: with MAIL_HOST empty nobody can log in on the live site.
3. Set TWO_FACTOR_EXEMPT_EMAILS to the store-review demo logins, if they are used.
4. In mobile/ run `npm run sync` so the apps get the new screen.
5. Locally the code is printed in the server log (dev profile).
5b. Email check at sign-up (built 2026-11-04, tested locally, NOT deployed yet): new accounts must type an emailed 6-digit code before the account exists (`SignupVerificationService`, `PendingRegistration`, `/api/auth/register/verify`, `/api/auth/register/resend`; test `SignupVerificationTest`). Setting `TWO_FACTOR_VERIFY_SIGNUP` (default true; `false` in `.env` turns only this off, `TWO_FACTOR_ENABLED=false` turns all codes off). It needs the web sign-up screen update (app.js) and a new mobile build (`npm run sync`) before it goes live: old app versions cannot finish sign-up while it is on. Deploy only when you say so: deploy\publish.bat.
6. Deployed 2026-11-04. For later versions run deploy\publish.bat (only when you say so).
7. Test a real login on https://wecareworkshop.com with your own email: the code should arrive from noreply@wecareworkshop.com.


## Moderator role (2026-11-04) - done locally, NOT deployed
Done: new `MODERATOR` role. A moderator can check shop owners' IDs, handle reported reviews, search accounts and ban / unban accounts (web: **Moderation** tab). They can't feature shops, change roles, touch `/api/owner/**`, or ban an admin or another moderator. Nobody can sign up as a moderator: the admin promotes an existing customer (`PATCH /api/admin/users/{id}/role?role=MODERATOR`). Banned users get 403 at login and their tokens stop working. Dev demo login: `moderator@wecare.app` / `password123` (only with `seed-demo-admin`, so never in prod). Details in README.md, "Moderator role".
Database: two new nullable columns on `users`, `banned_at` and `ban_reason`. Dev and prod both use `ddl-auto: update` (set once at the top of `application.yml`; the `prod` profile and `deploy/docker-compose.prod.yml` don't override it; only the test `h2` profile uses `create-drop`), so Hibernate adds them by itself on the first start. Existing rows get NULL (= not banned). No migration script needed for the columns.
Hibernate's `update` never changes the existing check constraint on `users.role`, so the new `RoleConstraintUpdater` rewrites `users_role_check` from the `Role` enum at every startup (PostgreSQL only, before the seeders run). No manual SQL is needed. Not yet tried against PostgreSQL: Docker Desktop was off on 2026-11-04, so check the app starts cleanly with `run-wecare.bat` and the log shows `users.role may be: ...`.
For you:
1. Deploy only when you say so (`deploy\publish.bat`).
2. After deploy, log in as admin, open **Admin → Accounts**, and press **Make moderator** on an existing customer account.
3. In mobile/ run `npm run sync` so the apps get the new screens.

## iPhone app (2026-11-06) — project created, NOT built
- `mobile/ios/` now exists (Capacitor 8, Swift Package Manager, no CocoaPods, iPhone only, AdMob + push plugins linked,
  `remote-notification` background mode added to Info.plist). Made on Windows with `npm install` and `npm run add:ios`.
- Needs a Mac with Xcode and a paid Apple developer account ($99/year). None of it has been opened in Xcode yet.
- On the Mac, once:
  1. `git clone` the repo, `cd mobile`, `npm install`, `npm run sync`, `npm run open:ios`.
  2. Xcode: select the App target, Signing & Capabilities: choose your team, add "Push Notifications" and
     "Background Modes" > "Remote notifications".
  3. Firebase console (project we-care-d9f66): add an iOS app with bundle ID `com.wecare.barber`, download
     `GoogleService-Info.plist` and drag it into the App folder in Xcode (tick "Copy items" and the App target).
  4. Apple developer portal: Keys > create a key with Apple Push Notifications service (APNs), download the .p8.
     Firebase > Project settings > Cloud Messaging > Apple app configuration: upload the .p8 with its Key ID and Team ID.
  5. iPhone push token fix (not done, cannot be tested without a Mac): `@capacitor/push-notifications` returns an
     APNs token on iOS, but the server sends through Firebase and needs an FCM token. Follow Capacitor's guide
     "Using Firebase Messaging with iOS": add the FirebaseMessaging Swift package (https://github.com/firebase/firebase-ios-sdk),
     call `FirebaseApp.configure()` in `AppDelegate`, and in `didRegisterForRemoteNotificationsWithDeviceToken` set
     `Messaging.messaging().apnsToken`, then post the FCM token as `.capacitorDidRegisterForRemoteNotifications`.
     Until this is done, everything else on iPhone works but notifications won't arrive.
  6. Then Product > Archive, upload to App Store Connect. Listing text: mobile/STORE-SUBMISSION.md.
