const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_ultron_123";
const BOB_UID = "bob_ultron_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validConversation(uid, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    title: "Daily briefing",
    lastMessagePreview: "Namaste Ultron, what is my focus today?",
    languageCode: "en-IN",
    messageCount: 1,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

function validMessage(uid, overrides = {}) {
  return {
    userId: uid,
    role: "user",
    text: "Namaste Ultron, how are you?",
    inputMode: "voice",
    createdAt: new Date(Date.now() - 1500),
    ...overrides,
  };
}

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

test("Default deny: unauthenticated user cannot access conversations or messages", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("conversations").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("conversations")
      .doc("conv_1")
      .set(validConversation(ALICE_UID))
  );
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
});

test("Owner can list empty conversations subcollection and query ordered by updatedAt", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("conversations")
      .orderBy("updatedAt", "desc")
      .get()
  );
});

test("Owner can atomically batch-create conversation and initial message (mirrors Kotlin repo)", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const convRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("conversations")
    .doc("conv_alpha");
  const msgRef = convRef.collection("messages").doc("msg_1");

  const batch = aliceDb.batch();
  batch.set(convRef, validConversation(ALICE_UID));
  batch.set(msgRef, validMessage(ALICE_UID));
  await assertSucceeds(batch.commit());

  // Mirror Kotlin observeMessages query
  await assertSucceeds(convRef.collection("messages").orderBy("createdAt", "asc").get());
});

test("Orphaned message without parent conversation is rejected", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const orphanMsgRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("conversations")
    .doc("nonexistent_conv")
    .collection("messages")
    .doc("msg_orphan");

  await assertFails(orphanMsgRef.set(validMessage(ALICE_UID)));
});

test("Owner can perform allowlisted partial updates and cannot mutate immutable fields", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const convRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("conversations")
    .doc("conv_update");

  const initialCreated = new Date(Date.now() - 10000);
  await assertSucceeds(
    convRef.set(
      validConversation(ALICE_UID, {
        createdAt: initialCreated,
        updatedAt: initialCreated,
      })
    )
  );

  // Action 1: record latest message preview & increment messageCount
  await assertSucceeds(
    convRef.update({
      lastMessagePreview: "All systems operational.",
      messageCount: 2,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Action 3: switch speech locale to Hindi
  await assertSucceeds(
    convRef.update({
      languageCode: "hi-IN",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject immutable createdAt mutation
  await assertFails(
    convRef.update({
      createdAt: new Date(Date.now() - 200),
      updatedAt: new Date(Date.now() - 200),
    })
  );

  // Reject immutable userId spoofing
  await assertFails(
    convRef.update({
      userId: BOB_UID,
      updatedAt: new Date(Date.now() - 200),
    })
  );

  // Shadow update test: reject ghost field
  await assertFails(
    convRef.update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 200),
    })
  );

  // Value poisoning test: invalid language enum
  await assertFails(
    convRef.update({
      languageCode: "fr-FR",
      updatedAt: new Date(Date.now() - 200),
    })
  );
});

test("Reject redundant @DocumentId 'id' field, oversized strings, and future timestamps", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const convCol = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("conversations");

  await assertFails(
    convCol.doc("conv_with_id").set(validConversation(ALICE_UID, { id: "conv_with_id" }))
  );

  await assertFails(
    convCol.doc("conv_long_title").set(validConversation(ALICE_UID, { title: "A".repeat(101) }))
  );

  await assertFails(
    convCol
      .doc("conv_future")
      .set(validConversation(ALICE_UID, { createdAt: new Date(Date.now() + 60000) }))
  );

  await assertFails(
    convCol.doc("conv_spoof").set(validConversation(BOB_UID))
  );
});

test("Messages are immutable on update and reject invalid roles or oversized text", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const convRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("conversations")
    .doc("conv_msgs");
  await assertSucceeds(convRef.set(validConversation(ALICE_UID)));

  const msgRef = convRef.collection("messages").doc("msg_valid");
  await assertSucceeds(
    msgRef.set(validMessage(ALICE_UID, { role: "assistant", inputMode: "text" }))
  );

  // Immutable update blocked
  await assertFails(msgRef.update({ text: "Tampered history" }));

  // Invalid role rejected
  await assertFails(
    convRef.collection("messages").doc("msg_bad_role").set(validMessage(ALICE_UID, { role: "system" }))
  );

  // Oversized message text rejected
  await assertFails(
    convRef
      .collection("messages")
      .doc("msg_huge")
      .set(validMessage(ALICE_UID, { text: "X".repeat(16001) }))
  );

  // Owner can delete messages and conversation
  await assertSucceeds(msgRef.delete());
  await assertSucceeds(convRef.delete());
});

test("Cross-user isolation: Bob cannot read, list, create, update, or delete Alice's data", async () => {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    const db = context.firestore();
    const convRef = db
      .collection("users")
      .doc(ALICE_UID)
      .collection("conversations")
      .doc("alice_private");
    await convRef.set(validConversation(ALICE_UID));
    await convRef.collection("messages").doc("m1").set(validMessage(ALICE_UID));
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const aliceConvCol = bobDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("conversations");

  await assertFails(aliceConvCol.get());
  await assertFails(aliceConvCol.doc("alice_private").get());
  await assertFails(aliceConvCol.doc("alice_private").update({ title: "Hacked", updatedAt: new Date(Date.now() - 1000) }));
  await assertFails(aliceConvCol.doc("alice_private").delete());
  await assertFails(aliceConvCol.doc("bob_injected").set(validConversation(BOB_UID)));
  await assertFails(aliceConvCol.doc("alice_private").collection("messages").get());
  await assertFails(aliceConvCol.doc("alice_private").collection("messages").doc("m1").delete());
});
