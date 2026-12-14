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

function validReceiptPayload(ts = new Date(Date.now() - 2000)) {
  return {
    originalFilename: "temple_receipt_01.jpg",
    localFilePath: "/files/receipts/temple_receipt_01.jpg",
    fileHash: "abc123def456",
    mimeType: "image/jpeg",
    uploadDateMillis: 1744500000000,
    processingStatus: "processed",
    batchId: "batch_001",
    batchOrder: 1,
    categoryId: "cat_temple",
    categoryName: "Temple",
    entityGroupId: "ent_01",
    entityName: "Sri Subrahmanya Swamy Temple",
    entityMissing: false,
    financialYear: "FY 2026/27",
    extractedAmount: 501.0,
    extractedDateMillis: 1744500000000,
    extractedMerchant: "Sri Subrahmanya Swamy Temple",
    extractedDonor: "Ramesh Rao",
    extractedReceiptNumber: "REC-101",
    extractedPaymentMethod: "Cash",
    ocrEngine: "firebase-ai-gemini",
    extractionStatus: "success",
    rawText: "ಶ್ರೀ ಸುಬ್ರಹ್ಮಣ್ಯ ಸ್ವಾಮಿ ದೇವಸ್ಥಾನ ₹501",
    fields: [
      {
        section: "merchant_information",
        key: "temple_name",
        label: "Temple Name",
        value: "Sri Subrahmanya Swamy Temple",
        confidence: 0.96,
      },
    ],
    items: [
      {
        name: "Archana Seva",
        quantity: 1,
        unitPrice: 501.0,
        totalPrice: 501.0,
      },
    ],
    warnings: [],
    createdAt: ts,
    updatedAt: ts,
  };
}

function validCategoryPayload(ts = new Date(Date.now() - 2000)) {
  return {
    name: "Temple",
    description: "Temple seva and donation receipts",
    color: "#C0A24A",
    fields: [
      {
        fieldKey: "temple_name",
        fieldLabel: "Temple Name",
        fieldType: "text",
        requiredFlag: true,
        ocrEnabled: true,
        editableFlag: true,
        displayOrder: 1,
      },
    ],
    createdAt: ts,
    updatedAt: ts,
  };
}

function validTransactionPayload(ts = new Date(Date.now() - 2000)) {
  return {
    receiptId: "rec_1",
    categoryId: "cat_temple",
    categoryName: "Temple",
    payerName: "Ramesh Rao",
    transactionIdRef: "TXN-991",
    amount: 501.0,
    transactionDateMillis: 1744500000000,
    financialYear: "FY 2026/27",
    paymentMethod: "UPI",
    referenceNumber: "REC-101",
    duplicateFlag: false,
    createdAt: ts,
    updatedAt: ts,
  };
}

test("Unauthenticated user: denied across all ReceiptIQ collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("receipts")
      .doc("rec_1")
      .set(validReceiptPayload())
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("receipts").get()
  );
  await assertFails(unauthDb.collection("other").doc("x").get());
});

test("Authenticated owner: profile CRUD, immutable createdAt, and timestamp bounds", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const profileRef = aliceDb.collection("users").doc(ALICE_UID);

  await assertSucceeds(
    profileRef.set({
      displayName: "Alice",
      email: "alice@example.com",
      geminiOcrEnabled: true,
      preferredLanguage: "eng+kan",
      ocrConcurrency: 3,
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertSucceeds(profileRef.get());
  await assertSucceeds(
    profileRef.update({
      preferredLanguage: "kan",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject mutating createdAt
  await assertFails(
    profileRef.update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject future updatedAt
  await assertFails(
    profileRef.update({
      updatedAt: new Date(Date.now() + 60000),
    })
  );
});

test("Cross-user isolation: Bob cannot read, list, update, or delete Alice data", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("categories")
      .doc("cat_temple")
      .set(validCategoryPayload())
  );
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("receipts")
      .doc("rec_1")
      .set(validReceiptPayload())
  );
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("transactions")
      .doc("tx_1")
      .set(validTransactionPayload())
  );

  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("categories")
      .doc("cat_temple")
      .get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("receipts").get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("receipts")
      .doc("rec_1")
      .update({ entityName: "Hijacked" })
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("transactions")
      .doc("tx_1")
      .delete()
  );
});

test("Authenticated owner: valid CRUD & queries on categories, entityGroups, receipts, transactions", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const ts = new Date(Date.now() - 5000);

  const catRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("categories")
    .doc("cat_temple");
  await assertSucceeds(catRef.set(validCategoryPayload(ts)));
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("categories").get()
  );

  const entRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("entityGroups")
    .doc("ent_01");
  await assertSucceeds(
    entRef.set({
      categoryId: "cat_temple",
      name: "Sri Subrahmanya Swamy Temple",
      normalizedName: "sri subrahmanya swamy temple",
      address: "Kukke, Karnataka 574238",
      missingFlag: false,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("entityGroups").get()
  );

  const recRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("receipts")
    .doc("rec_1");
  await assertSucceeds(recRef.set(validReceiptPayload(ts)));
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("receipts")
      .orderBy("uploadDateMillis", "desc")
      .get()
  );
  await assertSucceeds(
    recRef.update({
      extractedAmount: 1001.0,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertSucceeds(recRef.delete());

  const txRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("transactions")
    .doc("tx_1");
  await assertSucceeds(txRef.set(validTransactionPayload(ts)));
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("transactions")
      .orderBy("transactionDateMillis", "desc")
      .get()
  );
  await assertSucceeds(txRef.delete());
});

test("Validation rejects unknown keys, @DocumentId id injection, invalid status, and negative amounts", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const base = validReceiptPayload();

  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("receipts")
      .doc("rec_bad_id")
      .set({ ...base, id: "rec_bad_id" })
  );

  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("receipts")
      .doc("rec_bad_status")
      .set({ ...base, processingStatus: "hacked" })
  );

  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("receipts")
      .doc("rec_bad_amount")
      .set({ ...base, extractedAmount: -10.0 })
  );
});
