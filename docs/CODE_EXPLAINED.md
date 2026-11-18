# We Care Barber: the code explained

This document goes through every hand-written file in `wecare-barber`, folder by folder. For each file it says **what the file does**, **why each import is there**, and **what the harder lines mean**. Simple lines (plain getters/setters, obvious assignments) are skipped so the important parts stand out. Patterns that repeat in many files are explained once at the start of their section.

Not covered: generated or downloaded folders (`target/`, `mobile/node_modules/`, `mobile/android/build/`), images and icons, and `mobile/package-lock.json` (machine-written).

---

## 1. The big picture

```
Phone app (iOS / Android, Capacitor)  ─┐
                                       ├──>  Spring Boot server (Java)  ──>  Database
Web browser (http://localhost:8080)   ─┘     /api/...  JSON               PostgreSQL (H2 only in tests)
```

- **One server** (`src/main/java/...`) is the "brain". It stores users, shops, services, bookings, deposits, reviews, notifications and ID checks, and enforces all the rules.
- **One user interface** (`src/main/resources/static/`) is plain HTML/CSS/JavaScript. The server sends it to web browsers, and the `mobile/` project copies the same files into the iOS and Android apps.
- Everything talks through a **REST API**: the UI sends HTTP requests like `GET /api/shops/search?...` or `POST /api/bookings` and gets JSON back.

### How a request flows through the server

```
HTTP request
  -> JwtAuthFilter        (security/)  reads the login token, says who is calling
  -> SecurityConfig rules (security/)  is this caller allowed on this URL?
  -> Controller           (web/)       turns the request into a Java method call, checks the input with @Valid
  -> Service              (service/)   applies the business rules
  -> Repository           (repo/)      reads/writes the database
  -> Entity               (domain/)    the Java object that is one database row
  <- DTO record           (dto/)       what gets turned into the JSON reply
Errors anywhere -> ApiException -> ApiExceptionHandler (web/) -> JSON error with the right status code
```

### The main business flow

1. A **shop owner** registers, creates a shop, adds services (price + duration), sets opening hours, and uploads their ID.
2. An **admin** approves the ID. Only then does the shop appear to customers.
3. A **customer** searches (location, category, budget, date), picks services and a free time, and books. The booking is PENDING.
4. The **barber confirms**. The customer gets a notification to pay a **20% deposit**.
5. If the customer cancels **3+ hours before**, the deposit is refunded; later, or a no-show, the shop keeps it. If the shop cancels, the customer always gets it back.
6. After the visit the barber marks it COMPLETED and the customer can leave a 1 to 5 star **review**.

---

## 2. Folder map

| Folder / file | What's in it | Section |
|---|---|---|
| `src/main/java/com/wecare/barber/WeCareBarberApplication.java` | The `main` method | 3 |
| `.../config/` | Startup jobs (admin account, demo data) and the shared clock | 4 |
| `.../domain/` | Database tables (entities) and fixed value lists (enums) | 5 |
| `.../dto/` | Shapes of API requests and responses | 6 |
| `.../repo/` | Database queries | 7 |
| `.../security/` | Login tokens (JWT) and access rules | 8 |
| `.../service/` (+ `payment/`) | Business rules: booking, availability, deposits, search, shops, ID checks | 9 |
| `.../web/` | REST API controllers and error handling | 10 |
| `src/main/resources/application.yml` | All settings (dev and prod) | 11 |
| `src/test/` | Automatic tests | 12 |
| Root files (`pom.xml`, `Dockerfile`, `run-wecare.bat`...) | Build, run, deploy | 13 |
| `src/main/resources/static/` | The web app (HTML, CSS, JS, translations) | 14 |
| `mobile/` | The iOS / Android app wrapper | 15 |

**Two things worth fixing that came up while reading the code:**
1. `mobile/www/` and the Android copy of the web app are **older** than the current web app (no Arabic, no notifications, no admin screen). Run `npm run sync` in `mobile/` before building the phone app. See section 15.
2. ~~`run-wecare.bat` said "Install Java 21"~~ Fixed on 2026-11-01: it now says Java 25 and starts the PostgreSQL database first. See section 13.

---

## A quick Java/Spring glossary

- **Annotation** (`@Something`) - A label on a class, method or field that tells Spring/Java to do something with it.
- **Bean** - An object that Spring creates and manages. Classes marked `@Component`, `@Service`, `@RestController`, `@Configuration`, or returned from `@Bean` methods are beans.
- **Dependency injection** - Instead of writing `new BookingService(...)` yourself, a class lists what it needs in its constructor and Spring passes them in.
- **Entity** - A class that maps to a database table (`@Entity`).
- **Repository** - An interface for database queries; Spring writes the code.
- **DTO** - "Data transfer object": the shape of the JSON sent or received.
- **record** - A short Java way to write a class that only holds data (`record Slot(LocalDateTime start, LocalDateTime end, int freeChairs)`).
- **Optional** - A box that either holds a value or is empty, used instead of returning `null`.
- **Stream** - A chain like `list.stream().filter(...).map(...).toList()` that processes a list step by step.
- **Lambda** - A short inline function: `s -> s.isActive()`. A **method reference** `Shop::isListed` is an even shorter form.
- **Transaction** - A group of database changes that either all succeed or all get undone.

---

## 3. Backend: the entry point

### `src/main/java/com/wecare/barber/WeCareBarberApplication.java`

**What it does:** This is the `main` method. Running it starts Spring Boot. Spring Boot then starts an embedded Tomcat web server on port 8080, scans the `com.wecare.barber` package and everything below it, creates every `@Component` / `@Service` / `@RestController` / `@Configuration` it finds, and wires them together.

**Imports**
| Import | Why |
|---|---|
| `org.springframework.boot.SpringApplication` | The class whose `run(...)` method boots the whole app. |
| `org.springframework.boot.autoconfigure.SpringBootApplication` | The annotation that turns on auto-configuration and component scanning. |
| `org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration` | Imported only so it can be **excluded** (see below). |

**Complex lines**
- `@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)` - By default, when Spring Security is on the classpath, Spring Boot creates a fake in-memory user called `user` with a random password printed in the log. This app has its own JWT login, so that default user is turned off. The comment above the line says this.
- `SpringApplication.run(WeCareBarberApplication.class, args)` - Passes this class as the "starting point" for scanning, and passes command-line arguments through (so you could run with `--server.port=9090`, for example).

---

## 4. Backend: `config/` (startup and shared setup)

### `config/AppConfig.java`

**What it does:** Provides one shared `Clock` object to the whole app.

**Imports**
| Import | Why |
|---|---|
| `org.springframework.context.annotation.Bean` | Marks a method whose return value Spring should keep and hand out to anyone who asks for that type. |
| `org.springframework.context.annotation.Configuration` | Tells Spring this class contains `@Bean` methods. |
| `java.time.Clock` | Java's "what time is it now" object. |

**Complex lines**
- `@Bean Clock clock() { return Clock.systemUTC(); }` - Instead of calling `LocalDateTime.now()` directly everywhere, services ask Spring for a `Clock` and call `LocalDateTime.now(clock)`. Why? In tests you can swap in a fixed clock (for example "it is always 10:00 on Monday") and test things like "can I cancel 2 hours before?" reliably. UTC is used so the server's own time zone never matters; each shop's local time zone is applied separately (see `Shop.timeZone`).

### `config/AdminAccountInitializer.java`

**What it does:** When the app starts, it creates the platform admin account from the `ADMIN_EMAIL` and `ADMIN_PASSWORD` environment variables. If they are not set, it does nothing. If the password is shorter than 12 characters, it refuses to start the app.

**Imports**
| Import | Why |
|---|---|
| `com.wecare.barber.service.AuthService` | It calls `auth.ensureAdmin(...)` to actually create the account (and hash the password). |
| `org.slf4j.Logger`, `org.slf4j.LoggerFactory` | To write messages to the console log. SLF4J is the standard logging front-end used by Spring Boot. |
| `org.springframework.beans.factory.annotation.Value` | Reads a setting (from `application.yml` or an environment variable) into a constructor parameter. |
| `org.springframework.boot.CommandLineRunner` | An interface with a `run()` method that Spring calls once, right after startup. |
| `org.springframework.core.annotation.Order` | Controls the order when there are several `CommandLineRunner`s. |
| `org.springframework.stereotype.Component` | Makes Spring create this class automatically. |

**Complex lines**
- `@Order(1)` - Runs this before other startup runners (such as the demo seeder), so the admin exists first.
- `@Value("${app.admin.email:}") String email` - Reads the setting `app.admin.email`. The `:` with nothing after it means "default to an empty string if it is missing", so the app doesn't crash when the variable isn't set. In `application.yml` that setting is mapped to the `ADMIN_EMAIL` environment variable.
- `throw new IllegalStateException(...)` when the password is too short - Throwing during startup stops the whole app. This is deliberate: it is safer to refuse to start than to run production with a weak admin password.
- `if (auth.ensureAdmin(email, password))` - `ensureAdmin` returns `true` only if it actually created a new account, so the log line only appears the first time.

### `config/DemoDataSeeder.java`

**What it does:** Fills the database with sample data for development. The database keeps its data between restarts, so `run()` creates each demo account only if no account has that email yet, and creates the two shops and reviews only when the barber and salon accounts are new. The data: 5 demo users (admin and moderator only when `app.seed-demo-admin` is on, plus barber, salon owner and customer, all with password `password123`), a men's barber shop in Zamalek with 18 services, a women's salon in Dokki with 10 services, and two past bookings with reviews so star ratings show up.

**Imports**
| Import | Why |
|---|---|
| `com.wecare.barber.domain.*` | The `*` imports every class in `domain` at once (User, Shop, Booking, Review, Role, ShopType, ServiceCategory, ServiceOffering, WorkingHours, BookingStatus, VerificationStatus). It uses almost all of them, so one wildcard is shorter. |
| `com.wecare.barber.repo.BookingRepository`, `ReviewRepository`, `ShopRepository`, `UserRepository` | To save the sample rows into the database. |
| `org.springframework.boot.CommandLineRunner` | So `run()` executes once at startup. |
| `org.springframework.boot.autoconfigure.condition.ConditionalOnProperty` | Only create this class when a setting is on (see below). |
| `org.springframework.security.crypto.password.PasswordEncoder` | To hash `password123` with BCrypt before storing it. Passwords are never stored as plain text. |
| `org.springframework.stereotype.Component` | Auto-create by Spring. |
| `org.springframework.transaction.annotation.Transactional` | Runs the whole seeding inside one database transaction. |
| `java.math.BigDecimal` | Money values (prices, fees). `BigDecimal` is exact; `double` would give rounding errors like 149.99999. |
| `java.time.DayOfWeek`, `LocalDate`, `LocalDateTime`, `LocalTime` | Days of the week for opening hours, dates and times for the past bookings. |

**Complex lines**
- `@ConditionalOnProperty(name = "app.seed-demo-data", havingValue = "true")` - This whole class only exists when `app.seed-demo-data` is `true`. In production it is off, so no fake accounts with a known password are created.
- `@Transactional` on `run` - If anything fails halfway, everything is rolled back, so you never end up with half the demo data. It also keeps the database session open so lazy relations (like `shop.getServices()`) can be read.
- `if (users.existsByEmailIgnoreCase("barber@wecare.app")) return;` - Makes seeding safe to run twice: if the demo barber already exists, it stops.
- `String pw = encoder.encode("password123");` - Hashes the password once and reuses that hash for all demo users.
- `if (seedAdmin && !users.existsByEmailIgnoreCase("moderator@wecare.app"))` (added 2026-11-04) - Also creates a demo moderator, "Demo Moderator", but only under the same `app.seed-demo-admin` switch as the demo admin: a moderator can see owners' ID photos, so a known-password moderator must never exist in production.
- `barber.setVerificationStatus(VerificationStatus.APPROVED);` - Real shop owners must upload an ID and wait for an admin. The demo owners are pre-approved so their shops are visible straight away.
- `weCare.setFeatured(true);` - Marks the demo shop as a paid "featured" listing so it appears first in search.
- `add(weCare, ServiceCategory.HAIRCUT, "Classic haircut", "150", 30, true);` - Helper call: category, name, price in EGP (as a string so `BigDecimal` is exact), duration in minutes, and whether it can be done at the customer's home.
- `weCare = shops.save(weCare);` - Saving returns the saved copy (with its new id). Because `Shop` has `cascade = CascadeType.ALL` on services and working hours, saving the shop also saves all those child rows.
- `pastVisit(...)`:
  - `shop.getServices().get(2)` - Takes the third service in the list (index 2), the classic haircut for the barber shop.
  - `LocalDate.now().minusDays(7).atTime(15, 0)` - "Last week, at 3 pm".
  - `reviews.save(new Review(bookings.save(b), stars, comment));` - Saves the booking first (so it has an id), then creates and saves a review pointing to it.
- In `shop(...)`: the loop over `DayOfWeek.values()` creates opening hours for all 7 days: 11:00 to 23:59, except Friday which opens at 14:00 (after Friday prayers). `friday ? LocalTime.of(14, 0) : LocalTime.of(11, 0)` is the short "if/else" (ternary) form.
- `private static` helpers - `static` because they don't need any field of the class; they just build objects.

---

## 5. Backend: `domain/` (the database tables)

Every class marked `@Entity` here becomes a database table. JPA/Hibernate reads the annotations and creates the tables automatically (see `ddl-auto` in `application.yml`). The `enum` files are fixed lists of values.

**Shared import in every entity:** `jakarta.persistence.*` - the JPA annotations: `@Entity`, `@Table`, `@Id`, `@GeneratedValue`, `@Column`, `@ManyToOne`, `@OneToMany`, `@ManyToMany`, `@OneToOne`, `@JoinTable`, `@JoinColumn`, `@Enumerated`, `@Index`, `@UniqueConstraint`, `@OrderBy`, `FetchType`, `CascadeType`, `GenerationType`, `EnumType`. The wildcard is used because each entity needs many of them.

**Patterns repeated in every entity (explained once here):**
- `@Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;` - The primary key. `IDENTITY` means the database assigns 1, 2, 3... automatically on insert.
- `@ManyToOne(optional = false, fetch = FetchType.LAZY)` - "Many of these belong to one of those" (for example many bookings belong to one shop). `optional = false` means it is required (NOT NULL). `LAZY` means the related object is only loaded from the database when you actually use it, which avoids loading half the database for every query.
- `@Enumerated(EnumType.STRING)` - Store the enum as its name (`"CONFIRMED"`) instead of its position number (`1`). If someone later inserts a new value in the middle of the enum, the stored data still means the same thing.
- `@Column(precision = 10, scale = 2)` - Money column: up to 10 digits, 2 after the decimal point.
- `protected Booking() {}` (an empty constructor) - JPA needs a no-argument constructor to build objects from database rows. It is `protected` so your own code can't accidentally create an empty, invalid object.
- `private Instant createdAt = Instant.now();` - Records when the row was created. `Instant` is an exact moment in UTC.
- The one-line `getX()` / `setX()` methods are plain getters and setters. Fields with no setter (like `id`, `shop`) can't be changed after creation on purpose.

### `domain/Booking.java`

**What it does:** One appointment: which shop, which customer, which services, start/end time, total price, status, optional home visit details, and deposit/payment information.

**Imports:** `jakarta.persistence.*` (JPA, see above); `java.math.BigDecimal` (prices, deposit, fees); `java.time.Instant` (createdAt, depositPaidAt); `java.time.LocalDateTime` (start/end time in the shop's local time); `java.util.ArrayList`, `java.util.List` (the list of services).

**Complex lines**
- `@Table(name = "bookings", indexes = @Index(columnList = "shop_id,startTime"))` - Adds a database index on (shop, start time). The most common query is "all bookings of this shop around this time" (to check free slots), and the index makes it fast.
- `@ManyToMany @JoinTable(name = "booking_services")` - One booking can have several services and one service appears in many bookings. That needs a third "link" table, named `booking_services`.
- `private BookingStatus status = BookingStatus.PENDING;` - New bookings start as PENDING until the barber confirms.
- `private Double homeLatitude;` - `Double` (capital D, an object) instead of `double` so it can be `null` when the booking isn't at home.
- `cancellationFee`, `depositAmount`, `depositStatus`, `paymentMethod`, `paymentReference`, `depositPaidAt` - Deposit tracking. `paymentReference` is the payment provider's transaction id, needed later to refund.
- `@OneToOne(mappedBy = "booking", fetch = FetchType.LAZY) private Review review;` - The other side of `Review.booking`. `mappedBy` means "the foreign key column lives in the reviews table, not here".

### `domain/BookingStatus.java`

**What it does:** The possible states of a booking: PENDING, CONFIRMED, COMPLETED, CANCELLED, NO_SHOW. No imports.

- `public boolean blocksSlot()` - Returns true for PENDING and CONFIRMED. Only those take up a chair; a cancelled or finished booking frees the time again. The availability logic uses this.

### `domain/DepositStatus.java`

**What it does:** The life of a booking's deposit. The flow is: `NOT_DUE` (waiting for the barber) then `DUE` (barber confirmed, customer must pay) then `PAID`. After that it ends as `REFUNDED` (cancelled early enough), `FORFEITED` (cancelled late or no-show, the shop keeps it), or `VOID` (cancelled before paying). No imports; the `/** */` comments explain each value.

### `domain/IdDocument.java`

**What it does:** Stores one image or PDF (front or back) of a shop owner's ID card.

**Imports:** `jakarta.persistence.*` only.

**Complex lines**
- `uniqueConstraints = @UniqueConstraint(columnNames = {"verification_id", "side"})` - The database refuses two FRONT images for the same verification.
- `public static final int MAX_BYTES = 5 * 1024 * 1024;` - 5 MB file limit (1024 x 1024 bytes = 1 MB).
- `public enum Side { FRONT, BACK }` - An enum defined inside the class because it only makes sense here.
- `@Column(nullable = false, length = MAX_BYTES) private byte[] data;` - The raw file bytes stored in the database. `length` tells the database how big the column must be.
- The class comment explains why this is separate from `IdVerification`: so listing verifications doesn't load megabytes of images.

### `domain/IdVerification.java`

**What it does:** One ID submission by a shop owner: the ID number, status (PENDING/APPROVED/REJECTED), rejection reason, when it was submitted and reviewed, and by which admin.

**Imports:** `jakarta.persistence.*`; `java.time.Instant` (submittedAt, reviewedAt).

- `indexes = @Index(columnList = "status,submittedAt")` - Speeds up the admin's "pending submissions, oldest first" list.
- `@Column(nullable = false, length = 30) private String idNumber;` - Egyptian national IDs are 14 digits; 30 leaves room for passports.

### `domain/Notification.java`

**What it does:** One message in a user's in-app bell inbox (for example "pay your deposit" or "your ID was approved").

**Imports:** `jakarta.persistence.*`; `java.math.BigDecimal` (amount to pay or refunded); `java.time.Instant` (createdAt).

**Complex lines**
- `@Column(name = "is_read") private boolean read;` - `read` is a reserved word in some databases, so the column is renamed `is_read`.
- Two constructors: one for booking notifications (with booking and amount), one for text notifications (with a note, such as a rejection reason).

### `domain/NotificationType.java`

**What it does:** The kinds of notifications. The server only stores the type; each app (web/mobile) turns the type into a sentence in the user's language (English or Arabic). That is why there is no message text column. No imports.

### `domain/PaymentMethod.java`

**What it does:** APPLE_PAY, VISA, or WALLET (Vodafone Cash, Orange Cash and so on). No imports.

### `domain/Review.java`

**What it does:** A 1 to 5 star rating plus optional comment for a completed booking.

**Imports:** `jakarta.persistence.*`; `java.time.Instant`.

**Complex lines**
- Two indexes, on `shop_id` and `customer_id` - For "reviews of this shop" and "reviews by this customer".
- `@OneToOne(optional = false, fetch = FetchType.LAZY) @JoinColumn(unique = true) private Booking booking;` - The `unique = true` enforces "one review per booking" in the database itself, not just in Java code.
- The constructor copies `shop` and `customer` from the booking (`this.shop = booking.getShop();`). Storing them again looks redundant, but it makes "average rating of a shop" a simple query without joining through bookings.

### `domain/Role.java`

**What it does:** CUSTOMER, SHOP_OWNER, ADMIN, MODERATOR. Decides what a logged-in user is allowed to do. No imports.

- `MODERATOR` (added 2026-11-04) - A helper for the admin: checks shop owners' IDs, bans or unbans accounts and handles reported reviews, but can't touch platform settings (featured shops, roles). Nobody can sign up as one; the admin promotes an existing customer.
- `canModerate()`: `return this == ADMIN || this == MODERATOR;` - One place that answers "may this person work the moderation queues?", so the rule isn't repeated everywhere.

### `domain/ServiceCategory.java`

**What it does:** The fixed list of service categories customers can filter by (haircuts, beard styling, nails, makeup, packages and so on). Each value has a display name and an audience (MEN, WOMEN or UNISEX). No imports (it uses `ShopType`, which is in the same package, so no import is needed).

**Complex lines**
- `HAIRCUT("Haircuts", ShopType.MEN),` - An enum value with data attached. The values in brackets go into the constructor `ServiceCategory(String displayName, ShopType audience)`.
- `isPackage()` - True for MEN_PACKAGE and WOMEN_PACKAGE (bundles sold at one price).
- `allowedIn(ShopType shopType)`: `return audience == ShopType.UNISEX || shopType == ShopType.UNISEX || audience == shopType;` - A category can be sold by a shop if the category is unisex, OR the shop is unisex, OR they match. So a women-only salon cannot add "Beard styling".

### `domain/ServiceOffering.java`

**What it does:** One service a specific shop sells, with that shop's own name, description, price, duration in minutes, whether it can be done at home, and whether it is active.

**Imports:** `jakarta.persistence.*`; `java.math.BigDecimal` (price).

- `private int durationMinutes;` - Drives availability: a 45-minute service needs a 45-minute free gap.
- `private boolean active = true;` - Owners "delete" a service by switching it off, so old bookings that reference it still work.

### `domain/Shop.java`

**What it does:** A barber shop or salon: owner, name, description, type (MEN/WOMEN/UNISEX), phone, logo, address, city, time zone, map coordinates, number of chairs, booking slot size, home-service settings, featured flag, active flag, opening hours and services.

**Imports:** `jakarta.persistence.*`; `java.math.BigDecimal` (home service fee); `java.util.ArrayList`, `java.util.List` (working hours and services lists).

**Complex lines**
- `indexes = @Index(columnList = "latitude,longitude")` - Speeds up "shops near me" searches.
- `private String timeZone = "UTC";` with the comment about IANA zones - Opening hours and booking times are stored in the shop's local time ("Africa/Cairo"), so "11:00" means 11:00 in Cairo, no matter where the server runs.
- `private int chairs = 1;` - How many customers can be served at the same time. With 3 chairs, 3 bookings can overlap.
- `private int slotIntervalMinutes = 15;` - Customers can start at :00, :15, :30, :45.
- `@OneToMany(mappedBy = "shop", cascade = CascadeType.ALL, orphanRemoval = true)` - A shop has many opening-hours rows and many services. `cascade = ALL` means saving/deleting the shop also saves/deletes them. `orphanRemoval = true` means if you remove an item from the Java list, its row is deleted from the database.
- `@OrderBy("dayOfWeek")` - Always load opening hours sorted Monday to Sunday.
- `isListed()`: `return active && owner.getVerificationStatus() == VerificationStatus.APPROVED && !owner.isBanned();` - A shop is only visible to customers when the owner switched it on **and** an admin (or moderator) approved the owner's ID **and** the owner isn't banned. Unbanning the owner brings the shop back by itself.

### `domain/ShopType.java`

**What it does:** MEN, WOMEN, UNISEX. No imports.

### `domain/User.java`

**What it does:** A person with an account: email, username, password hash, full name, phone, role and (for shop owners) ID verification status.

**Imports:** `jakarta.persistence.*`; `java.time.Instant`.

**Complex lines**
- `@Table(name = "users")` - `user` is a reserved word in many databases (including H2 and PostgreSQL), so the table is called `users`.
- `@Column(nullable = false, unique = true)` on email, username and (only unique) phone - The database itself prevents two accounts with the same email/username/phone.
- `private String passwordHash;` - Only the BCrypt hash is stored, never the real password.
- The first constructor calls the second with `this(email, passwordHash, fullName, phone, null, role);` - "constructor chaining": same thing, with no username.
- `this.username = (username == null || username.isBlank()) ? email.split("@", 2)[0].trim() : username.trim();` - If no username was given, use the part of the email before `@` (so `barber@wecare.app` becomes `barber`). `split("@", 2)` splits at most into 2 pieces; `[0]` takes the first.
- `getVerificationStatus()`: `return verificationStatus == null ? VerificationStatus.NOT_SUBMITTED : verificationStatus;` - The column is allowed to be empty (so old rows survived when this column was added); the getter turns empty into NOT_SUBMITTED, so the rest of the code never has to check for `null`.
- `private Instant bannedAt;` and `@Column(length = 500) private String banReason;` (added 2026-11-04) - Set when a moderator or admin bans the account. Both columns may be empty: empty `bannedAt` means "not banned", so old rows needed no change when the columns were added (Hibernate's `ddl-auto: update` added them).
- `isBanned()`: `return bannedAt != null;`; `ban(at, reason)` sets both fields, `unban()` clears both - Small helper methods, so other classes never set the two fields separately.

### `domain/VerificationStatus.java`

**What it does:** NOT_SUBMITTED, PENDING, APPROVED, REJECTED for a shop owner's ID check. No imports.

### `domain/WorkingHours.java`

**What it does:** Opening and closing time for one shop on one day of the week, or "closed".

**Imports:** `jakarta.persistence.*`; `java.time.DayOfWeek` (MONDAY...SUNDAY); `java.time.LocalTime` (a clock time with no date, like 11:00).

- `uniqueConstraints = @UniqueConstraint(columnNames = {"shop_id", "dayOfWeek"})` - One row per shop per day; you can't have two "Monday" rows.

## 6. Backend: `dto/` (what goes in and out of the API)

### `dto/Dtos.java`

**What it does:** Holds every request body (JSON the app sends) and response body (JSON the server sends back) in one file. Each one is a Java `record`. A DTO ("data transfer object") is kept separate from the `domain` entities so you never send private fields (like `passwordHash`) to the app by accident, and so the database design can change without breaking the API.

**Imports**
| Import | Why |
|---|---|
| `com.wecare.barber.domain.*` | Responses are built from entities (User, Shop, Booking, Review, Notification...) and requests use the enums (Role, ShopType, ServiceCategory, BookingStatus, PaymentMethod...). |
| `jakarta.validation.Valid` | Tells the validator to also check each item inside a list (used in `WorkingHoursList`). |
| `jakarta.validation.constraints.*` | The validation rules: `@NotBlank`, `@NotNull`, `@NotEmpty`, `@Email`, `@Size`, `@Pattern`, `@Min`, `@Max`, `@DecimalMin`, `@DecimalMax`, `@Future`. When a controller receives a request marked `@Valid`, Spring checks these and returns an error automatically if one fails. |
| `java.math.BigDecimal` | Prices and money amounts. |
| `java.time.DayOfWeek`, `Instant`, `LocalDate`, `LocalDateTime`, `LocalTime` | Dates and times in requests and responses. |
| `java.util.List` | Lists in responses (services, slots, working hours). |

**Complex lines**
- `public final class Dtos { private Dtos() {} ... }` - A "holder" class: `final` so nobody extends it, private constructor so nobody creates one. It only exists to group the records, which you use as `Dtos.LoginRequest`, and so on.
- `public record RegisterRequest(@NotBlank @Email String email, ...)` - A `record` is a short way to write an immutable data class. Java writes the constructor, getters (`email()`), `equals`, and `toString` for you.
- `@Pattern(regexp = "^(?=.*[A-Za-z])[A-Za-z0-9._]{3,30}$", ...)` on `username` - This is a regular expression:
  - `^` and `$` mean "from start to end of the text".
  - `(?=.*[A-Za-z])` is a "look-ahead": somewhere there must be at least one letter. This stops a username like `01001234567` that could be confused with a phone number at login.
  - `[A-Za-z0-9._]{3,30}` means 3 to 30 characters, each a letter, digit, dot or underscore.
- `LoginRequest.resolvedIdentifier()` - `return (identifier != null && !identifier.isBlank()) ? identifier : email;` - New app versions send `identifier` (email, username or phone). Older versions only sent `email`. This picks whichever is filled, so old apps still work.
- `UserResponse.of(User u)` (and the other `of(...)` methods) - A "static factory": converts an entity into the DTO. Keeps the conversion in one place.
- `ShopRequest` validation: `@DecimalMin("-90") @DecimalMax("90") Double latitude` - Valid latitude is between -90 and 90, longitude between -180 and 180. `@Min(1) @Max(50) Integer chairs` - between 1 and 50 chairs. Fields are `Integer`/`Boolean`/`Double` (objects) rather than `int`/`boolean` so "not sent" (null) can be told apart from 0/false, and a default can be used.
- `WorkingHoursList(@NotNull @Valid List<WorkingHoursRequest> days)` - Without `@Valid`, the rules inside each `WorkingHoursRequest` would not be checked.
- `ShopResponse.of(Shop s, boolean includeInactiveServices)` calls the longer version with rating 0 and count 0 - Two overloads so callers that don't have ratings can skip them.
- `s.getWorkingHours().stream().map(WorkingHoursResponse::of).toList()` - Java streams: take each `WorkingHours`, convert it with `WorkingHoursResponse.of`, collect into a list. `WorkingHoursResponse::of` is a "method reference", short for `w -> WorkingHoursResponse.of(w)`.
- `.filter(o -> includeInactiveServices || o.isActive())` - Customers only see active services; the owner's dashboard passes `true` to also see switched-off ones.
- `ShopSearchResult` - One search result row. `Double distanceKm` is nullable (no distance if the customer gave no location). `sponsored` tells the app to show a "Sponsored" label on featured shops.
- `Slot(LocalDateTime start, LocalDateTime end, int freeChairs)` - One bookable time and how many chairs are still free.
- `CreateBookingRequest`: `@NotEmpty List<Long> serviceIds` (at least one service), `@NotNull @Future LocalDateTime startTime` (`@Future` rejects times in the past).
- `BookingResponse.of(Booking b, int freeCancellationHours)`:
  - `b.getStartTime() == null ? null : b.getStartTime().minusHours(freeCancellationHours)` - Works out "cancel before this time to get your deposit back" (for example start time minus 24 hours) so the app can show it.
  - `b.getReview() == null ? null : b.getReview().getRating()` - The customer's star rating if they reviewed, otherwise null (the app then shows a "Rate" button).
- `ReviewResponse.of(Review r)`: `r.getCustomer().getFullName().trim().split("\\s+", 2)[0]` - Privacy: only the reviewer's first name is shown. `\\s+` means "one or more spaces" (the double backslash is needed inside a Java string). It splits "Mohamed Omar" into "Mohamed" and "Omar" and takes the first.
- `NotificationResponse.of(...)` - `b == null ? null : ...` repeated because text notifications (like "ID approved") have no booking.
- `AdConfigResponse` - The ad unit IDs for Android and iOS (Google AdMob style) plus "show a full-screen ad every N searches". The comment explains why it comes from the server: you can change ads without releasing a new app version.

---

## 7. Backend: `repo/` (database queries)

A repository is an **interface** with no code. Spring Data JPA writes the implementation at startup. It even builds the SQL from the method **name**: `findByEmailIgnoreCase(String email)` becomes "select user where lower(email) = lower(?)".

**Shared imports**
| Import | Why |
|---|---|
| `org.springframework.data.jpa.repository.JpaRepository` | Extending `JpaRepository<Entity, Long>` gives you `save`, `findById`, `findAll`, `delete`, `count`... for free. `Long` is the id type. |
| `org.springframework.data.jpa.repository.Query` | Write the query yourself (in JPQL, which looks like SQL but uses class and field names) when a method name would be too long. |
| `org.springframework.data.repository.query.Param` | Connects a method parameter to a `:name` placeholder in the `@Query`. |
| `org.springframework.data.jpa.repository.Lock` + `jakarta.persistence.LockModeType` | Lock the selected database row (see below). |
| `java.util.List`, `Optional`, `Collection` | Return types. `Optional` means "might not be found" instead of returning `null`. |

### `repo/BookingRepository.java`

**What it does:** Queries for bookings.

**Imports:** `Booking`, `BookingStatus` (the entity and the status enum); `LockModeType`, `JpaRepository`, `Lock`, `Query`, `Param` (see above); `java.time.LocalDateTime` (time range); `Collection`, `List`, `Optional`.

**Complex lines**
- `findOverlapping(...)` with the `"""` text block - Finds bookings of a shop whose status is in the list (PENDING/CONFIRMED) and that overlap the time window. The overlap rule `b.startTime < :to and b.endTime > :from` is the standard test: two time ranges overlap if each one starts before the other ends. `"""` is a Java text block, so the query can span several lines.
- `findByCustomerIdOrderByStartTimeDesc` - "My bookings", newest first, built purely from the method name.
- `@Lock(LockModeType.PESSIMISTIC_WRITE) ... findByIdForUpdate` - Runs `SELECT ... FOR UPDATE`: the database locks that booking row until the transaction ends. If the customer double-taps "Pay", the second request waits and then sees the deposit is already PAID, so the card isn't charged twice.
- `findByShopIdAndStartTimeBetweenOrderByStartTime` - The shop's bookings for a day/week, sorted by time (the owner's calendar).

### `repo/IdDocumentRepository.java`

Empty interface: it only needs the free `save`/`findById` methods. Imports: `IdDocument`, `JpaRepository`.

### `repo/IdVerificationRepository.java`

**Imports:** `IdDocument`, `IdVerification`, `VerificationStatus`, `JpaRepository`, `Query`, `Param`, `List`, `Optional`.

- `findFirstByUserIdOrderBySubmittedAtDesc` - The owner's latest submission (`First` + `Desc` = newest one only).
- `findByStatusOrderBySubmittedAtAsc` - Admin queue: pending ones, oldest first (first come, first served).
- `documentSides(...)`: `select d.side from IdDocument d ...` - Selects only the `side` column (FRONT/BACK), not the big image bytes, to show which sides were uploaded.
- `document(id, side)` - Loads one image when the admin opens it.

### `repo/NotificationRepository.java`

**Imports:** `Notification`; `org.springframework.data.domain.Pageable` (limit how many rows come back); `JpaRepository`; `org.springframework.data.jpa.repository.Modifying` (needed for update queries); `Query`; `Param`; `List`.

- `findByRecipientIdOrderByCreatedAtDesc(Long recipientId, Pageable page)` - Latest notifications; the `Pageable` argument limits it to, for example, 50.
- `countByRecipientIdAndReadFalse` - The number on the red bell badge.
- `@Modifying @Query("update Notification n set n.read = true ...") int markAllRead(...)` - One SQL `UPDATE` marks everything read, instead of loading each row. `@Modifying` is required because Spring otherwise expects a `select`. It returns how many rows changed.

### `repo/ReviewRepository.java`

**Imports:** `Review`, `JpaRepository`, `Query`, `Param`; `Collection`, `HashMap`, `List`, `Map` (to return ratings per shop).

**Complex lines**
- `ratingStats(...)`: `select r.shop.id, avg(r.rating), count(r) from Review r where r.shop.id in :shopIds group by r.shop.id` - In one query, gets the average and count for many shops at once (for the search results page), instead of one query per shop.
- `List<Object[]>` - Because the query returns 3 mixed values per row, each row comes back as an array: `[shopId, average, count]`.
- `record Rating(double average, int count) { public static final Rating NONE = new Rating(0, 0); }` - A small record defined inside the interface. `NONE` is a ready-made "no reviews" value.
- `default Map<Long, Rating> ratingsFor(...)` - A `default` method is a method with real code inside an interface. It turns the raw rows into a nice `Map` from shop id to rating.
  - `if (shopIds.isEmpty()) return Map.of();` - `IN ()` with an empty list is invalid SQL in some databases, so it returns early.
  - `Math.round(((Number) row[1]).doubleValue() * 10) / 10.0` - Rounds to one decimal: 4.4667 x 10 = 44.667, rounded to 45, divided by 10 = 4.5. The cast to `Number` is because databases may return the average as `Double` or `BigDecimal`.

### `repo/ServiceOfferingRepository.java`

**Imports:** `ServiceOffering`, `JpaRepository`, `Collection`, `List`.

- `findByShopIdAndActiveTrue` - A shop's active services.
- `findByShopIdAndIdIn(shopId, ids)` - Loads the services the customer picked, **only if they belong to that shop**, so nobody can book shop A with a cheap service id from shop B.

### `repo/ShopRepository.java`

**Imports:** `Shop`, `VerificationStatus`, `LockModeType`, `JpaRepository`, `Lock`, `Query`, `Param`, `List`, `Optional`.

**Complex lines**
- `findActiveInBox(minLat, maxLat, minLng, maxLng)` - Finds listed shops inside a rectangle on the map. The comment says it is a "coarse pre-filter": the database quickly throws away far-away shops using the lat/lng index, then `SearchService` computes the real distance for the few that remain. Note it writes the full enum name `com.wecare.barber.domain.VerificationStatus.APPROVED` inside the query, because JPQL needs the fully qualified name for enum constants.
- `findByActiveTrueAndOwnerVerificationStatus(status)` - Method-name query that goes through a relation: `Owner` + `VerificationStatus` means `shop.owner.verificationStatus`.
- `findByActiveTrueAndFeaturedTrueAndOwnerVerificationStatus` - Featured shops for the ad slot.
- `findByIdForUpdate` with `PESSIMISTIC_WRITE` - Locks the shop row while a booking is created. If two customers try to take the last free chair at the same second, the second one waits, then sees the chair is taken.

### `repo/UserRepository.java`

**Imports:** `Role`, `User`, `JpaRepository`, `List`, `Optional`.

- `findByEmailIgnoreCase`, `findByUsernameIgnoreCase`, `findByPhone` - Login accepts any of the three. `IgnoreCase` so `Omar@Gmail.com` matches `omar@gmail.com`.
- `existsBy...` - Used during registration to say "this email is already used".
- `findByRole(Role.ADMIN)` - To notify all admins when someone submits an ID.
- `findByRoleIn(roles)` (added 2026-11-04) - `In` means "role is any of this list". `VerificationService` calls it with `List.of(Role.ADMIN, Role.MODERATOR)` so moderators are told about new IDs too.
- `existsByIdAndDeletedAtIsNullAndBannedAtIsNull(id)` - A long method-name query: "is there a user with this id that isn't deleted and isn't banned?". `JwtAuthFilter` calls it on every request.
- `search(q, Pageable)` - A hand-written `@Query` for the moderators' account search. `lower(...) like concat('%', :q, '%')` means "contains q, ignoring upper/lower case" (the service lower-cases `q` first). `:q = ''` lets an empty search list everyone. Deleted accounts are left out; `Pageable` limits it to 50 rows, newest first.
- `findByBannedAtIsNotNullAndDeletedAtIsNullOrderByBannedAtDesc()` - The "Banned only" list, most recently banned first.

---

## 8. Backend: `security/` (login tokens and access rules)

**How login works in this app, in short:** The user logs in with a password. The server replies with a **JWT** (JSON Web Token), a signed string that says "user 5, email x, role CUSTOMER, valid until date Y". The app stores it and sends it on every request in the header `Authorization: Bearer <token>`. The server checks the signature on every request. No session is stored on the server ("stateless").

### `security/AuthUser.java`

**What it does:** A tiny record `(id, email, role)` describing who is calling. Controllers receive it with `@AuthenticationPrincipal AuthUser me`.

**Imports:** `com.wecare.barber.domain.Role`.

### `security/JwtService.java`

**What it does:** Creates tokens (`issue`) and checks them (`parse`).

**Imports**
| Import | Why |
|---|---|
| `com.wecare.barber.domain.Role`, `User` | Put user info into the token, and turn the role text back into the enum. |
| `io.jsonwebtoken.Claims` | The data inside a token (subject, email, role, dates). From the JJWT library added in `pom.xml`. |
| `io.jsonwebtoken.JwtException` | Thrown when a token is fake, changed or expired. |
| `io.jsonwebtoken.Jwts` | The builder/parser entry point. |
| `io.jsonwebtoken.security.Keys` | Turns the secret text into a proper HMAC-SHA signing key. |
| `org.springframework.beans.factory.annotation.Value` | Reads `app.jwt.secret` and `app.jwt.ttl` from settings. |
| `org.springframework.stereotype.Service` | Spring creates it automatically. |
| `javax.crypto.SecretKey` | The Java type of the signing key. |
| `java.nio.charset.StandardCharsets` | Convert the secret string to bytes with UTF-8. |
| `java.time.Duration`, `java.time.Instant` | Token lifetime and "now". |
| `java.util.Date` | The JJWT library still takes `Date` for issue/expiry times. |
| `java.util.Optional` | `parse` returns empty instead of throwing when a token is bad. |

**Complex lines**
- `@Value("${app.jwt.ttl:P30D}") Duration ttl` - Token lifetime, default `P30D`, which is ISO-8601 for "period of 30 days". Spring converts the text into a `Duration` automatically.
- `if (secret.getBytes(StandardCharsets.UTF_8).length < 32) throw ...` - HS256 signing needs a key of at least 256 bits (32 bytes). A shorter secret would be easy to guess, so the app refuses to start.
- `Keys.hmacShaKeyFor(...)` - Builds the HMAC-SHA key from the secret bytes.
- `issue(User user)` builder chain:
  - `.subject(user.getId().toString())` - The standard "who is this" field, set to the user id.
  - `.claim("email", ...)`, `.claim("role", ...)` - Extra data, so the server doesn't need a database lookup on every request.
  - `.issuedAt(...)`, `.expiration(Date.from(now.plus(ttl)))` - Valid from now until now + 30 days.
  - `.signWith(key).compact()` - Signs it and produces the final `xxxxx.yyyyy.zzzzz` string.
- `parse(String token)`:
  - `Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload()` - Checks the signature with the same key and checks the expiry date. If anyone changed even one character (for example changed role to ADMIN), the signature no longer matches and it throws.
  - `catch (JwtException | IllegalArgumentException e) { return Optional.empty(); }` - Catches two kinds of error in one `catch` (the `|` "multi-catch"). Bad token means "not logged in", not a crash.

### `security/JwtAuthFilter.java`

**What it does:** Runs before every request. If the request has a valid `Bearer` token, it tells Spring Security "this request is from user X with role Y".

**Imports**
| Import | Why |
|---|---|
| `jakarta.servlet.FilterChain` | The chain of filters; you call `chain.doFilter` to pass the request on. |
| `jakarta.servlet.ServletException`, `java.io.IOException` | Exceptions the filter method signature must declare. |
| `jakarta.servlet.http.HttpServletRequest`, `HttpServletResponse` | The incoming request and outgoing response. |
| `org.springframework.http.HttpHeaders` | Gives the constant `AUTHORIZATION` (the header name), avoiding typos. |
| `org.springframework.security.authentication.UsernamePasswordAuthenticationToken` | Spring Security's "this person is authenticated" object. |
| `org.springframework.security.core.authority.SimpleGrantedAuthority` | Represents a role, like `ROLE_ADMIN`. |
| `org.springframework.security.core.context.SecurityContextHolder` | Where Spring Security keeps "who is the current user" for this request. |
| `org.springframework.stereotype.Component` | Auto-create. |
| `org.springframework.web.filter.OncePerRequestFilter` | Base class that guarantees the filter runs only once per request. |
| `java.util.List` | `List.of(...)` for the roles list. |

**Complex lines**
- `if (header != null && header.startsWith("Bearer "))` then `header.substring(7)` - `"Bearer "` is 7 characters, so `substring(7)` gives just the token.
- `jwtService.parse(...).ifPresent(user -> { ... })` - Only runs the block when the token was valid.
- `.filter(u -> users.existsByIdAndDeletedAtIsNullAndBannedAtIsNull(u.id()))` before `ifPresent` - A token stays valid for 30 days, so the filter also asks the database whether the account still exists and isn't banned. If it is banned (or deleted), the request continues as anonymous and protected endpoints answer 401, so a ban works at once, not only after the token expires.
- `new UsernamePasswordAuthenticationToken(user, null, List.of(new SimpleGrantedAuthority("ROLE_" + user.role().name())))` - Arguments: who (our `AuthUser`, which controllers later receive), credentials (`null`, there is no password at this point), and roles. The `ROLE_` prefix is required because `hasRole("ADMIN")` in `SecurityConfig` looks for `ROLE_ADMIN`.
- `var auth = ...` - `var` lets Java figure out the type, which here is long.
- `chain.doFilter(request, response);` - Always passes the request on. If there was no valid token, the request continues as "anonymous", and `SecurityConfig` decides whether that is allowed.

### `security/SecurityConfig.java`

**What it does:** The security rulebook: which URLs are public, which need login, which need a role. Also sets CORS (which websites/apps may call the API) and the password hasher.

**Imports**
| Import | Why |
|---|---|
| `org.springframework.beans.factory.annotation.Value` | Reads `app.cors.allowed-origins`. |
| `org.springframework.context.annotation.Bean`, `Configuration` | This class provides beans. |
| `org.springframework.http.HttpMethod` | To make rules for GET only. |
| `org.springframework.http.HttpStatus` | `UNAUTHORIZED` (401) response code. |
| `org.springframework.security.config.annotation.web.builders.HttpSecurity` | The builder used to configure security. |
| `org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer` | Gives `AbstractHttpConfigurer::disable` to switch CSRF off. |
| `org.springframework.security.config.http.SessionCreationPolicy` | `STATELESS` (no server session). |
| `org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder` | The BCrypt password hasher. |
| `org.springframework.security.crypto.password.PasswordEncoder` | The interface type that the rest of the app asks for. |
| `org.springframework.security.web.SecurityFilterChain` | The finished set of rules this method returns. |
| `org.springframework.security.web.authentication.HttpStatusEntryPoint` | Reply with a plain 401 when not logged in. |
| `org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter` | Used as a position marker: "put our JWT filter before this one". |
| `org.springframework.web.cors.CorsConfiguration`, `CorsConfigurationSource`, `UrlBasedCorsConfigurationSource` | Build the CORS rules and attach them to `/api/**`. |
| `java.util.List` | Lists of origins, methods, headers. |

**Complex lines**
- `.csrf(AbstractHttpConfigurer::disable)` - CSRF protection is for websites that use cookies. This app uses tokens in a header, which other websites can't send automatically, so CSRF is not needed.
- `.cors(c -> c.configurationSource(corsSource()))` - Applies the CORS rules below.
- `.headers(h -> h.frameOptions(f -> f.sameOrigin()))` - The H2 database console (dev only) shows itself inside an HTML frame. By default Spring blocks frames; this allows frames from the same site.
- `.sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))` - Never create a server session; every request must carry its token.
- `.exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))` - When not logged in, reply `401` instead of redirecting to a login web page (an app can't use a redirect).
- `.authorizeHttpRequests(...)` - The rules are checked **top to bottom; the first match wins**:
  1. Register and login are open to everyone.
  2. `GET` on `/api/shops/**`, `/api/catalog/**`, `/api/config/**` is public, so people can browse before signing up. (`**` means "anything below this path".)
  3. H2 console and the `/error` page are open.
  4. The web app's own files (`/`, `index.html`, `.css`, `.js`) are open.
  5. `/api/owner/**` needs role SHOP_OWNER or ADMIN.
  6. The moderation endpoints accept ADMIN **or** MODERATOR (`hasAnyRole("ADMIN", "MODERATOR")`): `/api/admin/verifications/**`, `/api/admin/reviews/**`, `GET /api/admin/users`, and `POST /api/admin/users/*/ban` and `/unban` (`*` is exactly one path part, the user id).
  7. Every other `/api/admin/**` URL needs ADMIN. Because the first match wins, the moderator rules must come **before** this line; a moderator calling, say, `PATCH /api/admin/shops/{id}/featured` or `PATCH /api/admin/users/{id}/role` gets 403.
  8. Everything else needs any logged-in user.
- `.addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class)` - Runs our token check early, before Spring's own login filter.
- `corsSource()` - Browsers block a page from calling an API on a different address unless the API allows it. The mobile apps load the UI from addresses like `capacitor://localhost` or `https://localhost`, so those are listed in `app.cors.allowed-origins`. `setMaxAge(3600L)` lets the browser cache this permission for 1 hour (`L` means a `long` number).
- `passwordEncoder()` returns `new BCryptPasswordEncoder()` - BCrypt is a slow-on-purpose hash with a random salt. Even if the database leaked, passwords are very hard to recover.

## 9. Backend: `service/` (the business rules)

Services hold the real logic. Controllers only receive the HTTP request and call a service; services check the rules, use repositories to read/write the database, and return DTOs.

**Shared imports and patterns in the services (explained once here):**
| Import / pattern | Why |
|---|---|
| `org.springframework.stereotype.Service` | Marks the class as a service so Spring creates one shared instance and injects it where needed. |
| `org.springframework.transaction.annotation.Transactional` | Wraps a method in a database transaction: either all of its changes are saved, or none are (if an error is thrown, everything is rolled back). On a class, it applies to every public method. |
| `@Transactional(readOnly = true)` | For methods that only read. It tells the database and Hibernate no writes will happen, which is a bit faster and safer. |
| `com.wecare.barber.web.ApiException` | The app's own error type: `ApiException.notFound("Shop")` becomes an HTTP 404 with a JSON message. |
| `com.wecare.barber.security.AuthUser` | "Who is calling", passed in from the controller so the service can check ownership. |
| Constructor with all dependencies as parameters | "Constructor injection": Spring sees the constructor and passes in the repositories and other services automatically. Fields are `final`, so they can't be changed later. |
| `.orElseThrow(() -> ApiException.notFound("X"))` | `findById` returns an `Optional`. This means "give me the value, or if it wasn't found, throw a 404". |
| `.filter(Shop::isListed)` on an `Optional` | If the shop exists but isn't listed, treat it as not found, so customers can't see hidden shops by guessing ids. |
| **Automatic saving ("dirty checking")** | Inside a `@Transactional` method, if you load an entity and call a setter (for example `b.setStatus(...)`), Hibernate saves the change by itself when the method ends. That is why many methods change an entity but never call `save()`. |

### `service/AuthService.java`

**What it does:** Register, log in, change password, create the admin, and "who am I".

**Imports**
| Import | Why |
|---|---|
| `com.wecare.barber.domain.Role`, `User` | Create users and check roles. |
| `com.wecare.barber.dto.Dtos.AuthResponse`, `ChangePasswordRequest`, `LoginRequest`, `RegisterRequest`, `UserResponse` | Request and response records. Imported one by one (instead of `Dtos.*`) because only these five are used. |
| `com.wecare.barber.repo.UserRepository` | Find and save users. |
| `com.wecare.barber.security.JwtService` | Create a login token after register/login. |
| `com.wecare.barber.web.ApiException` | Return errors such as 409 "Email already registered". |
| `org.springframework.beans.factory.annotation.Value` | Reads the phone prefix setting (`+20` for Egypt). |
| `org.springframework.http.HttpStatus` | For `UNAUTHORIZED` (401) on wrong password. |
| `org.springframework.security.crypto.password.PasswordEncoder` | Hash new passwords and compare login passwords. |
| `Service`, `Transactional` | See the shared table above. |

**Complex lines**
- `Role role = req.role() == null ? Role.CUSTOMER : req.role();` then `if (role == Role.ADMIN || role == Role.MODERATOR) throw ...` - Default role is CUSTOMER. Nobody may register themselves as ADMIN or MODERATOR through the public API (otherwise anyone could give themselves those powers); the answer is 400.
- `refuseBanned(user)` (added 2026-11-04) - Called right after the password is checked (before a two-factor code is sent) and again after the code is typed, in case the account was banned in between. A banned user gets **403** "This account has been banned...", not the usual 401, so the app can show a clear message. The check comes after the password on purpose: otherwise anyone could find out which accounts are banned.
- `String email = req.email().trim().toLowerCase();` - Saves emails in one consistent form, so `Omar@X.com` and `omar@x.com` are the same account.
- `String normalizedUsername = chosenUsername ? req.username().trim() : freeUsername(email);` - Uses the chosen username, or generates one.
- The three `exists...` checks - Return a clear 409 Conflict message instead of a database crash on the unique columns.
- `users.save(new User(email, encoder.encode(req.password()), ...))` - Stores only the hash of the password.
- `return new AuthResponse(jwt.issue(user), UserResponse.of(user));` - The user is logged in straight after registering.
- `login(...)`:
  ```java
  users.findByEmailIgnoreCase(identifier)
       .or(() -> users.findByUsernameIgnoreCase(identifier))
       .or(() -> users.findByPhone(normalizePhone(identifier)))
       .orElseThrow(...)
  ```
  Tries email first; if not found, tries username; then phone. `Optional.or(...)` only runs the next lookup if the previous one was empty.
- The **same** error message is used for "no such user" and "wrong password" - On purpose, so attackers can't find out which emails have accounts.
- `encoder.matches(req.password(), user.getPasswordHash())` - BCrypt hashes the typed password with the same salt and compares.
- `normalizePhone(...)`:
  - `phone.replaceAll("[\\s().\\-]", "")` - Removes spaces, brackets, dots and dashes. `[...]` is "any of these characters", `\\s` is a space, `\\-` is a dash.
  - `if (p.startsWith("00")) p = "+" + p.substring(2);` - `0020100...` becomes `+20100...`.
  - `else if (p.startsWith("0")) p = phonePrefix + p.substring(1);` - The local form `0100...` becomes `+20100...`.
  - So all three ways of writing one Egyptian number are stored the same way, as the comment says.
  - It has no `private` keyword (package-private) so the tests in the same package can call it.
- `freeUsername(...)`:
  - `email.substring(0, email.indexOf('@'))` - The part before `@`.
  - `.replaceAll("[^A-Za-z0-9._]", "")` - `[^...]` means "anything NOT in this list", so it removes characters not allowed in usernames.
  - `if (base.length() < 3) base = "user" + base;` - Minimum 3 characters.
  - `for (int i = 2; users.existsByUsernameIgnoreCase(candidate); i++) candidate = base + i;` - If `omar` is taken, try `omar2`, `omar3`... until a free one is found.
- `changePassword(...)` - Checks the current password, then `user.setPasswordHash(...)`. No `save()` needed (dirty checking).
- `ensureAdmin(...)` - Creates the admin only if the email is unused. If the email belongs to a normal user, it throws so that a customer's account is never turned into an admin by mistake. As the comment says, an existing admin is left alone so a password changed in the app is not reset on every restart.
- `me(...)`: `users.findById(userId).map(UserResponse::of).orElseThrow(...)` - Load, convert to DTO, or 404.

### `service/AvailabilityService.java`

**What it does:** Works out which start times are free for a shop on a date, for a given total duration. A time is free if, during the whole appointment, fewer bookings overlap it than the shop has chairs.

**Imports**
| Import | Why |
|---|---|
| `com.wecare.barber.domain.Booking`, `BookingStatus`, `Shop`, `WorkingHours` | The data it calculates from. |
| `com.wecare.barber.dto.Dtos.Slot` | The result type (start, end, free chairs). |
| `com.wecare.barber.repo.BookingRepository` | To load existing bookings for that day. |
| `Service`, `Transactional` | See above. |
| `java.time.*` | `LocalDate`, `LocalDateTime`, `Clock`, `ZoneId`: wildcard because several are used. |
| `java.util.ArrayList`, `Arrays`, `List` | Building the result list; `Arrays.stream` over the enum values. |

**Complex lines**
- `static final List<BookingStatus> BLOCKING = Arrays.stream(BookingStatus.values()).filter(BookingStatus::blocksSlot).toList();` - Computed once: the list of statuses that take a chair (PENDING, CONFIRMED). If a new blocking status is added to the enum later, this updates automatically.
- Finding today's opening hours:
  ```java
  shop.getWorkingHours().stream().filter(w -> w.getDayOfWeek() == date.getDayOfWeek()).findFirst().orElse(null);
  ```
  Picks the row for that weekday. If there is none, or the shop is closed, it returns an empty list.
- `LocalDateTime now = LocalDateTime.now(clock.withZone(ZoneId.of(shop.getTimeZone())));` - "Now" in the shop's own time zone (Cairo). This is compared with opening hours, which are also in Cairo time.
- `List<Booking> taken = bookings.findOverlapping(shop.getId(), dayOpen, dayClose, BLOCKING);` - **One** query loads all active bookings of that day; then everything else is calculated in memory.
- `int step = Math.max(5, shop.getSlotIntervalMinutes());` - Step between start times, never less than 5 minutes (protects against a bad value like 0, which would loop forever).
- The `for` loop:
  ```java
  for (LocalDateTime start = dayOpen;
       !start.plusMinutes(durationMinutes).isAfter(dayClose);
       start = start.plusMinutes(step))
  ```
  Start at opening time; keep going while the appointment would still finish by closing time; move forward by one step each time.
- `if (!start.isAfter(now)) continue;` - Skip times that are already in the past today.
- `if (busy < shop.getChairs()) result.add(new Slot(start, end, shop.getChairs() - busy));` - Free if at least one chair is left; also reports how many.
- `isFree(...)` - Checks that the exact start time the customer picked is in the free list. Used when actually creating a booking.
- `maxConcurrent(...)` - The cleverest part. Imagine a 60-minute window 10:00 to 11:00 and two bookings 10:00-10:30 and 10:30-11:00. Both overlap the window, but they never overlap **each other**, so they only use **one** chair. Counting "bookings in the window" would wrongly say 2. Instead:
  - For each overlapping booking, take the moment it starts (or the window start, if it started earlier): `b.getStartTime().isBefore(from) ? from : b.getStartTime()`.
  - Count how many bookings are running at exactly that moment: started at or before `t` and end after `t`.
  - The highest count is the real number of chairs in use. (The busiest moment is always at the start of some booking, which is why checking only those moments is enough.)
  - `(int) overlapping.stream()...count()` - `count()` returns a `long`, so it is cast to `int`.

### `service/BookingPolicy.java`

**What it does:** The deposit and refund rules in one place: deposit is X% of the total; the deposit is refunded only if the customer cancels at least N hours before the start.

**Imports**
| Import | Why |
|---|---|
| `org.springframework.beans.factory.annotation.Value` | Reads `app.booking.free-cancellation-hours` and `app.booking.deposit-percent`. |
| `org.springframework.stereotype.Component` | Auto-create (it is a helper, so `@Component` rather than `@Service`; both behave the same). |
| `java.math.BigDecimal`, `java.math.RoundingMode` | Exact money calculation and how to round. |
| `java.time.Duration`, `java.time.LocalDateTime` | Time between now and the booking. |

**Complex lines**
- `@Value("${app.booking.free-cancellation-hours:3}")` and `@Value("${app.booking.deposit-percent:20}")` - Defaults (3 hours, 20%) used only if `application.yml` doesn't set them.
- `total.multiply(BigDecimal.valueOf(depositPercent)).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP)` - total x 20 / 100, rounded to 2 decimals the normal way (0.5 rounds up). With `BigDecimal` you **must** give the rounding for division, or it throws an error when the result has endless decimals (like 1/3).
- `refundable(now, bookingStart)`: `!Duration.between(now, bookingStart).minusHours(freeCancellationHours).isNegative()` - Time left until the booking, minus the free window. If what remains is not negative, there was enough notice, so refund. Example: 5 hours left minus 3 = 2 hours, which is not negative, so refundable.

### `service/BookingService.java`

**What it does:** Everything a customer does with bookings: view a shop, see reviews, check free slots, book, list my bookings, cancel, pay the deposit, leave a review.

**Imports**
| Import | Why |
|---|---|
| `com.wecare.barber.domain.*` | Shop, Booking, User, ServiceOffering, Review, BookingStatus, PaymentMethod. |
| `com.wecare.barber.dto.Dtos.*` | Many records: ShopResponse, ReviewResponse, ReviewRequest, SlotsResponse, CreateBookingRequest, BookingResponse. Wildcard because there are many. |
| `com.wecare.barber.repo.BookingRepository`, `ReviewRepository`, `ServiceOfferingRepository`, `ShopRepository`, `UserRepository` | Database access. |
| `com.wecare.barber.security.AuthUser` | The caller. |
| `com.wecare.barber.web.ApiException` | Errors. |
| `Service`, `Transactional` | See above. |
| `java.math.BigDecimal` | Total price. |
| `java.time.LocalDate` | Date for slot lookups. |
| `java.util.LinkedHashSet`, `java.util.List` | Remove duplicate service ids while keeping their order. |

**Complex lines**
- `shopDetails(...)`: `reviews.ratingsFor(List.of(shopId)).getOrDefault(shopId, ReviewRepository.Rating.NONE)` - Gets this shop's rating, or "0 stars, 0 reviews" if none.
- `addReview(...)` - Three checks: it must be your booking (`ownBooking`), it must be COMPLETED, and not reviewed before. `req.comment() == null || req.comment().isBlank() ? null : req.comment().trim()` stores an empty comment as `null`.
- `slots(...)`: `chosen.stream().mapToInt(ServiceOffering::getDurationMinutes).sum()` - Total duration of all chosen services (haircut 30 + beard 20 = 50 minutes), then looks for 50-minute gaps.
- `create(...)` - The most important method:
  1. `shops.findByIdForUpdate(req.shopId())` - **Locks the shop row** (see `ShopRepository`). Two customers booking the same shop at the same moment are handled one after the other, so the last chair can't be sold twice.
  2. `resolveServices(...)` - Checks the services belong to this shop, are active, and (for home visits) can be done at home.
  3. If `atHome`: the address is required, and `SearchService.haversineKm(...) > shop.getHomeServiceRadiusKm()` rejects addresses outside the shop's travel area.
  4. `if (!availability.isFree(...)) throw ApiException.conflict(...)` - Re-checks the slot is still free (someone may have booked it while the customer was choosing).
  5. Builds the `Booking`, sets price, times, home details, notes.
  6. `b.setDepositAmount(policy.deposit(b.getTotalPrice()));` - Works out the deposit now, but its status stays NOT_DUE until the barber confirms (as the comment says).
- `cancel(...)`: `if (!b.getStatus().blocksSlot()) throw ...` - You can only cancel a PENDING or CONFIRMED booking. Then `deposits.onCustomerCancel(b)` decides refund or not, and the status becomes CANCELLED.
- `payDeposit(...)`: `bookings.findByIdForUpdate(bookingId).filter(x -> x.getCustomer().getId().equals(caller.id()))` - Locks the booking (stops double charging) and checks it's yours. `.equals` is used to compare `Long` ids, because `==` on `Long` objects compares memory addresses, not values.
- `ownBooking(...)` - "Not your booking" returns 404 rather than 403, so nobody can find out which booking ids exist.
- `resolveServices(...)`:
  - `var ids = new LinkedHashSet<>(serviceIds);` - A set removes duplicates (`[5, 5, 7]` becomes `[5, 7]`), so a service can't be counted twice.
  - `if (chosen.size() != ids.size()) throw ...` - If the database returned fewer services than requested, at least one id was wrong, from another shop, or inactive.
  - `chosen.stream().anyMatch(o -> !o.isAvailableAtHome())` - "Is there any service that can't be done at home?"
- `total(...)`: `chosen.stream().map(ServiceOffering::getPrice).reduce(BigDecimal.ZERO, BigDecimal::add)` - Adds all prices together starting from 0. `reduce` is the stream way of writing a sum loop for `BigDecimal`. Then adds the home-service fee if needed.

### `service/DepositService.java`

**What it does:** The deposit's whole life: ask the customer to pay when the barber confirms, take the payment, and refund or keep it when a booking is cancelled or the customer doesn't show up.

**Imports**
| Import | Why |
|---|---|
| `com.wecare.barber.domain.*` | Booking, DepositStatus, BookingStatus, NotificationType, PaymentMethod. |
| `com.wecare.barber.service.payment.PaymentGateway` | The interface for charging/refunding. |
| `com.wecare.barber.service.payment.PaymentGateway.PaymentFailedException` | The "card declined" exception, nested inside `PaymentGateway`. |
| `com.wecare.barber.web.ApiException` | Errors. |
| `org.springframework.beans.factory.ObjectProvider` | A "maybe there is one" wrapper (see below). |
| `org.springframework.beans.factory.annotation.Value` | Reads the currency (EGP). |
| `org.springframework.http.HttpStatus` | `SERVICE_UNAVAILABLE` (503) and `PAYMENT_REQUIRED` (402). |
| `Service`, `Transactional` | See above. `@Transactional` is on the class, so every method is in a transaction. |
| `java.math.BigDecimal` | Amounts. |
| `java.time.Clock`, `Instant`, `LocalDateTime`, `ZoneId` | Current time in the shop's zone; when the deposit was paid. |

**Complex lines**
- `private final ObjectProvider<PaymentGateway> gateway;` - The only payment gateway in the code (`DemoPaymentGateway`) exists only when `app.payments.provider=demo`. If there is no gateway, a normal constructor parameter would make the app fail to start. `ObjectProvider` lets the app start anyway and ask later: `gateway.getIfAvailable()` returns `null` if there isn't one.
- `requestDeposit(...)`: `if (b.getDepositAmount().signum() <= 0 || b.getDepositStatus() != DepositStatus.NOT_DUE) return;` - `signum()` is -1, 0 or 1 for negative, zero, positive. Skip if there's no deposit to pay or it was already requested. Otherwise set DUE and send a DEPOSIT_DUE notification.
- `pay(...)`:
  - Allowed only if the booking is CONFIRMED and the deposit is DUE. The error message is chosen with `?:`: "already paid" if PAID, otherwise "wait for the barber".
  - `if (pg == null) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, ...)` - No payment provider configured yet: 503.
  - `try { ref = pg.charge(...); } catch (PaymentFailedException e) { throw new ApiException(HttpStatus.PAYMENT_REQUIRED, ...); }` - Turns a declined card into an HTTP 402 with a readable message.
  - Then stores the method, the provider's reference (needed for refunds), the time paid, and sets PAID.
- `onCustomerCancel(...)` - Gets "now" in the shop's time zone and asks `policy.refundable(...)`.
- `onShopCancel(...)` - `settle(b, true)`: if the shop cancels, the customer **always** gets the deposit back. The notification includes the refunded amount only if something was actually refunded.
- `onNoShow(...)` - `settle(b, false)`: no refund.
- `settle(...)`:
  - Not paid yet: `VOID`, fee 0.
  - Refund: `gateway.getObject().refund(...)`, status REFUNDED, fee 0. `getObject()` (not `getIfAvailable`) is fine here because if a deposit was paid, a gateway must exist.
  - No refund: FORFEITED, and the fee equals the deposit (the shop keeps it).

### `service/ModerationService.java`

**What it does:** (added 2026-11-04) The rules for account moderation, used by `AdminController`: search accounts, ban, unban, and (admin only) switch an account between CUSTOMER and MODERATOR.

**Imports**
| Import | Why |
|---|---|
| `com.wecare.barber.domain.Role`, `User` | Check roles and change the account. |
| `com.wecare.barber.dto.Dtos.AccountResponse` | What the moderation screen receives: id, email, username, name, phone, role, verification status, joined date, ban date and reason. |
| `com.wecare.barber.repo.UserRepository` | Search and load accounts. |
| `com.wecare.barber.security.AuthUser`, `com.wecare.barber.web.ApiException` | Who is calling; errors. |
| `org.springframework.data.domain.PageRequest` | `PageRequest.of(0, 50)` = at most 50 search results. |
| `org.springframework.http.HttpStatus` | `FORBIDDEN` (403). |
| `Service`, `Transactional` | See above. `@Transactional` is on the class. |
| `java.time.Clock`, `Instant` | The ban time ("now", from the shared clock so tests can fix it). |
| `java.util.List` | Results. |

**Complex lines**
- `listAccounts(q, banned)` - `banned ? ... : ...` picks one of two queries: the banned list (the search text is ignored), or the search with `q.trim().toLowerCase()` (an empty `q` lists everyone).
- `ban(...)` - The checks, in order: not yourself (400), never an ADMIN (403), a MODERATOR only by an ADMIN (403), not already banned (409). Then `user.ban(Instant.now(clock), reason.trim())` and `twoFactor.forgetUser(...)`, which removes the user's "trust this device" entries so a later unban starts clean. No `save()`: dirty checking saves the change.
- The JWT filter and the login check do the actual blocking (see `JwtAuthFilter` and `AuthService`); this class only records the ban.
- `unban(...)` - Same moderator rule, and 409 if the account isn't banned.
- `setRole(...)` - Checks `caller.role() != Role.ADMIN` again even though `SecurityConfig` already blocks moderators ("defence in depth"). Only CUSTOMER and MODERATOR can be given or taken, so it can never create an admin or change a shop owner, and a banned account must be unbanned first (all 400). The new role is in the user's token only after they log in again.
- `load(id)` - `findById(id).filter(u -> !u.isDeleted())` - Deleted accounts count as not found (404).

### `service/NotificationService.java`

**What it does:** Saves in-app notifications and reads them for the bell inbox. The comment notes that the apps check `/api/notifications/unread-count` regularly ("polling"), and that real phone push notifications (Firebase/Apple) could be added later inside `notify`.

**Imports**
| Import | Why |
|---|---|
| `com.wecare.barber.domain.Booking`, `Notification`, `NotificationType`, `User` | Build notifications. |
| `com.wecare.barber.dto.Dtos.NotificationResponse` | What the app receives. |
| `com.wecare.barber.repo.NotificationRepository` | Database. |
| `com.wecare.barber.security.AuthUser`, `com.wecare.barber.web.ApiException` | Caller, errors. |
| `org.springframework.data.domain.PageRequest` | `PageRequest.of(0, 50)` = "first page, 50 items". |
| `Service`, `Transactional` | See above. |
| `java.math.BigDecimal`, `java.util.List` | Amount; list results. |

**Complex lines**
- Two `notify(...)` methods with different parameters (overloading): one for booking events, one for text events.
- `markRead(...)`: `.filter(x -> x.getRecipient().getId().equals(caller.id()))` - You can only mark your own notifications as read.

### `service/SearchService.java`

**What it does:** The customer search: finds shops near a location (or in a city), filtered by category, price range, men/women, home service and free time on a date, then sorts (recommended, distance, price, rating) and pages the results. It also builds the "featured shops" list.

**Imports**
| Import | Why |
|---|---|
| `com.wecare.barber.domain.ServiceCategory`, `ServiceOffering`, `Shop`, `ShopType`, `VerificationStatus` | Filtering. |
| `com.wecare.barber.dto.Dtos.ServiceResponse`, `ShopSearchResult`, `Slot` | Result rows. |
| `com.wecare.barber.repo.ReviewRepository`, `ReviewRepository.Rating` | Ratings per shop (`Rating` is the record inside the interface). |
| `com.wecare.barber.repo.ShopRepository` | Load candidate shops. |
| `Service`, `Transactional` | See above. |
| `java.math.BigDecimal` | Price filters. |
| `java.time.LocalDate`, `LocalDateTime` | Date filter and "next free slot". |
| `java.util.Comparator` | Sorting rules. |
| `java.util.List`, `Map`, `Objects` | Collections; `Objects::nonNull` to drop non-matching shops. |

**Complex lines**
- `private static final double EARTH_RADIUS_KM = 6371.0;` - Used for distances on a globe.
- `public enum Sort { RECOMMENDED, DISTANCE, PRICE, RATING }` and `public record Criteria(...)` - Defined inside the class because they belong to search. `Criteria` bundles the 14 search options into one object.
- `double radius = c.radiusKm() == null ? 10 : Math.min(c.radiusKm(), 200);` - Default 10 km, maximum 200 km (stops someone asking for "the whole planet").
- The bounding box:
  ```java
  double dLat = Math.toDegrees(radius / EARTH_RADIUS_KM);
  double dLng = Math.toDegrees(radius / EARTH_RADIUS_KM / Math.cos(Math.toRadians(c.lat())));
  ```
  Converts "10 km" into degrees of latitude and longitude. One degree of latitude is always about 111 km. A degree of longitude gets shorter as you move away from the equator, so it is divided by `cos(latitude)`. This makes a rectangle around the customer so the database can quickly drop far-away shops.
- `Map<Long, Rating> ratings = reviews.ratingsFor(...)` - One query for all candidates' ratings.
- The sort `switch`:
  ```java
  Comparator<ShopSearchResult> order = switch (c.sort() == null ? Sort.RECOMMENDED : c.sort()) {
      case PRICE -> ...
  ```
  This is a "switch expression" (Java 14+): each `case ->` returns a value. Each case builds a `Comparator`, which is a rule for which of two results comes first.
  - `PRICE`: cheapest first.
  - `DISTANCE`: nearest first. `Comparator.nullsLast(Comparator.naturalOrder())` puts shops with no distance (null) at the end instead of crashing.
  - `RECOMMENDED`: `Comparator.comparing((ShopSearchResult r) -> !r.sponsored())` - sorting on `!sponsored` puts sponsored shops first (false sorts before true). Then nearest, then cheapest.
  - `RATING`: highest average first (`.reversed()`), and for equal averages, more reviews first.
- The main stream pipeline: filter by city (ignoring upper/lower case), by shop type (unisex shops match both), by home service, then `.map(s -> toResult(...))` which returns `null` for non-matching shops, `.filter(Objects::nonNull)` removes those, then `.sorted(order)`, then paging.
- `.skip((long) Math.max(0, c.page()) * c.size()).limit(c.size())` - Paging: page 0 skips 0, page 1 skips `size` results, and so on. `Math.max(0, ...)` blocks negative pages. The `(long)` cast is because `skip` takes a `long`.
- `featured(...)` - Featured (paid) shops sorted by distance. It passes `Double.MAX_VALUE` as the radius, meaning "no distance limit".
- `toResult(...)` (returns `null` when the shop doesn't match):
  - Real distance with `haversineKm`; too far, or outside the shop's home-service radius when home service was asked for, returns `null`.
  - Builds the list of matching services: active, right category, allowed for MEN/WOMEN (the comment explains a unisex shop only shows its men's services when browsing "Men"), within the price range (`compareTo(...) >= 0` is how `BigDecimal` says "greater than or equal"), available at home if needed, cheapest first.
  - `if (matching.isEmpty()) return null;` - A shop with no matching service is not shown.
  - Next free slot: `matching.getFirst().getDurationMinutes()` - uses the cheapest matching service's duration. `getFirst()` is new in Java 21. If "only available" was asked and there's no free slot, the shop is dropped.
  - `Math.round(distance * 100) / 100.0` - Rounds distance to 2 decimals (e.g. 3.14 km).
  - `fromPrice` = `matching.getFirst().getPrice()`, the "from 150 EGP" label.
- `haversineKm(...)` - The **haversine formula**: the standard way to calculate the distance between two points on a sphere from their latitude/longitude. Flat-map geometry would be wrong over longer distances. It's `static` and package-private so `BookingService` can also use it for the home-service radius check.

### `service/ShopManagementService.java`

**What it does:** Everything a shop owner does: create/edit shops, switch a shop on/off, set opening hours, add/edit/remove services, see the shop's bookings, and change booking status (confirm, cancel, complete, no-show).

**Imports**
| Import | Why |
|---|---|
| `com.wecare.barber.domain.*` | Shop, User, WorkingHours, ServiceOffering, Booking, BookingStatus, Role, ServiceCategory, NotificationType. |
| `com.wecare.barber.dto.Dtos.*` | ShopRequest, ShopResponse, WorkingHoursList, WorkingHoursRequest, ServiceRequest, ServiceResponse, BookingResponse. |
| The five repositories | Database. |
| `AuthUser`, `ApiException` | Caller, errors. |
| `org.springframework.beans.factory.annotation.Value` | Default time zone setting. |
| `Service`, `Transactional` | See above. |
| `java.time.DateTimeException` | Thrown by `ZoneId.of(...)` for an unknown time zone. |
| `java.time.LocalDate`, `LocalTime`, `ZoneId` | Date range, opening times, time zones. |
| `java.util.HashSet`, `java.util.List` | Detect duplicate days; lists. |

**Complex lines**
- `@Value("${app.region.time-zone:UTC}") String defaultTimeZone` - New shops get the region's time zone (Africa/Cairo in `application.yml`).
- `createShop(...)` - The loop `for (var day : java.time.DayOfWeek.values())` creates a default week: 10:00-22:00, Friday 14:00-23:00. `java.time.DayOfWeek` is written out in full because it wasn't imported at the top (it works the same, just longer).
- `ShopResponse.of(shops.save(shop), true)` - `true` means "include inactive services" because this is the owner's own view.
- `myShops(...)` - Loads ratings for all the owner's shops in one go, then builds each response inside a lambda `s -> { ... return ...; }`.
- `replaceWorkingHours(...)`:
  - `if (!seen.add(d.dayOfWeek()))` - `Set.add` returns `false` if the item was already there, which is a neat way to detect "Monday sent twice".
  - `!d.openTime().isBefore(d.closeTime())` - Rejects opening times that are not before closing time.
  - `shop.getWorkingHours().clear(); shops.flush();` - Clearing the list deletes the old rows (because of `orphanRemoval`). `flush()` forces those deletes to the database **now**. Without it, Hibernate might insert the new "Monday" row before deleting the old one, and the unique (shop, day) rule would fail. The comment on that line says this.
- `addService(...)` - `checkAudience(...)` first, so a women's salon can't add a men's service.
- `removeService(...)` - "Soft delete": `setActive(false)` instead of deleting, so past bookings still show the service name.
- `shopBookings(...)`: `from.atStartOfDay()` to `to.plusDays(1).atStartOfDay()` - Includes the whole last day (up to midnight).
- `updateBookingStatus(...)` - The status rules:
  - Can't move back to PENDING.
  - Can't change a booking that is already finished/cancelled (`!b.getStatus().blocksSlot()`).
  - Can only CONFIRM a PENDING booking.
  - Then a `switch` with arrows triggers the side effect: CONFIRMED asks for the deposit, CANCELLED (by the shop) refunds, NO_SHOW keeps the deposit, COMPLETED sends a "please rate us" notification. `default -> { }` does nothing for any other value.
- `ownedShop(...)` - The shop must belong to the caller, unless the caller is ADMIN. Otherwise 403 Forbidden. It is package-private so `OwnerController`/tests can use it.
- `ownedService(...)` - Also checks the service belongs to that shop, so `/shops/1/services/99` can't edit another shop's service.
- `checkAudience(...)` - Builds a friendly error message like `"Beard styling" can't be offered by a WOMEN shop. Set the shop type to UNISEX to offer both.` The `\"` puts quote marks inside a Java string.
- `apply(Shop, ShopRequest)`:
  - Many lines are `if (r.x() != null) shop.setX(r.x());` - Only change fields that were sent; missing fields keep their current value.
  - `ZoneId.of(r.timeZone()).getId()` inside `try/catch (DateTimeException e)` - Checks the time zone name is real (e.g. "Africa/Cairo") and turns a typo into a 400 error.
- `apply(ServiceOffering, ServiceRequest)`:
  - `Boolean.TRUE.equals(r.availableAtHome()) || r.category() == ServiceCategory.HOME_BARBERING || r.category() == ServiceCategory.HOME_SALON` - `Boolean.TRUE.equals(x)` is a null-safe way to test "x is true" (if `x` is null it returns false instead of crashing). Home-category services are always available at home.

### `service/VerificationService.java`

**What it does:** Shop owners upload a photo of their ID (front, optional back) with the ID number; admins see the list, open the images, and approve or reject. Until approved, the owner's shops are hidden.

**Imports**
| Import | Why |
|---|---|
| `com.wecare.barber.domain.*` | User, Role, VerificationStatus, IdVerification, IdDocument, Shop, NotificationType. |
| `com.wecare.barber.dto.Dtos.MyVerificationResponse`, `VerificationResponse` | Results for the owner and the admin. |
| `IdDocumentRepository`, `IdVerificationRepository`, `ShopRepository`, `UserRepository` | Database. |
| `AuthUser`, `ApiException` | Caller, errors. |
| `Service`, `Transactional` | See above. |
| `org.springframework.web.multipart.MultipartFile` | An uploaded file from a form (`multipart/form-data`). |
| `java.io.IOException` | `file.getBytes()` can throw this. |
| `java.time.Clock`, `Instant` | When it was reviewed. |
| `java.util.List`, `Set` | Lists; the set of allowed file types. |

**Complex lines**
- `Set.of("image/jpeg", "image/png", "image/webp", "application/pdf")` - The only file types accepted. A `Set` makes `contains` fast and clear.
- `switch (owner.getVerificationStatus()) { case PENDING -> throw ...; case APPROVED -> throw ...; default -> { } }` - Can't resubmit while one is being reviewed or after being approved. NOT_SUBMITTED and REJECTED may submit.
- `idNumber.replaceAll("\\s", "")` then `number.matches("[A-Za-z0-9]{5,30}")` - Remove spaces, then require 5 to 30 letters/digits.
- After saving: `owner.setVerificationStatus(VerificationStatus.PENDING);` and a loop notifies every admin with the owner's name.
- `mine(...)`: `latest.map(IdVerification::getRejectionReason).orElse(null)` - Reads a field from an `Optional` that may be empty.
- `approve(...)`: `notifications.notify(v.getUser(), NotificationType.VERIFICATION_APPROVED, (String) null);` - The `(String) null` cast is needed because there are two `notify` methods, and a plain `null` would be ambiguous; the cast tells Java to use the text version.
- `review(...)` - Updates both the verification record and the user's status (`v.getUser().setVerificationStatus(result)`), which is what `Shop.isListed()` checks.
- `document(...)` (the private static one) - Checks the file type (lowercased) and size, then reads the bytes. `IOException` becomes a 400 error.

### `service/payment/PaymentGateway.java`

**What it does:** An **interface** (a contract) for any payment provider: `charge(...)` returns the provider's transaction reference, `refund(...)` gives money back. The comment suggests Paymob for Egypt (cards, Apple Pay, mobile wallets): you add a new class that implements this interface, and nothing else in the app needs to change.

**Imports:** `com.wecare.barber.domain.PaymentMethod` (the method parameter); `java.math.BigDecimal` (amount).

- `class PaymentFailedException extends RuntimeException` - A nested exception class. A provider throws it when a card is declined; `DepositService` catches it. `RuntimeException` means callers aren't forced to write `try/catch`.

### `service/payment/DemoPaymentGateway.java`

**What it does:** A fake payment provider that approves every payment without moving any money. For development and for app-store reviewers to test the flow.

**Imports**
| Import | Why |
|---|---|
| `com.wecare.barber.domain.PaymentMethod` | Method parameter type. |
| `org.slf4j.Logger`, `LoggerFactory` | Log the fake charges so you can see them in the console. |
| `org.springframework.boot.autoconfigure.condition.ConditionalOnProperty` | Only exists when `app.payments.provider=demo`. |
| `org.springframework.stereotype.Component` | Auto-create. |
| `java.math.BigDecimal`, `java.util.UUID` | Amount; a random unique id for the fake reference. |

**Complex lines**
- `@ConditionalOnProperty(name = "app.payments.provider", havingValue = "demo")` - If production sets another provider (or none), this fake one disappears, so real customers are never "charged" by a fake gateway.
- `String ref = "DEMO-" + UUID.randomUUID();` - A unique fake transaction id such as `DEMO-3f1c...`.
- `log.info("Demo charge {} {} via {} for {} -> {}", amount, currency, method, description, ref);` - Each `{}` is filled with the next argument. This is faster and cleaner than joining strings with `+`.

## 10. Backend: `web/` (the REST API controllers)

A controller turns HTTP requests into Java method calls. For example `GET /api/shops/5` calls `PublicShopController.shop(5)`, and whatever the method returns is turned into JSON automatically.

**Shared imports and annotations in the controllers:**
| Import / annotation | Why |
|---|---|
| `org.springframework.web.bind.annotation.*` | The wildcard brings in `@RestController`, `@RequestMapping`, `@GetMapping`, `@PostMapping`, `@PutMapping`, `@PatchMapping`, `@DeleteMapping`, `@PathVariable`, `@RequestParam`, `@RequestBody`, `@ResponseStatus`. |
| `@RestController` | "This class answers HTTP requests and returns JSON." |
| `@RequestMapping("/api/owner")` on the class | A prefix for every method in the class. |
| `@GetMapping("/shops")` etc. | The HTTP method + the rest of the path. GET reads, POST creates, PUT replaces, PATCH changes a part, DELETE removes. |
| `@PathVariable Long shopId` | Takes `{shopId}` from the URL (`/shops/5` gives 5). |
| `@RequestParam` | Takes `?name=value` from the URL. `required = false` makes it optional; `defaultValue = "..."` gives a default. |
| `@RequestBody` | Turns the JSON body into the given record. |
| `jakarta.validation.Valid` | Runs the validation rules in the record (`@NotBlank`, `@Min`...). If one fails, `ApiExceptionHandler` returns a 400. |
| `org.springframework.security.core.annotation.AuthenticationPrincipal` | `@AuthenticationPrincipal AuthUser me` gives you the logged-in user that `JwtAuthFilter` set. |
| `org.springframework.http.HttpStatus` | Used with `@ResponseStatus(HttpStatus.CREATED)` (201) or `NO_CONTENT` (204) instead of the default 200. |
| `com.wecare.barber.dto.Dtos.*` | The request/response records. |
| `com.wecare.barber.security.AuthUser` | The type of `me`. |

### `web/ApiException.java`

**What it does:** The app's own error class. It carries an HTTP status (404, 400, 403, 409...) and a message.

**Imports:** `org.springframework.http.HttpStatus` (the status codes).

- `extends RuntimeException` - An "unchecked" exception: you can throw it from anywhere without declaring it.
- `notFound(...)`, `badRequest(...)`, `forbidden()`, `conflict(...)` - Static shortcuts so services can write `throw ApiException.notFound("Shop")` instead of `throw new ApiException(HttpStatus.NOT_FOUND, "Shop not found")`.

### `web/ApiExceptionHandler.java`

**What it does:** Catches errors thrown by any controller and turns them into a clean JSON error response in the standard "Problem Details" format (RFC 7807), for example `{"status":404,"detail":"Shop not found"}`.

**Imports**
| Import | Why |
|---|---|
| `org.springframework.http.HttpStatus` | Status 400 for validation errors. |
| `org.springframework.http.ProblemDetail` | Spring's built-in standard error body. |
| `org.springframework.http.converter.HttpMessageNotReadableException` | Thrown when the JSON is broken (missing bracket, text where a number should be). |
| `org.springframework.web.bind.MethodArgumentNotValidException` | Thrown when `@Valid` checks fail. |
| `org.springframework.web.bind.annotation.ExceptionHandler` | "This method handles this kind of exception." |
| `org.springframework.web.bind.annotation.RestControllerAdvice` | "Apply these handlers to all controllers." |
| `org.springframework.web.method.annotation.MethodArgumentTypeMismatchException` | Thrown when a URL value has the wrong type (`/shops/abc` instead of a number). |
| `java.util.stream.Collectors` | `Collectors.joining("; ")` to build one message. |

**Complex lines**
- `handleValidation(...)`:
  ```java
  e.getBindingResult().getFieldErrors().stream()
      .map(f -> f.getField() + ": " + f.getDefaultMessage())
      .collect(Collectors.joining("; "));
  ```
  Collects every failed field into one message, like `email: must be a well-formed email address; password: size must be between 8 and 100`.
- `@ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})` - One handler for two kinds of "malformed request" errors; both become 400 instead of a confusing 500.

### `web/AuthController.java`

**What it does:** `/api/auth/register` (201 Created), `/api/auth/login`, `/api/auth/password` (change password, 204 No Content) and `/api/auth/me`.

**Imports:** `Dtos.*`, `AuthUser`, `AuthService` (does the real work), `Valid`, `HttpStatus`, `AuthenticationPrincipal`, `web.bind.annotation.*` (all explained above).

- `auth.changePassword(user.id(), req);` - Uses the id from the token, so you can only change **your own** password.

### `web/BookingController.java`

**What it does:** Customer booking endpoints (login required): create a booking, list mine, cancel, pay deposit, review.

**Imports:** `Dtos.*`, `AuthUser`, `BookingService`, `Valid`, `HttpStatus`, `AuthenticationPrincipal`, `web.bind.annotation.*`, `java.util.List`.

- `@PostMapping` with no path - Means `POST /api/bookings` itself.
- Every method passes `me` to the service, which checks the booking belongs to that user.

### `web/CatalogController.java`

**What it does:** Public configuration for the apps: the category list for filter chips (`/api/catalog/categories`), market settings (`/api/config/app`), brand colours and fonts (`/api/config/theme`), and ad unit IDs (`/api/config/ads`).

**Imports**
| Import | Why |
|---|---|
| `com.wecare.barber.domain.PaymentMethod`, `ServiceCategory`, `ShopType` | List payment methods and categories; filter by audience. |
| `com.wecare.barber.dto.Dtos.AdConfigResponse`, `CategoryResponse` | Responses. |
| `com.wecare.barber.service.BookingPolicy` | Report the deposit % and free-cancellation hours to the app. |
| `com.wecare.barber.service.payment.PaymentGateway` + `org.springframework.beans.factory.ObjectProvider` | To check whether a payment provider exists. |
| `org.springframework.beans.factory.annotation.Value` | Read many settings from `application.yml`. |
| `GetMapping`, `RequestParam`, `RestController` | Imported one by one here instead of `*`. |
| `java.util.Arrays`, `LinkedHashMap`, `List`, `Map` | Build lists and ordered maps. |

**Complex lines**
- The constructor builds `adConfig` once at startup from settings, so each request just returns the same object.
- `this.paymentsEnabled = gateway.getIfAvailable() != null;` - True if a payment provider is configured. The app uses it to show or hide the "Pay deposit" button.
- `categories(...)` filter: if no audience (or UNISEX) is asked for, show all; otherwise show categories for that audience plus unisex ones.
- `appConfig(...)` takes its settings as `@Value` **method** parameters - This works in Spring too; it reads them when the endpoint is called.
- `new LinkedHashMap<>()` - A map that keeps insertion order, so the JSON keys come out in a tidy order.
- `Arrays.stream(PaymentMethod.values()).map(Enum::name).toList()` - Gives `["APPLE_PAY","VISA","WALLET"]`.
- `private static final Map<String, String> THEME = new LinkedHashMap<>(); static { THEME.put(...); }` - A `static { }` block runs once when the class loads and fills the map. The comments give the colour names (Creme, Sand, Dusty pink, Burgundy) and the fonts Tenor Sans and Jost.

### `web/NotificationController.java`

**What it does:** The bell inbox: list (`GET /api/notifications`), unread count, mark one read, mark all read.

**Imports:** `Dtos.NotificationResponse`, `AuthUser`, `NotificationService`, `HttpStatus`, `AuthenticationPrincipal`, `web.bind.annotation.*`, `List`, `Map`.

- `return Map.of("count", notifications.unreadCount(me));` - Returns `{"count": 3}`. A `Map` is used instead of creating a whole record for one number.

### `web/OwnerController.java`

**What it does:** Every shop owner endpoint under `/api/owner/...` (only SHOP_OWNER or ADMIN can reach these, see `SecurityConfig`): create/list/edit shops, show/hide a shop, opening hours, services, the appointment book, ID verification, and changing booking status.

**Imports**
| Import | Why |
|---|---|
| `Dtos.*`, `AuthUser`, `ShopManagementService`, `VerificationService` | Types and the services that do the work. |
| `jakarta.validation.Valid` | Validate request bodies. |
| `org.springframework.format.annotation.DateTimeFormat` | Read `?from=2026-11-01` as a `LocalDate`. |
| `org.springframework.http.HttpStatus`, `MediaType` | Status codes; `MULTIPART_FORM_DATA_VALUE` for file uploads. |
| `AuthenticationPrincipal`, `web.bind.annotation.*` | See above. |
| `org.springframework.web.multipart.MultipartFile` | The uploaded ID files. |
| `java.time.LocalDate`, `java.util.List` | Dates; lists. |

**Complex lines**
- `@DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from` - Expects `yyyy-MM-dd`.
- `LocalDate start = from == null ? LocalDate.now() : from;` and `to == null ? start : to` - With no dates, shows today only.
- `@PostMapping(value = "/verification", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)` - This endpoint accepts a form with files instead of JSON.
- `@RequestParam MultipartFile front` and `@RequestParam(required = false) MultipartFile back` - Front is required, back is optional.

### `web/PublicShopController.java`

**What it does:** Browsing without an account: search, featured shops, shop page, reviews, and free time slots.

**Imports**
| Import | Why |
|---|---|
| `ServiceCategory`, `ShopType` | Search filters, converted from text in the URL. |
| `Dtos.*` | Responses. |
| `BookingService`, `SearchService` | The work. |
| `SearchService.Criteria`, `SearchService.Sort` | The nested search types. |
| `DateTimeFormat`, `web.bind.annotation.*` | Parameters. |
| `java.math.BigDecimal`, `java.time.LocalDate`, `java.util.List` | Price filters, date, lists. |

**Complex lines**
- `search(...)` has 14 optional URL parameters; the Javadoc above it shows an example URL.
- `Math.clamp(size, 1, 100)` - Keeps the page size between 1 and 100 (so nobody can ask for a million results). `Math.clamp` is new in Java 21.
- `@RequestParam List<Long> serviceIds` - Spring turns `?serviceIds=3,5` into the list `[3, 5]`.

### `web/AdminController.java`

**What it does:** Admin endpoints under `/api/admin/...`: switch a shop's "featured" (paid promotion) on/off, list ID verifications, view an ID image, approve, reject, and handle reported reviews. Since 2026-11-04 also account moderation: `GET /users?q=&banned=`, `POST /users/{id}/ban` (body `{reason}`), `POST /users/{id}/unban`, and `PATCH /users/{id}/role?role=MODERATOR|CUSTOMER`. Moderators may use everything here except featured and role (see `SecurityConfig`).

**Imports**
| Import | Why |
|---|---|
| `IdDocument`, `VerificationStatus` | Path/param types. |
| `Dtos.RejectRequest`, `ShopResponse`, `VerificationResponse` | Bodies. |
| `ShopRepository` | Used directly for the simple featured toggle (no service needed for one line). |
| `AuthUser`, `VerificationService` | Caller; the work. |
| `jakarta.validation.Valid` | Validate the rejection reason. |
| `org.springframework.http.CacheControl` | Tell browsers not to cache the ID image. |
| `org.springframework.http.MediaType` | Set the image's content type. |
| `org.springframework.http.ResponseEntity` | Full control of the response (headers + raw bytes). |
| `AuthenticationPrincipal`, `Transactional`, `web.bind.annotation.*`, `List` | See above. |

**Complex lines**
- `@Transactional` on `setFeatured` - Controllers normally don't have transactions; this one changes an entity directly, so it needs one for the change to be saved.
- `@RequestParam(defaultValue = "PENDING") VerificationStatus status` - Shows the pending queue by default.
- The `/users` methods are one line each: they pass the caller (`@AuthenticationPrincipal AuthUser me`) and the id to `ModerationService`, which holds all the rules. `@Valid @RequestBody BanRequest req` checks the reason is 3 to 500 characters before the method runs (otherwise 400). `@RequestParam Role role` turns the text `MODERATOR` into the enum value; an unknown word gives 400.
- `document(...)`:
  ```java
  return ResponseEntity.ok()
          .contentType(MediaType.parseMediaType(d.getContentType()))
          .cacheControl(CacheControl.noStore())
          .body(d.getData());
  ```
  Sends the raw file bytes with the right type (for example `image/jpeg`) so the browser shows the image. `noStore()` tells the browser not to keep a copy, because an ID card is personal data (the comment says this).

---

## 11. Backend: `src/main/resources/application.yml` (settings)

**What it does:** All settings for the app. YAML uses indentation to nest settings. The file has four parts separated by `---`: shared settings, the `dev` profile, the `h2` profile (tests) and the `prod` profile.

**Shared part**
- `spring.profiles.default: dev` - If no profile is chosen, use `dev`. Production starts with `SPRING_PROFILES_ACTIVE=prod`.
- `spring.datasource.url: ${DATABASE_URL:jdbc:postgresql://localhost:5433/wecare}`, `username: ${DATABASE_USER:wecare}`, `password: ${DATABASE_PASSWORD:wecare}` - PostgreSQL, a real database that keeps data after the app stops. The defaults match the database in `docker-compose.yml`, so locally nothing needs setting. On the server, set the three environment variables. `DATABASE_URL` is in JDBC form (`jdbc:postgresql://host:5432/dbname`).
- `spring.jpa.hibernate.ddl-auto: update` - Hibernate creates missing tables/columns at startup but never deletes anything. The comment suggests switching to Flyway migrations later, which is the safer way to change a production database.
- `spring.jpa.open-in-view: false` - Spring would normally keep the database session open while the JSON is written. That hides performance problems and is turned off; services return ready DTOs instead.
- `spring.jackson.serialization.write-dates-as-timestamps: false` - Dates in JSON are written as readable text like `"2026-11-01T15:00:00"` instead of a number.
- `spring.servlet.multipart.max-file-size: 5MB`, `max-request-size: 11MB` - Upload limits for ID photos (5 MB each, front + back plus form fields). In PostgreSQL the photos are stored in a `bytea` column.
- `server.port: ${PORT:8080}` - The `${NAME:default}` syntax means "use the environment variable `PORT` if it exists, else 8080". Hosting platforms like Railway set `PORT` themselves.
- `app.region.*` - Egypt market settings: country, currency EGP, phone prefix +20, time zone Africa/Cairo, default map location (Cairo). Read by `CatalogController`, `AuthService`, `ShopManagementService`.
- `app.cors.allowed-origins` - `capacitor://localhost` (iOS app), `https://localhost` (Android app) and `http://localhost`. Read by `SecurityConfig`.
- `app.admin.email: ${ADMIN_EMAIL:}` / `password: ${ADMIN_PASSWORD:}` - From environment variables only; the comment says never to write the real password in the file.
- `app.booking.free-cancellation-hours: 3`, `deposit-percent: 20` - The refund policy and deposit size.
- `app.jwt.secret: ${APP_JWT_SECRET:dev-only-secret-...}` - A development default; production **must** set `APP_JWT_SECRET` to a long random value. If someone knows the secret, they can create fake login tokens.
- `app.jwt.ttl: P30D` - Tokens last 30 days.
- `app.ads.*` - The defaults are Google's public **test** ad IDs (they show test ads and earn nothing). Real IDs go in the `ADMOB_*` environment variables.

**`dev` profile** (`spring.config.activate.on-profile: dev`)
- Uses the shared PostgreSQL settings (start it with `docker compose up -d db`, which `run-wecare.bat` does).
- `app.seed-demo-data: ${SEED_DEMO_DATA:true}` - Runs `DemoDataSeeder`, which only adds demo accounts that are missing.
- `app.payments.provider: demo` - Uses `DemoPaymentGateway`.

**`h2` profile** (used by the tests, or `mvnw.cmd spring-boot:run -Dspring-boot.run.profiles=h2` for a quick look without Docker)
- `datasource.url: jdbc:h2:mem:wecare;DB_CLOSE_DELAY=-1` - H2, an in-memory database. All data is lost when the app stops. `DB_CLOSE_DELAY=-1` keeps it alive while the app runs, even between connections.
- `h2.console.enabled: true` - The web page at `/h2-console` to look at the tables.
- `ddl-auto: create-drop` - Create all tables at startup and drop them on shutdown, so every test run starts clean.
- Demo data and demo payments on.

**`prod` profile**
- `datasource.password: ${DATABASE_PASSWORD}` - No default here, so the app refuses to start until the password is set.
- `seed-demo-data: ${SEED_DEMO_DATA:false}` - Off by default; can be switched on once so app-store reviewers have demo accounts. Careful: the demo admin `admin@wecare.app` uses the public password `password123`, so change or delete it afterwards on a public server.
- `payments.provider: ${PAYMENT_PROVIDER:none}` - No real provider yet, so the deposit button says online payment isn't available.

## 12. Backend: `src/test/` (automatic tests)

Run them all with `mvnw.cmd test`. Tests check the app still behaves correctly after you change something.

**Shared imports in the tests**
| Import | Why |
|---|---|
| `org.junit.jupiter.api.Test` | JUnit 5: `@Test` marks a method as a test to run. |
| `import static org.assertj.core.api.Assertions.assertThat;` | AssertJ, for readable checks like `assertThat(x).isEqualTo(5)`. `import static` lets you write `assertThat(...)` without the class name in front. |

### `test/.../config/AppConfigTest.java`

**What it tests:** The `Clock` bean uses UTC and returns a time.

**Extra imports:** `java.time.Clock`, `java.time.ZoneOffset` (to compare with `ZoneOffset.UTC`).

- `new AppConfig().clock()` - Calls the method directly, without starting Spring, so the test is very fast.

### `test/.../service/BookingPolicyTest.java`

**What it tests:** The refund rule and the deposit maths.

**Extra imports:** `java.math.BigDecimal`, `java.time.LocalDateTime`.

**Complex lines**
- `new BookingPolicy(3, 20)` - 3 free-cancellation hours, 20% deposit, created directly.
- The refund checks test the exact edge: 5 hours before is refundable; **exactly** 3 hours before is refundable; 2 h 59 min before is not; 30 min before is not; after the start is not.
- `isEqualByComparingTo("130.00")` - For `BigDecimal`, `130` and `130.00` are "not equal" with `equals` (different scale), so `compareTo` is used. 20% of 650 = 130; 20% of 99.99 = 19.998, which rounds to 20.00.

### `test/.../dto/DtosTest.java`

**What it tests:** The `of(...)` converters copy the right fields: `UserResponse`, `ServiceResponse` (uses the display name "Haircuts"), `ShopResponse` (hides inactive services when `false` is passed), `BookingResponse` (computes `freeCancellationUntil` as start minus 3 hours: 10:00 becomes 07:00).

**Extra imports:** `com.wecare.barber.domain.*` (building entities by hand); `BigDecimal`, `DayOfWeek`, `LocalDateTime`, `LocalTime`, `List`.

- `assertThat(response.id()).isNull();` - The objects were never saved to a database, so they have no id yet. The test checks this doesn't crash.

### `test/.../BookingFlowTest.java`

**What it tests:** Full end-to-end stories through the real HTTP API, with the real security, services and an in-memory database:
1. Login works with email, username or phone in any format; wrong password is 401; duplicates are 409; a phone-like username is 400.
2. Barber confirms, customer is asked to pay; can't pay before confirming; strangers can't pay or read notifications; paying twice fails; early cancel refunds.
3. Shop cancels means refund; no-show means the 20% fee is kept; finished bookings can't be reopened.
4. Only completed bookings can be rated, once.
5. Men's and women's packages stay apart.
6. Owner registers a shop, customer searches by location and budget, books, and the slot disappears for others (shop has 1 chair); cancelling frees it again.
7. A new owner's shop is hidden until an admin approves their ID; bad uploads are refused; non-admins can't use the admin queue; rejection shows the reason.
8. The admin can change their password.

**Imports**
| Import | Why |
|---|---|
| `com.fasterxml.jackson.databind.JsonNode`, `ObjectMapper` | Read the JSON responses (`json.readTree(...)`, then `.get("id").asLong()`). |
| `org.junit.jupiter.api.Test` | Test methods. |
| `org.springframework.beans.factory.annotation.Autowired` | Ask Spring to inject `MockMvc` and `ObjectMapper` into the fields. |
| `org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc` | Sets up `MockMvc`. |
| `org.springframework.boot.test.context.SpringBootTest` | Starts the whole app for the test. |
| `org.springframework.http.MediaType` | `APPLICATION_JSON` content type. |
| `org.springframework.mock.web.MockMultipartFile` | A fake uploaded file for the ID tests. |
| `org.springframework.test.web.servlet.MockMvc` | Sends fake HTTP requests to the app without a real network. |
| `org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder` | The type of `post(...)`, `get(...)` used in the `call` helper. |
| `java.time.LocalDate`, `ZoneOffset` | Working out "tomorrow". |
| `static ...MockMvcRequestBuilders.*` | `get(...)`, `post(...)`, `patch(...)`, `multipart(...)`. |
| `static ...MockMvcResultMatchers.status` | `status().is(201)` checks. |

**Complex lines**
- `@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("h2")` - Starts the full app in the `h2` profile (fresh in-memory database, demo data, demo payments), so the seeded `admin@wecare.app` exists and is used by `adminToken()`, and the test accounts it registers don't clash with data from an earlier run. No Docker or PostgreSQL is needed to run the tests.
- `"""{"identifier":"%s","password":"password123"}""".formatted(id)` - A JSON text block with `%s` replaced by the value, like `String.format`.
- `for (String id : new String[]{"cust5@test.com", "MohamedGroom", "01012345678", "+20 101 234 5678", "00201012345678"})` - Tries five ways to log in to the same account.
- `call(req, token, body, expected)` helper (at the bottom) - Adds the `Bearer` token if given, adds the JSON body if given, sends it, **fails the test if the status code isn't the expected one**, and returns the parsed JSON. It keeps every test short.
- `verifiedOwner(email)` - Registers an owner, uploads an ID, logs in as admin, finds that owner's verification and approves it, so the owner's shops become visible.
- `idPhoto(...)`: `new byte[]{(byte) 0xFF, (byte) 0xD8, 1, 2, 3}` - `FF D8` are the first two bytes of every JPEG file, so it looks like a JPEG. The `(byte)` cast is needed because `0xFF` (255) is too big for Java's signed byte type without it.

---

## 13. Project root: build, run and deploy files

### `pom.xml` (Maven build file)

**What it does:** Tells Maven which Java version to use, which libraries ("dependencies") to download, and how to package the app into one runnable `.jar` file. (XML has no imports; the dependencies are its equivalent, so here is why each one is there.)

| Part | Why |
|---|---|
| `<parent> spring-boot-starter-parent 3.5.16` | Gives sensible defaults and matching versions for all Spring libraries, so you don't write version numbers for each. |
| `<groupId>com.wecare</groupId> <artifactId>wecare-barber</artifactId> <version>0.1.0</version>` | The project's own name and version; the jar is named `wecare-barber-0.1.0.jar`. |
| `<java.version>25</java.version>` | Compile for Java 25. |
| `<jjwt.version>0.12.6</jjwt.version>` | One place to set the JWT library version, used three times below as `${jjwt.version}`. |
| `spring-boot-starter-web` | Web server (Tomcat), REST controllers, JSON conversion (Jackson). |
| `spring-boot-starter-data-jpa` | JPA/Hibernate and Spring Data repositories (the `domain` and `repo` folders). |
| `spring-boot-starter-security` | Spring Security (`SecurityConfig`, BCrypt). |
| `spring-boot-starter-validation` | The `@NotBlank`, `@Email`, `@Min`... checks in `Dtos.java`. |
| `jjwt-api` | The JWT classes the code compiles against (`Jwts`, `Claims`, `Keys`). |
| `jjwt-impl`, `jjwt-jackson` with `<scope>runtime</scope>` | The actual implementation and JSON support. `runtime` means they are needed when the app runs, but your code never refers to them directly. |
| `h2` (runtime) | The in-memory database for the tests (`h2` profile). |
| `postgresql` (runtime) | The driver for the PostgreSQL database (dev and prod). |
| `spring-boot-starter-test` (test) | JUnit 5, AssertJ, MockMvc. `test` scope means it isn't included in the final app. |
| `spring-boot-maven-plugin` | Makes `mvnw spring-boot:run` work and builds a single "fat" jar with everything inside. |

### `mvnw`, `mvnw.cmd`, `.mvn/wrapper/maven-wrapper.properties`

**What they do:** The **Maven Wrapper**. You don't need to install Maven yourself: `mvnw.cmd` (Windows) or `mvnw` (Mac/Linux) downloads the exact Maven version written in `maven-wrapper.properties` (3.9.9) the first time and then runs it. These are standard generated scripts; you never edit them.

### `run-wecare.bat`

**What it does:** Double-click to start the app on Windows.
- `@echo off` - Don't print each command.
- `cd /d "%~dp0"` - Go to the folder this .bat file is in (`%~dp0` = "drive and path of this script"; `/d` also switches drive).
- `where java >NUL 2>NUL || (echo Java was not found ... & exit /b 1)` - Checks Java (25 or newer) is installed; if not (`||` means "if the previous command failed"), shows a message and stops. `>NUL 2>NUL` hides the normal and error output. 
- `docker compose up -d --wait db` - Starts the PostgreSQL container from `docker-compose.yml` in the background (`-d`) and waits until it is healthy (`--wait`).
- `if errorlevel 1 ( ... set RUN_ARGS=-Dspring-boot.run.profiles=h2 )` - If that failed (Docker Desktop not open or not working), it prints a warning and falls back to the in-memory `h2` profile, so the app still starts but nothing is saved.
- `start "" cmd /c "timeout /t 45 >NUL & start http://localhost:8080"` - In a separate background window, waits 45 seconds (for the server to start) and then opens the browser.
- The `rem set ADMIN_EMAIL=...` lines are comments (`rem`). Removing `rem ` turns them into real settings, creating your admin account at startup.
- `call mvnw.cmd spring-boot:run %RUN_ARGS%` - Builds and starts the server (with the `h2` profile only in the fallback case).
- `pause` - Keeps the window open after the server stops, so you can read any error.

### `docker-compose.yml`

**What it does:** Describes the containers to run together.
- `db` - `postgres:17-alpine`, the official PostgreSQL 17 image. `POSTGRES_DB/USER/PASSWORD` create the `wecare` database and user on first start (the password comes from `DATABASE_PASSWORD`, default `wecare`). `ports: 5433:5432` lets the app on your PC reach it at `localhost:5433`. Port 5433 is used on purpose so it doesn't clash with a PostgreSQL installed directly on Windows, which takes 5432 (Omar's PC has one). `volumes: wecare-db:/var/lib/postgresql/data` stores the data in a named Docker volume so it survives restarts (`docker compose down -v` deletes it). The `healthcheck` runs `pg_isready` so others can wait until the database accepts connections.
- `app` - Builds the `Dockerfile` and starts only after `db` is healthy (`depends_on ... condition: service_healthy`). Inside Docker the database host is `db`, so `DATABASE_URL` is `jdbc:postgresql://db:5432/wecare`. `SPRING_PROFILES_ACTIVE` defaults to `dev` here (demo data, demo payments); on the server set it to `prod`, plus a strong `DATABASE_PASSWORD` and `APP_JWT_SECRET`.
- Locally: `docker compose up -d db` for just the database, or `docker compose up --build` for both.

### `Dockerfile`

**What it does:** Builds a container image for hosting (used by Railway). It has two stages:
- `FROM eclipse-temurin:25-jdk AS build` - Stage 1 uses the full Java Development Kit to compile.
- `COPY .mvn .mvn` + `COPY mvnw pom.xml ./` + `RUN ... dependency:go-offline` - Copies **only** the build files first and downloads all libraries. Docker caches this step, so later builds where only your code changed skip the slow download.
- `COPY src src` + `RUN ./mvnw -B -q package -DskipTests` - Copies the code and builds the jar. `-B` batch mode (no colours/prompts), `-q` quiet, `-DskipTests` skips tests to build faster.
- `FROM eclipse-temurin:25-jre` - Stage 2 starts again from the smaller Java **Runtime** (no compiler), which makes a smaller, safer image.
- `COPY --from=build /app/target/wecare-barber-*.jar app.jar` - Takes only the finished jar from stage 1.
- `ENV SPRING_PROFILES_ACTIVE=prod` - The container runs the production settings by default (no demo data, no demo payments). `docker-compose.yml` overrides it to `dev` for local use.
- `EXPOSE 8080` + `ENTRYPOINT ["java", "-jar", "app.jar"]` - Port, and the start command.

### `.dockerignore`, `.railwayignore`, `.gitignore`

**What they do:** Lists of files to leave out. `.dockerignore` keeps `mobile/`, `target/`, editor folders and `.git/` out of the Docker build. `.railwayignore` does the same for `railway up` uploads so they are small. `.gitignore` keeps build output (`target/`), editor files (`.idea/`, `*.iml`, `.vscode/`) and macOS `.DS_Store` files out of git.

### `railway.json`

**What it does:** Deployment settings for Railway: build with the `Dockerfile`; after deploying, check `/api/config/app` (a public endpoint) to confirm the app is healthy, waiting up to 120 seconds; restart automatically on failure, up to 5 times.

### `.vscode/settings.json`

**What it does:** VS Code editor settings: automatic null-analysis for Java, auto-reload the build config when `pom.xml` changes, and run Claude Code in the terminal. It doesn't affect the app.

### `README.md`

The project's own guide (how to run, API overview). It is documentation, not code, so it isn't explained line by line here.

### `.github/modernize/java-upgrade/...`

Notes and a `.gitignore` left by a Java-upgrade tool (`generate_tests.md`). Not part of the app.

## 14. Web app: `src/main/resources/static/` (what users see)

Spring Boot serves every file in `static/` as-is, so opening `http://localhost:8080` loads `index.html`. The web app is plain HTML + CSS + JavaScript with no framework (no React, no build step). It is a "single-page app": the page loads once, then JavaScript swaps the content when you move between screens.

JavaScript in a browser has no `import` lines here. Instead, `index.html` loads three scripts **in order**, and each later script can use what the earlier ones defined:
1. `config.js` defines `window.WECARE_API_BASE` (the server address).
2. `i18n.js` defines `I18N`, `LABELS`, `CURRENCY_AR` (all the text in English and Arabic).
3. `app.js` uses all of the above.

### `static/index.html`

**What it does:** The page skeleton: header (brand, language button, notification bell, user name), an empty `<main id="view">` that `app.js` fills, an ad bar, and the bottom navigation bar.

**Lines worth explaining**
- `<html lang="en" dir="ltr">` - Language and text direction. `app.js` switches these to `ar` / `rtl` (right-to-left) for Arabic.
- `<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">` - Makes the page fit phone screens. `viewport-fit=cover` lets it use the whole iPhone screen around the notch (CSS then adds safe-area padding).
- `<meta name="theme-color" content="#4D0E13">` - Colours the phone's browser bar burgundy.
- The two `<link rel="preconnect" ...>` lines - Start connecting to Google Fonts early, so fonts load faster.
- The Google Fonts `<link>` - Loads **Jost** (body text), **Tenor Sans** (headings) and **Cairo** (Arabic text).
- `<link rel="stylesheet" href="app.css">` - The styles.
- `data-i18n="navExplore"` on many elements - A marker: `applyLanguage()` finds every element with `data-i18n` and replaces its text with the translation for that key.
- The bell `<a ... href="#/notifications" hidden>` with an inline `<svg>` - The bell icon drawn as vector graphics; `hidden` until the user logs in.
- `href="#/bookings"` etc. - Links that only change the part after `#`. The page doesn't reload; `app.js` notices and shows the right screen.
- `id="nav-owner" hidden`, `id="nav-admin" hidden` - Shown only for shop owners / admins.

### `static/config.js`

**What it does:** One line, `window.WECARE_API_BASE = "";`. Empty means "call the same server that served this page" (the web version). The mobile build replaces this file with the real hosted server address, because inside a phone app the page isn't served by your server.

### `static/i18n.js`

**What it does:** All UI text, in English (`en`) and Arabic (`ar`).
- `const I18N = { en: {...}, ar: {...} }` - Each key, like `navExplore`, has an English and an Arabic version. Text can contain placeholders like `{name}` or `{n}`, filled in by `t(key, {name: ...})` in `app.js`.
- `const LABELS` - Translations for enum values coming from the server: roles, shop types, booking statuses, day names, and category names (in Arabic; English category names come from the server).
- `const CURRENCY_AR = { EGP: "ج.م", SAR: "ر.س", ... }` - The Arabic currency symbol for each currency code, used by `money()`.

### `static/app.css`

**What it does:** All the styling: colours, fonts, cards, buttons, chips, the bottom nav, toasts, star ratings, deposit labels, Arabic adjustments, ID images.

**Parts worth explaining**
- `:root { --creme: #EEE4DA; --sand: ...; --dusty-pink: ...; --burgundy: #4D0E13; ... }` - CSS **variables** for the brand palette. Everything else uses `var(--burgundy)` etc., so changing a colour in one place changes it everywhere. They match the `/api/config/theme` values in `CatalogController`.
- `* { box-sizing: border-box; }` - Makes padding count inside an element's width, which makes layouts predictable.
- `.app { max-width: 560px; margin: 0 auto; padding: 0 16px 140px; }` - A phone-width column centred on big screens, with space at the bottom so the fixed nav bar doesn't cover content.
- `body.has-native-banner .app { padding-bottom: 160px; }` - Extra space when the mobile app shows a real AdMob banner above the nav.
- `.top { padding-top: calc(22px + env(safe-area-inset-top)); }` and `.nav { padding-bottom: env(safe-area-inset-bottom); }` - `env(safe-area-inset-...)` is the size of the iPhone notch / home bar; adding it stops content hiding behind them.
- `html[lang="ar"] { font-family: "Cairo", ... }` and the following rules - In Arabic, use the Cairo font and **no letter-spacing**, because spacing breaks the joined Arabic letters (the comment says so).
- `html[dir="rtl"] .star-pick { justify-content: flex-end; }` - Fixes the star picker's alignment for right-to-left.

### `static/app.js`

**What it does:** The whole web app: talks to the API, draws every screen (Explore/search, Shop page and booking, My bookings, Pay deposit, Notifications, Account/login/register, Owner dashboard, ID verification, Admin ID review), handles language switching, and shows ads.

It has no imports; it uses `I18N`, `LABELS` and `CURRENCY_AR` from `i18n.js`, `WECARE_API_BASE` from `config.js`, and browser built-ins (`fetch`, `localStorage`, `sessionStorage`, `navigator.geolocation`, `URLSearchParams`, `FormData`). In the phone app it also uses `window.Capacitor` (added by the native app).

**Setup (top of the file)**
- `let REGION = {...}` - Default market settings (Egypt). `let` (not `const`) because `init()` replaces it with the server's `/api/config/app` values.
- `const DAYS = [...]`, `const PACKAGES = ["MEN_PACKAGE", "WOMEN_PACKAGE"]` - Fixed lists used in several screens.
- `const store = { get(k) { try { return JSON.parse(localStorage.getItem(k)); } catch { return null; } }, ... }` - A small wrapper around `localStorage` (the browser's permanent key-value storage). It saves values as JSON. The `try/catch` is there because some browsers (private mode) throw errors when you use storage; then it simply returns `null`.
- `const state = {...}` - Everything the app remembers while running: login token, user, language, location, categories, search filters, number of searches done.
  - `lang: store.get("lang") || ((navigator.language || "").startsWith("ar") ? "ar" : "en")` - Use the saved language; otherwise, if the phone/browser language is Arabic, start in Arabic; else English.
  - `date: today(1)` - The search date defaults to tomorrow.
- `const $view = document.getElementById("view");` - The `<main>` element every screen is drawn into. The `$` at the start of the name is just a habit meaning "a page element".

**Language**
- `t(key, vars)`:
  - `I18N[state.lang]?.[key] ?? I18N.en[key] ?? key` - Look up the text in the current language; if missing, use English; if still missing, show the key itself. `?.` ("optional chaining") stops errors if something is undefined; `??` means "if the left side is null/undefined, use the right side".
  - `.replace(/\{(\w+)\}/g, (_, k) => vars[k] ?? "")` - A regular expression that finds every `{word}` and replaces it with the matching value from `vars`. `\w+` = one or more letters/digits; `g` = replace all of them, not just the first.
- `label(kind, code)` and `catName(code, fallback)` - The same lookup idea for enum values and categories, ending with `nice(code)`, which turns `NO_SHOW` into "No show".
- `const locale = () => state.lang === "ar" ? "ar-EG-u-nu-latn" : "en-EG";` - The format for dates and numbers. `ar-EG-u-nu-latn` means Arabic (Egypt) **but with Western digits** (1, 2, 3 instead of ١, ٢, ٣), which is easier for prices and times.
- `applyLanguage()` - Sets `lang` and `dir` on `<html>`, and fills every `[data-i18n]` element.
- `setLanguage(lang)` - Saves the choice and redraws the current screen with `route()`.

**Helpers**
- `esc(s)` - **Security.** Replaces `& < > " '` with HTML codes before user text is put into the page. Without it, a shop owner could name a shop `<script>...</script>` and run code in other people's browsers (an "XSS" attack). Every piece of server text shown in HTML goes through `esc`.
- `today(offset)`: `d.toISOString().slice(0, 10)` - A date like `2026-11-01` (first 10 characters of the ISO string).
- `const time = iso => iso ? iso.slice(11, 16) : "";` - Takes `"2026-11-01T15:30:00"` and returns `"15:30"` (characters 11 to 15).
- `money(v)` - Formats a number with thousands separators and no decimals, then adds the currency label (`ج.م` in Arabic, `EGP` in English).
- `stars(n)`: `"★".repeat(Math.round(n)) + "☆".repeat(5 - Math.round(n))` - 4 gives `★★★★☆`.
- `toast(msg, err)` - Shows a small message at the bottom for 2.8 seconds, then removes it.

**`api(path, {method, body, blob})`: every call to the server goes through here**
- `const form = body instanceof FormData;` - Is this a file upload? If so, it does **not** set `Content-Type`, because the browser must set it itself (with the special "boundary" text that separates the files), as the comment says.
- `headers.Authorization = "Bearer " + state.token` - Sends the login token on every request when logged in.
- `fetch((window.WECARE_API_BASE || "") + path, {...})` - The browser's function for HTTP requests. The base is empty on the web and the hosted address in the phone app.
- `body: form ? body : body ? JSON.stringify(body) : undefined` - Two ternaries in a row: send the form as-is, or turn the object into JSON, or send nothing.
- `if (res.status === 401 && state.token) { logout(); throw ... }` - If the server says "not logged in" while we think we are, the token has expired: log out.
- `if (blob && res.ok) return res.blob();` - For ID images, return the raw file instead of JSON.
- `if (!res.ok) throw new Error(data?.detail || ...)` - Uses the `detail` message from the server's `ProblemDetail` error (see `ApiExceptionHandler`), so the user sees the real reason.

**Session and chrome**
- `setSession(auth)` / `logout()` - Save or delete the token and user in memory and in `localStorage`.
- `renderChrome()` - Updates the header and nav: name, role, which tabs are visible, which tab is highlighted.
  - `(location.hash.split("/")[1] || "explore").replace("shop", "explore").replace("pay", "bookings")` - Works out which tab to highlight. A shop page counts as "Explore" and the pay page counts as "Bookings".
- `refreshBadge()` - Asks for the unread count and shows `9+` if more than 9.

**Explore screen (`viewExplore`)**
- Builds the whole screen as one HTML string using a template literal (text in backticks `` ` `` with `${...}` inside).
- `[["", t("all")], ["MEN", ...], ...].map(([v, l]) => \`<button ...>\`).join("")` - Makes one chip button per shop type. `([v, l])` unpacks each pair into value and label; `.join("")` glues the buttons into one string.
- `readFilters()` - Copies the form values into `state.filters`, so they survive when you leave and come back.
- `drawCategories()` - Shows only categories that fit the chosen Men/Women tab. If the selected category no longer fits, it is cleared.
- `f.category = f.category === b.dataset.pkg ? "" : b.dataset.pkg;` - Tapping a package chip selects it; tapping the same one again clears it.
- `getLocation()` - Asks the browser for the GPS position with a 4-second timeout, accepting a position up to 10 minutes old (`maximumAge: 600000` ms). If the user says no or it fails, it uses Cairo and marks `demo: true`, so the screen can say "Location off - showing Cairo". `state.location = {...}` inside `resolve(...)` saves it and returns it in one step.
- `search(userInitiated)`:
  - `new URLSearchParams({...})` builds `lat=..&lng=..` safely (special characters are encoded).
  - `for (const k of [...]) if (f[k]) q.set(k, f[k]);` - Only adds optional filters that have a value.
  - `if (userInitiated) { state.searches++; nativeAds.afterSearch(state.searches); }` - Counts searches the user started (not the automatic first one) for "full-screen ad every N searches".
- `bindShopLinks(root)` - Makes every card with `data-shop` open that shop's page when tapped.

**Shop page (`viewShop`)**
- `const sel = { ids: new Set(), date: ..., atHome: false, slot: null };` - What the customer has selected. A `Set` because a service can only be selected once.
- `visible.forEach(s => (byCat[s.category] ||= []).push(s));` - Groups services by category. `||=` means "if `byCat[cat]` doesn't exist yet, create an empty list", then push into it.
- `const order = [...PACKAGES.filter(p => byCat[p]), ...Object.keys(byCat).filter(c => !PACKAGES.includes(c))];` - Packages first, then everything else. `...` ("spread") unpacks each list into the new one.
- `DAYS[(new Date().getDay() + 6) % 7]` - JavaScript's `getDay()` counts Sunday as 0, Monday as 1. The `DAYS` list starts with Monday. Adding 6 and taking the remainder after 7 shifts it: Monday 1 becomes 0, Sunday 0 becomes 6.
- `href="https://www.google.com/maps?q=${lat},${lng}"` - The "Directions" button opens Google Maps at the shop.
- `refresh()` - Runs every time the selection changes: clears the old slot, checks at least one service is chosen, checks home-service compatibility, then loads free slots and the total price from `/api/shops/{id}/slots`, and draws a button for each time.
- `i.checked ? sel.ids.add(+i.value) : sel.ids.delete(+i.value)` - The `+` in front of `i.value` turns the text `"5"` into the number `5`.
- `document.getElementById("show-all")?.addEventListener(...)` - `?.` because the "show all" link only exists when some services are hidden.
- The **Book** button: if not logged in, it remembers this page in `sessionStorage("after-login")`, sends the user to log in, and the login code later sends them back here. Otherwise it posts the booking and goes to "My bookings".

**My bookings (`viewBookings`)**
- `const active = b => ["PENDING", "CONFIRMED"].includes(b.status);` - Same idea as `blocksSlot()` on the server.
- `const stillRefundable = b => new Date() < new Date(b.freeCancellationUntil);` - Is it still before the free-cancellation deadline?
- `depositLine(b)` - Picks the text for the deposit status (`dep_PAID`, `dep_DUE`...) and only shows it if there is a deposit.
- The cancel button builds a different confirmation message: no deposit paid, refundable ("you'll get X back"), or not refundable ("you will NOT get X back"). `confirm(msg)` shows the browser's OK/Cancel box.
- `sessionStorage.getItem("focus-booking")` then `scrollIntoView({ block: "center" })` - After paying, or after tapping a notification, the screen scrolls to that booking. `sessionStorage` is like `localStorage` but is cleared when the tab closes.
- `reviewForm(...)` / `bindReviewForms()` - Five star buttons; tapping star 3 fills stars 1 to 3 (`+x.dataset.star <= rating`). Sending without choosing stars shows an error.

**Pay deposit (`viewPay`)**
- Re-loads my bookings and finds this one, so it never shows an out-of-date amount. Only works when the booking is CONFIRMED and the deposit is DUE.
- `REGION.paymentMethods.filter(m => m !== "APPLE_PAY" || canApplePay())` - Hides Apple Pay on non-Apple devices.
- If `REGION.paymentsEnabled` is false (no provider on the server), shows "online payment isn't available" instead of buttons.
- While paying, all buttons are disabled (`x.disabled = true`) so a double tap can't send two payments (the server also locks the row, see `findByIdForUpdate`).
- `canApplePay()`: `/iPhone|iPad|Macintosh/.test(navigator.userAgent) || (isNative() && window.Capacitor.getPlatform() === "ios")` - True on Apple browsers or inside the iOS app.

**Notifications (`viewNotifications`)**
- `notificationText(n)` - Builds the sentence from the type and the user's language (`n_DEPOSIT_DUE`, and so on). A shop cancellation with a refund gets a special text (`..._refund`).
- Tapping a notification marks it read and then goes to the right place: pay page for DEPOSIT_DUE, admin page for VERIFICATION_SUBMITTED, owner page for other VERIFICATION_ types, otherwise My bookings.

**Account (`viewAccount`)**
- Logged in: profile, logout, language, change password, the policy, legal links and account deletion.
- `<bdi>` tags around username and phone - Keep `@name` and `+20...` in the right order when the page is right-to-left.
- `dir="ltr"` on email/phone/password inputs - These are always typed left-to-right, even in Arabic.
- Logged out: a `draw()` function redraws the form when switching between Login and Register tabs (`mode`).
- After login/register: `location.hash = back || (auth.user.role === "CUSTOMER" ? "#/" : "#/owner");` - Go back to where the user was, or to Explore for customers and the dashboard for owners.

**Owner dashboard (`viewOwner`)**
- `[shops, verification] = await Promise.all([api(...), api(...)])` - Loads both at the same time instead of one after the other.
- `if (!shops.length) return shopForm(null);` - No shop yet: show "register your shop".
- `sessionStorage.getItem("owner-shop")` / `"owner-day"` - Remembers which shop and day the owner was looking at.
- `allowed` categories - Same rule as `ServiceCategory.allowedIn` on the server, so the owner only sees categories their shop type may sell.
- `.sort((a, b) => PACKAGES.includes(b.category) - PACKAGES.includes(a.category))` - Sorting trick: `true - false` is `1`, so packages move to the top.
- `DAYS.map(d => { const w = shop.workingHours.find(...) || { closed: true }; return \`...\`; })` - One row per day with open/close time inputs and an "off" checkbox.
- The **Save hours** button reads every row into `{dayOfWeek, openTime, closeTime, closed}` and sends them all with `PUT`. `[...document.querySelectorAll(...)]` turns the element list into a real array so `.map` works.

**ID verification and admin**
- `verificationCard(v)` - Shows "pending" or the upload form (with the rejection reason if rejected). `accept="image/jpeg,image/png,image/webp,application/pdf"` matches what the server allows.
- `bindVerificationForm()` - Checks a front image exists and files are 5 MB or less **before** uploading (`5 * 1024 * 1024`), builds a `FormData` with `idNumber`, `front`, `back`, and posts it.
- `viewAdmin()` - Tabs for PENDING / APPROVED / REJECTED, and a card per submission.
- Viewing an ID image: the comment explains that a normal `<img src="...">` can't send the admin's token, so the image is downloaded with `api(..., { blob: true })`, turned into a temporary local address with `URL.createObjectURL(file)`, and then shown. PDFs get an "open" link instead.
- Reject uses `prompt(...)` to ask for the reason; empty reasons are ignored.
- `loadOwnerBookings(shopId, day)` - The day's appointments with Confirm / Done / No-show / Cancel buttons. Each button's `data-st` holds the new status sent with `PATCH`.

**Shop form (`shopForm(shop)`)**
- `const s = shop || {...defaults}` - Editing uses the shop's values; registering uses defaults.
- "Use my location" sets `state.location = null` first, to force a fresh GPS reading, then fills latitude/longitude with 6 decimals (`toFixed(6)`, about 10 cm precision).
- `latitude: val("p-lat") === "" ? null : +val("p-lat")` - An empty box is sent as `null` so the server's `@NotNull` gives a clear error, instead of `+""` becoming `0` (which is a real place in the ocean).
- `api(shop ? \`/api/owner/shops/${shop.id}\` : "/api/owner/shops", { method: shop ? "PUT" : "POST", body })` - One form for both create (POST) and edit (PUT).

**Ads**
- `const isNative = () => !!(window.Capacitor && ...isNativePlatform())` - True inside the iOS/Android app. `!!` turns any value into a real `true`/`false`.
- `nativeAds.init(cfg)` - In the app: starts AdMob; on iOS, asks the App Tracking Transparency question first (Apple requires it before using the advertising ID); shows a banner at the bottom, 64px up so it sits above the nav bar; loads a full-screen ("interstitial") ad.
- `afterSearch(count)`: `count % this.cfg.interstitialEveryNSearches !== 0` - `%` is the remainder; with N = 5, the ad shows on searches 5, 10, 15... Then it loads the next one.
- `loadAd()` - On the web there is no AdMob, so it shows a "house ad" for a featured shop instead (or "Your ad here").

**Router and start-up**
- `route()`: `const [, page, id] = location.hash.split("/");` - `#/shop/5` split by `/` is `["#", "shop", "5"]`; the leading comma skips the first item. Then it calls the matching `view...` function. Anything unknown shows Explore.
- `(async function init() { ... })();` - A function that defines itself and runs straight away (an "IIFE"). It:
  - applies the language and wires the language button,
  - loads categories and region settings **together** with `Promise.all`, and merges the region with `REGION = { ...REGION, ...region };` (server values overwrite the defaults),
  - if the server is down, the `catch` keeps the defaults so the page still opens,
  - `window.addEventListener("hashchange", route);` - redraw when the `#/...` part changes,
  - `setInterval(refreshBadge, 60000);` - check for new notifications every 60 seconds,
  - loads the ad, then draws the first screen.

---

## 15. Mobile app: `mobile/` (iOS and Android)

The phone apps are built with **Capacitor**. Capacitor takes the same web app (HTML/CSS/JS) and puts it inside a real native app that shows it in a built-in browser view, and adds native features like AdMob ads. So there is only one UI to maintain: `src/main/resources/static/`. There is no `ios/` folder yet; the README says to run `npm run add:ios` on a Mac once.

### `mobile/package.json`

**What it does:** The Node.js project file for the mobile build.
- `"type": "module"` - The `.mjs` scripts use modern `import` syntax.
- `scripts` - Shortcuts you run with `npm run <name>`:
  - `build` - Runs `build-www.mjs` (copies the web app into `www/`).
  - `add:android` / `add:ios` - First-time creation of the native project, then applies settings.
  - `sync` - **The one to run after every web change:** rebuild `www/`, copy it into the native projects (`cap sync`), apply settings.
  - `open:android` / `open:ios` - Open Android Studio / Xcode.
  - `assets` - Generate all icon and splash sizes with a creme background.
- `dependencies`: `@capacitor/core` (the bridge between the web code and the phone), `@capacitor/android` and `@capacitor/ios` (the native platforms), `@capacitor-community/admob` (Google ads), `@capacitor/splash-screen` (the start-up screen). `devDependencies`: `@capacitor/cli` (the `cap` command) and `@capacitor/assets` (icon generator). The `^` in `^8.5.3` means "8.5.3 or any newer 8.x".

### `mobile/package-lock.json`

Generated by npm. It records the exact version of every downloaded package so every install is identical. You never edit it by hand.

### `mobile/app.config.json`

**What it does:** The app's own settings, read by the two scripts:
- `appId: "com.wecare.barber"` - The unique app id in the Play Store / App Store.
- `apiBaseUrl: "https://YOUR-SERVER-DOMAIN"` - **Still a placeholder.** The app can't reach your server until you put your real hosted HTTPS address here and run `npm run sync`.
- `admob.iosAppId` / `androidAppId` - Google's **test** AdMob app IDs (the `_comment` explains app IDs contain `~`, while ad unit IDs contain `/` and live on the server).
- `permissions.trackingMessage` / `locationMessage` - The texts iOS shows when asking for tracking and location permission.

### `mobile/capacitor.config.json`

**What it does:** Capacitor's settings: app id and name, `webDir: "www"` (where the web files are), creme background colour everywhere (so there's no white flash while loading), `contentInset: "never"` on iOS (the CSS handles the notch itself), and the splash screen shown for 1.2 seconds with no spinner.

### `mobile/scripts/build-www.mjs`

**What it does:** Copies the web app from `../src/main/resources/static` into `mobile/www/`, then writes a new `config.js` that points to the hosted server.

**Imports**
| Import | Why |
|---|---|
| `cpSync, rmSync, writeFileSync, readFileSync` from `node:fs` | Copy folders, delete the old `www/`, write the new `config.js`, read `app.config.json`. The `Sync` versions wait until each step is done, which is simplest for a short script. |
| `dirname, join` from `node:path` | Build folder paths that work on Windows and Mac. |
| `fileURLToPath` from `node:url` | In ES modules there is no `__dirname`; `dirname(fileURLToPath(import.meta.url))` is how you get "the folder this script is in". |

**Complex lines**
- `const root = join(dirname(fileURLToPath(import.meta.url)), "..");` - The `mobile/` folder (one level above `scripts/`).
- `if (cfg.apiBaseUrl.includes("YOUR-SERVER-DOMAIN")) console.warn(...)` - Warns if you forgot to set the server address.
- `rmSync(www, { recursive: true, force: true });` - Deletes the old `www/` completely (`force` = no error if it doesn't exist).
- `JSON.stringify(cfg.apiBaseUrl.replace(/\/$/, ""))` - Removes a trailing `/` from the address (so you don't get `//api/...`) and wraps it safely in quotes.

### `mobile/scripts/configure-native.mjs`

**What it does:** Writes the AdMob app ID, permissions and permission texts into the Android and iOS native project files. Safe to run many times.

**Imports:** `existsSync, readFileSync, writeFileSync` (`node:fs`), `dirname, join` (`node:path`), `fileURLToPath` (`node:url`). Same reasons as above; `existsSync` checks whether the Android/iOS project exists yet.

**Complex lines**
- Android: if the AdMob `<meta-data>` line already exists, a regex replaces it; otherwise `xml.replace(/<application([^>]*)>/, \`<application$1>\n ${adMeta}\`)` inserts it right after the `<application ...>` tag. `([^>]*)` captures the tag's attributes and `$1` puts them back unchanged.
- The permission loop adds location and `AD_ID` permissions only if missing. `perm.includes(".") ? perm : \`android.permission.${perm}\`` - Short names get the standard prefix; the Google one already has a full name.
- iOS: `setString(key, value)` replaces an existing `<key>...</key><string>...</string>` pair in `Info.plist`, or adds it after the first `<dict>`. It sets the AdMob ID and the two permission texts, and adds Google's `SKAdNetwork` id (Apple's privacy-friendly ad measurement) if missing.

### `mobile/www/` (`index.html`, `app.js`, `app.css`, `config.js`)

**What it is:** A **generated copy** of the web app, made by `npm run build`. It is listed in `mobile/.gitignore`. Don't edit these; edit `src/main/resources/static/` and run `npm run sync`.

**Important:** the copy that's there now is **older** than the real web app. It has no `i18n.js`, no Arabic, no notification bell and no Admin tab (its `app.js` is 36 KB against 60 KB now). The Android project's `android/app/src/main/assets/public/` is the same old copy. Run `npm run sync` before building the phone app, or the phone app will be missing the newer features.

### `mobile/.gitignore`

Keeps `node_modules/` (downloaded packages) and `www/` (generated) out of git.

### `mobile/android/` (the Android Studio project)

Created by `npx cap add android`. Most of it is standard Capacitor template; the parts that matter:

- `build.gradle` (top level) - The Android Gradle plugin version (8.13.0) and the Google services plugin (needed later for push notifications). `apply from: "variables.gradle"` loads shared version numbers.
- `variables.gradle` - `minSdkVersion = 24` (Android 7.0 is the oldest supported), `compileSdkVersion`/`targetSdkVersion = 36`, plus library versions.
- `settings.gradle` + `capacitor.settings.gradle` - Tell Gradle which sub-projects exist: the app, the Capacitor Android library, the AdMob plugin and the splash-screen plugin (from `node_modules`). The second file says "DO NOT EDIT": Capacitor rewrites it on every sync.
- `app/build.gradle` - The app module: `applicationId "com.wecare.barber"`, `versionCode 1` (raise this number for each Play Store upload) and `versionName "1.0"`. `minifyEnabled false` means the code isn't shrunk. The `try { ... google-services.json ... }` block only enables Firebase if that file exists.
- `gradle.properties` - Gives Gradle 1.5 GB of memory and turns on AndroidX.
- `gradlew`, `gradlew.bat`, `gradle/` - The Gradle wrapper, the same idea as `mvnw` for Maven.
- `app/proguard-rules.pro` - Code-shrinking rules (unused, since minify is off).
- `app/src/main/AndroidManifest.xml` - The app's "ID card" for Android:
  - `android:supportsRtl="true"` - Supports right-to-left layouts (Arabic).
  - The `<meta-data ... APPLICATION_ID ...>` line - The AdMob app id written by `configure-native.mjs` (currently the test id).
  - `<activity android:name=".MainActivity" ... android:launchMode="singleTask" android:exported="true">` with the `MAIN`/`LAUNCHER` intent filter - This is the screen that opens when you tap the app icon. `configChanges=...` means rotating the phone or changing language doesn't restart the web view.
  - `<provider ... FileProvider ...>` - Standard Capacitor setup for sharing files safely (uses `res/xml/file_paths.xml`).
  - Permissions: `INTERNET` (call the API), `ACCESS_COARSE_LOCATION` / `ACCESS_FINE_LOCATION` (find nearby shops), `AD_ID` (AdMob).
- `app/src/main/java/com/wecare/barber/MainActivity.java`:
  ```java
  import com.getcapacitor.BridgeActivity;
  public class MainActivity extends BridgeActivity {}
  ```
  The whole Android app in one line. The import brings in Capacitor's `BridgeActivity`, which opens the web view, loads `assets/public/index.html` and connects the plugins. Nothing needs to be added.
- `app/src/main/res/values/strings.xml` - App name "We Care", package name, URL scheme.
- `app/src/main/res/values/styles.xml`, `layout/activity_main.xml`, `drawable*/`, `mipmap*/` - Theme, the single web-view layout, splash images and app icons in every screen density.
- `app/src/main/assets/capacitor.config.json` / `capacitor.plugins.json` - Copies of the config and the list of installed plugins, made by `cap sync`.
- `app/src/main/assets/public/` - The copied web app (see the note about it being out of date). `cordova.js` and `cordova_plugins.js` are empty placeholders Capacitor adds for old Cordova plugins.
- `app/src/test/.../ExampleUnitTest.java` and `app/src/androidTest/.../ExampleInstrumentedTest.java` - Template example tests from Capacitor (package `com.getcapacitor.myapp`). They don't test anything in We Care and can be ignored or deleted.
- `capacitor-cordova-android-plugins/` - Generated by Capacitor for Cordova plugin support; don't edit.

### `mobile/README.md`

Documentation: the commands above and the release checklist (deploy the server over HTTPS, AdMob ids, icons, Google Play and App Store steps, `app-ads.txt`).

