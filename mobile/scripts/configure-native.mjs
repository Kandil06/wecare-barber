// Writes the AdMob app IDs and permission texts from app.config.json into the native projects.
// Safe to run repeatedly; runs automatically after `npm run add:*` and `npm run sync`.
import { existsSync, readFileSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const root = join(dirname(fileURLToPath(import.meta.url)), "..");
const cfg = JSON.parse(readFileSync(join(root, "app.config.json"), "utf8"));

// ---------- Android ----------
const manifestPath = join(root, "android", "app", "src", "main", "AndroidManifest.xml");
if (existsSync(manifestPath)) {
  let xml = readFileSync(manifestPath, "utf8");
  const adMeta = `<meta-data android:name="com.google.android.gms.ads.APPLICATION_ID" android:value="${cfg.admob.androidAppId}"/>`;
  if (xml.includes("com.google.android.gms.ads.APPLICATION_ID")) {
    xml = xml.replace(/<meta-data android:name="com\.google\.android\.gms\.ads\.APPLICATION_ID"[^>]*\/>/, adMeta);
  } else {
    xml = xml.replace(/<application([^>]*)>/, `<application$1>\n        ${adMeta}`);
  }
  for (const perm of ["ACCESS_COARSE_LOCATION", "ACCESS_FINE_LOCATION", "com.google.android.gms.permission.AD_ID"]) {
    const name = perm.includes(".") ? perm : `android.permission.${perm}`;
    if (!xml.includes(`"${name}"`)) xml = xml.replace("</manifest>", `    <uses-permission android:name="${name}" />\n</manifest>`);
  }
  writeFileSync(manifestPath, xml);
  console.log("Android: AdMob app ID + permissions set");
}

// ---------- iOS ----------
const plistPath = join(root, "ios", "App", "App", "Info.plist");
if (existsSync(plistPath)) {
  let plist = readFileSync(plistPath, "utf8");
  const setString = (key, value) => {
    const re = new RegExp(`<key>${key}</key>\\s*<string>[^<]*</string>`);
    const entry = `<key>${key}</key>\n\t<string>${value}</string>`;
    plist = re.test(plist) ? plist.replace(re, entry) : plist.replace(/<dict>/, `<dict>\n\t${entry}`);
  };
  setString("GADApplicationIdentifier", cfg.admob.iosAppId);
  setString("NSUserTrackingUsageDescription", cfg.permissions.trackingMessage);
  setString("NSLocationWhenInUseUsageDescription", cfg.permissions.locationMessage);
  if (!plist.includes("SKAdNetworkItems")) {
    // Google's own SKAdNetwork ID; add your mediation partners' IDs here if you use any.
    plist = plist.replace(/<dict>/, `<dict>\n\t<key>SKAdNetworkItems</key>\n\t<array>\n\t\t<dict>\n\t\t\t<key>SKAdNetworkIdentifier</key>\n\t\t\t<string>cstr6suwn9.skadnetwork</string>\n\t\t</dict>\n\t</array>`);
  }
  writeFileSync(plistPath, plist);
  console.log("iOS: AdMob app ID + permission texts set");
}
