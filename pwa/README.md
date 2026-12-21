# Sri Kumaran Agro Service — Phase 11 PWA & Android Packaging Guide

This package provides the installable Progressive Web App (PWA) companion alongside the native Jetpack Compose Android app (`com.aistudio.srikumaranagro.krtnvp`). It uses **Supabase PostgreSQL** and the existing **Node.js backend** exclusively (no Firebase or Firestore).

## 1. PWA Installation Steps (Android & iOS)

1. Serve `/pwa/` over **HTTPS** from the same origin as the Node.js backend (or set `<meta name="skas-api-base" content="https://your-backend-domain" />` in `/pwa/index.html`).
2. Open the HTTPS URL on **Android Chrome**:
   - Tap the **Install App** button on the home card (or Chrome menu `⋮` → **Install app** / **Add to Home screen**).
   - Launches full-screen in `standalone` mode with the **Sri Kumaran Agro Service** icon, green theme (`#14532D`), and quick shortcuts (**Digital Passbook**, **My Bills**, **Pay Now**).
3. On **iOS Safari**:
   - Tap **Share** → **Add to Home Screen**.
4. **Offline Behavior**:
   - Static app shell assets are cached safely in `skas-shell-v11.0.0`.
   - OTP, login, token, password, payment-intent, and offline-bill sync endpoints are **never cached** in Service Worker storage.
   - When offline, `/pwa/offline.html` is shown in English & Tamil with a clear warning that live balances cannot be verified.

## 2. Android APK & AAB Build Instructions

No pre-built APK/AAB binary is bundled in the repository. Build locally with Android Studio or Gradle:

```bash
# Debug APK for direct phone testing
./gradlew :app:assembleDebug
# Output: app/build/outputs/apk/debug/app-debug.apk

# Signed Release AAB for Google Play Store upload
./gradlew :app:bundleRelease
# Output: app/build/outputs/bundle/release/app-release.aab
```

### TWA Option (Optional Web-to-Android Wrapper)
If you prefer distributing the HTTPS PWA via Google Play as a Trusted Web Activity (TWA), generate 192×192 and 512×512 PNG icons from `icon.svg`, update `manifest.webmanifest`, host `/.well-known/assetlinks.json`, and run Bubblewrap against your production HTTPS domain.

## 3. Google Play Store Readiness Checklist

- [x] Unique `applicationId`: `com.aistudio.srikumaranagro.krtnvp`
- [x] Short compliant `app_name`: `Sri Kumaran Agro` (≤ 30 chars, no buzzwords/emojis)
- [x] `android:allowBackup="false"` (prevents unencrypted device backup of cached data)
- [x] Zero broad storage permissions (uses Android Photo Picker for field visit photos)
- [x] Android 13+ runtime `POST_NOTIFICATIONS` permission check (app works normally if denied)
- [x] Custom adaptive launcher icon configured
- [ ] **External:** Upload your release keystore & sign `app-release.aab`
- [ ] **External:** Publish Privacy Policy URL & Data Safety form in Play Console
- [ ] **External:** Capture store screenshots (phone + tablet) and feature graphic

## 4. Required Environment Variables (`/backend/.env`)

```env
SUPABASE_URL=https://<your-project>.supabase.co
SUPABASE_SERVICE_ROLE_KEY=<service-role-key>
SESSION_SECRET=<strong-random-secret>
VAPID_PUBLIC_KEY=<generated-vapid-public-key>
VAPID_PRIVATE_KEY=<generated-vapid-private-key>
VAPID_SUBJECT=mailto:srikumaranagroservice96@gmail.com
PWA_APP_VERSION=11.0.0
```

## 5. Web Push Notification Setup (No Firebase)

1. Generate VAPID keys in `/backend/`:
   ```bash
   npx web-push generate-vapid-keys
   ```
2. Add `VAPID_PUBLIC_KEY`, `VAPID_PRIVATE_KEY`, and `VAPID_SUBJECT` to `/backend/.env`.
3. Install `web-push` on the backend (`npm install web-push`) if you want the server to dispatch push messages directly to subscriptions stored in `public.push_subscriptions`.
4. All notifications use `dedup_key` (unique partial index in PostgreSQL) to prevent duplicates, and respect farmer preferences in `public.farmer_notification_preferences` (transactional alerts remain enabled).

## 6. Remaining External Setup

- Apply the Phase 11 DDL block appended to `/supabase/schema.sql` in your Supabase SQL Editor.
- Deploy `/backend/server.js` with the environment variables above over HTTPS.
- Host `/pwa/` over HTTPS and convert `icon.svg` to PNGs (`icon-192.png`, `icon-512.png`) if targeting older Android WebView / TWA browsers.
- Configure your real payment gateway / UPI merchant reconciliation workflow to verify `payment_intents` rows (the app intentionally keeps submitted farmer payment requests as `pending_verification` with no fake instant approval).
