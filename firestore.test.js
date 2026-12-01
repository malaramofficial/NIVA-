const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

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

test("Unauthenticated user cannot read or write any NIVA subcollections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/memories`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/tasks`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/messages`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/creator_ideas`).get());
  await assertFails(
    unauthDb.collection(`users/${ALICE_UID}/memories`).doc("mem_1").set({
      userId: ALICE_UID,
      text: "Unauthorized memory",
      category: "Personal note",
      createdAt: now,
      updatedAt: now,
    })
  );
});

test("Owner can list empty subcollections without PERMISSION_DENIED", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/memories`).get());
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/tasks`).get());
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/messages`).get());
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/creator_ideas`).get());
});

test("Authenticated user cannot read, list, or write another user's data", async () => {
  const now = new Date(Date.now() - 5000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection(`users/${BOB_UID}/tasks`).doc("bob_task_1").set({
      userId: BOB_UID,
      text: "Bob private task",
      completed: false,
      createdAt: now,
      updatedAt: now,
    });
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(aliceDb.collection(`users/${BOB_UID}/tasks`).get());
  await assertFails(aliceDb.collection(`users/${BOB_UID}/tasks`).doc("bob_task_1").get());
  await assertFails(
    aliceDb.collection(`users/${BOB_UID}/tasks`).doc("bob_task_1").update({
      completed: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(aliceDb.collection(`users/${BOB_UID}/tasks`).doc("bob_task_1").delete());
});

test("Memories: Kotlin-aligned create, update, delete, and shadow/id rejection", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/memories`).doc("mem_1").set({
      userId: ALICE_UID,
      text: "मैं NIVA बना रहा हूँ",
      category: "Personal note",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/memories`).doc("mem_1").update({
      text: "मैं NIVA Android ऐप बना रहा हूँ",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject ghost field on create
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/memories`).doc("mem_ghost").set({
      userId: ALICE_UID,
      text: "Valid text",
      category: "Idea",
      isVerified: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject @DocumentId 'id' inside payload
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/memories`).doc("mem_with_id").set({
      id: "mem_with_id",
      userId: ALICE_UID,
      text: "Should fail",
      category: "Idea",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/memories`).doc("mem_future").set({
      userId: ALICE_UID,
      text: "Future note",
      category: "Idea",
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Reject immutable createdAt modification
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/memories`).doc("mem_1").update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/memories`).doc("mem_1").delete());
});

test("Tasks: Kotlin-aligned create (with and without reminder), toggle completed, and validation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/tasks`).doc("task_1").set({
      userId: ALICE_UID,
      text: "आज की योजना तैयार करें",
      completed: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/tasks`).doc("task_2").set({
      userId: ALICE_UID,
      text: "Record village vlog",
      completed: false,
      reminder: "Evening 5 PM",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/tasks`).doc("task_1").update({
      completed: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject blank text
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/tasks`).doc("task_bad").set({
      userId: ALICE_UID,
      text: "",
      completed: false,
      createdAt: created,
      updatedAt: created,
    })
  );
});

test("Messages & Creator Ideas: Kotlin-aligned create and sender enum validation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/messages`).doc("msg_1").set({
      userId: ALICE_UID,
      sender: "user",
      text: "नमस्ते NIVA",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/messages`).doc("msg_2").set({
      userId: ALICE_UID,
      sender: "ai",
      text: "नमस्ते! मैं यहाँ हूँ।",
      note: "NIVA · Gemini AI",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject invalid sender enum
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/messages`).doc("msg_bad").set({
      userId: ALICE_UID,
      sender: "system",
      text: "Invalid role",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/creator_ideas`).doc("idea_1").set({
      userId: ALICE_UID,
      title: "गाँव की अनपेक्षित घटना",
      hook: "आज ऐसा हुआ कि यकीन नहीं हुआ…",
      script: "छोटा रियल शॉट और मजेदार अंत",
      caption: "#DailyVlog #VillageLife",
      createdAt: created,
      updatedAt: created,
    })
  );
});
