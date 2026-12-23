# Android Setup

## 1. Local Android configuration

Install Android SDK Platform 36. The app targets Android 16 for
[Google Play submissions](https://support.google.com/googleplay/android-developer/answer/11926878)
and still supports Android 8.0 (API 26) and later. Use the included Gradle wrapper.

Copy `local.properties.example` to `local.properties`. Keep the Android SDK path written by Android Studio and add:

```properties
CLOUDINARY_CLOUD_NAME=your_cloud_name
CLOUDINARY_UPLOAD_PRESET=your_unsigned_preset
GIPHY_API_KEY=your_key
```

`GOOGLE_WEB_CLIENT_ID` is read from `google-services.json`. You can set it in `local.properties` only when you intentionally need to override that generated value.

For local testing, client-safe values can also come from the ignored root `.env`; Android accepts both `CLOUDINARY_CLOUD_NAME` and the website-style `VITE_CLOUDINARY_CLOUD_NAME` names.

Only client-safe identifiers belong in this file. Never place Cloudinary API secrets or Firebase Admin credentials in the Android project.

## 2. Firebase Android app

In Firebase project `nextbench-a11ed`, select the Android app with package name
**`com.nextbench.nb`** (version code 3). The previous application ID,
`com.nextbench.app`, remains the Kotlin namespace. Android and
[Google Play treat the new ID as a separate app](https://developer.android.com/build/configure-app-module#set-application-id).
Use a separate listing if the old package has already been registered in Play.

### Google sign-in

1. Enable Google in Firebase Authentication. Confirm that email/password is
   enabled for existing password users.
2. Run `./gradlew :app:signingReport` to find the debug and locally signed
   release certificate fingerprints. Register the SHA-1 and SHA-256 for each
   build you test in Firebase under Project settings → Your apps → `com.nextbench.nb`.
3. Once [Play App Signing](https://developers.google.com/android/guides/client-auth)
   is available, open the Play Console **App signing** page for this package.
   Add both SHA-1 and SHA-256 from **App signing key certificate** to the same
   Android app in Firebase. Play signs distributed builds with that certificate.
   The upload certificate alone only covers locally signed builds.
4. Download the updated [Firebase configuration](https://firebase.google.com/docs/auth/android/google-signin)
   to `app/google-services.json`. Check that the `com.nextbench.nb` client has a
   web OAuth client ID (`client_type` 3). Remove any obsolete
   `GOOGLE_WEB_CLIENT_ID` override from `local.properties`.
5. Rebuild and test both Google buttons on a phone. Repeat with an install
   from a Play test track to exercise the Play signing certificate.

Debug builds can compile without the JSON file for UI work. Release builds
and Firebase-backed features require the actual configuration from Firebase.

Enable the same Firebase products used by the website:

- Authentication: email/password and Google
- Firestore
- Storage
- Cloud Functions
- Cloud Messaging

The Android app consumes the website's existing deployed backend. This repository also owns an isolated `android-push` Functions codebase for Android FCM token registration and direct-message delivery. It does not deploy Firestore rules and cannot replace the website's default Functions codebase.

Build and deploy only that isolated codebase with:

```bash
npm install --prefix functions-android
npm test --prefix functions-android
firebase deploy --only functions:android-push
```

## 3. Release signing

Android Studio creates a debug keystore automatically. Sign release APKs and
AABs with the upload key for `com.nextbench.nb`. Keep the keystore outside Git
and supply the following settings in `local.properties` or the CI secret environment.

```properties
RELEASE_STORE_FILE=/absolute/path/to/nextbench-release.jks
RELEASE_STORE_PASSWORD=...
RELEASE_KEY_ALIAS=nextbench
RELEASE_KEY_PASSWORD=...
```

The Gradle release tasks fail early when Firebase, Cloudinary, or release signing is
missing. Never commit the keystore, passwords, or `app/google-services.json`.

## 4. Build and test

```bash
./gradlew test assembleDebug
./gradlew :app:bundleRelease
```

The signed bundle is written to `app/build/outputs/bundle/release/app-release.aab`.
Follow the [reviewer setup](play/release-readiness.md#3-reviewer--demo-access)
and [phone smoke test](phone-smoke-test.md) before release.

Use JDK 17 or a compatible Android Studio JDK. On an Android 16 device, check the
login form with the keyboard open, back navigation, and system bar insets.
