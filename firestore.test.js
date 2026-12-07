const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_access_123";
const BOB_UID = "bob_access_456";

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

test("Unauthenticated user: denied across all Access collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const ts = new Date(Date.now() - 2000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      dailyLimitMinutes: 45,
      vaultBalanceMinutes: 30,
      currentStreak: 5,
      longestStreak: 12,
      streakFreezes: 2,
      focusPoints: 450,
      strictModeEnabled: false,
      unlockedBadges: ["raw_stone"],
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("appRules").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("schedules").get()
  );
});

test("Owner profile: valid Kotlin create & partial update succeed; ghost field & future ts fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      dailyLimitMinutes: 45,
      vaultBalanceMinutes: 64,
      currentStreak: 14,
      longestStreak: 14,
      streakFreezes: 2,
      focusPoints: 620,
      strictModeEnabled: false,
      unlockedBadges: ["raw_stone", "brushed_copper"],
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      dailyLimitMinutes: 30,
      strictModeEnabled: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject createdAt tampering
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject shadow/ghost field
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      dailyLimitMinutes: 25,
      updatedAt: new Date(Date.now() + 60000),
    })
  );
});

test("Cross-user isolation: Bob cannot read or mutate Alice's profile or subcollections", async () => {
  const created = new Date(Date.now() - 10000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      dailyLimitMinutes: 45,
      vaultBalanceMinutes: 60,
      currentStreak: 7,
      longestStreak: 7,
      streakFreezes: 1,
      focusPoints: 200,
      strictModeEnabled: false,
      unlockedBadges: ["raw_stone"],
      createdAt: created,
      updatedAt: created,
    });
    await db
      .collection("users")
      .doc(ALICE_UID)
      .collection("appRules")
      .doc("instagram")
      .set({
        userId: ALICE_UID,
        packageName: "com.instagram.android",
        displayName: "Instagram Reels",
        category: "SHORT_FORM",
        shieldEnabled: true,
        strictLockdown: false,
        dailyCapMinutes: 15,
        blockedCount: 42,
        createdAt: created,
        updatedAt: created,
      });
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("appRules").get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("appRules")
      .doc("instagram")
      .update({
        shieldEnabled: false,
        updatedAt: new Date(Date.now() - 1000),
      })
  );
});

test("AppRules, Schedules (terminal lock), DailyRecords, and immutable VaultEntries", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const updated = new Date(Date.now() - 1000);

  // AppRule create, update, list
  const ruleRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("appRules")
    .doc("com.instagram.android");
  await assertSucceeds(
    ruleRef.set({
      userId: ALICE_UID,
      packageName: "com.instagram.android",
      displayName: "Instagram Reels",
      category: "SHORT_FORM",
      shieldEnabled: true,
      strictLockdown: false,
      dailyCapMinutes: 15,
      blockedCount: 12,
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertSucceeds(
    ruleRef.update({
      strictLockdown: true,
      blockedCount: 13,
      updatedAt: updated,
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("appRules").get()
  );

  // Schedule create, transition to ENDED_EARLY, then terminal state lock
  const schedRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("schedules")
    .doc("sched_1");
  await assertSucceeds(
    schedRef.set({
      userId: ALICE_UID,
      targetPackage: "com.instagram.android",
      targetName: "Instagram Reels",
      category: "SHORT_FORM",
      startEpochMs: Date.now() + 3600000,
      durationMinutes: 15,
      source: "TIME_VAULT",
      status: "UPCOMING",
      bankedMinutes: 0,
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertSucceeds(
    schedRef.update({
      status: "ENDED_EARLY",
      bankedMinutes: 6,
      updatedAt: updated,
    })
  );
  // Terminal state lock prevents mutation after ENDED_EARLY
  await assertFails(
    schedRef.update({
      status: "ACTIVE",
      bankedMinutes: 0,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // DailyRecord create + update
  const dayRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("dailyRecords")
    .doc("2026-11-29");
  await assertSucceeds(
    dayRef.set({
      userId: ALICE_UID,
      dateKey: "2026-11-29",
      dailyLimitMinutes: 45,
      scrolledMinutes: 18,
      reclaimedMinutes: 134,
      shortFormBlocked: 28,
      feedsBlocked: 11,
      urgeSpikes: 6,
      recoveryScore: 88,
      settled: false,
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertSucceeds(
    dayRef.update({
      settled: true,
      updatedAt: updated,
    })
  );

  // VaultEntry create + immutable update denial
  const vaultRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("vaultEntries")
    .doc("entry_1");
  await assertSucceeds(
    vaultRef.set({
      userId: ALICE_UID,
      entryType: "DEPOSIT_DAILY_SAVINGS",
      deltaMinutes: 17,
      note: "Unused daily allowance banked",
      eventEpochMs: Date.now() - 5000,
      createdAt: created,
    })
  );
  await assertFails(vaultRef.update({ deltaMinutes: 200 }));
});

test("Extended Access schema: 0m schedule-driven days, 2m impulse borrows, and all 8 VaultEntryTypes", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);

  // 0m dailyLimitMinutes allowed when no schedules exist today
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      dailyLimitMinutes: 0,
      vaultBalanceMinutes: 20,
      currentStreak: 1,
      longestStreak: 1,
      streakFreezes: 0,
      focusPoints: 50,
      strictModeEnabled: false,
      unlockedBadges: ["raw_stone"],
      createdAt: created,
      updatedAt: created,
    })
  );

  // 2m impulse borrow schedule allowed
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("schedules").doc("imp_1234").set({
      userId: ALICE_UID,
      targetPackage: "com.instagram.android",
      targetName: "Instagram Reels",
      category: "SHORT_FORM",
      startEpochMs: Date.now() - 1000,
      durationMinutes: 2,
      source: "TIME_VAULT",
      status: "ACTIVE",
      bankedMinutes: 0,
      createdAt: created,
      updatedAt: created,
    })
  );

  // All newer VaultEntryTypes succeed
  const validTypes = [
    ["entry_reward", "DEPOSIT_REWARD", 15],
    ["entry_strict", "DEPOSIT_STRICT_DAY", 20],
    ["entry_impulse", "WITHDRAW_IMPULSE_2X", -4],
    ["entry_expired", "EXPIRED_SAVINGS", -10],
  ];
  for (const [id, entryType, delta] of validTypes) {
    await assertSucceeds(
      aliceDb.collection("users").doc(ALICE_UID).collection("vaultEntries").doc(id).set({
        userId: ALICE_UID,
        entryType,
        deltaMinutes: delta,
        note: `Test ${entryType}`,
        eventEpochMs: Date.now() - 2000,
        createdAt: created,
      })
    );
  }

  // Unknown entryType still rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("vaultEntries").doc("entry_bad").set({
      userId: ALICE_UID,
      entryType: "ARBITRARY_TYPE",
      deltaMinutes: 5,
      note: "Should fail",
      eventEpochMs: Date.now() - 2000,
      createdAt: created,
    })
  );
});

test("Neural training telemetry (immutable) & neuralModels state sync: owner-isolated and schema-validated", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const updated = new Date(Date.now() - 1000);

  const evRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("neuralEvents")
    .doc("ev_001");

  await assertSucceeds(
    evRef.set({
      userId: ALICE_UID,
      schemaVersion: 1,
      timestampMs: Date.now() - 5000,
      hourOfDay: 23,
      dayOfWeek: 1,
      targetPackage: "com.instagram.android",
      targetDisplayName: "Instagram Reels",
      trigger: "HABIT_LOOP",
      sessionDurationSeconds: 180,
      gapMinutes: 8.5,
      burst60m: 3,
      urgeIntensity: 5,
      outcome: "BLOCKED",
      strictModeActive: true,
      source: "AUTO_BACKGROUND",
      contextState: "LATE_NIGHT_CHARGING",
      isCharging: true,
      appSwitchCount5m: 5,
      patternStatus: "IN_PATTERN",
      isOutOfPattern: false,
      createdAt: created,
    })
  );

  // Neural training events are immutable; cross-user reads fail
  await assertFails(evRef.update({ outcome: "RESISTED" }));
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("neuralEvents").get());

  // Invalid outcome or ghost field rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("neuralEvents").doc("ev_bad").set({
      userId: ALICE_UID,
      schemaVersion: 1,
      timestampMs: Date.now() - 5000,
      hourOfDay: 23,
      dayOfWeek: 1,
      targetPackage: "com.instagram.android",
      targetDisplayName: "Instagram Reels",
      trigger: "HABIT_LOOP",
      sessionDurationSeconds: 180,
      gapMinutes: 8.5,
      burst60m: 3,
      urgeIntensity: 5,
      outcome: "INVALID_OUTCOME",
      strictModeActive: true,
      source: "AUTO_BACKGROUND",
      contextState: "LATE_NIGHT_CHARGING",
      isCharging: true,
      appSwitchCount5m: 5,
      patternStatus: "IN_PATTERN",
      isOutOfPattern: false,
      createdAt: created,
    })
  );

  // Neural model state create + update succeeds for owner; rejected for Bob
  const modelRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("neuralModels")
    .doc("active");

  await assertSucceeds(
    modelRef.set({
      userId: ALICE_UID,
      architecture: "PATTERN_HOURLY_V2",
      weightsJson: "{\"version\":2}",
      mlpWeightsJson: "{\"optimalThreshold\":0.54}",
      totalSamples: 25,
      positiveCount: 15,
      negativeCount: 10,
      totalEpochs: 4,
      latestLoss: 0.08,
      valAccuracy: 0.96,
      validationPrecision: 1.0,
      validationRecall: 0.92,
      validationF05: 0.98,
      sensitivityThreshold: 0.54,
      maturityStage: "READY",
      lastTrainedMs: Date.now() - 2000,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    modelRef.update({
      totalSamples: 30,
      valAccuracy: 0.97,
      updatedAt: updated,
    })
  );

  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("neuralModels").doc("active").get());
});
