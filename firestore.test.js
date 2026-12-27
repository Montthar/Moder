const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_creator_123";
const BOB_UID = "bob_creator_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validProfile(uid) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    channelName: "قناة التقنية",
    niche: "الذكاء الاصطناعي والتقنية",
    defaultStyle: "SHORTS",
    targetAudience: "الشباب العربي المهتم بالتقنية",
    publishingTone: "حماسي ومختصر",
    autopilotEnabled: true,
    videosPerWeek: 4,
    preferredPublishHour: 19,
    preferredDays: ["السبت", "الاثنين", "الأربعاء"],
    youtubeLinked: false,
    createdAt: now,
    updatedAt: now,
  };
}

function validProject(uid) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    topic: "أفضل 3 أدوات ذكاء اصطناعي مجانية",
    title: "3 أدوات ذكاء اصطناعي ستغير يومك بالكامل",
    altTitles: ["أدوات ذكاء اصطناعي لا يعرفها الجميع"],
    hook: "تخيل توفر ساعتين كل يوم باستخدام هذه الأدوات...",
    script: "المقدمة: أهلاً بكم...",
    description: "في هذا الفيديو نستعرض أفضل الأدوات...",
    tags: ["ذكاء_اصطناعي", "تقنية", "يوتيوب"],
    scenes: ["لقطة افتتاحية سريعة", "عرض الأداة الأولى"],
    thumbnailText: "وفر ساعتين يومياً!",
    thumbnailPrompt: "Minimalist glowing tech workspace in dark red and gold",
    videoFormat: "SHORTS",
    durationLabel: "60 ثانية",
    status: "DRAFT",
    createdAt: now,
    updatedAt: now,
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

test("Unauthenticated users cannot read or write any channel data", async () => {
  const db = testEnv.unauthenticatedContext().firestore();
  await assertFails(db.doc(`users/${ALICE_UID}`).get());
  await assertFails(db.doc(`users/${ALICE_UID}`).set(validProfile(ALICE_UID)));
  await assertFails(db.collection(`users/${ALICE_UID}/videoProjects`).get());
  await assertFails(
    db.doc(`users/${ALICE_UID}/videoProjects/vid_1`).set(validProject(ALICE_UID))
  );
});

test("Owner can create and partially update ChannelProfile; immutable fields and extra keys fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const profileRef = aliceDb.doc(`users/${ALICE_UID}`);
  await assertSucceeds(profileRef.set(validProfile(ALICE_UID)));

  await assertSucceeds(
    profileRef.update({
      channelName: "قناة المستقبل",
      autopilotEnabled: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Immutable createdAt mutation rejected
  await assertFails(
    profileRef.update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Shadow extra field rejected
  await assertFails(
    aliceDb.doc(`users/${BOB_UID}`).set({
      ...validProfile(BOB_UID),
      isAdmin: true,
    })
  );

  // Future timestamp rejected
  await assertFails(
    profileRef.update({
      channelName: "قناة مستقبلية",
      updatedAt: new Date(Date.now() + 60000),
    })
  );
});

test("Owner can CRUD VideoProject and list subcollection; cross-user access denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/videoProjects/proj_1`).set(validProject(ALICE_UID))
  );

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/videoProjects/proj_1`).update({
      status: "SCHEDULED",
      scheduledAtMillis: Date.now() + 86400000,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/videoProjects`).get());

  // Cross-user read & write denied
  await assertFails(bobDb.doc(`users/${ALICE_UID}/videoProjects/proj_1`).get());
  await assertFails(bobDb.collection(`users/${ALICE_UID}/videoProjects`).get());
  await assertFails(
    bobDb.doc(`users/${ALICE_UID}/videoProjects/proj_1`).update({
      title: "Hijacked",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject @DocumentId `id` field in payload
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/videoProjects/proj_2`).set({
      id: "proj_2",
      ...validProject(ALICE_UID),
    })
  );

  // Reject invalid status enum
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/videoProjects/proj_1`).update({
      status: "DELETED",
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Owner can create and read immutable ActivityLogs; updates denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const logRef = aliceDb.doc(`users/${ALICE_UID}/activityLogs/log_1`);

  await assertSucceeds(
    logRef.set({
      userId: ALICE_UID,
      action: "تم توليد فيديو",
      detail: "أفضل أدوات الذكاء الاصطناعي",
      category: "AI_CREATE",
      createdAt: new Date(Date.now() - 1000),
    })
  );

  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/activityLogs`).get());

  // Activity logs are append-only / immutable
  await assertFails(logRef.update({ action: "Tampered" }));
});
