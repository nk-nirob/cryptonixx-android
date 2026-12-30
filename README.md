# Cryptonixx Android

Native Android app (Kotlin) that loads the existing Cryptonixx website
(https://cryptonixx.vercel.app/trade) in a secure WebView, with native
Firebase Cloud Messaging (FCM) push notifications.

- App name: Cryptonixx
- Package name: `com.devnitrade.cryptonixx`
- Minimum Android: 8.0 (API 26)

## What is already built

- Splash/loading screen with the Cryptonixx logo, progress bar, error screen with Retry
- WebView with JavaScript, DOM storage and cookies enabled, so the existing
  website login session is preserved (no second login system)
- Back button navigates WebView history first
- External links open inside the WebView; unsafe schemes (`javascript:`,
  `file:`, `content:` ...) are rejected
- JavaScript bridge (`window.CryptonixxAndroid`) attached **only** while the
  trusted `cryptonixx.vercel.app` origin is showing; every bridge method
  re-validates the current URL
- Notification channel, Android 13+ notification permission request
- FCM service: foreground, background and closed-app notifications, dedupe by
  notification id, tap opens the app and navigates the WebView to the
  notification URL (existing WebView is reused, no duplicate activities)
- FCM token stored on-device and handed to the trusted website through the
  bridge (`getFcmToken()` and a `cryptonixx-fcm-token` window event) so the
  website can associate it with the signed-in Firebase UID; guest devices
  keep their token for installed-device notifications

## Step 1 — Add google-services.json (required for push)

The project builds and runs without this file, but FCM stays inactive until
it is added. No fake file is included.

1. Open https://console.firebase.google.com and select the existing
   Cryptonixx Firebase project.
2. Project settings -> Your apps -> Add app -> Android.
3. Android package name: `com.devnitrade.cryptonixx`
4. Download `google-services.json`.
5. Put it exactly here: `app/google-services.json`
6. Commit and push it (it is not a secret; CI needs it to build with Firebase).

Never put Firebase Admin SDK credentials, private keys or service account
JSON in this app or repository.

## Step 2 — Create the GitHub repository

1. Open https://github.com/new
2. Repository name: `cryptonixx-android`
3. Choose Public or Private (your choice).
4. Do **not** tick "Add a README" / .gitignore / license — this project
   already contains them.
5. Click **Create repository**.

## Step 3 — Push this project

Windows PowerShell or Git Bash, inside this project folder:

```bash
git init
git add .
git commit -m "Cryptonixx Android app"
git branch -M main
git remote add origin https://github.com/YOUR-USERNAME/cryptonixx-android.git
git push -u origin main
```

Replace `YOUR-USERNAME` with your GitHub username. Never paste your GitHub
password or a personal access token into chat; Git will ask you to sign in
in your browser when you push.

## Step 4 — Download the APK from GitHub Actions

1. Open your repository on GitHub and click the **Actions** tab.
2. The **Android Build** workflow runs automatically on every push to
   `main`. You can also start it manually: Android Build -> Run workflow.
3. Wait for the green tick, then open the completed run.
4. At the bottom, under **Artifacts**, download `cryptonixx-debug-apk`.
5. Unzip it and install `app-debug.apk` on your phone.

Every future push to `main` builds a fresh APK the same way.

## Backend requirement for push delivery (read this)

Existing system found in the website code:

- Admin notifications are stored in Firestore document
  `settings/notifications` and shown in the website bell.
- `adminPushTokens` collection exists for **admin browser** push tokens only.
- A Cloud Functions sender exists in the website repo (`functions/`) but is
  **not deployed** (needs Firebase Blaze plan).

A Firestore document does **not** send a push by itself. To deliver these
same notifications to Android devices, the backend still needs:

1. A device-token collection the app/website can write, e.g.
   `deviceTokens/{token}` with fields `token`, `uid` (nullable for guests),
   `platform: "android"`, `updatedAt`, plus Firestore rules allowing a
   signed-in user (or guest device) to create/update only its own token and
   only admins/server to read. The app already exposes the token to the
   trusted website via the bridge; the website saves it after login.
2. A Cloud Function (Blaze plan) triggered when `settings/notifications`
   changes: diff the list, take newly added enabled notifications, read
   `deviceTokens`, and send FCM messages with data payload
   `title`, `body`, `url`, `notificationId` (the app dedupes on this id and
   opens `url` on tap). Delete tokens FCM reports as invalid.
3. Targeting (all devices / registered / specific user / device) is chosen
   in that function from the token documents; guest tokens have `uid: null`.

Until that sender is deployed, the app receives pushes sent from the
Firebase Console (Cloud Messaging -> Send test message) but Admin Panel
notifications will not automatically reach phones. This is a backend step,
not an app step; no fake endpoint is used in the app.

## Optional: signed release builds

Debug APKs are fine for testing. For Play Store / public release, create a
keystore, store it and its passwords in GitHub Secrets
(`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`), and
add a release workflow that decodes the keystore at build time. Never commit
a keystore or passwords to the repository.

## Optional: Firebase App Check

For extra protection you can enable App Check with Play Integrity in the
Firebase Console and add the `firebase-appcheck-playintegrity` dependency.
This is optional and not required for FCM delivery.
