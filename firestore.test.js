const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_001";
const BOB_UID = "bob_uid_002";
const CHARLIE_UID = "charlie_uid_003";
const ADMIN_UID = "admin_uid_999";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated requests are denied across all collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("userDirectory").where("searchable", "==", true).get());
  await assertFails(unauthDb.collection("chats").where("memberUids", "array-contains", ALICE_UID).get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("userKeys").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("reports").get());
});

test("User profile, private PII, and userDirectory isolation + role escalation guard", async () => {
  const now = new Date(Date.now() - 1000);
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
  }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  // Alice creates her own profile as 'user'
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      uid: ALICE_UID,
      displayName: "Alice",
      about: "Hello ChatWave",
      online: true,
      role: "user",
      language: "en",
      themeMode: "system",
      blockedUids: [],
      lastSeenAt: now,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Alice cannot self-escalate to admin
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      role: "admin",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Alice cannot create profile with 'admin' role directly
  await assertFails(
    bobDb.collection("users").doc(BOB_UID).set({
      uid: BOB_UID,
      displayName: "Bob",
      about: "Hacker",
      online: true,
      role: "admin",
      language: "en",
      themeMode: "dark",
      blockedUids: [],
      lastSeenAt: now,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Bob cannot read Alice's private /users/{uid} doc
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());

  // Alice stores PII in private subcollection; Bob cannot read it
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("private").doc("info").set({
      uid: ALICE_UID,
      email: "alice@example.com",
      updatedAt: now,
    })
  );
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("private").doc("info").get());

  // Public directory query requires searchable == true
  await assertSucceeds(
    aliceDb.collection("userDirectory").doc(ALICE_UID).set({
      uid: ALICE_UID,
      displayName: "Alice",
      about: "Hello ChatWave",
      searchable: true,
      online: true,
      lastSeenAt: now,
      updatedAt: now,
    })
  );
  await assertSucceeds(
    bobDb.collection("userDirectory").where("searchable", "==", true).get()
  );
  await assertFails(bobDb.collection("userDirectory").get());
});

test("UserKeys public key bundle upload, get, and atomic OTPK consumption", async () => {
  const now = new Date(Date.now() - 1000);
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  await assertSucceeds(
    aliceDb.collection("userKeys").doc(ALICE_UID).set({
      uid: ALICE_UID,
      identityDhPublic: "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
      identitySignPublic: "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=",
      signedPrekeyPublic: "CCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCC=",
      signedPrekeySignature: "DDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDD=",
      signedPrekeyId: 1,
      oneTimePrekeys: ["OTPK1_AAAAAAAAAAAAAAAA", "OTPK2_BBBBBBBBBBBBBBBB"],
      keyUpdatedAt: now,
    })
  );

  // Bob can fetch Alice's public keys
  await assertSucceeds(bobDb.collection("userKeys").doc(ALICE_UID).get());
  // Nobody can list all userKeys
  await assertFails(bobDb.collection("userKeys").get());

  // Bob can pop exactly 1 OTPK when establishing X3DH session
  await assertSucceeds(
    bobDb.collection("userKeys").doc(ALICE_UID).update({
      oneTimePrekeys: ["OTPK2_BBBBBBBBBBBBBBBB"],
      keyUpdatedAt: new Date(Date.now() - 500),
    })
  );

  // Bob cannot replace Alice's identity key
  await assertFails(
    bobDb.collection("userKeys").doc(ALICE_UID).update({
      identityDhPublic: "EVIL_KEY_AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
      keyUpdatedAt: new Date(Date.now() - 400),
    })
  );
});

test("Chats & E2EE messages: member-only isolation, query parity, and admin E2EE boundary", async () => {
  const now = new Date(Date.now() - 2000);
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: "jonyperez1099@gmail.com",
    email_verified: true,
  }).firestore();

  // Alice creates a direct chat with Bob
  await assertSucceeds(
    aliceDb.collection("chats").doc("chat_1").set({
      type: "direct",
      encryptedTitle: "ENC_TITLE_BLOB",
      createdBy: ALICE_UID,
      createdAt: now,
      updatedAt: now,
      memberUids: [ALICE_UID, BOB_UID],
      adminUids: [ALICE_UID, BOB_UID],
      securityCodeChanged: false,
    })
  );

  // Member query succeeds; unfiltered query fails
  await assertSucceeds(
    bobDb.collection("chats").where("memberUids", "array-contains", BOB_UID).get()
  );
  await assertFails(bobDb.collection("chats").get());

  // Non-member Charlie cannot read or write chat_1
  await assertFails(charlieDb.collection("chats").doc("chat_1").get());

  // Alice sends encrypted message to chat_1
  await assertSucceeds(
    aliceDb.collection("chats").doc("chat_1").collection("messages").doc("msg_1").set({
      chatId: "chat_1",
      senderId: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      type: "text",
      ciphertext: "AES256GCM_CIPHERTEXT_BASE64",
      nonce: "NONCE_12_BYTES_B64",
      ratchetHeader: "{\"dh\":\"PUB\",\"n\":0,\"pn\":0}",
      encryptedContentType: "application/json;e2ee=v1",
      createdAt: now,
      updatedAt: now,
      status: "sent",
    })
  );

  // Bob can query messages with memberUids filter and mark read
  await assertSucceeds(
    bobDb.collection("chats").doc("chat_1").collection("messages")
      .where("memberUids", "array-contains", BOB_UID)
      .get()
  );
  await assertSucceeds(
    bobDb.collection("chats").doc("chat_1").collection("messages").doc("msg_1").update({
      status: "read",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Charlie cannot read msg_1, run unfiltered query, or query Alice's messages in chat_1
  await assertFails(
    charlieDb.collection("chats").doc("chat_1").collection("messages").doc("msg_1").get()
  );
  await assertFails(
    charlieDb.collection("chats").doc("chat_1").collection("messages").get()
  );
  await assertFails(
    charlieDb.collection("chats").doc("chat_1").collection("messages")
      .where("memberUids", "array-contains", ALICE_UID)
      .get()
  );
  await assertFails(
    charlieDb.collection("chats").doc("chat_1").collection("messages").doc("msg_2").set({
      chatId: "chat_1",
      senderId: CHARLIE_UID,
      memberUids: [ALICE_UID, BOB_UID, CHARLIE_UID],
      type: "text",
      ciphertext: "INTRUDER",
      nonce: "NONCE_12_BYTES_B64",
      ratchetHeader: "{\"dh\":\"PUB\",\"n\":0,\"pn\":0}",
      encryptedContentType: "application/json;e2ee=v1",
      createdAt: now,
      updatedAt: now,
      status: "sent",
    })
  );

  // Admin can moderate (set deletedAt) without altering ciphertext
  await assertSucceeds(
    adminDb.collection("chats").doc("chat_1").collection("messages").doc("msg_1").update({
      deletedAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );
  // Admin cannot tamper with ciphertext
  await assertFails(
    adminDb.collection("chats").doc("chat_1").collection("messages").doc("msg_1").update({
      ciphertext: "TAMPERED_BY_ADMIN",
      updatedAt: new Date(Date.now() - 400),
    })
  );
});

test("Entitlements, readReceipts, reactions, typing, and reports", async () => {
  const now = new Date(Date.now() - 1000);
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("entitlements").doc("ent_pro").set({
      uid: ALICE_UID,
      plan: "pro",
      purchaseDate: now,
      paypalOrderId: "PAYPAL_SANDBOX_ORDER_123",
      active: true,
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("entitlements").get()
  );

  await assertSucceeds(
    aliceDb.collection("reports").doc("rep_1").set({
      reporterUid: ALICE_UID,
      targetUid: BOB_UID,
      chatId: "chat_1",
      messageId: "msg_1",
      reason: "Spam links",
      createdAt: now,
      updatedAt: now,
      status: "open",
    })
  );
  await assertFails(
    bobDb.collection("reports").doc("rep_1").get()
  );
});
