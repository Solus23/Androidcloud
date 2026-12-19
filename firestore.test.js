const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_nexus_01";
const BOB_UID = "bob_nexus_02";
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

function nowPast() {
  return new Date(Date.now() - 1000);
}

test("Unauthenticated user denied on all collections", async () => {
  const db = testEnv.unauthenticatedContext().firestore();
  await assertFails(db.collection(`users/${ALICE_UID}/devices`).get());
  await assertFails(db.collection(`users/${ALICE_UID}/sessions`).get());
  await assertFails(db.collection(`users/${ALICE_UID}/apks`).get());
  await assertFails(db.collection(`users/${ALICE_UID}/reports`).get());
  await assertFails(
    db.collection(`users/${ALICE_UID}/devices`).doc("dev-1").set({
      userId: ALICE_UID,
      deviceId: "dev-1",
      deviceName: "Galaxy A14 5G",
      model: "SM-A146B",
      androidVersion: "15",
      sdkInt: 35,
      createdAt: nowPast(),
      updatedAt: nowPast(),
    })
  );
});

test("Owner can register and update device heartbeat; cross-user denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/devices`).doc("nexus-dev-01").set({
      userId: ALICE_UID,
      deviceId: "nexus-dev-01",
      deviceName: "Galaxy A14 5G",
      model: "SM-A146B",
      androidVersion: "15",
      sdkInt: 35,
      supportedAbis: ["arm64-v8a"],
      batteryPercent: 84,
      charging: false,
      ramAvailableMb: 1850,
      networkTransport: "Wi-Fi",
      accessibilityEnabled: true,
      canInstallPackages: true,
      mediaProjectionActive: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/devices`).doc("nexus-dev-01").update({
      batteryPercent: 83,
      charging: true,
      updatedAt: nowPast(),
    })
  );

  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/devices`).get());
  await assertFails(bobDb.collection(`users/${ALICE_UID}/devices`).doc("nexus-dev-01").get());
  await assertFails(bobDb.collection(`users/${ALICE_UID}/devices`).get());

  // Reject ghost field shadow update
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/devices`).doc("nexus-dev-01").update({
      isAdmin: true,
      updatedAt: nowPast(),
    })
  );
});

test("Session lifecycle enforces terminal state locking and rejects invalid states", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/sessions`).doc("sess-1").set({
      userId: ALICE_UID,
      sessionId: "sess-1",
      agentProvider: "GEMINI",
      packageName: "com.demo.app",
      state: "PENDING_APPROVAL",
      maxDurationSec: 300,
      maxActionCount: 40,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/sessions`).doc("sess-1").update({
      state: "APPROVED",
      approvalNote: "Looks safe",
      updatedAt: nowPast(),
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/sessions`).doc("sess-1").update({
      state: "COMPLETED",
      updatedAt: nowPast(),
    })
  );

  // Terminal state lock: cannot reopen COMPLETED session
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/sessions`).doc("sess-1").update({
      state: "RUNNING",
      updatedAt: nowPast(),
    })
  );

  // Reject future timestamp spoofing
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/sessions`).doc("sess-future").set({
      userId: ALICE_UID,
      sessionId: "sess-future",
      agentProvider: "LOCAL",
      packageName: "com.demo.app",
      state: "PENDING_APPROVAL",
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );
});

test("APKs preserve immutable SHA-256 and Reports are strictly immutable after creation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/apks`).doc("apk-1").set({
      userId: ALICE_UID,
      apkId: "apk-1",
      displayName: "sample.apk",
      packageName: "com.demo.app",
      versionName: "1.0",
      versionCode: 1,
      sizeBytes: 1200456,
      sha256: "abcdef0123456789",
      hashVerified: true,
      abiCompatible: true,
      source: "LOCAL_SAF",
      installState: "NOT_INSTALLED",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Allowed install state update
  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/apks`).doc("apk-1").update({
      installState: "INSTALLED",
      updatedAt: nowPast(),
    })
  );

  // Forbidden SHA-256 tampering
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/apks`).doc("apk-1").update({
      sha256: "tampered_hash",
      updatedAt: nowPast(),
    })
  );

  // Reports create allowed, update forbidden
  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/reports`).doc("rep-1").set({
      userId: ALICE_UID,
      reportId: "rep-1",
      sessionId: "sess-1",
      packageName: "com.demo.app",
      status: "completed",
      totalSteps: 5,
      passedSteps: 4,
      failedSteps: 0,
      skippedSteps: 1,
      screenshotCount: 2,
      reportJson: "{\"report_version\":\"1.0\"}",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/reports`).doc("rep-1").update({
      passedSteps: 5,
      updatedAt: nowPast(),
    })
  );
});
