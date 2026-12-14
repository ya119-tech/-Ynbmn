const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_plan_uid";
const BOB_UID = "bob_plan_uid";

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

test("Unauthenticated user cannot read or write any Plan subcollection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("blocks").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("subjects").doc("sub_bio").set({
      userId: ALICE_UID,
      name: "زیست",
      colorHex: 1000,
      clientCreatedAtMillis: 1700000000000,
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Owner can create, update, list, and delete subjects, blocks, reviews, logs, and sync_meta", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);
  const updated = new Date(Date.now() - 1000);

  // Subject
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("subjects").doc("sub_bio").set({
      userId: ALICE_UID,
      name: "زیست‌شناسی",
      colorHex: 0xFF0F766E,
      clientCreatedAtMillis: 1700000000000,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Partial update subject
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("subjects").doc("sub_bio").update({
      name: "زیست‌شناسی دهم",
      updatedAt: updated,
    })
  );

  // StudyBlock (mirrors Kotlin StudyBlockCloud map without null keys or @DocumentId 'id')
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("blocks").doc("blk-101").set({
      userId: ALICE_UID,
      dateIso: "2026-12-14",
      sortOrder: 0,
      startMinuteOfDay: 480,
      durationMinutes: 60,
      endMinuteOfDay: 540,
      type: "STUDY",
      subjectId: "sub_bio",
      subjectName: "زیست‌شناسی",
      subjectColorHex: 0xFF0F766E,
      topicTitle: "گفتار اول فصل دوم",
      notes: "",
      status: "COMPLETED",
      reviewSession: false,
      qualityRating: 5,
      completionProgressPercent: 100,
      updatedAtMillis: 1700000001000,
      createdAt: created,
      updatedAt: created,
    })
  );

  // ReviewSchedule
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("reviews").doc("rev-101").set({
      userId: ALICE_UID,
      sourceBlockId: "blk-101",
      subjectId: "sub_bio",
      subjectName: "زیست‌شناسی",
      subjectColorHex: 0xFF0F766E,
      topicTitle: "گفتار اول فصل دوم",
      firstStudyDateIso: "2026-12-14",
      currentStage: 1,
      nextDueDateIso: "2026-12-15",
      stage1Status: "PENDING",
      stage2Status: "PENDING",
      stage3Status: "PENDING",
      stage4Status: "PENDING",
      stage5Status: "PENDING",
      historyLog: "مطالعه اولیه",
      clientCreatedAtMillis: 1700000001000,
      updatedAtMillis: 1700000001000,
      createdAt: created,
      updatedAt: created,
    })
  );

  // TopicLog
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("topic_logs").doc("log-101").set({
      userId: ALICE_UID,
      blockId: "blk-101",
      dateIso: "2026-12-14",
      subjectId: "sub_bio",
      subjectName: "زیست‌شناسی",
      subjectColorHex: 0xFF0F766E,
      topicTitle: "گفتار اول فصل دوم",
      durationMinutes: 60,
      reviewLog: false,
      qualityRating: 5,
      completionProgressPercent: 100,
      notes: "",
      studiedAtMillis: 1700000001000,
      createdAt: created,
      updatedAt: created,
    })
  );

  // SyncMeta
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("sync_meta").doc("settings").set({
      userId: ALICE_UID,
      studyDayStartMinute: 480,
      deviceLabel: "Pixel",
      blocksCount: 1,
      reviewsCount: 1,
      logsCount: 1,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Filtered/owner-scoped list queries succeed
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("blocks").get());
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("reviews").get());
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("topic_logs").get());
});

test("Cross-user access, ghost fields, future timestamps, and immutable field tampering fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("subjects").doc("sub_1").set({
      userId: ALICE_UID,
      name: "شیمی",
      colorHex: 12345,
      clientCreatedAtMillis: 1700000000000,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Cross-user read & write denied
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("subjects").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("subjects").doc("sub_1").get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("subjects").doc("sub_1").update({
      name: "Hijacked",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Ghost field rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("subjects").doc("sub_ghost").set({
      userId: ALICE_UID,
      name: "فیزیک",
      colorHex: 12345,
      clientCreatedAtMillis: 1700000000000,
      isAdmin: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Future timestamp rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("subjects").doc("sub_future").set({
      userId: ALICE_UID,
      name: "ریاضی",
      colorHex: 12345,
      clientCreatedAtMillis: 1700000000000,
      createdAt: new Date(Date.now() + 60000),
      updatedAt: created,
    })
  );

  // Immutable createdAt mutation rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("subjects").doc("sub_1").update({
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});
