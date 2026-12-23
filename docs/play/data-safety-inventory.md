# Play Data Safety inventory (derived from source)

**Android `com.nextbench.nb` · version code 3.** Confirm these source findings
on the Play build before completing the Data Safety form.

Derived from: `app/src/main/AndroidManifest.xml`, the Android `data:firebase`
repositories, `functions-android/src/*`, and the website `nextbench-1`
(`firestore.rules`, `api/verify.ts`, `functions/src/index.ts`).

## Recognised permissions (`AndroidManifest.xml`)

| Permission | Why |
| --- | --- |
| `INTERNET` | all backend access |
| `POST_NOTIFICATIONS` | messages and app updates (Android 13+) |
| `RECORD_AUDIO` | voice messages in direct and club chat |
| `VIBRATE` | notification feedback |

Declared as a **feature, not a permission**: `android.hardware.camera`
(`required="false")`. Photos are captured through system picker/camera intents, so
no `CAMERA`, `READ_MEDIA_*`, or storage permission is requested. There is **no**
location, contacts, calendar, SMS, call-log, or advertising-ID permission.
`android:allowBackup="false"`, so app data is excluded from Android cloud backup.

## Data collected

Students can register with an email code or Google. School and city are optional.
Android student signup does not request a selfie, student ID or school review.
Organizations submit registration documents separately.

Android offers optional password sign-in for existing accounts. The app passes
the password directly to Firebase Authentication and keeps it out of Firestore,
logs and saved instance state. Password setup and reset use the account email.

| Data type (Play category) | What exactly | Purpose | Where it lives | Shared with |
| --- | --- | --- | --- | --- |
| Personal info → Email | sign-in email | App functionality; account management | Firebase Auth; `users/{uid}.email` | Firebase (Google) |
| Personal info → Name | profile name, club/author/sender display names | App functionality; personalisation | `users/{uid}.name`, denormalised into posts/messages | Firebase, Cloudinary (media) |
| Personal info → User IDs | Firebase uid | App functionality; account management | throughout | Firebase |
| Personal info → Other | optional school and city, username, about, org fields, reputation | App functionality and personalisation | `users/{uid}` | Firebase |
| **Photos and videos → Photos** | profile picture, cover photo, post/product/story images, chat image attachments and organization registration documents submitted as images | App functionality | Cloudinary (media), Firebase Storage (stories and organization evidence) | Firebase, Cloudinary |
| Videos | post/product/club videos | App functionality | Cloudinary | Cloudinary |
| Audio → Voice or sound recordings | chat voice messages (`RECORD_AUDIO`) | App functionality | Cloudinary / Firebase Storage | Cloudinary |
| Files and docs | chat documents (e.g. PDFs) | App functionality | Cloudinary | Cloudinary |
| Messages → In-app messages | direct and club message content, including shared posts | App functionality | `chatRooms/{roomId}/messages`, `clubs/{clubId}/messages` | Firebase |
| Messages → Other in-app messages | in-app notifications | App functionality | `notifications/{notifId}` | Firebase |
| **Organization registration documents** | GSTIN, UDISE, society registration or trade licence | Organization review | Private Storage `organization/{uid}/**` with a pointer at `users/{uid}/private/organization` | Firebase |
| Device or other IDs | FCM registration token | App functionality — push notifications | `users/{uid}.androidFcmTokens`, `androidPushTokens/{tokenId}` | Firebase |
| App activity → Other actions | posts, replies, reactions, votes, follows, blocks, reports, wishes, saves, club membership, buy requests | App functionality; safety (block/report) | Firestore | Firebase |
| Purchases? | **No payment processing.** Marketplace "reserve/request" is an in-app request record, not a transaction. No financial info is collected. | — | `buyRequests` | Firebase |

## Third-party sharing (important)

- **Cloudinary** handles general user media, including profile pictures, posts,
  products, clubs, chat attachments, videos, voice notes and files. These use
  unsigned uploads and public CDN URLs.
- **Firebase / Google Cloud** handles Firestore, Auth, Storage, Functions and FCM data.

### Website and older versions

Review legacy Cloudinary copies of student and organization documents separately.
The website also has a school-request flow and an identity review endpoint
(`nextbench-1/api/verify.ts`) that can send images to Gemini. Check those
disclosures against the live website, retained records and any other active
app versions. See the [release runbook](../deployment/release-runbook.md) §6.2.

## Data deletion

- In the app, open You → Settings → Delete account. Type `DELETE` to confirm.
  Check that the deployed `requestAccountDeletion` callable completes for a test account.
- Submit a test request through the public deletion form and verify that the team receives it.
- Check the published retention policy against the deployed deletion function,
  including anonymized moderation records and any legacy identity documents.

## Security (the form asks about encryption and protection)

- Data in transit: TLS/HTTPS for Firebase and Cloudinary.
- Access control: Firestore security rules; Firebase Auth.
- Legacy identity evidence and current organization documents have private storage paths in source.
  Both now live in owner-only Storage (`identity/{uid}/**`,
  `organization/{uid}/**`), referenced only by owner-only pointers, read by the backend
  and admins through the Admin SDK, and removed with the account. **Still exposed in
  production until the migrations and rule deployments run**
  (`docs/security/identity-document-exposure.md`,
  `docs/security/organization-document-hardening.md`), so the restricted-access claim
  cannot be made yet.

## Checks before submitting

| Data Safety question area | Evidence to check |
| --- | --- |
| In-app deletion | Exercise the deployed `requestAccountDeletion` callable on a test account |
| Deletion URL | Submit a test through the published deletion form |
| Organization documents and legacy records | Confirm deployed access controls, migrations and retention |
| Photo processing | Check actual Android uploads separately from the website's identity review flow |
| Advertising and analytics | Review the final Android dependency set and deployed services for data used in advertising or marketing |
