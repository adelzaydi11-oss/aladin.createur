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

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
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

test("Unauthenticated users cannot read or write any Lumina collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const past = new Date(Date.now() - 1000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("conversations").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("photos").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Intruder",
      createdAt: past,
      updatedAt: past,
    })
  );
});

test("Owner can create and update user profile; cross-user and extra keys fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const past = new Date(Date.now() - 5000);
  const now = new Date(Date.now() - 1000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      email: "alice@example.com",
      createdAt: past,
      updatedAt: past,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Alice Lumina",
      updatedAt: now,
    })
  );

  // Future timestamp rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Time Traveler",
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Shadow field rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Alice",
      isAdmin: true,
      updatedAt: now,
    })
  );

  // Cross-user read & write rejected
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      displayName: "Hacked",
      updatedAt: now,
    })
  );
});

test("Conversations and immutable messages enforce ownership and Kotlin schema", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const past = new Date(Date.now() - 5000);
  const now = new Date(Date.now() - 1000);
  const convRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("conversations")
    .doc("conv_1");

  // Empty subcollection list works for owner
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("conversations")
      .get()
  );

  // Valid create (NO @DocumentId `id` field)
  await assertSucceeds(
    convRef.set({
      userId: ALICE_UID,
      title: "Studio Lighting Ideas",
      lastMessagePreview: "New conversation",
      messageCount: 0,
      createdAt: past,
      updatedAt: past,
    })
  );

  // Reject doc containing forbidden `id` field
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("conversations")
      .doc("conv_bad")
      .set({
        id: "conv_bad",
        userId: ALICE_UID,
        title: "Bad",
        lastMessagePreview: "",
        messageCount: 0,
        createdAt: past,
        updatedAt: past,
      })
  );

  // Create valid message
  const msgRef = convRef.collection("messages").doc("msg_1");
  await assertSucceeds(
    msgRef.set({
      userId: ALICE_UID,
      conversationId: "conv_1",
      role: "user",
      content: "Give me 3 sunset photography ideas",
      hasImage: false,
      createdAt: now,
    })
  );

  // Reject message update (immutable)
  await assertFails(msgRef.update({ content: "Edited" }));

  // Reject invalid role
  await assertFails(
    convRef.collection("messages").doc("msg_bad").set({
      userId: ALICE_UID,
      conversationId: "conv_1",
      role: "system",
      content: "Invalid",
      hasImage: false,
      createdAt: now,
    })
  );

  // Partial update conversation metadata
  await assertSucceeds(
    convRef.update({
      title: "Sunset Ideas",
      lastMessagePreview: "Give me 3 sunset photography ideas",
      messageCount: 1,
      updatedAt: now,
    })
  );

  // Reject createdAt mutation
  await assertFails(
    convRef.update({
      createdAt: now,
      updatedAt: now,
    })
  );

  // Cross-user access denied
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("conversations")
      .doc("conv_1")
      .get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("conversations")
      .doc("conv_1")
      .collection("messages")
      .get()
  );
});

test("Photo creations enforce bounds, aspect ratios, and immutable prompt", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const past = new Date(Date.now() - 5000);
  const now = new Date(Date.now() - 1000);

  const photoRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("photos")
    .doc("photo_1");

  await assertSucceeds(
    photoRef.set({
      userId: ALICE_UID,
      title: "Golden Prism",
      prompt: "A golden glass prism on black slate",
      style: "Cinematic",
      aspectRatio: "16:9",
      fileName: "photo_1.png",
      createdAt: past,
      updatedAt: past,
    })
  );

  // Valid partial title/fileName update
  await assertSucceeds(
    photoRef.update({
      title: "Golden Prism v2",
      fileName: "photo_1_v2.png",
      updatedAt: now,
    })
  );

  // Reject prompt mutation
  await assertFails(
    photoRef.update({
      prompt: "Altered prompt",
      updatedAt: now,
    })
  );

  // Reject invalid aspectRatio
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("photos")
      .doc("photo_bad_ratio")
      .set({
        userId: ALICE_UID,
        title: "Bad Ratio",
        prompt: "Test",
        style: "Photorealistic",
        aspectRatio: "21:9",
        fileName: "bad.png",
        createdAt: past,
        updatedAt: past,
      })
  );

  // Reject cross-user list and delete
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("photos").get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("photos")
      .doc("photo_1")
      .delete()
  );

  // Owner can delete
  await assertSucceeds(photoRef.delete());
});
