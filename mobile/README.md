# We Care – iOS / Android app

A Capacitor app that wraps the web UI from `../src/main/resources/static` in iOS and Android apps. It has no ads.

All app settings live in `app.config.json`: the server URL and the permission texts.

## Commands

```bash
npm install
npm run sync           # rebuild www/, copy it into android/ and ios/, apply app.config.json
npm run open:android   # opens Android Studio
npm run add:ios        # Mac only, run once
npm run open:ios       # Mac only, opens Xcode
npm run make-assets    # redraw the starter icon and splash images in assets/
npm run assets         # build every icon and splash size from assets/
```

Run `npm run sync` after every change to the web UI or to `app.config.json`.

## Release checklist

The store forms, listing text and reviewer notes are in [STORE-SUBMISSION.md](STORE-SUBMISSION.md).

1. Deploy the Spring Boot server over HTTPS, then set `apiBaseUrl` in `app.config.json`.
3. Add the app icon and splash screen, then run `npm run assets`.
4. **Google Play** ($25 one-time): in Android Studio, use Build > Generate Signed App Bundle and upload the `.aab`. In Play Console you also need:
   * Privacy policy URL: `https://<your-server>/privacy.html`
   * Account deletion URL (Data safety form): `https://<your-server>/delete-account.html`
   * The Data safety form ("contains ads"; location; account data; booking address; shop owners' ID photos) and an "Ads" declaration
5. **App Store** ($99/year): this needs a Mac with Xcode. Archive the app and upload it to App Store Connect. You also need a privacy policy URL (same `privacy.html`), the App Privacy labels (tracking: no) and a demo login for the reviewer (for example `customer@wecare.app`).
