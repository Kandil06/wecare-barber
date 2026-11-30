// Writes the permission texts from app.config.json into the native projects.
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
  // The app has no ads: take out what older versions added for AdMob.
  xml = xml.replace(/\s*<meta-data\s+android:name="com\.google\.android\.gms\.ads\.APPLICATION_ID"[^>]*\/>/, "");
  xml = xml.replace(/\s*<uses-permission android:name="com\.google\.android\.gms\.permission\.AD_ID"\s*\/>/, "");
  for (const perm of ["ACCESS_COARSE_LOCATION", "ACCESS_FINE_LOCATION"]) {
    const name = perm.includes(".") ? perm : `android.permission.${perm}`;
    if (!xml.includes(`"${name}"`)) xml = xml.replace("</manifest>", `    <uses-permission android:name="${name}" />\n</manifest>`);
  }
  writeFileSync(manifestPath, xml);
  console.log("Android: permissions set");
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
  // The app has no ads or tracking: take out what older versions added for AdMob.
  for (const key of ["GADApplicationIdentifier", "NSUserTrackingUsageDescription"]) {
    plist = plist.replace(new RegExp(`\\s*<key>${key}</key>\\s*<string>[^<]*</string>`), "");
  }
  plist = plist.replace(/\s*<key>SKAdNetworkItems<\/key>\s*<array>[\s\S]*?<\/array>/, "");
  setString("NSLocationWhenInUseUsageDescription", cfg.permissions.locationMessage);
  // The ID photo upload offers "Take Photo"; iOS closes the app if these texts are missing.
  setString("NSCameraUsageDescription", cfg.permissions.cameraMessage);
  setString("NSPhotoLibraryUsageDescription", cfg.permissions.photoLibraryMessage);
  // Only standard HTTPS is used, so App Store Connect doesn't ask about encryption on every upload.
  if (!plist.includes("ITSAppUsesNonExemptEncryption")) {
    plist = plist.replace(/<dict>/, `<dict>\n\t<key>ITSAppUsesNonExemptEncryption</key>\n\t<false/>`);
  }
  writeFileSync(plistPath, plist);
  console.log("iOS: permission texts set");
}

// iPhone only: an iPad build would need iPad screenshots and its own review pass.
const pbxprojPath = join(root, "ios", "App", "App.xcodeproj", "project.pbxproj");
if (existsSync(pbxprojPath)) {
  const pbx = readFileSync(pbxprojPath, "utf8");
  writeFileSync(pbxprojPath, pbx.replace(/TARGETED_DEVICE_FAMILY = "1,2";/g, "TARGETED_DEVICE_FAMILY = 1;"));
  console.log("iOS: iPhone only");
}
