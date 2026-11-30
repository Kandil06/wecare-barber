# Submitting We Care to Google Play and the App Store

Everything the store forms ask for, ready to copy. The app side is done; what's left needs your accounts,
the live server, or a Mac. Work through "Before you submit" first.

## Before you submit

| Step | Where | Done? |
|---|---|---|
| Put the server online at https://wecareworkshop.com | [deploy/PUBLISH-GUIDE.md](../deploy/PUBLISH-GUIDE.md) | |
| Check https://wecareworkshop.com/privacy.html, /support.html and /delete-account.html open | browser | |
| Create the reviewer demo accounts: `SEED_DEMO_DATA=true` and a `DEMO_PASSWORD` in `.env`, publish once, then set it back to `false` | server | |
| AdMob: create the Android and iOS apps, put the **app** IDs in `app.config.json` and the **ad unit** IDs in the server's `.env` (`ADMOB_*`) | admob.google.com | |
| Put `app-ads.txt` (the line AdMob gives you) at https://wecareworkshop.com/app-ads.txt | server | |
| Optional: replace the starter icon in `assets/` with a designer's version, then `npm run assets` | | |
| Create the Android upload key (see "Android release build") | PowerShell | |
| `npm run sync`, then build the signed release | Android: PowerShell. iPhone: a Mac with Xcode | |

## Android release build

1. Create the upload key once and choose its password yourself. Back up the `.jks` file and password somewhere safe,
   and never put them in the project folder, GitHub or a chat:

   ```powershell
   New-Item -ItemType Directory -Force "$env:USERPROFILE\WeCare-keys"
   & "C:\Program Files\Microsoft\jdk-21.0.13.103-hotspot\bin\keytool.exe" -genkeypair -v -keystore "$env:USERPROFILE\WeCare-keys\upload.jks" -storetype PKCS12 -alias upload -keyalg RSA -keysize 2048 -validity 10000
   ```
2. Create `WeCare-keys\keystore.properties` in Notepad with these four lines. Use `/` in the path, the same password
   on both lines, and write any `\` in the password as `\\`:

   ```
   storeFile=C:/Users/YOUR-WINDOWS-NAME/WeCare-keys/upload.jks
   storePassword=YOUR-PASSWORD
   keyAlias=upload
   keyPassword=YOUR-PASSWORD
   ```
3. From `mobile/`, with `android/app/google-services.json` in place (push notifications need it):

   ```powershell
   npm ci; npm run sync; cd android
   $env:JAVA_HOME = "C:\Program Files\Microsoft\jdk-21.0.13.103-hotspot"
   $env:ANDROID_HOME = "$env:USERPROFILE\Android\Sdk"
   $env:WECARE_KEYSTORE_PROPERTIES = "$env:USERPROFILE\WeCare-keys\keystore.properties"
   .\gradlew.bat bundleRelease "-Pandroid.builder.sdkDownload=false"
   ```
   Upload `app/build/outputs/bundle/release/app-release.aab` in Play Console. Raise `versionCode` in
   `android/app/build.gradle` before every later upload.

The app uses `https://wecareworkshop.com` (`apiBaseUrl` in `app.config.json`). If you use a different domain,
change it there and run `npm run sync` before building.

## Links for both stores

* Privacy policy: `https://wecareworkshop.com/privacy.html`
* Account deletion: `https://wecareworkshop.com/delete-account.html`
* Support: `https://wecareworkshop.com/support.html`
* Contact email: `wecareworkshop1@gmail.com`

## Store listing text

**Name:** We Care: Barber & Salon Booking

**Short description (Play, 80 characters max):**
Book barbers and beauty salons near you in Egypt. Pick a free time and go.

**Full description:**

> We Care makes booking a haircut or salon visit easy. Find barbers and beauty salons near you,
> compare services and prices in EGP, see real reviews, and book a free time in a few taps.
>
> * Search by area, service, budget and shop type (men, women or unisex)
> * See each service's price and how long it takes
> * Pick a free time and get notified when the shop confirms
> * Home visits from shops that offer them
> * Rate your visit and read reviews from other customers
> * Arabic and English
>
> Own a barber shop or salon? Register your shop, add your services and opening hours, and manage
> your bookings from the owner dashboard.

**Arabic (اختياري):**

> We Care يجعل حجز الحلاق أو الصالون سهلًا. ابحث عن الحلاقين وصالونات التجميل القريبة منك، وقارن الخدمات
> والأسعار بالجنيه، واقرأ التقييمات، واحجز موعدًا متاحًا في ثوانٍ. لأصحاب المحلات: سجّل محلك وأضف خدماتك
> ومواعيد العمل وتابع حجوزاتك من لوحة التحكم.

**Category:** Lifestyle (Play) / Lifestyle (App Store). **Countries:** Egypt to start.

## Reviewer notes (Play "App access" and App Store "App Review Information")

> Log in with customer@wecare.app and the password below to search shops and make a booking.
> To see the shop owner side, log in with barber@wecare.app (same password).
> There is no payment inside the app. After the shop accepts a booking, the customer contacts it by WhatsApp or phone.
> Shop owners send a photo of their national ID only so we can confirm they run a real business.
> Only our admin team can see it, and it is deleted when the owner deletes their account.
> Account deletion: Account > Delete account. Reviews can be reported with the Report link under each review.

Put the `DEMO_PASSWORD` you set on the server in the password field.

## Google Play: Data safety form

**Does your app collect or share user data?** Yes. **Is all data encrypted in transit?** Yes.
**Can users request deletion?** Yes, with the account deletion URL above.

| Data type | Collected | Shared | Optional? | Purpose |
|---|---|---|---|---|
| Personal info: Name | Yes | No | Required | App functionality, Account management |
| Personal info: Email address | Yes | No | Required | Account management |
| Personal info: User IDs (username) | Yes | No | Required | Account management |
| Personal info: Phone number | Yes | No | Optional | App functionality, Account management |
| Personal info: Address (home visits) | Yes | No | Optional | App functionality |
| Personal info: Other info (shop owners' ID number) | Yes | No | Optional | Fraud prevention, security |
| Photos and videos: Photos (shop owners' ID photos) | Yes | No | Optional | Fraud prevention, security |
| Location: Approximate and Precise | Yes, processed ephemerally | Yes, by AdMob (approximate) | Optional | App functionality; Advertising (AdMob) |
| Financial info: Purchase history (bookings) | Yes | No | Required | App functionality |
| App activity: Other user-generated content (reviews, booking notes) | Yes | No | Optional | App functionality |
| App activity: App interactions | Yes | Yes, by AdMob | Required | Advertising, Analytics |
| App info and performance: Diagnostics | Yes | Yes, by AdMob | Required | Advertising, Analytics |
| Device or other IDs: Advertising ID | Yes | Yes, by AdMob | Required | Advertising |

Shop owners seeing a customer's name, phone and booking is part of the booking the customer asked for,
so Google doesn't count it as "sharing". Check Google's AdMob Data safety guidance for the SDK's current
list: https://developers.google.com/admob/android/privacy/play-data-disclosure

**Other Play Console forms:**
* **Ads:** Yes, the app contains ads.
* **Content rating (IARC):** no violence, sex, gambling or drugs. Answer **yes** to "users can interact or
  share content" (public reviews). The app doesn't show a user's location to other users; home-visit
  addresses go only to the shop that was booked.
* **Target audience:** 18 and over (or 13+). Not designed for children.
* **Government apps / financial features / health:** No.
* **Closed testing:** new personal developer accounts need 12+ testers opted in for 14 days in a row before
  production access. Invite 15–20 to be safe.

## App Store: App Privacy labels

**Data used to track you** (because of AdMob personalised ads; users can say no to the tracking prompt):
Device ID, Advertising Data, Product Interaction, Coarse Location.

**Data linked to you:**

| Category | Data | Purpose |
|---|---|---|
| Contact Info | Name, Email Address, Phone Number, Physical Address (home visits) | App Functionality |
| User Content | Photos (shop owners' ID), Other User Content (reviews, notes) | App Functionality, fraud prevention |
| Identifiers | User ID | App Functionality |
| Purchases | Purchase History (bookings) | App Functionality |

**Data not linked to you:** Precise Location (used for nearby search, not stored), Crash Data and Performance
Data (AdMob), Advertising Data (AdMob, when tracking is denied).

Check Google's list for the current AdMob SDK: https://developers.google.com/admob/ios/privacy/data-disclosure

**Other App Store Connect answers:**
* **Encryption:** the app only uses standard HTTPS (already set in Info.plist, so it won't ask on each upload).
* **Age rating:** answer the questionnaire honestly; say yes to user-generated content (reviews).
* **Sign in with Apple:** not needed, the app only uses email and password.
* **Devices:** iPhone only (set by `npm run sync`), so no iPad screenshots are needed.

## Screenshots

* **Play:** at least 2 phone screenshots (1080×1920 or larger) and a 1024×500 feature graphic.
* **App Store:** 6.9-inch iPhone screenshots (1320×2868), 3 to 10 of them.
* Good screens to capture: Explore with shops, a shop page with services, choosing a time, My bookings,
  the owner dashboard. Use the Arabic version too if you list in Arabic.

## What the app already does for review

* Account deletion in the app and on the web, which erases personal data and ID photos.
* Privacy policy and support pages, linked from the Account screen.
* Ads only after the iPhone tracking prompt; location asked for with a reason, and optional.
* Camera and photo library permission texts for the ID upload (the app would crash without them).
* Bookings work without payment in the app. Customers deal with the shop directly.
* Users can report reviews; the admin removes them under Admin > Reported reviews.
