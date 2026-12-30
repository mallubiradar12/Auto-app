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
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  if (testEnv) await testEnv.clearFirestore();
});

function validProfilePayload(uid, now) {
  return {
    userId: uid,
    displayName: "Alice",
    assistantName: "Momo",
    language: "en",
    themeId: "sunrise_light",
    momoGender: "boy",
    momoStyle: "3d",
    activityLevel: "normal",
    speechBubbles: true,
    funLines: true,
    showIdeas: true,
    soundsEnabled: true,
    onboardingCompleted: false,
    askBeforeSend: true,
    undoSendEnabled: true,
    streakDays: 1,
    lastStreakDate: "2026-12-29",
    monthlyPoolLimit: 100000,
    monthlyPoolUsed: 0,
    planName: "Free",
    referralCode: "ALICE234",
    createdAt: now,
    updatedAt: now,
  };
}

test("Unauthenticated users cannot read or write user data", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("chats").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set(validProfilePayload(ALICE_UID, new Date(Date.now() - 1000)))
  );
});

test("Owner can create and partially update profile; cross-user and extra keys denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const past = new Date(Date.now() - 5000);

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).set(validProfilePayload(ALICE_UID, past)));
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      assistantName: "Saarthi",
      themeId: "ember_dark",
      onboardingCompleted: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject cross-user read and write
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).update({ assistantName: "Hijack", updatedAt: past }));

  // Reject ghost field / privilege escalation
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      planName: "Max",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject immutable createdAt tamper
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      assistantName: "Future",
      updatedAt: new Date(Date.now() + 60000),
    })
  );
});

test("Chats and messages enforce owner isolation and Kotlin-aligned payloads", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const past = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("chats").doc("chat_1").set({
      title: "Morning alarm",
      pinned: false,
      lastMessagePreview: "Set an alarm for 7 am",
      messageCount: 1,
      createdAt: past,
      updatedAt: past,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("chats").doc("chat_1").collection("messages").doc("msg_1").set({
      role: "user",
      content: "Set an alarm for 7 am tomorrow",
      status: "done",
      createdAt: past,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("chats").doc("chat_1").collection("messages").doc("msg_2").set({
      role: "assistant",
      content: "Alarm set for 7:00 AM tomorrow.",
      status: "done",
      stepsSummary: "Done in 1 step",
      stepItems: ["Called set_alarm for 07:00"],
      actionHint: "open_clock",
      questionOptions: [],
      createdAt: past,
    })
  );

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("chats").get());
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("chats").doc("chat_1").collection("messages").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("chats").get());
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("chats").doc("chat_2").set({
      id: "chat_2", // @DocumentId must never be written as field
      title: "Invalid",
      pinned: false,
      lastMessagePreview: "",
      messageCount: 0,
      createdAt: past,
      updatedAt: past,
    })
  );
});

test("Tasks, automations, learned tasks, memories, mini apps, and files validate schema and ownership", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const past = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("tasks").doc("task_1").set({
      instruction: "Morning news briefing",
      scheduleLabel: "Every day at 8:00 AM",
      repeatRule: "daily",
      triggerAtMillis: Date.now() + 86400000,
      status: "scheduled",
      runCount: 0,
      createdAt: past,
      updatedAt: past,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("automations").doc("rule_1").set({
      name: "Work ping",
      appFilter: "WhatsApp",
      keywordFilter: "urgent",
      daysRule: "weekdays",
      actionInstruction: "Notify me immediately",
      frequency: "hourly",
      active: true,
      runCount: 0,
      createdAt: past,
      updatedAt: past,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("learned_tasks").doc("lt_1").set({
      name: "Play old Hindi songs",
      appName: "YouTube",
      steps: ["open_app: YouTube", "tap: Search", "input_text: old Hindi songs"],
      mastery: "learning",
      useCount: 1,
      createdAt: past,
      updatedAt: past,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("memories").doc("mem_1").set({
      category: "rule",
      keyLabel: "Language",
      valueText: "Reply in friendly Hinglish unless asked otherwise.",
      createdAt: past,
      updatedAt: past,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("mini_apps").doc("app_1").set({
      title: "Tip Calculator",
      description: "Split bills quickly offline",
      htmlContent: "<!doctype html><html><body><h1>Tip Calc</h1></body></html>",
      createdAt: past,
      updatedAt: past,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("files").doc("file_1").set({
      name: "tip_calculator.html",
      category: "mini_app",
      source: "made",
      mimeType: "text/html",
      sizeBytes: 1200,
      createdAt: past,
    })
  );

  // Oversized learned task (>15 steps) rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("learned_tasks").doc("lt_bad").set({
      name: "Too long",
      appName: "Demo",
      steps: Array.from({ length: 16 }, (_, i) => `step_${i}`),
      mastery: "learning",
      useCount: 0,
      createdAt: past,
      updatedAt: past,
    })
  );
});
