package com.example

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.os.Looper
import java.time.Duration
import androidx.credentials.Credential
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialUnsupportedException
import androidx.credentials.exceptions.NoCredentialException
import androidx.fragment.app.FragmentActivity
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.DuesEntity
import com.example.data.local.DuesSyncStatus
import com.example.data.local.PendingPaymentEntity
import com.example.data.local.ResidentEntity
import com.example.data.local.toDuesEntity
import com.example.data.local.toEntity
import com.example.data.model.MANUAL_UID_PREFIX
import com.example.data.model.Payment
import com.example.data.model.Resident
import com.example.data.remote.FirestoreProvider
import com.example.data.repository.AuthRepository
import com.example.data.repository.AuthSignInOutcome
import com.example.data.repository.AuthState
import com.example.data.repository.BlokCeRepository
import com.example.data.repository.ConnectivityObserver
import com.example.data.repository.DuesSyncRepository
import com.example.data.repository.GoogleCredentialGateway
import com.example.data.repository.SharedPrefsAuthSessionStorage
import com.example.data.repository.StoredAuthSession
import com.example.data.repository.SubmissionOutcome
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.auth
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RepositoryAuthAndRoomSyncTest {

    private lateinit var context: Context

    @Before
    fun setupFirebaseIfNeeded() {
        context = ApplicationProvider.getApplicationContext()
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }
        Firebase.auth.signOut()
    }

    @Test
    fun residentDao_crudOrderingAndReplaceAllWorkCleanly() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val residentDao = db.residentDao()
            val residentB = ResidentEntity(
                id = "u_b",
                userId = "u_b",
                username = "andi.ce10",
                name = "Andi",
                house = "CE-10",
                phone = "0811111",
                email = "andi@example.com",
                role = "member",
                roleLabel = "Warga",
                hidmatEnabled = false
            )
            val residentA = ResidentEntity(
                id = "u_a",
                userId = "u_a",
                username = "budi.ce02",
                name = "Budi",
                house = "CE-02",
                phone = "0822222",
                email = "budi@example.com",
                role = "admin",
                roleLabel = "Admin",
                hidmatEnabled = true
            )

            residentDao.upsertResidents(listOf(residentB, residentA))
            assertEquals(2, residentDao.getResidentsCount())

            val ordered = residentDao.getAllResidentsOnce()
            assertEquals(listOf("CE-02", "CE-10"), ordered.map { it.house })
            assertEquals("Budi", residentDao.getResidentById("u_a")?.name)
            assertEquals("Andi", residentDao.observeResident("u_b").first()?.name)

            val residentC = residentA.copy(id = "u_c", userId = "u_c", house = "CE-05", name = "Cici")
            residentDao.replaceAllResidents(listOf(residentC))
            val afterReplace = residentDao.observeAllResidents().first()
            assertEquals(1, afterReplace.size)
            assertEquals("u_c", afterReplace.first().userId)

            residentDao.deleteResidentById("u_c")
            assertEquals(0, residentDao.getResidentsCount())
        } finally {
            db.close()
        }
    }

    @Test
    fun duesDao_preservesPendingSyncRowsWhenReplacingCloudSnapshots() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val duesDao = db.duesDao()
            val uid = "uid_resident_1"
            val syncedOld = DuesEntity(
                id = "${uid}_2026-10_iuran",
                userId = uid,
                month = "2026-10",
                type = "iuran",
                amount = 50_000L,
                status = "paid",
                dateLabel = "05 Okt 2026",
                method = "Transfer DANA",
                note = "Lunas",
                syncStatus = DuesSyncStatus.SYNCED,
                lastSyncedAtMillis = 1_000L,
                localUpdatedAtMillis = 1_000L
            )
            val pendingOffline = DuesEntity(
                id = "${uid}_2026-11_iuran",
                userId = uid,
                month = "2026-11",
                type = "iuran",
                amount = 50_000L,
                status = "pending",
                dateLabel = "20 Nov 2026",
                method = "Transfer DANA",
                note = "Offline antrean",
                syncStatus = DuesSyncStatus.PENDING_UPLOAD,
                lastSyncedAtMillis = 0L,
                localUpdatedAtMillis = 2_000L
            )

            duesDao.upsertDuesList(listOf(syncedOld, pendingOffline))
            assertEquals(1, duesDao.observePendingSyncCount(uid).first())

            // Cloud snapshot arrives with "unpaid" for 2026-11; must NOT clobber PENDING_UPLOAD
            val cloudUnpaid = pendingOffline.copy(
                status = "unpaid",
                method = "AUTO_MONTHLY",
                syncStatus = DuesSyncStatus.SYNCED,
                lastSyncedAtMillis = 3_000L
            )
            val cloudNew = syncedOld.copy(
                id = "${uid}_2026-09_iuran",
                month = "2026-09"
            )
            duesDao.replaceUserDuesKeepingPending(uid, listOf(cloudUnpaid, cloudNew))

            val userDues = duesDao.getDuesForUserOnce(uid)
            assertEquals(2, userDues.size)
            val novRow = duesDao.getDuesById("${uid}_2026-11_iuran")
            assertEquals(DuesSyncStatus.PENDING_UPLOAD, novRow?.syncStatus)
            assertEquals("pending", novRow?.status)
            assertEquals("Transfer DANA", novRow?.method)
            assertNull(duesDao.getDuesById("${uid}_2026-10_iuran"))
            assertNotNull(duesDao.getDuesById("${uid}_2026-09_iuran"))

            // Mark pending as synced cleanly
            duesDao.updateSyncMetadata(pendingOffline.id, DuesSyncStatus.SYNCED, 4_000L)
            assertEquals(0, duesDao.observePendingSyncCount(uid).first())
        } finally {
            db.close()
        }
    }

    @Test
    fun duesEntity_domainMapperRoundtripsPreserveSyncState() {
        val payment = Payment(
            id = "u1_2026-11_hidmat",
            userId = "u1",
            month = "2026-11",
            type = "hidmat",
            amount = 25_000L,
            status = "pending",
            dateLabel = "20 Nov 2026",
            method = "QRIS",
            note = "Sedekah hidmat",
            offlineQueued = true
        )
        val duesEntity = payment.toDuesEntity()
        assertEquals(DuesSyncStatus.PENDING_UPLOAD, duesEntity.syncStatus)
        val mappedBack = duesEntity.toDomain()
        assertEquals(payment.id, mappedBack.id)
        assertEquals(payment.amount, mappedBack.amount)
        assertTrue(mappedBack.offlineQueued)

        val pendingEntity = PendingPaymentEntity(
            id = "u2_2026-11_iuran",
            userId = "u2",
            month = "2026-11",
            type = "iuran",
            amount = 50_000L,
            dateLabel = "21 Nov 2026",
            method = "Tunai",
            note = "Bayar ke bendahara",
            queuedAtMillis = 999L
        )
        val fromPending = pendingEntity.toDuesEntity()
        assertEquals(DuesSyncStatus.PENDING_UPLOAD, fromPending.syncStatus)
        assertEquals("pending", fromPending.status)
        assertEquals(999L, fromPending.localUpdatedAtMillis)
    }

    @Test
    fun roomMigration5To6_createsDuesTableAndIndicesNonDestructively() {
        val dbName = "migration_5_6_test.db"
        context.deleteDatabase(dbName)
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(5) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS `residents` (`userId` TEXT NOT NULL PRIMARY KEY, `name` TEXT NOT NULL)")
                        db.execSQL("INSERT INTO `residents` (`userId`, `name`) VALUES ('u_keep', 'Warga Tetap')")
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        try {
            val sqlite = helper.writableDatabase
            AppDatabase.MIGRATION_5_6.migrate(sqlite)

            sqlite.query("SELECT name FROM sqlite_master WHERE type='table' AND name='dues'").use { c ->
                assertTrue(c.moveToFirst())
            }
            val expectedIndices = listOf(
                "index_dues_userId",
                "index_dues_month",
                "index_dues_month_status",
                "index_dues_syncStatus"
            )
            for (indexName in expectedIndices) {
                sqlite.query("SELECT name FROM sqlite_master WHERE type='index' AND name=?", arrayOf(indexName))
                    .use { c ->
                        assertTrue("Expected index $indexName to exist", c.moveToFirst())
                    }
            }
            sqlite.query("SELECT name FROM residents WHERE userId='u_keep'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("Warga Tetap", c.getString(0))
            }
        } finally {
            helper.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun sharedPrefsAuthSessionStorage_persistsReadsAndClearsSessionState() = runBlocking {
        val storage = SharedPrefsAuthSessionStorage(context)
        storage.clearSession()
        assertNull(storage.readSession())
        assertNull(storage.observeSession().first())

        val session = StoredAuthSession(
            uid = "google_uid_42",
            email = "warga42@gmail.com",
            displayName = "Warga Empat Dua",
            isEmailVerified = true,
            lastAuthenticatedAtMillis = 123_456L
        )
        storage.saveSession(session)

        assertEquals(session, storage.readSession())
        assertEquals(session, storage.observeSession().first())

        val reloadedStorage = SharedPrefsAuthSessionStorage(context)
        assertEquals(session, reloadedStorage.readSession())

        storage.clearSession()
        assertNull(storage.readSession())
        assertNull(storage.observeSession().first())
    }

    @Test
    fun authRepository_handlesGatewayErrorsCancellationEmptyTokenAndSignOut() = runBlocking {
        val storage = SharedPrefsAuthSessionStorage(context)
        storage.clearSession()
        storage.saveSession(
            StoredAuthSession(
                uid = "stale_uid",
                email = "stale@gmail.com",
                displayName = "Stale",
                isEmailVerified = true,
                lastAuthenticatedAtMillis = 500L
            )
        )

        val clearedCount = intArrayOf(0)
        var gatewayBehavior: (suspend (Activity, GetCredentialRequest) -> Credential) = { _, _ ->
            throw GetCredentialUnsupportedException("Unsupported")
        }
        val fakeGateway = object : GoogleCredentialGateway {
            override suspend fun getCredential(activity: Activity, request: GetCredentialRequest): Credential {
                return gatewayBehavior(activity, request)
            }

            override suspend fun clearCredentialState(context: Context) {
                clearedCount[0]++
            }
        }

        val repo = AuthRepository(
            context = context,
            firebaseAuth = Firebase.auth,
            sessionStorage = storage,
            credentialGateway = fakeGateway
        )
        try {
            shadowOf(Looper.getMainLooper()).idle()

            // Non-activity context silently cancels auto sign-in
            assertEquals(AuthSignInOutcome.Cancelled, repo.attemptAutoSignIn(context))

            // Non-activity context returns clear error for interactive sign-in
            val noActivityOutcome = repo.signInWithGoogle(context)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(noActivityOutcome is AuthSignInOutcome.Failure)
            assertTrue(repo.authState.value is AuthState.Error)
            repo.clearError()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(AuthState.Unauthenticated, repo.authState.value)

            val activity = Robolectric.buildActivity(FragmentActivity::class.java).get()

            // Unsupported Credential Manager maps cleanly to Failure + Error state
            gatewayBehavior = { _, _ -> throw GetCredentialUnsupportedException("No GMS") }
            val unsupportedOutcome = repo.signInWithGoogle(activity)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(unsupportedOutcome is AuthSignInOutcome.Failure)
            assertTrue(repo.authState.value is AuthState.Error)

            // Fallback triggers after NoCredentialException and reports no account error
            var attemptCount = 0
            gatewayBehavior = { _, _ ->
                attemptCount++
                throw NoCredentialException("Empty account list")
            }
            val noCredOutcome = repo.signInWithGoogle(activity)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(noCredOutcome is AuthSignInOutcome.Failure)
            assertEquals(2, attemptCount)

            // User-recognized credential rejection
            gatewayBehavior = { _, _ ->
                CustomCredential("com.unknown.TYPE", Bundle())
            }
            val badCredOutcome = repo.signInWithGoogle(activity)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(badCredOutcome is AuthSignInOutcome.Failure)

            // Blank ID token rejection
            val blankTokenOutcome = repo.exchangeGoogleIdToken("   ")
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(blankTokenOutcome is AuthSignInOutcome.Failure)

            // Sign out clears credential state & persisted storage inside NonCancellable
            storage.saveSession(
                StoredAuthSession("u1", "a@b.com", "A", true, 1L)
            )
            var beforeCalled = false
            repo.signOut(context) { beforeCalled = true }
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(beforeCalled)
            assertEquals(1, clearedCount[0])
            assertNull(storage.readSession())
            assertEquals(AuthState.Unauthenticated, repo.authState.value)

            // Ensure CancellationException branch stays well-typed (user cancelled after >700ms)
            gatewayBehavior = { _, _ ->
                ShadowSystemClock.advanceBy(Duration.ofMillis(750))
                throw GetCredentialCancellationException("User backed out")
            }
            val cancelOutcome = repo.signInWithGoogle(activity)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(AuthSignInOutcome.Cancelled, cancelOutcome)
            assertEquals(AuthState.Unauthenticated, repo.authState.value)
        } finally {
            repo.dispose()
        }
    }

    @Test
    fun duesSyncRepository_queuesDuesOfflineMigratesAndClearsCaches() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val residentDao = db.residentDao()
            val duesDao = db.duesDao()
            val legacyDao = db.blokCeDao()
            val firestore = FirestoreProvider.getDb(context)
            val connectivity = ConnectivityObserver(context)
            val duesSyncRepo = DuesSyncRepository(
                db = firestore,
                residentDao = residentDao,
                duesDao = duesDao,
                connectivity = connectivity,
                legacyDao = legacyDao,
                auth = Firebase.auth
            )

            residentDao.upsertResident(
                Resident(
                    id = "${MANUAL_UID_PREFIX}acc_5",
                    userId = "${MANUAL_UID_PREFIX}acc_5",
                    username = "rini.ce05",
                    name = "Rini",
                    house = "Blok CE-05"
                ).toEntity()
            )
            assertEquals("Rini", duesSyncRepo.observeLocalResident("${MANUAL_UID_PREFIX}acc_5").first()?.name)

            val manualUid = "${MANUAL_UID_PREFIX}acc_5"
            val outcome = duesSyncRepo.submitDuesPaymentOfflineFirst(
                month = "2026-11",
                types = listOf("iuran" to 50_000L, "hidmat" to 25_000L),
                method = "Transfer DANA",
                note = "Offline mode bayar",
                manualUserId = manualUid
            )
            assertTrue(outcome.isSuccess)
            assertEquals(SubmissionOutcome.QUEUED_OFFLINE, outcome.getOrThrow())

            assertEquals(2, duesSyncRepo.observePendingSyncCount(manualUid).first())
            val localDues = duesSyncRepo.observeLocalDuesForUser(manualUid).first()
            assertEquals(2, localDues.size)
            assertTrue(localDues.all { it.offlineQueued && it.status == "pending" })
            assertEquals(2, legacyDao.getPendingPaymentsOnce(manualUid).size)

            // Bind manual account to Google UID -> pending dues migrate to Firebase UID
            duesSyncRepo.migrateManualPendingDues(manualUid, "firebase_uid_rini")
            assertEquals(0, duesSyncRepo.observePendingSyncCount(manualUid).first())
            assertEquals(2, duesSyncRepo.observePendingSyncCount("firebase_uid_rini").first())
            assertEquals(2, legacyDao.getPendingPaymentsOnce("firebase_uid_rini").size)

            duesSyncRepo.clearCaches()
            assertEquals(0, residentDao.getResidentsCount())
            assertTrue(duesSyncRepo.observeLocalAllDues().first().isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun blokCeRepository_mirrorsOfflineSubmissionsAndCacheClearingToDedicatedDaos() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val residentDao = db.residentDao()
            val duesDao = db.duesDao()
            val blokCeDao = db.blokCeDao()
            val repo = BlokCeRepository(
                db = FirestoreProvider.getDb(context),
                dao = blokCeDao,
                connectivity = ConnectivityObserver(context),
                auth = Firebase.auth,
                residentDao = residentDao,
                duesDao = duesDao
            )

            val manualUid = "${MANUAL_UID_PREFIX}acc_9"
            val res = repo.submitPayment(
                month = "2026-11",
                types = listOf("iuran" to 50_000L),
                method = "QRIS",
                note = "Via BlokCeRepository",
                manualUserId = manualUid
            )
            assertTrue(res.isSuccess)
            assertEquals(SubmissionOutcome.QUEUED_OFFLINE, res.getOrThrow())

            val mirroredDue = duesDao.getDuesById("${manualUid}_2026-11_iuran")
            assertNotNull(mirroredDue)
            assertEquals(DuesSyncStatus.PENDING_UPLOAD, mirroredDue?.syncStatus)
            assertEquals("QRIS", mirroredDue?.method)

            residentDao.upsertResident(
                ResidentEntity(
                    id = manualUid,
                    userId = manualUid,
                    username = "tes",
                    name = "Tes",
                    house = "CE-09",
                    phone = "",
                    email = "",
                    role = "member",
                    roleLabel = "Warga",
                    hidmatEnabled = false
                )
            )
            repo.clearSensitiveLocalCaches()
            assertEquals(0, residentDao.getResidentsCount())
            assertTrue(duesDao.observeAllDues().first().isEmpty())
        } finally {
            db.close()
        }
    }
}
