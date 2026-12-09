package com.example

import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.ManagedAccountEntity
import com.example.data.local.ManualSessionStore
import com.example.data.local.PendingPaymentEntity
import com.example.data.model.MANUAL_UID_PREFIX
import com.example.data.model.ManagedAccount
import com.example.data.remote.findActivity
import com.example.security.PasswordHasher
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.ThemePreferenceManager
import com.example.worker.FirestoreSyncScheduler
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ManualAuthAndSyncTest {

    @Test
    fun passwordHasher_hashesAndVerifiesSaltedPasswords() {
        val salt1 = PasswordHasher.generateSalt()
        val salt2 = PasswordHasher.generateSalt()
        assertTrue(salt1.length >= 32)
        assertNotEquals(salt1, salt2)

        val hash1 = PasswordHasher.hashPassword("WargaCE05!", salt1)
        val hash2 = PasswordHasher.hashPassword("WargaCE05!", salt2)
        assertNotEquals(hash1, hash2)
        assertEquals(64, hash1.length)

        assertTrue(PasswordHasher.verifyPassword("WargaCE05!", salt1, hash1))
        assertFalse(PasswordHasher.verifyPassword("WrongPass!", salt1, hash1))
        assertFalse(PasswordHasher.verifyPassword("", salt1, hash1))
        assertFalse(PasswordHasher.verifyPassword("WargaCE05!", "short", hash1))
    }

    @Test
    fun passwordHasher_normalizesAndValidatesUsernames() {
        assertEquals("budi.ce-05", PasswordHasher.normalizeUsername("  @Budi.CE-05!! "))
        assertTrue(PasswordHasher.isValidUsername("budi.ce-05"))
        assertFalse(PasswordHasher.isValidUsername("ab"))
        assertFalse(PasswordHasher.isValidUsername("budi space"))

        val uHash1 = PasswordHasher.usernameLookupId("@Budi.CE-05")
        val uHash2 = PasswordHasher.usernameLookupId("budi.ce-05")
        assertTrue(uHash1.matches(Regex("^u_[a-f0-9]{64}$")))
        assertEquals(uHash2, uHash1)

        val eHash1 = PasswordHasher.emailLookupId("  Budi.CE05@Gmail.Com ")
        val eHash2 = PasswordHasher.emailLookupId("budi.ce05@gmail.com")
        assertTrue(eHash1.matches(Regex("^e_[a-f0-9]{64}$")))
        assertEquals(eHash2, eHash1)
    }

    @Test
    fun passwordHasher_encodesAndDecodesPortableActivationTokenSafely() {
        val salt = PasswordHasher.generateSalt()
        val hash = PasswordHasher.hashPassword("Awal1234", salt)
        val original = ManagedAccount(
            id = "acc_ce05",
            accountId = "acc_ce05",
            username = "budi.ce05",
            passwordSalt = salt,
            passwordHash = hash,
            active = true,
            name = "Budi Santoso",
            house = "Blok CE-05",
            phone = "08123456789",
            role = "member",
            roleLabel = "Warga / Member",
            hidmatEnabled = true,
            registeredEmail = "budi.ce05@gmail.com",
            emailActivated = false,
            boundGoogleUid = "",
            createdByUid = "admin_uid"
        )

        val token = PasswordHasher.encodeActivationToken(original)
        assertTrue(token.startsWith("BLOKCE-AKUN:"))

        val decoded = PasswordHasher.decodeActivationToken(token)
        assertNotNull(decoded)
        assertEquals("acc_ce05", decoded?.effectiveId)
        assertEquals("budi.ce05", decoded?.username)
        assertEquals(salt, decoded?.passwordSalt)
        assertEquals(hash, decoded?.passwordHash)
        assertTrue(decoded?.active == true)
        assertEquals("Budi Santoso", decoded?.name)
        assertEquals("Blok CE-05", decoded?.house)
        assertTrue(decoded?.hidmatEnabled == true)
        assertEquals("budi.ce05@gmail.com", decoded?.registeredEmail)
        assertFalse(decoded?.emailActivated == true)

        assertNull(PasswordHasher.decodeActivationToken("INVALID-TOKEN:abc"))
        assertNull(PasswordHasher.decodeActivationToken("BLOKCE-AKUN:!!!not-base64!!!"))
    }

    @Test
    fun managedAccount_helpersReflectActivationAndGoogleBindingState() {
        val manualOnly = ManagedAccount(
            id = "acc_1",
            accountId = "acc_1",
            username = "siti.ce12",
            name = "Siti Aminah",
            house = "Blok CE-12",
            active = true
        )
        assertEquals("${MANUAL_UID_PREFIX}acc_1", manualOnly.effectiveUserId)
        assertFalse(manualOnly.hasVerifiedEmail)
        val localResident = manualOnly.toResident()
        assertEquals("${MANUAL_UID_PREFIX}acc_1", localResident.id)
        assertTrue(localResident.email.endsWith(".local"))

        val activated = manualOnly.copy(
            registeredEmail = "siti@gmail.com",
            emailActivated = true,
            boundGoogleUid = "google_uid_99"
        )
        assertEquals("google_uid_99", activated.effectiveUserId)
        assertTrue(activated.hasVerifiedEmail)
        assertEquals("siti@gmail.com", activated.toResident().email)
    }

    @Test
    fun manualSessionStore_persistsActiveSessionAndPendingBind() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        ManualSessionStore.clearActiveSession(context)

        assertNull(ManualSessionStore.read(context).activeAccountId)

        ManualSessionStore.setActiveAccount(context, "acc_ce08")
        assertEquals("acc_ce08", ManualSessionStore.read(context).activeAccountId)

        ManualSessionStore.setPendingGoogleBind(context, "acc_ce08", "User.CE08@Gmail.com ")
        val pending = ManualSessionStore.read(context)
        assertEquals("acc_ce08", pending.pendingBindAccountId)
        assertEquals("user.ce08@gmail.com", pending.pendingBindEmail)

        // Switching manual account clears any stale pending Google bind from prior session
        ManualSessionStore.setActiveAccount(context, "acc_ce09")
        val switched = ManualSessionStore.read(context)
        assertEquals("acc_ce09", switched.activeAccountId)
        assertNull(switched.pendingBindAccountId)
        assertNull(switched.pendingBindEmail)

        ManualSessionStore.setActiveAccount(context, "acc_ce08")
        ManualSessionStore.setPendingGoogleBind(context, "acc_ce08", "User.CE08@Gmail.com ")
        ManualSessionStore.clearPendingGoogleBind(context)
        val afterClearBind = ManualSessionStore.read(context)
        assertEquals("acc_ce08", afterClearBind.activeAccountId)
        assertNull(afterClearBind.pendingBindAccountId)

        ManualSessionStore.clearActiveSession(context)
        val afterSignOut = ManualSessionStore.read(context)
        assertNull(afterSignOut.activeAccountId)
        assertNull(afterSignOut.pendingBindEmail)
    }

    @Test
    fun roomDao_crudAndReassignPendingPaymentsFromManualToGoogleUid() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.blokCeDao()
            val salt = PasswordHasher.generateSalt()
            val hash = PasswordHasher.hashPassword("pass1234", salt)
            dao.upsertManagedAccount(
                ManagedAccountEntity(
                    accountId = "acc_10",
                    username = "hendra.ce10",
                    passwordSalt = salt,
                    passwordHash = hash,
                    active = true,
                    name = "Hendra",
                    house = "Blok CE-10",
                    phone = "0811111111",
                    role = "member",
                    roleLabel = "Warga / Member",
                    hidmatEnabled = false,
                    registeredEmail = "",
                    emailActivated = false,
                    boundGoogleUid = "",
                    createdByUid = "admin",
                    updatedAtMillis = 1000L
                )
            )

            val loaded = dao.getManagedAccountByUsername("HENDRA.CE10")
            assertNotNull(loaded)
            assertEquals("acc_10", loaded?.accountId)

            val manualUid = "${MANUAL_UID_PREFIX}acc_10"
            dao.upsertPendingPayment(
                PendingPaymentEntity(
                    id = "pay_manual_1",
                    userId = manualUid,
                    month = "2026-11",
                    type = "iuran",
                    amount = 50000L,
                    dateLabel = "19 Nov 2026",
                    method = "DANA",
                    note = "Bayar iuran awal",
                    receiptImageUrl = "",
                    receiptOcrText = "",
                    queuedAtMillis = 2000L
                )
            )

            assertEquals(1, dao.getPendingPaymentsCountOnce(manualUid))
            dao.reassignPendingPaymentUserId(manualUid, "firebase_uid_10")
            assertEquals(0, dao.getPendingPaymentsCountOnce(manualUid))
            val migrated = dao.getPendingPaymentsOnce("firebase_uid_10")
            assertEquals(1, migrated.size)
            assertEquals("pay_manual_1", migrated.first().id)

            dao.deleteManagedAccountById("acc_10")
            assertNull(dao.getManagedAccountById("acc_10"))
        } finally {
            db.close()
        }
    }

    @Test
    fun roomMigration4To5_createsManagedAccountsTableAndIndexesNonDestructively() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_4_5_test.db"
        context.deleteDatabase(dbName)
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(4) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS `residents` (`userId` TEXT NOT NULL PRIMARY KEY, `name` TEXT NOT NULL)")
                        db.execSQL("INSERT INTO `residents` (`userId`, `name`) VALUES ('u1', 'Warga Lama')")
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        val sqlite = helper.writableDatabase
        AppDatabase.MIGRATION_4_5.migrate(sqlite)

        sqlite.query("SELECT name FROM sqlite_master WHERE type='table' AND name='managed_accounts'").use { cursor ->
            assertTrue(cursor.moveToFirst())
        }
        sqlite.query("SELECT name FROM residents WHERE userId='u1'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Warga Lama", cursor.getString(0))
        }
        helper.close()
        context.deleteDatabase(dbName)
    }

    @Test
    fun themePreferenceAndSyncScheduler_persistSettingsCleanly() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val themeManager = ThemePreferenceManager(context)
        themeManager.setThemeMode(AppThemeMode.DARK)
        assertEquals(AppThemeMode.DARK, themeManager.themeModeFlow.first())

        themeManager.setThemeMode(AppThemeMode.LIGHT)
        assertEquals(AppThemeMode.LIGHT, themeManager.themeModeFlow.first())

        FirestoreSyncScheduler.recordSyncState(
            context = context,
            state = "SUCCESS",
            message = "Sinkronisasi selesai",
            syncedAtMillis = 123456789L,
            uploadedCount = 2,
            downloadedCount = 5,
            remainingPendingCount = 0
        )
        val status = FirestoreSyncScheduler.readStatus(context)
        assertEquals("SUCCESS", status.lastState)
        assertEquals(2, status.lastUploadedCount)
        assertEquals(5, status.lastDownloadedCount)
        assertEquals(0, status.remainingPendingCount)
    }

    @Test
    fun authManagerFindActivity_unwrapsNestedContextWrappers() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).get()
        val wrapped = ContextWrapper(ContextWrapper(activity))
        assertEquals(activity, wrapped.findActivity())
    }
}
