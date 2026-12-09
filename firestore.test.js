const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");
const crypto = require("node:crypto");
const assert = require("node:assert/strict");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ADMIN_UID = "admin_uid_001";
const ADMIN_EMAIL = "kfkhoerul05@gmail.com";
const ALICE_UID = "alice_uid_123";
const BOB_UID = "bob_uid_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function tsPast(msAgo = 2000) {
  return new Date(Date.now() - msAgo);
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
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  if (testEnv) await testEnv.clearFirestore();
});

test("Unauthenticated users cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("system_settings").doc("config").get());
  await assertFails(unauthDb.collection("residents").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("payments").where("userId", "==", ALICE_UID).get());
  await assertFails(unauthDb.collection("announcements").where("published", "==", true).get());
  await assertFails(unauthDb.collection("monthly_summaries").doc("2026-11").get());
});

test("Residents: self-creation, PII isolation, self-update, and privilege escalation denial", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
  }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID, {
    email: "bob@example.com",
    email_verified: true,
  }).firestore();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: ADMIN_EMAIL,
    email_verified: true,
  }).firestore();
  const spoofAdminDb = testEnv.authenticatedContext("spoof_uid", {
    email: ADMIN_EMAIL,
    email_verified: false,
  }).firestore();

  const created = tsPast(5000);

  // Alice cannot self-assign admin or hidmatEnabled=true
  await assertFails(
    aliceDb.collection("residents").doc(ALICE_UID).set({
      userId: ALICE_UID,
      username: "alice",
      name: "Alice",
      house: "Blok CE-01",
      phone: "08123456789",
      email: "alice@example.com",
      role: "admin",
      roleLabel: "Admin",
      hidmatEnabled: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Alice valid member creation
  await assertSucceeds(
    aliceDb.collection("residents").doc(ALICE_UID).set({
      userId: ALICE_UID,
      username: "alice",
      name: "Alice",
      house: "Blok CE-01",
      phone: "08123456789",
      email: "alice@example.com",
      role: "member",
      roleLabel: "Warga / Member",
      hidmatEnabled: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Alice can read own profile and filtered query; cannot list all or read Bob
  await assertSucceeds(aliceDb.collection("residents").doc(ALICE_UID).get());
  await assertSucceeds(aliceDb.collection("residents").where("userId", "==", ALICE_UID).get());
  await assertFails(aliceDb.collection("residents").get());
  await assertFails(bobDb.collection("residents").doc(ALICE_UID).get());

  // Alice can update own house/phone/name/username, cannot escalate role or hidmatEnabled or add ghost field
  await assertSucceeds(
    aliceDb.collection("residents").doc(ALICE_UID).update({
      house: "Blok CE-05",
      phone: "081299998888",
      updatedAt: tsPast(1000),
    })
  );
  await assertFails(
    aliceDb.collection("residents").doc(ALICE_UID).update({
      role: "admin",
      updatedAt: tsPast(500),
    })
  );
  await assertFails(
    aliceDb.collection("residents").doc(ALICE_UID).update({
      hidmatEnabled: true,
      updatedAt: tsPast(500),
    })
  );
  await assertFails(
    aliceDb.collection("residents").doc(ALICE_UID).update({
      ghostField: "hack",
      updatedAt: tsPast(500),
    })
  );

  // Spoofed unverified admin email cannot list residents or toggle hidmat
  await assertFails(spoofAdminDb.collection("residents").get());
  await assertFails(
    spoofAdminDb.collection("residents").doc(ALICE_UID).update({
      hidmatEnabled: true,
      updatedAt: tsPast(500),
    })
  );

  // Verified Admin can list all residents and toggle hidmatEnabled
  await assertSucceeds(adminDb.collection("residents").get());
  await assertSucceeds(
    adminDb.collection("residents").doc(ALICE_UID).update({
      hidmatEnabled: true,
      updatedAt: tsPast(500),
    })
  );
});

test("Payments: member pending submission, isolation, and admin verification", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
  }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID, {
    email: "bob@example.com",
    email_verified: true,
  }).firestore();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: ADMIN_EMAIL,
    email_verified: true,
  }).firestore();

  const created = tsPast(5000);

  // Seed Alice resident record
  await assertSucceeds(
    aliceDb.collection("residents").doc(ALICE_UID).set({
      userId: ALICE_UID,
      username: "alice",
      name: "Alice",
      house: "Blok CE-01",
      phone: "081234",
      email: "alice@example.com",
      role: "member",
      roleLabel: "Warga / Member",
      hidmatEnabled: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  const payId = `${ALICE_UID}_2026-11_iuran`;

  // Member cannot self-approve as paid
  await assertFails(
    aliceDb.collection("payments").doc(payId).set({
      userId: ALICE_UID,
      month: "2026-11",
      type: "iuran",
      amount: 50000,
      status: "paid",
      dateLabel: "16 Nov 2026",
      method: "Transfer DANA",
      note: "",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Member can create pending payment
  await assertSucceeds(
    aliceDb.collection("payments").doc(payId).set({
      userId: ALICE_UID,
      month: "2026-11",
      type: "iuran",
      amount: 50000,
      status: "pending",
      dateLabel: "16 Nov 2026",
      method: "Transfer DANA",
      note: "Transfer via DANA",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Member filtered query succeeds; unfiltered and cross-user reads fail
  await assertSucceeds(aliceDb.collection("payments").where("userId", "==", ALICE_UID).get());
  await assertFails(aliceDb.collection("payments").get());
  await assertFails(bobDb.collection("payments").doc(payId).get());

  // Member cannot self-verify or delete
  await assertFails(
    aliceDb.collection("payments").doc(payId).update({
      status: "paid",
      updatedAt: tsPast(500),
    })
  );
  await assertFails(aliceDb.collection("payments").doc(payId).delete());

  // Admin can list, verify, and delete
  await assertSucceeds(adminDb.collection("payments").get());
  await assertSucceeds(
    adminDb.collection("payments").doc(payId).update({
      status: "paid",
      updatedAt: tsPast(500),
    })
  );
  await assertSucceeds(adminDb.collection("payments").doc(payId).delete());
});

test("System settings, announcements, and monthly summaries: member read, admin write", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
  }).firestore();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: ADMIN_EMAIL,
    email_verified: true,
  }).firestore();

  const created = tsPast(5000);

  await assertSucceeds(
    adminDb.collection("system_settings").doc("config").set({
      blokName: "Blok CE PSA",
      subtitle: "Paguyuban Warga Perumahan Silih Asih",
      danaNumber: "085263195072",
      danaAccountName: "Bendahara Blok CE PSA",
      customQrisData: "",
      iuranAmount: 50000,
      hidmatAmount: 25000,
      reminderEnabled: true,
      reminderTitle: "Himbauan Pembayaran",
      reminderMessage: "Mohon segera melunasi iuran bulan ini.",
      pushBlastId: 0,
      pushTargetUserId: "all_unpaid",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(aliceDb.collection("system_settings").doc("config").get());
  await assertFails(
    aliceDb.collection("system_settings").doc("config").update({
      iuranAmount: 0,
      updatedAt: tsPast(500),
    })
  );

  await assertSucceeds(
    adminDb.collection("announcements").doc("info_1").set({
      title: "Kerja Bakti Minggu",
      category: "Berita Kegiatan",
      imageUrl: "",
      content: "Berkumpul di pos keamanan jam 07.00 WIB.",
      urgent: true,
      published: true,
      displayDate: "16 Nov 2026",
      authorId: ADMIN_UID,
      authorName: "Admin Blok CE",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(aliceDb.collection("announcements").where("published", "==", true).get());
  await assertFails(aliceDb.collection("announcements").get());
  await assertFails(aliceDb.collection("announcements").doc("info_1").delete());

  await assertSucceeds(
    adminDb.collection("monthly_summaries").doc("2026-11").set({
      month: "2026-11",
      totalMembers: 12,
      paidIuranCount: 8,
      pendingCount: 2,
      updatedAt: created,
    })
  );
  await assertSucceeds(aliceDb.collection("monthly_summaries").doc("2026-11").get());
  await assertFails(
    aliceDb.collection("monthly_summaries").doc("2026-11").update({
      paidIuranCount: 99,
      updatedAt: tsPast(500),
    })
  );
});

test("Admin invites & delegated admins: only primary admin creates invites, atomic batch redemption succeeds, forgery fails", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
  }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID, {
    email: "bob@example.com",
    email_verified: true,
  }).firestore();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: ADMIN_EMAIL,
    email_verified: true,
  }).firestore();

  const created = tsPast(5000);
  const code = "CE-ADM-7741";

  // Regular member cannot create or list admin_invites
  await assertFails(
    aliceDb.collection("admin_invites").doc(code).set({
      code,
      targetEmail: "",
      label: "Bendahara",
      used: false,
      usedByUid: "",
      usedByEmail: "",
      createdByUid: ALICE_UID,
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertFails(aliceDb.collection("admin_invites").get());

  // Regular member cannot self-create /admins/{uid} without a valid invite batch
  await assertFails(
    aliceDb.collection("admins").doc(ALICE_UID).set({
      userId: ALICE_UID,
      email: "alice@example.com",
      roleLabel: "Admin",
      inviteCode: code,
      grantedByUid: ADMIN_UID,
      createdAt: created,
    })
  );

  // Primary admin creates a targeted invite for alice@example.com
  await assertSucceeds(
    adminDb.collection("admin_invites").doc(code).set({
      code,
      targetEmail: "alice@example.com",
      label: "Bendahara Blok CE",
      used: false,
      usedByUid: "",
      usedByEmail: "",
      createdByUid: ADMIN_UID,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Wrong user (Bob) cannot redeem Alice's targeted invite
  const bobBatch = bobDb.batch();
  bobBatch.update(bobDb.collection("admin_invites").doc(code), {
    used: true,
    usedByUid: BOB_UID,
    usedByEmail: "bob@example.com",
    updatedAt: tsPast(1000),
  });
  bobBatch.set(bobDb.collection("admins").doc(BOB_UID), {
    userId: BOB_UID,
    email: "bob@example.com",
    roleLabel: "Bendahara Blok CE",
    inviteCode: code,
    grantedByUid: ADMIN_UID,
    createdAt: tsPast(1000),
  });
  await assertFails(bobBatch.commit());

  // Alice redeems invite atomically with /admins/{uid} and /residents/{uid}
  const aliceBatch = aliceDb.batch();
  aliceBatch.update(aliceDb.collection("admin_invites").doc(code), {
    used: true,
    usedByUid: ALICE_UID,
    usedByEmail: "alice@example.com",
    updatedAt: tsPast(1000),
  });
  aliceBatch.set(aliceDb.collection("admins").doc(ALICE_UID), {
    userId: ALICE_UID,
    email: "alice@example.com",
    roleLabel: "Bendahara Blok CE",
    inviteCode: code,
    grantedByUid: ADMIN_UID,
    createdAt: tsPast(1000),
  });
  aliceBatch.set(aliceDb.collection("residents").doc(ALICE_UID), {
    userId: ALICE_UID,
    username: "alice",
    name: "Alice Bendahara",
    house: "Blok CE-03",
    phone: "081234",
    email: "alice@example.com",
    role: "admin",
    roleLabel: "Bendahara Blok CE",
    hidmatEnabled: false,
    createdAt: tsPast(1000),
    updatedAt: tsPast(1000),
  });
  await assertSucceeds(aliceBatch.commit());

  // Delegated Pengurus Blok (Alice) CANNOT update system_settings/config (Admin Utama only)
  await assertSucceeds(
    adminDb.collection("system_settings").doc("config").set({
      blokName: "Blok CE PSA",
      subtitle: "Paguyuban Warga",
      danaNumber: "085263195072",
      danaAccountName: "Bendahara",
      customQrisData: "",
      iuranAmount: 50000,
      hidmatAmount: 25000,
      reminderEnabled: true,
      reminderTitle: "Info",
      reminderMessage: "Bayar",
      pushBlastId: 0,
      pushTargetUserId: "all_unpaid",
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertFails(
    aliceDb.collection("system_settings").doc("config").update({
      danaNumber: "081234567890",
      updatedAt: tsPast(500),
    })
  );
  await assertSucceeds(
    adminDb.collection("system_settings").doc("config").update({
      danaNumber: "081234567890",
      updatedAt: tsPast(500),
    })
  );
});

test("Auto-generated monthly unpaid bills: admin creates unpaid, resident confirms to pending without self-approving paid, others denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
  }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID, {
    email: "bob@example.com",
    email_verified: true,
  }).firestore();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: ADMIN_EMAIL,
    email_verified: true,
  }).firestore();

  const created = tsPast(5000);
  const autoPayId = `${ALICE_UID}_2050-12_iuran`;

  // Admin creates an auto-generated unpaid bill for December 2050
  await assertSucceeds(
    adminDb.collection("payments").doc(autoPayId).set({
      userId: ALICE_UID,
      month: "2050-12",
      type: "iuran",
      amount: 50000,
      status: "unpaid",
      dateLabel: "01 Des 2050",
      method: "Tagihan Otomatis",
      note: "Tagihan otomatis tgl 1 (Desember 2050)",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Bob cannot update Alice's auto-generated unpaid bill
  await assertFails(
    bobDb.collection("payments").doc(autoPayId).update({
      status: "pending",
      method: "Transfer DANA",
      note: "Hijack",
      updatedAt: tsPast(1000),
    })
  );

  // Alice cannot self-approve unpaid bill to paid
  await assertFails(
    aliceDb.collection("payments").doc(autoPayId).update({
      status: "paid",
      method: "Transfer DANA",
      updatedAt: tsPast(1000),
    })
  );

  // Alice can submit payment confirmation with ML Kit scanned receipt (unpaid -> pending)
  await assertSucceeds(
    aliceDb.collection("payments").doc(autoPayId).update({
      status: "pending",
      amount: 50000,
      dateLabel: "02 Des 2050",
      method: "DANA QRIS",
      note: "Sudah transfer QRIS",
      receiptImageUrl: "data:image/jpeg;base64,/9j/4AAQSkZJRg==",
      receiptOcrText: "Scan Struk: Rp 50.000 • Transfer Berhasil DANA",
      updatedAt: tsPast(1000),
    })
  );

  // Once confirmed (status == pending, method != Tagihan Otomatis), Alice cannot overwrite it again
  await assertFails(
    aliceDb.collection("payments").doc(autoPayId).update({
      amount: 1000,
      method: "Transfer DANA",
      updatedAt: tsPast(500),
    })
  );
});

test("Two-tier Admin: Admin Utama full control, Pengurus Blok restricted to member edits & max 3 delegated admins", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
  }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID, {
    email: "bob@example.com",
    email_verified: true,
  }).firestore();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: ADMIN_EMAIL,
    email_verified: true,
  }).firestore();
  const u3Db = testEnv.authenticatedContext("uid_3", { email: "u3@example.com", email_verified: true }).firestore();
  const u4Db = testEnv.authenticatedContext("uid_4", { email: "u4@example.com", email_verified: true }).firestore();
  const u5Db = testEnv.authenticatedContext("uid_5", { email: "u5@example.com", email_verified: true }).firestore();

  const created = tsPast(5000);

  // Seed Primary Admin resident profile + 5 members
  await assertSucceeds(
    adminDb.collection("residents").doc(ADMIN_UID).set({
      userId: ADMIN_UID,
      username: "kfkhoerul",
      name: "Admin Utama",
      house: "Pos Admin CE",
      phone: "085263195072",
      email: ADMIN_EMAIL,
      role: "admin",
      roleLabel: "Admin Utama Blok CE",
      hidmatEnabled: false,
      createdAt: created,
      updatedAt: created,
    })
  );
  for (const [uid, db, email] of [
    [ALICE_UID, aliceDb, "alice@example.com"],
    [BOB_UID, bobDb, "bob@example.com"],
    ["uid_3", u3Db, "u3@example.com"],
    ["uid_4", u4Db, "u4@example.com"],
    ["uid_5", u5Db, "u5@example.com"],
  ]) {
    await assertSucceeds(
      db.collection("residents").doc(uid).set({
        userId: uid,
        username: uid,
        name: uid,
        house: "Blok CE-01",
        phone: "08111",
        email,
        role: "member",
        roleLabel: "Warga / Member",
        hidmatEnabled: false,
        createdAt: created,
        updatedAt: created,
      })
    );
  }

  // Non-admin Bob cannot promote Alice or list all residents
  await assertFails(bobDb.collection("residents").get());
  await assertFails(
    bobDb.collection("residents").doc(ALICE_UID).update({
      role: "admin",
      roleLabel: "Bendahara",
      updatedAt: tsPast(1000),
    })
  );

  // Primary Admin promotes Alice & Bob to Pengurus Blok (delegated count = 2)
  const pBatch1 = adminDb.batch();
  pBatch1.update(adminDb.collection("residents").doc(ALICE_UID), {
    role: "admin",
    roleLabel: "Bendahara Blok CE",
    updatedAt: tsPast(1000),
  });
  pBatch1.set(adminDb.collection("admins").doc(ALICE_UID), {
    userId: ALICE_UID,
    email: "alice@example.com",
    roleLabel: "Bendahara Blok CE",
    inviteCode: "DIRECT_ASSIGN",
    grantedByUid: ADMIN_UID,
    createdAt: tsPast(1000),
  });
  pBatch1.update(adminDb.collection("residents").doc(BOB_UID), {
    role: "admin",
    roleLabel: "Sekretaris Blok CE",
    updatedAt: tsPast(1000),
  });
  pBatch1.set(adminDb.collection("admins").doc(BOB_UID), {
    userId: BOB_UID,
    email: "bob@example.com",
    roleLabel: "Sekretaris Blok CE",
    inviteCode: "DIRECT_ASSIGN",
    grantedByUid: ADMIN_UID,
    createdAt: tsPast(1000),
  });
  pBatch1.set(adminDb.collection("admin_meta").doc("delegated_counter"), {
    count: 2,
    updatedAt: tsPast(1000),
  });
  await assertSucceeds(pBatch1.commit());

  // Pengurus Blok (Alice) CAN edit regular member (uid_3) profile & hidmat
  await assertSucceeds(
    aliceDb.collection("residents").doc("uid_3").update({
      name: "Warga 3 Updated",
      hidmatEnabled: true,
      updatedAt: tsPast(500),
    })
  );

  // Pengurus Blok (Alice) CANNOT edit another Pengurus Blok's (Bob) profile/hidmat or delete ANY resident
  await assertFails(
    aliceDb.collection("residents").doc(BOB_UID).update({
      name: "Edited By Alice",
      hidmatEnabled: true,
      updatedAt: tsPast(500),
    })
  );
  await assertFails(aliceDb.collection("residents").doc("uid_3").delete());

  // Primary Admin CAN edit Pengurus Blok (Bob) profile & hidmatEnabled AND delete non-primary residents
  await assertSucceeds(
    adminDb.collection("residents").doc(BOB_UID).update({
      name: "Bob Updated By Utama",
      hidmatEnabled: true,
      updatedAt: tsPast(500),
    })
  );

  // Pengurus Blok (Alice) CAN promote 1 more member (uid_3 -> slot 3/3 succeeds)
  const alicePromote3 = aliceDb.batch();
  alicePromote3.update(aliceDb.collection("residents").doc("uid_3"), {
    role: "admin",
    roleLabel: "Pengurus Blok",
    updatedAt: tsPast(450),
  });
  alicePromote3.set(aliceDb.collection("admins").doc("uid_3"), {
    userId: "uid_3",
    email: "u3@example.com",
    roleLabel: "Pengurus Blok",
    inviteCode: "DIRECT_ASSIGN",
    grantedByUid: ALICE_UID,
    createdAt: tsPast(450),
  });
  alicePromote3.set(aliceDb.collection("admin_meta").doc("delegated_counter"), {
    count: 3,
    updatedAt: tsPast(450),
  });
  await assertSucceeds(alicePromote3.commit());

  // Pengurus Blok (Alice) CANNOT exceed max 3 delegated admins (uid_4 fails!)
  const alicePromote4 = aliceDb.batch();
  alicePromote4.update(aliceDb.collection("residents").doc("uid_4"), {
    role: "admin",
    roleLabel: "Pengurus Blok",
    updatedAt: tsPast(400),
  });
  alicePromote4.set(aliceDb.collection("admins").doc("uid_4"), {
    userId: "uid_4",
    email: "u4@example.com",
    roleLabel: "Pengurus Blok",
    inviteCode: "DIRECT_ASSIGN",
    grantedByUid: ALICE_UID,
    createdAt: tsPast(400),
  });
  alicePromote4.set(aliceDb.collection("admin_meta").doc("delegated_counter"), {
    count: 4,
    updatedAt: tsPast(400),
  });
  await assertFails(alicePromote4.commit());

  // Primary Admin HAS NO 3-slot limit (can promote uid_4 too)
  const adminPromote4 = adminDb.batch();
  adminPromote4.update(adminDb.collection("residents").doc("uid_4"), {
    role: "admin",
    roleLabel: "Pengurus Tambahan",
    updatedAt: tsPast(350),
  });
  adminPromote4.set(adminDb.collection("admins").doc("uid_4"), {
    userId: "uid_4",
    email: "u4@example.com",
    roleLabel: "Pengurus Tambahan",
    inviteCode: "DIRECT_ASSIGN",
    grantedByUid: ADMIN_UID,
    createdAt: tsPast(350),
  });
  adminPromote4.set(adminDb.collection("admin_meta").doc("delegated_counter"), {
    count: 4,
    updatedAt: tsPast(350),
  });
  await assertSucceeds(adminPromote4.commit());

  // Pengurus Blok (Alice) CANNOT demote or delete Primary Admin
  await assertFails(
    aliceDb.collection("residents").doc(ADMIN_UID).update({
      role: "member",
      roleLabel: "Warga / Member",
      updatedAt: tsPast(300),
    })
  );
  await assertFails(aliceDb.collection("residents").doc(ADMIN_UID).delete());

  // Primary Admin CAN delete Pengurus Blok (uid_4) atomically
  const deleteBatch = adminDb.batch();
  deleteBatch.delete(adminDb.collection("residents").doc("uid_4"));
  deleteBatch.delete(adminDb.collection("admins").doc("uid_4"));
  await assertSucceeds(deleteBatch.commit());
});

test("DANA webhook config & events + Live Presence & Activity Logs: strictly Primary Admin Only", async () => {
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: ADMIN_EMAIL,
    email_verified: true,
  }).firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
  }).firestore();
  const unauthDb = testEnv.unauthenticatedContext().firestore();

  // Promote Alice to Pengurus Blok to prove even Pengurus Blok is blocked from Webhook & Live Monitoring
  await assertSucceeds(
    adminDb.collection("admins").doc(ALICE_UID).set({
      userId: ALICE_UID,
      email: "alice@example.com",
      roleLabel: "Pengurus Blok",
      inviteCode: "DIRECT_ASSIGN",
      grantedByUid: ADMIN_UID,
      createdAt: tsPast(3000),
    })
  );

  // Unauth and Pengurus Blok (Alice) CANNOT read or write webhook config or events
  await assertFails(unauthDb.collection("admin_configs").doc("dana_webhook").get());
  await assertFails(aliceDb.collection("admin_configs").doc("dana_webhook").get());
  await assertFails(unauthDb.collection("dana_webhook_events").get());
  await assertFails(aliceDb.collection("dana_webhook_events").get());

  // Primary Admin can create & update webhook config
  await assertSucceeds(
    adminDb.collection("admin_configs").doc("dana_webhook").set({
      webhookUrl: "https://webhook.blokcepsa.id/webhook/dana",
      webhookSecret: "sec_123456",
      relayFromAndroidEnabled: true,
      autoVerifyWebhookEvents: true,
      updatedByUid: ADMIN_UID,
      createdAt: tsPast(2000),
      updatedAt: tsPast(2000),
    })
  );
  await assertSucceeds(
    adminDb.collection("admin_configs").doc("dana_webhook").update({
      webhookUrl: "https://webhook2.blokcepsa.id/webhook/dana",
      relayFromAndroidEnabled: false,
      updatedByUid: ADMIN_UID,
      updatedAt: tsPast(1000),
    })
  );

  // Pengurus Blok STILL cannot read secret webhook config
  await assertFails(aliceDb.collection("admin_configs").doc("dana_webhook").get());

  // Primary Admin manages incoming webhook events; Pengurus Blok cannot
  await assertSucceeds(
    adminDb.collection("dana_webhook_events").doc("DANA_WH_001").set({
      referenceId: "DANA_WH_001",
      source: "android_notification_relay",
      amount: 50000,
      senderName: "Budi",
      senderPhone: "",
      houseHint: "Blok CE-05",
      monthHint: "2026-11",
      paymentTypeHint: "iuran",
      rawPayload: "Saldo masuk Rp 50.000 dari Budi",
      status: "RECEIVED",
      matchedPaymentId: "",
      matchedSummary: "Menunggu verifikasi",
      verifiedByUid: "",
      createdAt: tsPast(1500),
      updatedAt: tsPast(1500),
    })
  );
  await assertSucceeds(adminDb.collection("dana_webhook_events").get());
  await assertFails(aliceDb.collection("dana_webhook_events").doc("DANA_WH_001").get());
  await assertSucceeds(adminDb.collection("dana_webhook_events").doc("DANA_WH_001").delete());

  // Live User Presence & Activity Logs
  await assertSucceeds(
    aliceDb.collection("user_presence").doc(ALICE_UID).set({
      userId: ALICE_UID,
      name: "Alice",
      house: "Blok CE-01",
      email: "alice@example.com",
      role: "admin",
      roleLabel: "Pengurus Blok",
      online: true,
      activeScreen: "Home",
      lastSeenMillis: Date.now(),
      updatedAt: tsPast(500),
    })
  );
  await assertFails(aliceDb.collection("user_presence").get());
  await assertSucceeds(adminDb.collection("user_presence").get());

  await assertSucceeds(
    aliceDb.collection("activity_logs").doc("log_alice_1").set({
      userId: ALICE_UID,
      userName: "Alice",
      userEmail: "alice@example.com",
      userRole: "Pengurus Blok",
      house: "Blok CE-01",
      actionType: "LOGIN",
      screen: "Home",
      detail: "Masuk portal Blok CE PSA",
      createdAt: tsPast(500),
    })
  );
  // Alice cannot forge another user's activity log or read global logs
  await assertFails(
    aliceDb.collection("activity_logs").doc("log_spoof").set({
      userId: BOB_UID,
      userName: "Bob",
      userEmail: "bob@example.com",
      userRole: "Warga",
      house: "Blok CE-02",
      actionType: "LOGIN",
      screen: "Home",
      detail: "Spoof",
      createdAt: tsPast(500),
    })
  );
  await assertFails(aliceDb.collection("activity_logs").get());
  await assertSucceeds(adminDb.collection("activity_logs").get());
});

test("Finance entries & Budget plans: Warga and Pengurus Blok read-only, Primary Admin full CRUD", async () => {
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: ADMIN_EMAIL,
    email_verified: true,
  }).firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
  }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID, {
    email: "bob@example.com",
    email_verified: true,
  }).firestore();
  const unauthDb = testEnv.unauthenticatedContext().firestore();

  // Promote Alice to Pengurus Blok
  await assertSucceeds(
    adminDb.collection("admins").doc(ALICE_UID).set({
      userId: ALICE_UID,
      email: "alice@example.com",
      roleLabel: "Pengurus Blok",
      inviteCode: "DIRECT_ASSIGN",
      grantedByUid: ADMIN_UID,
      createdAt: tsPast(3000),
    })
  );

  // Admin Utama creates finance entries (masuk, keluar, kas_blok) & budget plan
  await assertSucceeds(
    adminDb.collection("finance_entries").doc("fin_1").set({
      kind: "kas_blok",
      title: "Saldo Awal Kas Blok CE",
      category: "Saldo Kas",
      amount: 2500000,
      month: "2026-11",
      dateLabel: "01 Nov 2026",
      note: "Saldo pembukuan kas blok",
      createdByUid: ADMIN_UID,
      createdByName: "Admin Utama",
      createdAt: tsPast(2000),
      updatedAt: tsPast(2000),
    })
  );
  await assertSucceeds(
    adminDb.collection("budget_plans").doc("plan_1").set({
      title: "Renovasi Lampu Jalan Blok CE",
      category: "Infrastruktur",
      month: "2026-11",
      plannedAmount: 1500000,
      realizedAmount: 500000,
      status: "in_progress",
      note: "Pengadaan 4 unit lampu LED",
      createdByUid: ADMIN_UID,
      updatedByName: "Admin Utama",
      createdAt: tsPast(2000),
      updatedAt: tsPast(2000),
    })
  );

  // Unauthenticated reads fail
  await assertFails(unauthDb.collection("finance_entries").get());
  await assertFails(unauthDb.collection("budget_plans").get());

  // Warga (Bob) & Pengurus Blok (Alice) CAN read
  await assertSucceeds(bobDb.collection("finance_entries").get());
  await assertSucceeds(aliceDb.collection("finance_entries").get());
  await assertSucceeds(bobDb.collection("budget_plans").get());
  await assertSucceeds(aliceDb.collection("budget_plans").get());

  // Warga (Bob) & Pengurus Blok (Alice) CANNOT create, update, or delete finance entries or budget plans
  await assertFails(
    aliceDb.collection("finance_entries").doc("fin_alice").set({
      kind: "keluar",
      title: "Pengeluaran Pengurus",
      category: "Operasional",
      amount: 100000,
      month: "2026-11",
      dateLabel: "18 Nov 2026",
      note: "",
      createdByUid: ALICE_UID,
      createdByName: "Alice",
      createdAt: tsPast(1000),
      updatedAt: tsPast(1000),
    })
  );
  await assertFails(
    bobDb.collection("budget_plans").doc("plan_1").update({
      realizedAmount: 999999,
      updatedAt: tsPast(500),
    })
  );
  await assertFails(aliceDb.collection("finance_entries").doc("fin_1").delete());
  await assertFails(aliceDb.collection("budget_plans").doc("plan_1").delete());

  // Admin Utama CAN update and delete
  await assertSucceeds(
    adminDb.collection("budget_plans").doc("plan_1").update({
      realizedAmount: 1500000,
      status: "completed",
      updatedAt: tsPast(300),
    })
  );
  await assertSucceeds(adminDb.collection("finance_entries").doc("fin_1").delete());
  await assertSucceeds(adminDb.collection("budget_plans").doc("plan_1").delete());
});

test("Managed accounts: Primary Admin creates & activates, unauth/non-admin denied, inactive claim denied, owner binds email & updates credentials", async () => {
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: ADMIN_EMAIL,
    email_verified: true,
  }).firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
  }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID, {
    email: "bob@example.com",
    email_verified: true,
  }).firestore();
  const unauthDb = testEnv.unauthenticatedContext().firestore();

  const created = tsPast(5000);
  const accAliceId = "acc_alice_01";
  const accBobId = "acc_bob_02";

  // Regular member & unauthenticated users cannot create or list managed_accounts
  await assertFails(unauthDb.collection("managed_accounts").get());
  await assertFails(aliceDb.collection("managed_accounts").get());
  await assertFails(
    aliceDb.collection("managed_accounts").doc(accAliceId).set({
      accountId: accAliceId,
      username: "alice01",
      passwordSalt: "salt_12345678",
      passwordHash: "a".repeat(64),
      active: true,
      name: "Alice Self",
      house: "Blok CE-01",
      phone: "08123",
      role: "member",
      roleLabel: "Warga / Member",
      hidmatEnabled: false,
      registeredEmail: "alice@example.com",
      emailActivated: false,
      boundGoogleUid: "",
      createdByUid: ALICE_UID,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Primary Admin creates an active account for Alice (email not yet bound) and an INACTIVE account for Bob
  await assertSucceeds(
    adminDb.collection("managed_accounts").doc(accAliceId).set({
      accountId: accAliceId,
      username: "alice01",
      passwordSalt: "salt_12345678",
      passwordHash: "b".repeat(64),
      active: true,
      name: "Alice Warga",
      house: "Blok CE-05",
      phone: "0812345",
      role: "member",
      roleLabel: "Warga / Member",
      hidmatEnabled: false,
      registeredEmail: "",
      emailActivated: false,
      boundGoogleUid: "",
      createdByUid: ADMIN_UID,
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertSucceeds(
    adminDb.collection("managed_accounts").doc(accBobId).set({
      accountId: accBobId,
      username: "bob02",
      passwordSalt: "salt_87654321",
      passwordHash: "c".repeat(64),
      active: false,
      name: "Bob Nonaktif",
      house: "Blok CE-06",
      phone: "",
      role: "member",
      roleLabel: "Warga / Member",
      hidmatEnabled: false,
      registeredEmail: "bob@example.com",
      emailActivated: false,
      boundGoogleUid: "",
      createdByUid: ADMIN_UID,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Bob's inactive account cannot be self-activated or read by Bob
  await assertFails(
    bobDb.collection("managed_accounts").doc(accBobId).update({
      active: true,
      boundGoogleUid: BOB_UID,
      emailActivated: true,
      updatedAt: tsPast(1000),
    })
  );
  await assertFails(
    bobDb.collection("managed_accounts").doc(accBobId).update({
      boundGoogleUid: BOB_UID,
      emailActivated: true,
      updatedAt: tsPast(1000),
    })
  );

  // Alice (verified Google) claims her active account & activates email
  await assertSucceeds(
    aliceDb.collection("managed_accounts").doc(accAliceId).update({
      registeredEmail: "alice@example.com",
      emailActivated: true,
      boundGoogleUid: ALICE_UID,
      updatedAt: tsPast(1000),
    })
  );

  // Alice can now query her bound managed account and edit her username & password hash
  await assertSucceeds(
    aliceDb.collection("managed_accounts").where("boundGoogleUid", "==", ALICE_UID).get()
  );
  await assertSucceeds(
    aliceDb.collection("managed_accounts").doc(accAliceId).update({
      username: "alice_ce05",
      passwordSalt: "newsalt_9988",
      passwordHash: "d".repeat(64),
      updatedAt: tsPast(500),
    })
  );

  // Alice CANNOT escalate role or deactivate/hijack someone else's account
  await assertFails(
    aliceDb.collection("managed_accounts").doc(accAliceId).update({
      role: "admin",
      updatedAt: tsPast(200),
    })
  );
  await assertFails(bobDb.collection("managed_accounts").doc(accAliceId).get());

  // Primary Admin activates Bob's account -> Bob can query by verified registeredEmail
  await assertSucceeds(
    adminDb.collection("managed_accounts").doc(accBobId).update({
      active: true,
      updatedAt: tsPast(200),
    })
  );
  await assertSucceeds(
    bobDb.collection("managed_accounts").where("registeredEmail", "==", "bob@example.com").where("active", "==", true).get()
  );
});

test("FCM tokens & push notifications: owner token registration, admin-only dispatch, cross-user denial", async () => {
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: ADMIN_EMAIL,
    email_verified: true,
  }).firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
  }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID, {
    email: "bob@example.com",
    email_verified: true,
  }).firestore();
  const unauthDb = testEnv.unauthenticatedContext().firestore();

  // Unauthenticated access denied
  await assertFails(unauthDb.collection("fcm_tokens").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("push_notifications").get());

  // Alice can register and read her own FCM token as member
  await assertSucceeds(
    aliceDb.collection("fcm_tokens").doc(ALICE_UID).set({
      uid: ALICE_UID,
      token: "fcm_token_alice_xyz123",
      platform: "android",
      role: "member",
      announcementsEnabled: true,
      paymentRemindersEnabled: true,
      systemUpdatesEnabled: true,
      updatedAt: tsPast(2000),
    })
  );
  await assertSucceeds(aliceDb.collection("fcm_tokens").doc(ALICE_UID).get());

  // Alice cannot self-declare admin role or read Bob's token or list all tokens
  await assertFails(
    aliceDb.collection("fcm_tokens").doc(ALICE_UID).set({
      uid: ALICE_UID,
      token: "fcm_token_alice_xyz123",
      platform: "android",
      role: "admin",
      announcementsEnabled: true,
      paymentRemindersEnabled: true,
      systemUpdatesEnabled: true,
      updatedAt: tsPast(1500),
    })
  );
  await assertFails(bobDb.collection("fcm_tokens").doc(ALICE_UID).get());
  await assertFails(aliceDb.collection("fcm_tokens").get());

  // Admin can list FCM tokens and publish push notifications
  await assertSucceeds(adminDb.collection("fcm_tokens").get());
  await assertSucceeds(
    adminDb.collection("push_notifications").doc("push_1").set({
      title: "Pengingat Iuran Bulan Ini",
      message: "Mohon segera melunasi iuran bulanan sebelum tanggal 10.",
      eventType: "payment_reminder",
      targetScope: "unpaid",
      targetTab: "PAY",
      authorUid: ADMIN_UID,
      authorName: "Admin Utama",
      createdAt: tsPast(1000),
    })
  );

  // Member (Alice) cannot publish, update, or delete push_notifications, but can read
  await assertFails(
    aliceDb.collection("push_notifications").doc("push_alice").set({
      title: "Fake Blast",
      message: "Should fail",
      eventType: "announcement",
      targetScope: "all",
      targetTab: "INFO",
      authorUid: ALICE_UID,
      authorName: "Alice",
      createdAt: tsPast(500),
    })
  );
  await assertSucceeds(aliceDb.collection("push_notifications").get());
  await assertFails(aliceDb.collection("push_notifications").doc("push_1").delete());
  await assertSucceeds(adminDb.collection("push_notifications").doc("push_1").delete());
});

test("Manual login index: unauth exact hash get allowed, list & spoofing denied, bound owner batch update allowed", async () => {
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: ADMIN_EMAIL,
    email_verified: true,
  }).firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
  }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID, {
    email: "bob@example.com",
    email_verified: true,
  }).firestore();
  const unauthDb = testEnv.unauthenticatedContext().firestore();

  const sha = (s) => crypto.createHash("sha256").update(s).digest("hex");
  const uHash = `u_${sha("blokcepsa:login:v1:username:alice01")}`;
  const uNewHash = `u_${sha("blokcepsa:login:v1:username:alice_ce05")}`;
  const eHash = `e_${sha("blokcepsa:login:v1:email:alice@example.com")}`;

  const created = tsPast(5000);
  const accId = "acc_alice_index";
  const baseAccount = {
    accountId: accId,
    username: "alice01",
    passwordSalt: "salt_12345678",
    passwordHash: "b".repeat(64),
    active: true,
    name: "Alice Warga",
    house: "Blok CE-05",
    phone: "0812345",
    role: "member",
    roleLabel: "Warga / Member",
    hidmatEnabled: false,
    registeredEmail: "",
    emailActivated: false,
    boundGoogleUid: "",
    createdByUid: ADMIN_UID,
    updatedAt: created,
  };

  // Unauthenticated and non-admin users cannot list or directly create arbitrary index docs
  await assertFails(unauthDb.collection("manual_login_index").get());
  await assertFails(aliceDb.collection("manual_login_index").get());
  await assertFails(unauthDb.collection("manual_login_index").doc("not_a_valid_hash").get());
  await assertFails(aliceDb.collection("manual_login_index").doc(uHash).set(baseAccount));

  // Primary Admin creates managed_accounts + manual_login_index atomically
  await assertSucceeds(
    adminDb.collection("managed_accounts").doc(accId).set({
      ...baseAccount,
      createdAt: created,
    })
  );
  await assertSucceeds(adminDb.collection("manual_login_index").doc(uHash).set(baseAccount));

  // Unauthenticated user on a new device can fetch ONLY via exact SHA-256 lookupId
  const fetched = await assertSucceeds(unauthDb.collection("manual_login_index").doc(uHash).get());
  if (!fetched.exists || fetched.data().accountId !== accId) {
    throw new Error("Expected exact manual_login_index lookup to return Alice's account");
  }

  // Bound Google owner (Alice) claims account and updates index in batch matching managed_accounts
  const claimBatch = aliceDb.batch();
  claimBatch.update(aliceDb.collection("managed_accounts").doc(accId), {
    registeredEmail: "alice@example.com",
    emailActivated: true,
    boundGoogleUid: ALICE_UID,
    updatedAt: tsPast(2000),
  });
  claimBatch.set(aliceDb.collection("manual_login_index").doc(uHash), {
    ...baseAccount,
    registeredEmail: "alice@example.com",
    emailActivated: true,
    boundGoogleUid: ALICE_UID,
    updatedAt: tsPast(2000),
  });
  claimBatch.set(aliceDb.collection("manual_login_index").doc(eHash), {
    ...baseAccount,
    registeredEmail: "alice@example.com",
    emailActivated: true,
    boundGoogleUid: ALICE_UID,
    updatedAt: tsPast(2000),
  });
  await assertSucceeds(claimBatch.commit());

  // Unauthenticated user can now also fetch by email hash
  await assertSucceeds(unauthDb.collection("manual_login_index").doc(eHash).get());

  // Alice CANNOT spoof role or password in index out of sync with managed_accounts
  await assertFails(
    aliceDb.collection("manual_login_index").doc(uHash).set({
      ...baseAccount,
      registeredEmail: "alice@example.com",
      emailActivated: true,
      boundGoogleUid: ALICE_UID,
      role: "admin",
      updatedAt: tsPast(1500),
    })
  );

  // Alice renames username and cleans up old username hash doc
  const renameBatch = aliceDb.batch();
  renameBatch.update(aliceDb.collection("managed_accounts").doc(accId), {
    username: "alice_ce05",
    updatedAt: tsPast(1000),
  });
  renameBatch.set(aliceDb.collection("manual_login_index").doc(uNewHash), {
    ...baseAccount,
    username: "alice_ce05",
    registeredEmail: "alice@example.com",
    emailActivated: true,
    boundGoogleUid: ALICE_UID,
    updatedAt: tsPast(1000),
  });
  renameBatch.set(aliceDb.collection("manual_login_index").doc(eHash), {
    ...baseAccount,
    username: "alice_ce05",
    registeredEmail: "alice@example.com",
    emailActivated: true,
    boundGoogleUid: ALICE_UID,
    updatedAt: tsPast(1000),
  });
  renameBatch.delete(aliceDb.collection("manual_login_index").doc(uHash));
  await assertSucceeds(renameBatch.commit());

  // Bob cannot delete Alice's index doc
  await assertFails(bobDb.collection("manual_login_index").doc(uNewHash).delete());

  // Primary Admin can clean up
  await assertSucceeds(adminDb.collection("manual_login_index").doc(uNewHash).delete());
  await assertSucceeds(adminDb.collection("manual_login_index").doc(eHash).delete());
  await assertSucceeds(adminDb.collection("managed_accounts").doc(accId).delete());
});

test("Global Kas summary & written policy: all members read live, only admins write summary, only primary admin edits/deletes paid payments", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
  }).firestore();
  const pengurusDb = testEnv.authenticatedContext(BOB_UID, {
    email: "bob@example.com",
    email_verified: true,
  }).firestore();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: ADMIN_EMAIL,
    email_verified: true,
  }).firestore();

  const created = tsPast(5000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("admins").doc(BOB_UID).set({
      userId: BOB_UID,
      email: "bob@example.com",
      roleLabel: "Pengurus Blok",
      inviteCode: "CE-ADM-8899",
      grantedByUid: ADMIN_UID,
      createdAt: created,
    });
  });

  // Primary Admin writes system_settings/config with Global Kas written note & deadline policy
  await assertSucceeds(
    adminDb.collection("system_settings").doc("config").set({
      blokName: "Blok CE PSA",
      subtitle: "Paguyuban Warga",
      danaNumber: "085263195072",
      danaAccountName: "Bendahara Blok CE",
      customQrisData: "",
      iuranAmount: 50000,
      hidmatAmount: 25000,
      reminderEnabled: true,
      reminderTitle: "Himbauan",
      reminderMessage: "Bayar tepat waktu",
      pushBlastId: 0,
      pushTargetUserId: "all_unpaid",
      kasSystemTitle: "Kebijakan Sistem Kas Blok CE",
      kasSystemNote: "Iuran wajib disetor paling lambat tgl 10 setiap bulan.",
      kasSystemUpdatedBy: "Admin Utama",
      kasSystemUpdatedLabel: "24 Nov 2026 09:00",
      deadlineReminderEnabled: true,
      deadlineReminderDay: 10,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Admin writes non-PII system_settings/kas_summary
  await assertSucceeds(
    adminDb.collection("system_settings").doc("kas_summary").set({
      allTimePaidIuran: 500000,
      allTimePaidHidmat: 125000,
      allTimePaidTotal: 625000,
      paidByMonth: { "2026-11": 625000 },
      updatedByName: "Admin Utama",
      updatedAt: tsPast(1000),
    })
  );

  // Member can read both config & kas_summary, cannot write either
  const aliceCfgSnap = await assertSucceeds(aliceDb.collection("system_settings").doc("config").get());
  assert.equal(aliceCfgSnap.data().kasSystemTitle, "Kebijakan Sistem Kas Blok CE");
  assert.equal(
    aliceCfgSnap.data().kasSystemNote,
    "Iuran wajib disetor paling lambat tgl 10 setiap bulan."
  );
  const aliceKasSnap = await assertSucceeds(aliceDb.collection("system_settings").doc("kas_summary").get());
  assert.equal(aliceKasSnap.data().allTimePaidTotal, 625000);

  // Admin Utama can write long kasSystemNote up to 2000 chars, >2000 rejected
  const longNote1800 = "A".repeat(1800);
  await assertSucceeds(
    adminDb.collection("system_settings").doc("config").update({
      kasSystemNote: longNote1800,
      updatedAt: tsPast(600),
    })
  );
  const aliceLongCfgSnap = await assertSucceeds(aliceDb.collection("system_settings").doc("config").get());
  assert.equal(aliceLongCfgSnap.data().kasSystemNote, longNote1800);

  await assertFails(
    adminDb.collection("system_settings").doc("config").update({
      kasSystemNote: "B".repeat(2001),
      updatedAt: tsPast(550),
    })
  );

  await assertFails(
    aliceDb.collection("system_settings").doc("kas_summary").set({
      allTimePaidIuran: 0,
      allTimePaidHidmat: 0,
      allTimePaidTotal: 0,
      paidByMonth: {},
      updatedAt: tsPast(500),
    })
  );
  await assertFails(
    aliceDb.collection("system_settings").doc("config").update({
      kasSystemNote: "Spoofed note",
      updatedAt: tsPast(500),
    })
  );

  // Paid payment correction/deletion: Pengurus Blok denied on paid payment, Primary Admin allowed
  const payId = `${ALICE_UID}_2026-11_iuran`;
  await assertSucceeds(
    adminDb.collection("payments").doc(payId).set({
      userId: ALICE_UID,
      month: "2026-11",
      type: "iuran",
      amount: 50000,
      status: "paid",
      dateLabel: "20 Nov 2026",
      method: "Transfer DANA",
      note: "Lunas awal",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertFails(
    pengurusDb.collection("payments").doc(payId).update({
      amount: 10000,
      updatedAt: tsPast(500),
    })
  );
  await assertFails(pengurusDb.collection("payments").doc(payId).delete());

  await assertSucceeds(
    adminDb.collection("payments").doc(payId).update({
      amount: 55000,
      note: "Koreksi Admin Utama",
      updatedAt: tsPast(500),
    })
  );
  await assertSucceeds(adminDb.collection("payments").doc(payId).delete());
});

test("Admin invites expiration & effective-month tariff schedule in system_settings/config", async () => {
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: ADMIN_EMAIL,
    email_verified: true,
  }).firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
  }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID, {
    email: "bob@example.com",
    email_verified: true,
  }).firestore();

  const created = tsPast(5000);
  const expiredAtMillis = Date.now() - 60000;
  const futureAtMillis = Date.now() + 7 * 24 * 60 * 60 * 1000;

  // Primary Admin creates an expired invite and a valid expiring invite
  await assertSucceeds(
    adminDb.collection("admin_invites").doc("CE-EXP-0001").set({
      code: "CE-EXP-0001",
      targetEmail: "",
      label: "Bendahara Kadaluarsa",
      used: false,
      usedByUid: "",
      usedByEmail: "",
      createdByUid: ADMIN_UID,
      expiresAtMillis: expiredAtMillis,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    adminDb.collection("admin_invites").doc("CE-VAL-0007").set({
      code: "CE-VAL-0007",
      targetEmail: "bob@example.com",
      label: "Sekretaris 7 Hari",
      used: false,
      usedByUid: "",
      usedByEmail: "",
      createdByUid: ADMIN_UID,
      expiresAtMillis: futureAtMillis,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Negative expiresAtMillis is rejected
  await assertFails(
    adminDb.collection("admin_invites").doc("CE-NEG-0001").set({
      code: "CE-NEG-0001",
      targetEmail: "",
      label: "Negatif",
      used: false,
      usedByUid: "",
      usedByEmail: "",
      createdByUid: ADMIN_UID,
      expiresAtMillis: -1,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Alice cannot redeem an expired invite in batch
  const expiredBatch = aliceDb.batch();
  expiredBatch.set(aliceDb.collection("admins").doc(ALICE_UID), {
    userId: ALICE_UID,
    email: "alice@example.com",
    roleLabel: "Bendahara Kadaluarsa",
    inviteCode: "CE-EXP-0001",
    grantedByUid: ADMIN_UID,
    createdAt: tsPast(500),
  });
  expiredBatch.update(aliceDb.collection("admin_invites").doc("CE-EXP-0001"), {
    used: true,
    usedByUid: ALICE_UID,
    usedByEmail: "alice@example.com",
    updatedAt: tsPast(500),
  });
  await assertFails(expiredBatch.commit());

  // Bob can redeem the valid non-expired invite in batch
  const validBatch = bobDb.batch();
  validBatch.set(bobDb.collection("admins").doc(BOB_UID), {
    userId: BOB_UID,
    email: "bob@example.com",
    roleLabel: "Sekretaris 7 Hari",
    inviteCode: "CE-VAL-0007",
    grantedByUid: ADMIN_UID,
    createdAt: tsPast(500),
  });
  validBatch.update(bobDb.collection("admin_invites").doc("CE-VAL-0007"), {
    used: true,
    usedByUid: BOB_UID,
    usedByEmail: "bob@example.com",
    updatedAt: tsPast(500),
  });
  await assertSucceeds(validBatch.commit());

  // Primary Admin can write valid tariff schedule fields in system_settings/config
  await assertSucceeds(
    adminDb.collection("system_settings").doc("config").set({
      blokName: "Blok CE PSA",
      subtitle: "Paguyuban Warga",
      danaNumber: "085263195072",
      danaAccountName: "Bendahara Blok CE",
      customQrisData: "",
      iuranAmount: 60000,
      hidmatAmount: 30000,
      tariffEffectiveMonth: "2027-01",
      previousIuranAmount: 50000,
      previousHidmatAmount: 25000,
      reminderEnabled: true,
      reminderTitle: "Himbauan",
      reminderMessage: "Bayar tepat waktu",
      pushBlastId: 0,
      pushTargetUserId: "all_unpaid",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Invalid tariffEffectiveMonth format rejected
  await assertFails(
    adminDb.collection("system_settings").doc("config").update({
      tariffEffectiveMonth: "2027-1",
      updatedAt: tsPast(200),
    })
  );

  // Negative previousIuranAmount rejected
  await assertFails(
    adminDb.collection("system_settings").doc("config").update({
      previousIuranAmount: -5000,
      updatedAt: tsPast(150),
    })
  );
});







