# Play release readiness — policy URLs, reviewer access, deployment handoff

Status: **engineering-side preparation. No Play Console state has been inspected
or changed. Every console interaction is NOT VERIFIED.**

## 1. Privacy policy URL

- In-app: `app/.../legal/LegalDocumentScreen.kt` renders Terms and Privacy content
  in-app (no browser hop).
- Public URL: `nextbench-1/src/App.tsx:200` → `<Route path="/privacy" …>` (not
  behind `ProtectedRoute`, so it is publicly reachable). Candidate:
  `https://nextbench.in/privacy` (and `https://www.nextbench.in/privacy`).
- The host answers `200` for that path, but a Vite SPA answers `200` for *every*
  path (`<Route path="*" element={<NotFound />} />`), so the status code alone is
  **not** evidence the page exists. Confirm by loading the URL in a browser and
  seeing the policy content.
- Action: paste the confirmed URL into Play Console → App content → Privacy policy.

## 2. Account deletion URL

- **Implemented in source, not deployed.** `nextbench-1` now has a real route:
  `<Route path="/delete-account" element={<DeleteAccountPage />} />`
  (`src/pages/Legal/DeleteAccountPage.tsx`), plus the `requestAccountDeletion`
  callable that performs the cascade server-side.
- In-app path: Profile → Settings → **Delete account**, with a typed `DELETE`
  confirmation (`app/.../profile/ProfileScreen.kt`, `ProfileSettingsSheet.kt`).
- Candidate public URL: `https://nextbench.in/delete-account`.
- Before recording it in Play Console: deploy the website, then open the URL and
  confirm the real page renders. A `200` alone is not evidence — the SPA answers
  `200` for every path via its `NotFound` catch-all.
- Play requires both the data-deletion URL and, where deletion is offered in-app,
  the in-app path.

## 3. Reviewer / demo access

### Team setup

1. Sign up with a dedicated team email and the normal one-time code (OTP) so
   NextBench creates the profile. Have an admin approve the demo profile through
   the usual verification process. Keep it non-admin and use only demo content
   with no private data.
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
> No email code or Google account is needed. The demo account is verified.
> Tap **Create** to start a post or **Chats** to view conversations.

## 4. Deployment commands still required

None of these have been run. They must be run by someone with project access, and
each is explicit, separate, and gated on a review of the diff.

```bash
# Website repo (maryamfatimadesigns-ux/nextbench-1) — rules, storage, functions
firebase deploy --only firestore:rules --project nextbench-a11ed
firebase deploy --only storage        --project nextbench-a11ed
firebase deploy --only functions      --project nextbench-a11ed

# Android repo — the isolated push codebase only (never rules, never the website functions)
firebase deploy --only functions:android-push --project nextbench-a11ed

# Android release artifacts
./gradlew :app:assembleRelease     # requires google-services.json, Cloudinary config, signing
./gradlew :app:bundleRelease       # AAB for Play
```

Ordering constraints:

- Storage/Firestore rules for identity hardening must be deployed **after** the
  migration that clears legacy `idCardUrl`/`selfieUrl` (see
  `docs/security/identity-asset-hardening-plan.md` §2 and §6), otherwise profile
  updates from users still carrying those fields are rejected.
- `requestAccountDeletion` and the Android client that calls it must ship in that
  order (server first), or the in-app entry point fails.
- The Android client for identity hardening and the backend change are coupled;
  the endpoint accepts legacy URLs for one release to keep verification working
  through the transition.

## 5. Security issues remaining (source-level, confirmed)

| # | Issue | Severity | Where fixed | Status |
| --- | --- | --- | --- | --- |
| 1 | Any signed-in user could read any other user's ID card + selfie via `users/{uid}` (`idCardUrl`/`selfieUrl`), which were public Cloudinary URLs | was High | `docs/security/identity-document-exposure.md`, `identity-asset-hardening-plan.md` | **Fixed in source (both repos); OPEN IN PRODUCTION until deployed + migrated** |
| 2 | ID card + selfie are sent to a third-party AI model for review; not disclosed in the privacy policy | Medium | `api/verify.ts`; policy copy | **Open — PRODUCT/POLICY + website** |
| 3 | Website club chat did not filter blocked members' messages (rules cannot express it; see `firestore-club-message-block-enforcement.md`) | Medium | `nextbench-1/src/hooks/useChatEngine.ts`, `src/components/chat/ChatView.tsx` | **Fixed in source (both repos); deploy to apply** |
| 4 | No account deletion anywhere | was High (Play blocker) | `docs/backend/account-deletion-implementation.md` | **Fixed in source (both repos); deploy to apply** |
| 5 | `firebase.json` in this repo declares only `android-push`; the website's own deploy config and console-managed Storage rules must be reconciled before any Storage deploy (`storage.rules` header warns about this) | Low | website repo | **Open — deploy-time check** |

## 6. Verification that cannot be claimed from this repository

Device/console facts that remain unproven and must not be reported as passing:

- FCM delivery in foreground, background, and killed states on a real device.
- Deployed state of `functions-android`.
- Play Console Data Safety form state and any console-managed ruleset.
- Release signing, AAB generation, and store listing acceptance.
- TalkBack traversal, large-text layout, contrast, cold start, and jank.
