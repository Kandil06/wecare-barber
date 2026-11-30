# We Care – Barber Workshop (backend API)

Spring Boot 3.5 REST API for a barber and salon booking app. The iOS and Android apps call this server.

* Barbers and salon owners register their shop under their own name or brand, with a map location.
* Owners add their services, each with its own price and **expected duration**, and set their opening hours and number of chairs.
* Customers search by location, service category, budget (min/max price), shop type (men / women / unisex) and home service, then pick a **free slot** and book it.
* Ads: AdMob unit IDs come from `/api/config/ads`. Paid "Sponsored" shops are listed first in search and in `/api/shops/featured`.

## Web app and theme

Open http://localhost:8080 for the mobile-first web app in [src/main/resources/static/](src/main/resources/static/). It covers search, booking, my bookings and the owner dashboard.

The brand palette is Creme `#EEE4DA` (background), Sand `#D8C4AC` (surfaces), Dusty Pink `#C8A49F` (accent) and Burgundy `#4D0E13` (primary). Headings use Tenor Sans and body text uses Jost. The palette is defined in `app.css` and served at `GET /api/config/theme`, so the iOS and Android apps can use the same colours.

## Market (Egypt)

The app is set up for Egypt: prices in EGP, Cairo as the default map location, the `Africa/Cairo` time zone and `+20` phone numbers. These values are in `app.region` in `application.yml` and served at `GET /api/config/app`. To launch in another country, change that block. You don't need to change any code.

## Run locally

Requires Java 25 or newer and Docker Desktop (for the PostgreSQL database). Maven isn't needed because the wrapper downloads it. On Windows, `run-wecare.bat` does all of this for you (if Docker isn't running it falls back to the in-memory database and warns you).

```bash
docker compose up -d db       # PostgreSQL on localhost:5433 (db/user/password: wecare)
./mvnw spring-boot:run        # Windows: mvnw.cmd spring-boot:run
./mvnw test                   # tests use a throwaway in-memory database, no Docker needed
```

Or run everything in Docker, like on the server: `docker compose up --build`.

Data is kept in the `wecare-db` Docker volume, so it survives restarts. `docker compose down -v` wipes it. To try the app without Docker, use the in-memory profile (wiped on every restart, console at `/h2-console`): `mvnw.cmd spring-boot:run -Dspring-boot.run.profiles=h2`.

Database settings come from environment variables: `DATABASE_URL` (JDBC form, e.g. `jdbc:postgresql://localhost:5433/wecare`), `DATABASE_USER` and `DATABASE_PASSWORD`. Locally they default to the docker-compose database.

Dev mode creates each demo account (and the two demo shops) if it's missing. Every demo account has the password `password123`:

| Email | Role |
|---|---|
| admin@wecare.app | ADMIN |
| moderator@wecare.app | MODERATOR ("Demo Moderator") |
| barber@wecare.app | SHOP_OWNER (owns "We Care - Barber Workshop", featured, offers home service) |
| salon@wecare.app | SHOP_OWNER (owns "Rose Beauty Salon", a women's salon) |
| customer@wecare.app | CUSTOMER |

The admin and moderator demo accounts are only created when `app.seed-demo-admin` is on (dev and h2 profiles, never in prod).

## Production

To put the app online at your own domain with HTTPS, automatic restarts and nightly backups, follow [deploy/PUBLISH-GUIDE.md](deploy/PUBLISH-GUIDE.md). In short: double-click `deploy\publish.bat` and give it the server's IP.

To run the image by hand instead:

```bash
docker build -t wecare-barber .
docker run -p 8080:8080 \
  -e DATABASE_URL=jdbc:postgresql://db:5432/wecare -e DATABASE_USER=wecare -e DATABASE_PASSWORD=... \
  -e APP_JWT_SECRET=<long random string> wecare-barber
```

Before going to production:

* Replace the AdMob **test** IDs in `application.yml` with your real IDs.
* Set a strong `APP_JWT_SECRET`.
* Serve the API over HTTPS.

## API

Send `Authorization: Bearer <token>` for any endpoint that requires login.

### Auth
| Method | Path | Body / notes |
|---|---|---|
| POST | `/api/auth/register` | `{email, password, fullName, username, phone, role}`. `username` is optional (made from the email if left out). Phones are stored in international form, so `010 0000 0003` becomes `+201000000003`. Set `role` to `CUSTOMER` (the default) or `SHOP_OWNER`; `ADMIN` or `MODERATOR` gives 400. |
| POST | `/api/auth/login` | `{identifier, password}`. `identifier` is an email, username or phone (local or international format). Returns `{token, user}` |
| GET | `/api/auth/me` | |

### Public (no login)
| Method | Path | Notes |
|---|---|---|
| GET | `/api/catalog/categories?audience=MEN\|WOMEN` | Category list for the filter chips |
| GET | `/api/shops/search` | `lat, lng, radiusKm, city, category, minPrice, maxPrice, shopType, homeService, date, onlyAvailable, sort=RECOMMENDED\|DISTANCE\|PRICE, page, size` |
| GET | `/api/shops/featured?lat&lng` | Sponsored shops for the ad carousel |
| GET | `/api/shops/{id}` | Shop page with services and opening hours |
| GET | `/api/shops/{id}/reviews` | Ratings and comments, newest first |
| GET | `/api/shops/{id}/slots?date=2026-11-01&serviceIds=1,4&atHome=false` | Free start times. The total duration is the sum of the chosen services' durations. |
| GET | `/api/config/ads` | AdMob unit IDs |

### Customer
| Method | Path | Body |
|---|---|---|
| POST | `/api/bookings` | `{shopId, serviceIds:[..], startTime:"2026-11-01T10:00:00", atHome, homeAddress, homeLatitude, homeLongitude, notes}` |
| GET | `/api/bookings/mine` | |
| POST | `/api/bookings/{id}/cancel` | |
| POST | `/api/bookings/{id}/deposit` | `{method: APPLE_PAY\|VISA\|WALLET}`. Allowed once the barber has confirmed |
| POST | `/api/bookings/{id}/review` | `{rating: 1-5, comment}`. One per completed booking |
| GET | `/api/notifications` | Inbox. Also `GET /unread-count`, `POST /{id}/read`, `POST /read-all` |

### Shop owner (`SHOP_OWNER`)
| Method | Path | Body |
|---|---|---|
| POST / GET | `/api/owner/shops` | `{name, description, shopType, phone, logoUrl, address, city, timeZone, latitude, longitude, chairs, slotIntervalMinutes, homeServiceAvailable, homeServiceFee, homeServiceRadiusKm}` |
| PUT | `/api/owner/shops/{id}` | same as above |
| PATCH | `/api/owner/shops/{id}/active?value=false` | Hide the shop from search |
| PUT | `/api/owner/shops/{id}/working-hours` | `{days:[{dayOfWeek:"MONDAY", openTime:"10:00", closeTime:"22:00", closed:false}]}` |
| POST | `/api/owner/shops/{id}/services` | `{category, name, description, price, durationMinutes, availableAtHome}` |
| PUT / DELETE | `/api/owner/shops/{id}/services/{serviceId}` | |
| GET | `/api/owner/shops/{id}/bookings?from=&to=` | Appointment book |
| PATCH | `/api/owner/bookings/{id}/status` | `{status: CONFIRMED\|COMPLETED\|CANCELLED\|NO_SHOW}` |

### Admin
| Method | Path |
|---|---|
| PATCH | `/api/admin/shops/{id}/featured?value=true` | Turns paid promotion on or off for a shop |
| GET | `/api/admin/verifications?status=PENDING\|APPROVED\|REJECTED` | Shop owners' ID submissions, oldest first |
| GET | `/api/admin/verifications/{id}/documents/FRONT\|BACK` | The ID photo or PDF |
| POST | `/api/admin/verifications/{id}/approve` | Owner's shops become visible to customers |
| POST | `/api/admin/verifications/{id}/reject` | `{reason}`. The owner sees the reason and can send again |
| GET | `/api/admin/reviews/reported` | Reported reviews |
| POST | `/api/admin/reviews/{id}/moderate?hide=true\|false` | Hide or show a review |
| GET | `/api/admin/users?q=&banned=false` | Accounts matching name, email, username or phone (newest first, max 50). `banned=true` lists only banned accounts and ignores `q` |
| POST | `/api/admin/users/{id}/ban` | `{reason}` (3–500 characters). The user can't log in (403) and their token stops working (401); a banned owner's shops are hidden. Their trusted 2FA devices are forgotten |
| POST | `/api/admin/users/{id}/unban` | They can log in again |
| PATCH | `/api/admin/users/{id}/role?role=MODERATOR\|CUSTOMER` | **Admin only.** Promotes a customer to moderator or back |

The `/api/admin/users` endpoints return accounts as `{id, email, username, fullName, phone, role, verificationStatus, createdAt, bannedAt, banReason}`. Everything in this table except `featured` and `role` is open to moderators too.

### Moderator role (`MODERATOR`)

A moderator helps the admin keep the platform clean. In the web app they get the **Moderation** tab.

* **Can:** check shop owners' IDs (approve / reject, see the ID photos), handle reported reviews, search accounts, and ban or unban accounts (with a reason the user doesn't see). New ID submissions notify moderators as well as admins.
* **Can't:** feature shops (`PATCH /api/admin/shops/{id}/featured`), change roles, use any other `/api/admin/**` or `/api/owner/**` endpoint (403), ban or unban an admin or another moderator, or ban themselves. Banning an already banned account gives 409, unbanning one that isn't banned gives 409.
* **How to make one:** nobody can sign up as a moderator. The admin promotes an existing customer account, in the web app under **Admin → Accounts → Make moderator**, or with `PATCH /api/admin/users/{id}/role?role=MODERATOR` (`role=CUSTOMER` turns it back). Only `CUSTOMER` ⇄ `MODERATOR` can be switched, and not on a banned account (400). The change takes effect on their next request (the server reads the role from the database each time); they may need to refresh the page to see the Moderation tab.
* A moderator can delete their own account like a customer.
* Demo login (dev): `moderator@wecare.app` / `password123`.

### Admin account and shop-owner ID checks

Set `ADMIN_EMAIL` and `ADMIN_PASSWORD` (12+ characters) as environment variables. The admin account is created the first time the server starts with them, and later restarts leave it alone, so you can change the password in the app (Account > Change password). Never put the real password in `application.yml` or git. Locally, you can set both in [run-wecare.bat](run-wecare.bat).

A shop owner's shops are hidden from customers until the admin approves their ID. The owner uploads it from **My shop** (`GET/POST /api/owner/verification`, multipart: `idNumber`, `front`, optional `back`) and the admin reviews it in the **Admin** tab. Shops that existed before this feature stay hidden until their owner is verified.

## Packages, contact links and bookings

* **Men's and women's packages** are the `MEN_PACKAGE` and `WOMEN_PACKAGE` categories. A men's shop can't add women's services or packages, and a women's shop can't add men's. A `UNISEX` shop can offer both. The app lists packages in their own section at the top of the shop page.
* **No payments in the app:** booking is free. Customers contact the barber directly, agree any deposit with them, and the barber confirms the booking in the app. Old bookings keep their fee records (Admin > Reports > Past payments). If an old fee is still `PAID` on a cancelled booking, refund it by hand.
* **Contact links:** `GET /api/shops/{id}/contact` (public; optional `serviceIds` and `start`) and `GET /api/bookings/{id}/contact` (only for the customer who booked) return WhatsApp and call links. `lang=ar|en` sets the language of the ready-made message. Every shop needs a mobile number that matches `app.region.phone-prefix` and `app.region.mobile-pattern`.
* **Cancelling:** customers are asked to cancel at least `app.booking.free-cancellation-hours` (3) hours before the appointment, and can only reschedule before then.
* **Reviews:** a customer can rate each completed booking once, from 1 to 5 stars. Ratings show in search results, on the shop page and in the owner dashboard, and search can sort by `RATING`.
* **Arabic:** the web app switches between English and Arabic (right-to-left) from the header or the Account page. All UI text is in `static/i18n.js`. Error messages from the server are still in English.

## How free slots work

A shop has `chairs`, which is how many customers it can serve at once, and a `slotIntervalMinutes` step (15 by default). Candidate start times run from opening time in that step, and the chosen services must finish before closing time. A start time is free when, at every moment of the appointment, fewer active bookings (PENDING or CONFIRMED) overlap it than the shop has chairs. Times that have already passed in the shop's time zone are hidden. When a booking is created, the shop row is locked, so two customers can't take the last chair at the same time.
