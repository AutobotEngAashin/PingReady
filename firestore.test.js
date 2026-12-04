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

test("Unauthenticated user: cannot read or write settings, contacts, or reminders", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("contacts").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("reminders").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("contacts").doc("c1").set({
      userId: ALICE_UID,
      fullName: "Dr. Verma",
      phoneNumber: "919876543210",
      relationshipRole: "Senior Faculty",
      autoBirthdayWish: false,
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Authenticated owner: user settings create and update succeed; cross-user fails", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      defaultCountryCode: "91",
      morningHour: 9,
      morningMinute: 0,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      defaultCountryCode: "1",
      morningHour: 8,
      morningMinute: 30,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Cross-user access denied
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      defaultCountryCode: "44",
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Authenticated owner: contacts CRUD and validation parity", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 5000);

  // Valid create with optional birthday fields omitted (matching Kotlin .filterValues { it != null })
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("contacts").doc("c1").set({
      userId: ALICE_UID,
      fullName: "Dr. Verma",
      phoneNumber: "919876543210",
      relationshipRole: "Senior Faculty",
      autoBirthdayWish: false,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Valid partial update adding birthday
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("contacts").doc("c1").update({
      birthdayMonth: 12,
      birthdayDay: 15,
      autoBirthdayWish: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // List subcollection succeeds for owner, fails for other user
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("contacts").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("contacts").get()
  );

  // Reject ghost `id` field and invalid role
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("contacts").doc("c2").set({
      id: "c2",
      userId: ALICE_UID,
      fullName: "Ghost",
      phoneNumber: "919876543210",
      relationshipRole: "Friend",
      autoBirthdayWish: false,
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("contacts").doc("c3").set({
      userId: ALICE_UID,
      fullName: "Bad Role",
      phoneNumber: "919876543210",
      relationshipRole: "CEO",
      autoBirthdayWish: false,
      createdAt: now,
      updatedAt: now,
    })
  );
});

test("Authenticated owner: reminders lifecycle (create, snooze, edit, complete, terminal lock)", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const scheduled = Date.now() + 3600000;

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("reminders").doc("r1").set({
      userId: ALICE_UID,
      contactId: "c1",
      recipientName: "Dr. Verma",
      recipientPhone: "919876543210",
      relationshipRole: "Senior Faculty",
      category: "Work Reminder",
      draftMessage: "Good morning Dr. Verma, following up on the recommendation letter.",
      originalInput: "Remind Dr. Verma about the recommendation letter tomorrow at 9 AM",
      scheduledAtMillis: scheduled,
      status: "SCHEDULED",
      recurringAnnual: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Snooze
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("reminders").doc("r1").update({
      scheduledAtMillis: scheduled + 900000,
      status: "SCHEDULED",
      updatedAt: new Date(Date.now() - 2000),
    })
  );

  // Mark as Sent (Task Done)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("reminders").doc("r1").update({
      draftMessage: "Updated draft before send.",
      status: "COMPLETED",
      sentAtMillis: Date.now() - 1000,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Terminal state locking: cannot modify after COMPLETED
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("reminders").doc("r1").update({
      status: "SCHEDULED",
      scheduledAtMillis: scheduled + 1800000,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Future timestamp rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("reminders").doc("r2").set({
      userId: ALICE_UID,
      recipientName: "Rahul",
      recipientPhone: "",
      relationshipRole: "Friend",
      category: "Birthday",
      draftMessage: "Happy Birthday Rahul!",
      scheduledAtMillis: scheduled,
      status: "SCHEDULED",
      recurringAnnual: true,
      createdAt: new Date(Date.now() + 60000),
      updatedAt: created,
    })
  );

  // Cross-user delete rejected
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("reminders").doc("r1").delete()
  );
});

test("Authenticated owner: WhatsApp Group contacts and reminders succeed; invalid targetType fails", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = new Date(Date.now() - 5000);
  const scheduled = Date.now() + 3600000;

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("contacts").doc("g1").set({
      userId: ALICE_UID,
      fullName: "Research Lab Group",
      phoneNumber: "",
      relationshipRole: "WhatsApp Group",
      targetType: "GROUP",
      autoBirthdayWish: false,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("reminders").doc("gr1").set({
      userId: ALICE_UID,
      contactId: "g1",
      recipientName: "Research Lab Group",
      recipientPhone: "",
      targetType: "GROUP",
      relationshipRole: "WhatsApp Group",
      category: "Work Reminder",
      draftMessage: "Hi everyone, quick reminder for tomorrow's 10 AM lab sync!",
      scheduledAtMillis: scheduled,
      status: "SCHEDULED",
      recurringAnnual: false,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("reminders").doc("gr2").set({
      userId: ALICE_UID,
      recipientName: "Invalid",
      recipientPhone: "",
      targetType: "CHANNEL",
      relationshipRole: "WhatsApp Group",
      category: "Work Reminder",
      draftMessage: "Hello",
      scheduledAtMillis: scheduled,
      status: "SCHEDULED",
      recurringAnnual: false,
      createdAt: now,
      updatedAt: now,
    })
  );
});
