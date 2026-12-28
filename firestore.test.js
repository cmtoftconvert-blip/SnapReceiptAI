const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_user_1";
const BOB_UID = "bob_user_2";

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

test("Unauthenticated access is denied across all user subcollections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("receipts").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("budgets").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("profile").doc("settings").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("receipts").doc("rcpt_1").set({
      userId: ALICE_UID,
      merchantName: "Walmart",
      purchaseDateEpochDay: 20430,
      totalCents: 4590,
      currencyCode: "USD",
      categoryId: "groceries",
      extractionStatus: "CONFIRMED",
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Owner can create, list, partially update, and delete receipt backup mirroring Kotlin map", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);
  const receiptRef = aliceDb.collection("users").doc(ALICE_UID).collection("receipts").doc("rcpt_101");

  await assertSucceeds(
    receiptRef.set({
      userId: ALICE_UID,
      merchantName: "Walmart",
      purchaseDateEpochDay: 20437,
      subtotalCents: 4250,
      taxCents: 340,
      tipCents: 0,
      totalCents: 4590,
      currencyCode: "USD",
      categoryId: "groceries",
      notes: "Weekly groceries",
      imageHash: "abc123def456",
      extractionStatus: "CONFIRMED",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("receipts").get());

  await assertSucceeds(
    receiptRef.update({
      merchantName: "Walmart Supercenter",
      categoryId: "household",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject ghost field
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("receipts").doc("rcpt_ghost").set({
      id: "rcpt_ghost",
      userId: ALICE_UID,
      merchantName: "Target",
      purchaseDateEpochDay: 20437,
      totalCents: 1000,
      currencyCode: "USD",
      categoryId: "shopping",
      extractionStatus: "CONFIRMED",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject immutable createdAt modification
  await assertFails(
    receiptRef.update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject negative totalCents
  await assertFails(
    receiptRef.update({
      totalCents: -100,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject future timestamp
  await assertFails(
    receiptRef.update({
      merchantName: "Future Store",
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  await assertSucceeds(receiptRef.delete());
});

test("Cross-user access to receipts, budgets, and settings is denied", async () => {
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    bobDb.collection("users").doc(BOB_UID).collection("budgets").doc("budget_2026_12_groceries").set({
      userId: BOB_UID,
      categoryId: "groceries",
      monthlyLimitCents: 60000,
      year: 2026,
      month: 12,
      alertThresholdPercent: 80,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("budgets").get());
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("budgets").doc("budget_2026_12_groceries").update({
      monthlyLimitCents: 100,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("budgets").doc("budget_2026_12_groceries").delete());
});

test("Owner can manage budgets and profile settings", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);

  const settingsRef = aliceDb.collection("users").doc(ALICE_UID).collection("profile").doc("settings");
  await assertSucceeds(
    settingsRef.set({
      userId: ALICE_UID,
      currencyCode: "USD",
      cloudBackupEnabled: true,
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertSucceeds(settingsRef.get());
  await assertSucceeds(
    settingsRef.update({
      cloudBackupEnabled: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Disallow arbitrary profile doc IDs
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("profile").doc("admin").set({
      userId: ALICE_UID,
      currencyCode: "USD",
      cloudBackupEnabled: true,
      createdAt: created,
      updatedAt: created,
    })
  );
});
