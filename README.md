# NextBench Android

Native Android client for [NextBench](https://github.com/maryamfatimadesigns-ux/nextbench-1), a student marketplace and campus community.

Students can use the app after sign-in or registration. School details are optional and the app does not ask for a student ID or selfie. Organization registration has a separate review.

The app shares Firebase data and backend contracts with the website. Its Android application ID is `com.nextbench.nb` and its Kotlin namespace is `com.nextbench.app`.

## Build

Requirements:

- Android Studio with Android SDK 36
- JDK 17

For a configuration-free debug compile:

```bash
./gradlew assembleDebug
```

Firebase-backed features require the private project configuration described in [docs/SETUP.md](docs/SETUP.md).

Release builds also require a locally configured upload keystore. Follow the
[signing and Google sign-in setup](docs/SETUP.md) before testing a Play build.
Keep all signing credentials and key files out of Git.

## Modules

- `app`: application shell, navigation, and system integrations
- `core:common`: shared result, error, dispatcher, and formatting utilities
- `core:designsystem`: Compose tokens, typography, motion, icons, and base components
- `data:model`: Firestore-compatible data models
- `data:firebase`: Firebase providers, callable contracts, realtime flows, and uploads

Feature and repository modules are added as complete vertical slices rather than empty scaffolds.
