# Play release readiness — policy URLs, reviewer access, deployment handoff

**NextBench · Android 1.0.1 · version code 4 · `com.nextbench.nb`**

Check the package on the Play listing before uploading. Google Play treats
[a changed application ID as a separate app](https://developer.android.com/build/configure-app-module#set-application-id).
An existing listing for `com.nextbench.app` cannot take this bundle as an update.
This checklist does not confirm any settings in Play Console.

## 1. Privacy policy URL

- In-app: `app/.../legal/LegalDocumentScreen.kt` renders Terms and Privacy content
  in-app (no browser hop).
- The published [website policy](https://www.nextbench.in/privacy) is accessible in a browser.
  Check it against the Android data inventory before submission. The website describes a separate
  student verification process and lists a contact domain that did not resolve during testing.
  Confirm a monitored support address with the publisher.

## 2. Account deletion URL

- The Android flow is **You → Settings → Delete account**. Type `DELETE` and confirm.
- The deployed `requestAccountDeletion` function in `us-central1` returned HTTP 403 at the Cloud Run
  boundary during the release check. The deployed handler checks the signed-in UID, recent
  authentication, non-admin status and exact confirmation. A project administrator needs to
  restore invocation for this callable, then verify that anonymous requests still fail at
  Firebase Auth and a disposable account can complete deletion.
- Enter a working public deletion request form in Play Console. Test the whole submission
  path, including receipt by the team responsible for ownership checks and removal.

## 3. Reviewer / demo access

### Team setup

1. Create an ordinary student account with a dedicated team email. Accept the
   terms and complete email signup with the one-time code (OTP). School details
   are optional. No admin approval, student ID or selfie is needed. Use only
   demo content. Organization registration has its own review process.
2. Sign out. Tap **You** → **Use password**, enter the demo email and tap
   **Set or reset password**. Follow the Firebase reset link in the team inbox
   to set a unique password. Use password sign-in for this account from now on.
   The OTP fallback can rotate the password and invalidate the review credentials.
3. Test the instructions below on a fresh install. Sign out and repeat with
   the same credentials. Confirm **Create** and **Chats** open without another
   verification step.
4. Enter the demo email and password in Play Console's **App access** fields.
   Keep credentials out of the repository. See [Google Play's app access
   guidance](https://support.google.com/googleplay/android-developer/answer/15748846).

### Instructions for Play Console

> Finish the welcome screens and tap **You** in the bottom bar.
> Tap **Use password**, enter the supplied email and password, then tap **Sign in**.
> You can use this password again without an email code or Google account.
> Tap **Create** to start a post or **Chats** to view conversations.

## 4. Release checks

- [ ] Follow the [Firebase and signing setup](../SETUP.md#google-sign-in) for
      `com.nextbench.nb`. Add the Play app signing certificate's SHA-1 and
      SHA-256 to that Firebase Android app as soon as they are available.
- [ ] Install the app from a Play test track and follow the
      [phone smoke test](../phone-smoke-test.md). Test both Google buttons using
      fresh accounts and returning accounts. Check the terms notice next to
      **Continue with Google**, then open Create and Chats without a student verification step.
- [ ] Test the reviewer password twice on the Play build.
- [ ] Confirm student access against the deployed backend. Check that existing
      suspensions, blocking and organization review still work.
- [ ] Check backend deployment state and ordering in the
      [release runbook](../deployment/release-runbook.md) before any deployment.

### Build the Android release

```bash
./gradlew :app:assembleRelease     # requires google-services.json, Cloudinary config, signing
./gradlew :app:bundleRelease       # AAB for Play
```

Confirm that Android can call `requestAccountDeletion` before shipping.
Test deletion with a disposable account. Keep legacy identity and
organization document migrations separate from the Android signup test.

## 5. Security issues remaining (source-level, confirmed)

| # | Issue | Severity | Where fixed | Status |
| --- | --- | --- | --- | --- |
| 1 | Any signed-in user could read any other user's ID card + selfie via `users/{uid}` (`idCardUrl`/`selfieUrl`), which were public Cloudinary URLs | was High | `docs/security/identity-document-exposure.md`, `identity-asset-hardening-plan.md` | **Fixed in source (both repos); OPEN IN PRODUCTION until deployed + migrated** |
| 2 | Website identity checks can send images to an AI service. This Android release has no student ID or selfie check. | Medium | Website `api/verify.ts` and policy copy | **Review website and legacy disclosures** |
| 3 | Website club chat did not filter blocked members' messages (rules cannot express it; see `firestore-club-message-block-enforcement.md`) | Medium | `nextbench-1/src/hooks/useChatEngine.ts`, `src/components/chat/ChatView.tsx` | **Fixed in source (both repos); deploy to apply** |
| 4 | No account deletion anywhere | was High (Play blocker) | `docs/backend/account-deletion-implementation.md` | **Fixed in source (both repos); deploy to apply** |
| 5 | `firebase.json` in this repo declares only `android-push`; the website's own deploy config and console-managed Storage rules must be reconciled before any Storage deploy (`storage.rules` header warns about this) | Low | website repo | **Open — deploy-time check** |

## 6. Verification that cannot be claimed from this repository

Device/console facts that remain unproven and must not be reported as passing:

- FCM delivery in foreground, background, and killed states on a real device.
- Deployed state of `functions-android`.
- Play Console Data Safety form state and any console-managed ruleset.
- Play App Signing certificate registration, Play-distributed Google sign-in and listing acceptance.
- TalkBack traversal, large-text layout, contrast, cold start, and jank.
