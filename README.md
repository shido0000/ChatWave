# ChatWave

ChatWave is an offline-first, end-to-end encrypted (E2EE) real-time messaging Android application built with Kotlin, Jetpack Compose, Material 3, Room + SQLCipher, WorkManager, Tink cryptography, and Firebase.

---

## Core Architecture

- **Offline-First Dual Storage**:
  - **Local Source of Truth**: Room (`ChatWaveDatabase`, `SCHEMA_VERSION = 2`) encrypted via **SQLCipher** (`net.zetetic:sqlcipher-android`) with a 256-bit passphrase protected inside **Android Keystore**. Uses explicit `Migration(1, 2)`—no destructive fallback.
  - **Outbox Sync Engine**: Offline sends, edits, tombstone deletes, reactions, and read receipts enqueue in `outbox_ops` and are drained automatically by `OutboxSyncWorker` (WorkManager with `NetworkType.CONNECTED` and exponential backoff) and real-time Firestore listeners (`snapshotFlow` / `addSnapshotListener`).
  - **User Isolation**: All Room rows are namespaced by Firebase `ownerUid` and cleared/scoped per signed-in account.

- **Multi-Language (i18n) & Theme**:
  - Supports **English (`en`)** and **Spanish (`es`)** via `res/values/strings.xml`, `res/values-en/strings.xml`, and `res/values-es/strings.xml`.
  - Instant per-app locale switching via `AppCompatDelegate.setApplicationLocales` without restarting the app, persisted to DataStore and Firestore profile.
  - Supports **System**, **Light**, and **Dark** Material 3 themes.

---

## End-to-End Encryption (E2EE) Design

1. **Identity & Prekeys (X3DH)**:
   - Each user generates an **X25519** Identity DH keypair, an **Ed25519** Identity Signing keypair, a Signed Prekey, and one-time Prekeys (`E2eeProtocol`).
   - Private keys are encrypted with **AES-256-GCM** using a hardware-backed master key in **Android Keystore** (`KeyStoreVault`). Only public keys are published to `users/{uid}/devices/primary`.
2. **1:1 Sessions (Double Ratchet)**:
   - Establishes a shared root secret via 3-DH/4-DH X3DH and steps symmetric/DH sending & receiving chains (`ratchetHeaderJson`) per message with forward secrecy and out-of-order skipped message key caching.
3. **Group Chats (Sender Keys)**:
   - Each group sender generates an AES-256 Sender Key and distributes it encrypted to each member via their 1:1 session (`sender_keys` collection).
4. **Media & Voice Note Encryption**:
   - Images, videos, documents, and voice notes are encrypted client-side with a fresh random 256-bit **AES-256-GCM** file key and IV (`MediaCryptoManager`) **before** any upload.
   - The symmetric file key + IV are sent inside the E2EE message envelope; decrypted temporary files stay inside app-private cache.
5. **Safety Numbers & Key Change Alerts**:
   - 60-digit safety number + QR fingerprint derived deterministically from both peers' identity public keys (`SafetyNumberScreen`), with verification tracking and key-change warning badges.
6. **Passphrase-Protected Key Backups & Caveats**:
   - Settings provides **Export / Restore Encrypted Key Backup** encrypted with PBKDF2-HMAC-SHA256 (120,000 iterations) + AES-256-GCM (`KeyStoreVault`).
   - **Zero-Backdoor Guarantee**: Neither Firebase, Firestore, Storage, nor ChatWave Admins can decrypt user messages or media. If keys are lost without a passphrase key backup, prior ciphertext cannot be decrypted.
   - **Notification Privacy**: Local and FCM notifications **never** contain decrypted message text—only a generic encrypted alert or optional sender display name.

---

## Default Admin PIN & Administration

- **Default Admin PIN**: `246810`
- **How to Change the Admin PIN**:
  1. Open **Profile & Settings** → **Administration** → **Open Admin Console**.
  2. Unlock with the current PIN (`246810`).
  3. On the **Overview** tab, enter a new PIN (minimum 4 digits) under **Change Admin PIN** and tap **Save**.
- **Bootstrapped Admin Account**: `jonyperez1099@gmail.com` (`users.role = "admin"`).
- **Admin Capabilities & E2EE Boundary**:
  - Unlocks all premium gates (`Admin Unlimited Access`).
  - Manages users, views metadata-only chat summaries, performs soft-delete moderation (`deletedAt` tombstones), resolves metadata reports, inspects admin logs, and triggers simulated incoming E2EE test messages.
  - Strictly **cannot** read or decrypt user message ciphertexts or encrypted media blobs.

---

## Firebase Setup & Security Rules

- **Named Firestore Database**: `ai-studio-android-272cb825-05c1-4e6d-98ab-50c4d415a7e7` (configured in `firebase_applet_config.xml`).
- **Authentication**: Google Sign-In via Jetpack `CredentialManager` (`GetSignInWithGoogleOption`) using `default_web_client_id` in `google-services.json`.
- **Firestore Security Rules (`firestore.rules`)**:
  - Only chat members (`request.auth.uid in resource.data.memberUids`) can read/write chats, messages, reactions, read receipts, sender keys, and typing indicators.
  - `userDirectory` exposes public profiles and public E2EE key bundles to signed-in users (`searchable == true`), while `users/{uid}` private docs, `entitlements`, and `devices` are owner-only (except public device bundle reads and admin user management).
  - Enforces message size/structure validation and denies unauthenticated access.
  - Tested locally against the Firestore Emulator (`firestore.test.js`, 5/5 passing) and deployed via Firebase rules deployment.
- **Firebase Storage Rules (`storage.rules`) & Activation**:
  - Restricts `chats/{chatId}/media/{msgId}` uploads to authenticated chat members (verified against the Firestore `chats/{chatId}` document), limits size to 100 MB, and stores ciphertext blobs only (`application/octet-stream`).
  - **Note**: Enable **Firebase Storage** in your Firebase Console for project `gen-lang-client-0154727329` to store large encrypted media in cloud storage. If Storage is not yet enabled on the project, ChatWave continues working seamlessly with local encrypted media and inline small encrypted payloads (`<= 45 KB`).
- **Push Notifications (FCM)**:
  - Foreground & background real-time listeners trigger privacy-safe local notifications (`NotificationHelper`).
  - `ChatWaveMessagingService` handles incoming FCM data messages (`chatId`, optional `senderDisplayName` — never plaintext).
  - For cross-device background push when the app is terminated, deploy a Cloud Function (or backend worker) triggered on `chats/{chatId}/messages/{messageId}` creation that dispatches a data-only FCM message containing `{"chatId": ..., "senderDisplayName": ...}` to offline chat members' registered FCM tokens.

---

## PayPal Pro / Lifetime Configuration

ChatWave checks `BuildConfig.PAYPAL_CLIENT_ID` and `BuildConfig.PAYPAL_SANDBOX_MODE` (declared in `.env.example` via the Secrets Gradle Plugin).

- **Simulated Sandbox Mode (Default)**: When `PAYPAL_CLIENT_ID` is unset or left as `PAYPAL_SANDBOX_CLIENT_ID_PLACEHOLDER`, tapping **Upgrade to Pro** (`$4.99/mo`) or **Get Lifetime** (`$29.99` once) shows a Sandbox Checkout confirmation dialog, persists the entitlement in Firestore (`users/{uid}/entitlements/{plan}`) and Room, and enables **Restore Purchases**.
- **Sandbox / Live PayPal Checkout**:
  1. Add `PAYPAL_CLIENT_ID` (and `PAYPAL_SANDBOX_MODE=true` or `false`) in the **AI Studio Secrets panel** (do not hardcode keys in source files).
  2. Tapping Pay launches PayPal Checkout via Chrome Custom Tabs (`PayPalPaymentProvider`) and records the verified entitlement.
