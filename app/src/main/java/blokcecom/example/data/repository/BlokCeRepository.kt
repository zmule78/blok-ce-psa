package com.example.data.repository

import com.example.data.local.BlokCeDao
import com.example.data.local.BudgetPlanEntity
import com.example.data.local.DanaLiveEventEntity
import com.example.data.local.DuesDao
import com.example.data.local.DuesEntity
import com.example.data.local.DuesSyncStatus
import com.example.data.local.FinanceEntryEntity
import com.example.data.local.GlobalKasSummaryEntity
import com.example.data.local.ManagedAccountEntity
import com.example.data.local.PendingPaymentEntity
import com.example.data.local.ResidentDao
import com.example.data.local.toDuesEntity
import com.example.data.local.toEntity
import com.example.data.model.AUTO_BILL_METHOD
import com.example.data.model.ActivityLog
import com.example.data.model.AdminInvite
import com.example.data.model.AdminRecord
import com.example.data.model.Announcement
import com.example.data.model.BudgetPlan
import com.example.data.model.DanaWebhookConfig
import com.example.data.model.DanaWebhookEvent
import com.example.data.model.DuesStatus
import com.example.data.model.FinanceEntry
import com.example.data.model.GlobalKasSummary
import com.example.data.model.KasSyncAuditReport
import com.example.data.model.KasSyncIntegrityState
import com.example.data.model.MANUAL_UID_PREFIX
import com.example.data.model.MAX_DELEGATED_ADMINS_BY_PENGURUS
import com.example.data.model.ManagedAccount
import com.example.data.model.MonthlySummary
import com.example.data.model.PRIMARY_ADMIN_EMAIL
import com.example.data.model.Payment
import com.example.data.model.PushEventType
import com.example.data.model.PushNotificationDispatch
import com.example.data.model.Resident
import com.example.data.model.SystemSettings
import com.example.data.model.UserPresence
import com.example.auth.UserAuthService
import com.example.security.PasswordHasher
import com.example.data.model.buildKasSyncAuditComparison
import com.example.data.model.computeFinanceSummary
import com.example.data.model.computeFundRecap
import com.example.data.model.computeMonthSummary
import com.example.data.model.currentBillingPeriodCode
import com.example.data.model.formatRupiah
import com.example.data.model.isWithinBillingHorizon
import com.example.data.model.monthLabel
import com.example.data.model.resolveAdminStatus
import com.example.data.model.resolveTariffForMonth
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.Query
import com.example.data.remote.OperationType
import com.example.data.remote.handleFirestoreError
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.WriteBatch
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale
import kotlin.random.Random

enum class SubmissionOutcome {
    SENT_CLOUD,
    QUEUED_OFFLINE
}

data class SyncSummary(
    val uploadedCount: Int,
    val remainingPendingCount: Int,
    val downloadedRecordsCount: Int,
    val syncedAtMillis: Long = System.currentTimeMillis()
)

class BlokCeRepository(
    private val db: FirebaseFirestore,
    private val dao: BlokCeDao,
    private val connectivity: ConnectivityObserver,
    private val auth: FirebaseAuth = Firebase.auth,
    private val residentDao: ResidentDao? = null,
    private val duesDao: DuesDao? = null
) {
    internal val firestoreInstance: FirebaseFirestore
        get() = db

    companion object {
        const val BOOTSTRAPPED_ADMIN_EMAIL = PRIMARY_ADMIN_EMAIL
        const val MAX_RESIDENT_QUERY_LIMIT = 2500L
        const val MAX_USER_PAYMENTS_LIMIT = 300L
        const val MAX_MONTH_PAYMENTS_LIMIT = 4000L
        const val RESIDENT_PAGE_SIZE = 500L
        const val PRESENCE_HEARTBEAT_COOLDOWN_MS = 45_000L
        const val NAV_LOG_COOLDOWN_MS = 60_000L
    }

    private val syncMutex = Mutex()

    @Volatile
    private var lastPresenceHeartbeatAtMs: Long = 0L

    @Volatile
    private var lastPresenceScreen: String = ""

    @Volatile
    private var lastPresenceOnline: Boolean? = null

    @Volatile
    private var lastNavLogAtMs: Long = 0L

    @Volatile
    private var lastNavLogScreen: String = ""

    private val backfilledManualIndexIds = Collections.synchronizedSet(mutableSetOf<String>())

    private fun buildManualLoginIndexPayload(account: ManagedAccount): Map<String, Any> = mapOf(
        "accountId" to account.effectiveId,
        "username" to account.username,
        "passwordSalt" to account.passwordSalt,
        "passwordHash" to account.passwordHash,
        "active" to account.active,
        "name" to account.name,
        "house" to account.house,
        "phone" to account.phone,
        "role" to account.role,
        "roleLabel" to account.roleLabel,
        "hidmatEnabled" to account.hidmatEnabled,
        "registeredEmail" to account.registeredEmail,
        "emailActivated" to account.emailActivated,
        "boundGoogleUid" to account.boundGoogleUid,
        "createdByUid" to account.createdByUid,
        "updatedAt" to FieldValue.serverTimestamp()
    )

    private fun appendManualLoginIndexWrites(
        batch: WriteBatch,
        previous: ManagedAccount?,
        updated: ManagedAccount
    ) {
        if (previous != null && previous.username != updated.username) {
            val oldUsernameDoc = PasswordHasher.usernameLookupId(previous.username)
            if (oldUsernameDoc.isNotBlank()) {
                batch.delete(db.collection("manual_login_index").document(oldUsernameDoc))
            }
        }
        if (previous != null &&
            previous.registeredEmail.isNotBlank() &&
            !previous.registeredEmail.equals(updated.registeredEmail, ignoreCase = true)
        ) {
            val oldEmailDoc = PasswordHasher.emailLookupId(previous.registeredEmail)
            if (oldEmailDoc.isNotBlank()) {
                batch.delete(db.collection("manual_login_index").document(oldEmailDoc))
            }
        }
        val usernameDoc = PasswordHasher.usernameLookupId(updated.username)
        if (usernameDoc.isNotBlank()) {
            batch.set(
                db.collection("manual_login_index").document(usernameDoc),
                buildManualLoginIndexPayload(updated)
            )
        }
        val cleanEmail = updated.registeredEmail.trim().lowercase(Locale.ROOT)
        if (cleanEmail.isNotBlank()) {
            val emailDoc = PasswordHasher.emailLookupId(cleanEmail)
            if (emailDoc.isNotBlank()) {
                batch.set(
                    db.collection("manual_login_index").document(emailDoc),
                    buildManualLoginIndexPayload(updated.copy(registeredEmail = cleanEmail))
                )
            }
        }
    }

    private suspend fun ensureManualLoginIndexForAccounts(accounts: List<ManagedAccount>) {
        if (!isBootstrappedAdmin(auth.currentUser) || !connectivity.isCurrentlyOnline()) return
        val pending = accounts.filter { acc ->
            acc.effectiveId.isNotBlank() && backfilledManualIndexIds.add(acc.effectiveId)
        }
        if (pending.isEmpty()) return
        pending.chunked(120).forEach { chunk ->
            try {
                val batch = db.batch()
                var hasOps = false
                chunk.forEach { acc ->
                    if (PasswordHasher.usernameLookupId(acc.username).isNotBlank()) {
                        appendManualLoginIndexWrites(batch, previous = null, updated = acc)
                        hasOps = true
                    }
                }
                if (hasOps) {
                    batch.commit().await()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                chunk.forEach { backfilledManualIndexIds.remove(it.effectiveId) }
            }
        }
    }

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("Pengguna harus login dengan Google terlebih dahulu.")
    }

    private fun isBootstrappedAdmin(user: FirebaseUser?): Boolean {
        return user != null &&
            user.isEmailVerified &&
            user.email.equals(BOOTSTRAPPED_ADMIN_EMAIL, ignoreCase = true)
    }

    private fun formattedToday(): String =
        SimpleDateFormat("dd MMM yyyy", Locale("id", "ID")).format(Date())

    fun observeOnlineStatus(): Flow<Boolean> = connectivity.observeOnlineStatus()

    fun observeCachedSettings(): Flow<SystemSettings> =
        dao.observeSettings().map { it?.toDomain() ?: SystemSettings() }

    fun observeCachedResident(uid: String): Flow<Resident?> =
        dao.observeResident(uid).map { it?.toDomain() }

    fun observeCachedAllResidents(): Flow<List<Resident>> =
        dao.observeAllResidents().map { list -> list.map { it.toDomain() } }

    fun observeCachedUserPayments(uid: String): Flow<List<Payment>> =
        dao.observeUserPayments(uid).map { list -> list.map { it.toDomain() } }

    fun observeCachedAllPayments(): Flow<List<Payment>> =
        dao.observeAllPayments().map { list -> list.map { it.toDomain() } }

    fun observeCachedAnnouncements(): Flow<List<Announcement>> =
        dao.observeAnnouncements().map { list -> list.map { it.toDomain() } }

    fun observeCachedMonthlySummary(month: String): Flow<MonthlySummary?> =
        dao.observeMonthlySummary(month).map { it?.toDomain() }

    fun observePendingOfflinePayments(uid: String): Flow<List<Payment>> =
        dao.observePendingPayments(uid).map { list -> list.map { it.toDomain() } }

    fun observeCachedManagedAccounts(): Flow<List<ManagedAccount>> =
        dao.observeAllManagedAccounts().map { list -> list.map { it.toDomain() } }

    fun observeCachedManagedAccount(accountId: String): Flow<ManagedAccount?> =
        dao.observeManagedAccount(accountId).map { it?.toDomain() }

    fun observeCachedManagedAccountByBoundUid(uid: String): Flow<ManagedAccount?> =
        dao.observeManagedAccountByBoundUid(uid).map { it?.toDomain() }

    fun observeCachedFinanceEntries(): Flow<List<FinanceEntry>> =
        dao.observeFinanceEntries().map { list -> list.map { it.toDomain() } }

    fun observeCachedBudgetPlans(): Flow<List<BudgetPlan>> =
        dao.observeBudgetPlans().map { list -> list.map { it.toDomain() } }

    fun observeCachedGlobalKasSummary(): Flow<GlobalKasSummary> =
        dao.observeGlobalKasSummary().map { it?.toDomain() ?: GlobalKasSummary() }

    fun observeDanaLiveEvents(): Flow<List<DanaLiveEventEntity>> =
        dao.observeDanaLiveEvents()

    suspend fun clearDanaLiveEvents() {
        dao.clearDanaLiveEvents()
    }

    suspend fun clearSensitiveLocalCaches() {
        dao.clearAllResidentsCache()
        dao.clearAllPaymentsCache()
        residentDao?.clearResidents()
        duesDao?.clearAllDues()
    }

    fun observeSystemSettings(): Flow<SystemSettings> = flow {
        requireUserId()
        val path = "system_settings/config"
        emitAll(
            db.collection("system_settings").document("config")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObject(
                        SystemSettings::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ) ?: SystemSettings()
                }
                .onEach { settings -> dao.upsertSettings(settings.toEntity()) }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser != null) {
                        handleFirestoreError(ex, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observeGlobalKasSummary(): Flow<GlobalKasSummary> = flow {
        requireUserId()
        val path = "system_settings/kas_summary"
        emitAll(
            db.collection("system_settings").document("kas_summary")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObject(
                        GlobalKasSummary::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ) ?: GlobalKasSummary()
                }
                .onEach { summary -> dao.upsertGlobalKasSummary(summary.toEntity()) }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser != null) {
                        handleFirestoreError(ex, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    suspend fun recomputeAndPublishGlobalKasSummary(
        actorName: String = "",
        source: Source = Source.DEFAULT
    ): Result<GlobalKasSummary> {
        val path = "system_settings/kas_summary"
        return try {
            requireUserId()
            val paidSnap = db.collection("payments")
                .whereEqualTo("status", "paid")
                .limit(MAX_MONTH_PAYMENTS_LIMIT)
                .get(source)
                .await()
            val paidPayments = paidSnap.toObjects(
                Payment::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )
            if (paidPayments.isNotEmpty()) {
                dao.upsertPayments(paidPayments.map { it.toEntity() })
            }
            var totalIuran = 0L
            var totalHidmat = 0L
            val byMonth = linkedMapOf<String, Long>()
            for (pay in paidPayments) {
                val safeAmt = pay.amount.coerceAtLeast(0L)
                if (pay.type == "hidmat") {
                    totalHidmat += safeAmt
                } else {
                    totalIuran += safeAmt
                }
                if (pay.month.isNotBlank()) {
                    byMonth[pay.month] = (byMonth[pay.month] ?: 0L) + safeAmt
                }
            }
            val totalAll = totalIuran + totalHidmat
            val safeActor = actorName.trim().take(120).ifBlank { "Admin Blok CE PSA" }
            val summary = GlobalKasSummary(
                id = "kas_summary",
                allTimePaidIuran = totalIuran,
                allTimePaidHidmat = totalHidmat,
                allTimePaidTotal = totalAll,
                paidByMonth = byMonth,
                updatedByName = safeActor
            )
            db.collection("system_settings").document("kas_summary").set(
                mapOf(
                    "allTimePaidIuran" to totalIuran,
                    "allTimePaidHidmat" to totalHidmat,
                    "allTimePaidTotal" to totalAll,
                    "paidByMonth" to byMonth,
                    "updatedByName" to safeActor,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            dao.upsertGlobalKasSummary(summary.toEntity())
            Result.success(summary)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun forceRefreshKasDashboardAndAudit(
        selectedMonth: String,
        isAdmin: Boolean,
        actorName: String = ""
    ): Result<KasSyncAuditReport> {
        return try {
            val uid = requireUserId()
            val localSettings = dao.observeSettings().firstOrNull()?.toDomain() ?: SystemSettings()
            val localKasSummary = dao.observeGlobalKasSummary().firstOrNull()?.toDomain() ?: GlobalKasSummary()
            val localEntries = dao.observeFinanceEntries().firstOrNull()?.map { it.toDomain() }.orEmpty()
            val localPlans = dao.observeBudgetPlans().firstOrNull()?.map { it.toDomain() }.orEmpty()
            val localPaidOverride = if (isAdmin) {
                dao.observeAllPayments().firstOrNull()
                    ?.map { it.toDomain() }
                    ?.filter { it.status == "paid" }
                    ?.sumOf { it.amount }
            } else {
                null
            }

            if (!connectivity.isCurrentlyOnline()) {
                val localComputed = computeFinanceSummary(
                    selectedMonth = selectedMonth,
                    entries = localEntries,
                    payments = emptyList(),
                    budgetPlans = localPlans,
                    globalKasSummary = localKasSummary,
                    useGlobalSummary = true
                )
                return Result.success(
                    KasSyncAuditReport(
                        integrityState = KasSyncIntegrityState.OFFLINE,
                        lastSuccessfulSyncAtMillis = 0L,
                        lastAuditCheckedAtMillis = System.currentTimeMillis(),
                        lastSyncedActorName = localKasSummary.updatedByName.ifBlank { localSettings.kasSystemUpdatedBy },
                        kasPolicyTitle = localSettings.kasSystemTitle.ifBlank { "Sistem Kas Blok CE PSA" },
                        kasPolicyUpdatedLabel = localSettings.kasSystemUpdatedLabel,
                        serverKasBalance = localComputed.currentKasBalance,
                        localKasBalance = localComputed.currentKasBalance,
                        serverPaidTotal = localPaidOverride ?: localKasSummary.effectiveAllTimePaidTotal,
                        localPaidTotal = localPaidOverride ?: localKasSummary.effectiveAllTimePaidTotal,
                        statusMessage = "Perangkat sedang offline — menampilkan cache lokal Room SQLite."
                    )
                )
            }

            // 1. Fetch authoritative config from Firestore SERVER
            val serverSettings = db.collection("system_settings").document("config")
                .get(Source.SERVER)
                .await()
                .toObject(SystemSettings::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: SystemSettings()
            dao.upsertSettings(serverSettings.toEntity())

            // 2. If Admin, replace Room payments cache from Firestore SERVER & publish GlobalKasSummary
            if (isAdmin) {
                val monthPays = db.collection("payments")
                    .whereEqualTo("month", selectedMonth)
                    .limit(MAX_MONTH_PAYMENTS_LIMIT)
                    .get(Source.SERVER)
                    .await()
                    .toObjects(Payment::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                val pendingPays = db.collection("payments")
                    .whereEqualTo("status", "pending")
                    .limit(500L)
                    .get(Source.SERVER)
                    .await()
                    .toObjects(Payment::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                val paidPays = db.collection("payments")
                    .whereEqualTo("status", "paid")
                    .limit(MAX_MONTH_PAYMENTS_LIMIT)
                    .get(Source.SERVER)
                    .await()
                    .toObjects(Payment::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)

                val mergedPayments = linkedMapOf<String, Payment>()
                paidPays.forEach { if (it.id.isNotBlank()) mergedPayments[it.id] = it }
                monthPays.forEach { if (it.id.isNotBlank()) mergedPayments[it.id] = it }
                pendingPays.forEach { if (it.id.isNotBlank()) mergedPayments[it.id] = it }
                dao.replaceAllPayments(mergedPayments.values.map { it.toEntity() })
                val syncNow = System.currentTimeMillis()
                duesDao?.replaceMonthDuesKeepingPending(
                    selectedMonth,
                    monthPays.map { it.toDuesEntity(syncStatus = DuesSyncStatus.SYNCED, lastSyncedAtMillis = syncNow) }
                )

                var totalIuran = 0L
                var totalHidmat = 0L
                val byMonth = linkedMapOf<String, Long>()
                for (pay in paidPays) {
                    val safeAmt = pay.amount.coerceAtLeast(0L)
                    if (pay.type == "hidmat") {
                        totalHidmat += safeAmt
                    } else {
                        totalIuran += safeAmt
                    }
                    if (pay.month.isNotBlank()) {
                        byMonth[pay.month] = (byMonth[pay.month] ?: 0L) + safeAmt
                    }
                }
                val safeActor = actorName.trim().take(120).ifBlank { "Admin Blok CE PSA" }
                val published = GlobalKasSummary(
                    id = "kas_summary",
                    allTimePaidIuran = totalIuran,
                    allTimePaidHidmat = totalHidmat,
                    allTimePaidTotal = totalIuran + totalHidmat,
                    paidByMonth = byMonth,
                    updatedByName = safeActor
                )
                db.collection("system_settings").document("kas_summary").set(
                    mapOf(
                        "allTimePaidIuran" to totalIuran,
                        "allTimePaidHidmat" to totalHidmat,
                        "allTimePaidTotal" to published.allTimePaidTotal,
                        "paidByMonth" to byMonth,
                        "updatedByName" to safeActor,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                dao.upsertGlobalKasSummary(published.toEntity())
            } else {
                val ownPaySnap = db.collection("payments")
                    .whereEqualTo("userId", uid)
                    .limit(MAX_USER_PAYMENTS_LIMIT)
                    .get(Source.SERVER)
                    .await()
                val ownPayments = ownPaySnap.toObjects(
                    Payment::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ).sortedByDescending { it.month }
                dao.replaceUserPayments(uid, ownPayments.map { it.toEntity() })
            }

            // 3. Fetch authoritative GlobalKasSummary from Firestore SERVER & overwrite Room
            val serverKasSummary = db.collection("system_settings").document("kas_summary")
                .get(Source.SERVER)
                .await()
                .toObject(GlobalKasSummary::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: GlobalKasSummary()
            dao.upsertGlobalKasSummary(serverKasSummary.toEntity())

            // 4. Fetch FinanceEntries from Firestore SERVER & force-overwrite Room
            val serverEntries = db.collection("finance_entries")
                .limit(500L)
                .get(Source.SERVER)
                .await()
                .toObjects(FinanceEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                .sortedWith(
                    compareByDescending<FinanceEntry> { it.createdAt?.seconds ?: 0L }
                        .thenByDescending { it.month }
                        .thenByDescending { it.id }
                )
            dao.replaceAllFinanceEntries(serverEntries.map { it.toEntity() })

            // 5. Fetch BudgetPlans from Firestore SERVER & force-overwrite Room
            val serverPlans = db.collection("budget_plans")
                .limit(150L)
                .get(Source.SERVER)
                .await()
                .toObjects(BudgetPlan::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                .sortedByDescending { it.month }
            dao.replaceAllBudgetPlans(serverPlans.map { it.toEntity() })

            // 6. Refresh MonthlySummary for selectedMonth from SERVER
            runCatching {
                val monthSnap = db.collection("monthly_summaries").document(selectedMonth)
                    .get(Source.SERVER)
                    .await()
                val summary = monthSnap.toObject(
                    MonthlySummary::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
                if (summary != null) {
                    dao.upsertMonthlySummary(summary.toEntity())
                }
            }

            val now = System.currentTimeMillis()
            val report = buildKasSyncAuditComparison(
                localSettings = localSettings,
                serverSettings = serverSettings,
                localKasSummary = localKasSummary,
                serverKasSummary = serverKasSummary,
                localEntries = localEntries,
                serverEntries = serverEntries,
                localBudgetPlans = localPlans,
                serverBudgetPlans = serverPlans,
                localPaidDuesOverride = localPaidOverride,
                selectedMonth = selectedMonth,
                checkedAtMillis = now,
                lastSuccessfulSyncAtMillis = now,
                forcedOverwriteApplied = true
            )
            Result.success(report)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, "kas_force_refresh")
            Result.failure(e)
        }
    }

    suspend fun checkServerKasSyncParity(
        selectedMonth: String,
        isAdmin: Boolean,
        lastSuccessfulSyncAtMillis: Long
    ): Result<KasSyncAuditReport> {
        return try {
            requireUserId()
            val localSettings = dao.observeSettings().firstOrNull()?.toDomain() ?: SystemSettings()
            val localKasSummary = dao.observeGlobalKasSummary().firstOrNull()?.toDomain() ?: GlobalKasSummary()
            val localEntries = dao.observeFinanceEntries().firstOrNull()?.map { it.toDomain() }.orEmpty()
            val localPlans = dao.observeBudgetPlans().firstOrNull()?.map { it.toDomain() }.orEmpty()
            val localPaidOverride = if (isAdmin) {
                dao.observeAllPayments().firstOrNull()
                    ?.map { it.toDomain() }
                    ?.filter { it.status == "paid" }
                    ?.sumOf { it.amount }
            } else {
                null
            }

            if (!connectivity.isCurrentlyOnline()) {
                val localComputed = computeFinanceSummary(
                    selectedMonth = selectedMonth,
                    entries = localEntries,
                    payments = emptyList(),
                    budgetPlans = localPlans,
                    globalKasSummary = localKasSummary,
                    useGlobalSummary = true
                )
                return Result.success(
                    KasSyncAuditReport(
                        integrityState = KasSyncIntegrityState.OFFLINE,
                        lastSuccessfulSyncAtMillis = lastSuccessfulSyncAtMillis,
                        lastAuditCheckedAtMillis = System.currentTimeMillis(),
                        lastSyncedActorName = localKasSummary.updatedByName.ifBlank { localSettings.kasSystemUpdatedBy },
                        kasPolicyTitle = localSettings.kasSystemTitle.ifBlank { "Sistem Kas Blok CE PSA" },
                        kasPolicyUpdatedLabel = localSettings.kasSystemUpdatedLabel,
                        serverKasBalance = localComputed.currentKasBalance,
                        localKasBalance = localComputed.currentKasBalance,
                        serverPaidTotal = localPaidOverride ?: localKasSummary.effectiveAllTimePaidTotal,
                        localPaidTotal = localPaidOverride ?: localKasSummary.effectiveAllTimePaidTotal,
                        statusMessage = "Offline — belum dapat memverifikasi server Firestore."
                    )
                )
            }

            val serverSettings = db.collection("system_settings").document("config")
                .get(Source.SERVER)
                .await()
                .toObject(SystemSettings::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: SystemSettings()
            val serverKasSummary = db.collection("system_settings").document("kas_summary")
                .get(Source.SERVER)
                .await()
                .toObject(GlobalKasSummary::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: GlobalKasSummary()
            val serverEntries = db.collection("finance_entries")
                .limit(500L)
                .get(Source.SERVER)
                .await()
                .toObjects(FinanceEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                .sortedWith(
                    compareByDescending<FinanceEntry> { it.createdAt?.seconds ?: 0L }
                        .thenByDescending { it.month }
                        .thenByDescending { it.id }
                )
            val serverPlans = db.collection("budget_plans")
                .limit(150L)
                .get(Source.SERVER)
                .await()
                .toObjects(BudgetPlan::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                .sortedByDescending { it.month }

            val now = System.currentTimeMillis()
            val report = buildKasSyncAuditComparison(
                localSettings = localSettings,
                serverSettings = serverSettings,
                localKasSummary = localKasSummary,
                serverKasSummary = serverKasSummary,
                localEntries = localEntries,
                serverEntries = serverEntries,
                localBudgetPlans = localPlans,
                serverBudgetPlans = serverPlans,
                localPaidDuesOverride = localPaidOverride,
                selectedMonth = selectedMonth,
                checkedAtMillis = now,
                lastSuccessfulSyncAtMillis = lastSuccessfulSyncAtMillis,
                forcedOverwriteApplied = false
            )
            Result.success(report)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun observeCurrentResident(uid: String): Flow<Resident?> = flow {
        val activeUid = requireUserId()
        val path = "residents/$uid"
        emitAll(
            db.collection("residents").document(uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObject(
                        Resident::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .onEach { resident ->
                    if (resident != null) {
                        val entity = resident.toEntity()
                        dao.upsertResident(entity)
                        residentDao?.upsertResident(entity)
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == activeUid) {
                        handleFirestoreError(ex, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observeAllResidents(): Flow<List<Resident>> = flow {
        val activeUid = requireUserId()
        val path = "residents"
        emitAll(
            db.collection("residents")
                .limit(MAX_RESIDENT_QUERY_LIMIT)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Resident::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedWith(compareBy({ it.house }, { it.name }))
                }
                .onEach { list ->
                    val entities = list.map { it.toEntity() }
                    dao.replaceAllResidents(entities)
                    residentDao?.replaceAllResidents(entities)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == activeUid) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeUserPayments(uid: String): Flow<List<Payment>> = flow {
        val activeUid = requireUserId()
        val path = "payments"
        emitAll(
            db.collection("payments")
                .whereEqualTo("userId", uid)
                .limit(MAX_USER_PAYMENTS_LIMIT)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Payment::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.month }
                }
                .onEach { list ->
                    dao.replaceUserPayments(uid, list.map { it.toEntity() })
                    val now = System.currentTimeMillis()
                    duesDao?.replaceUserDuesKeepingPending(
                        uid,
                        list.map { it.toDuesEntity(syncStatus = DuesSyncStatus.SYNCED, lastSyncedAtMillis = now) }
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == activeUid) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    /**
     * Scoped live listener for Admin monthly operations — avoids streaming 20,000+ historical docs
     * simultaneously while updating Room cleanly per month.
     */
    fun observeMonthPayments(month: String): Flow<List<Payment>> = flow {
        val activeUid = requireUserId()
        val path = "payments"
        emitAll(
            db.collection("payments")
                .whereEqualTo("month", month)
                .limit(MAX_MONTH_PAYMENTS_LIMIT)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Payment::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.dateLabel }
                }
                .onEach { list ->
                    dao.replaceMonthPayments(month, list.map { it.toEntity() })
                    val now = System.currentTimeMillis()
                    duesDao?.replaceMonthDuesKeepingPending(
                        month,
                        list.map { it.toDuesEntity(syncStatus = DuesSyncStatus.SYNCED, lastSyncedAtMillis = now) }
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == activeUid) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    /**
     * Live queue of pending verifications across all months so admins never miss older pending items.
     */
    fun observePendingPaymentsQueue(): Flow<List<Payment>> = flow {
        val activeUid = requireUserId()
        val path = "payments"
        emitAll(
            db.collection("payments")
                .whereEqualTo("status", "pending")
                .limit(500L)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Payment::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .onEach { list ->
                    if (list.isNotEmpty()) {
                        dao.upsertPayments(list.map { it.toEntity() })
                        val now = System.currentTimeMillis()
                        duesDao?.upsertDuesList(
                            list.map { it.toDuesEntity(syncStatus = DuesSyncStatus.SYNCED, lastSyncedAtMillis = now) }
                        )
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == activeUid) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun syncPaymentsForYearPaginated(year: Int): Result<Int> {
        return try {
            requireUserId()
            var totalSynced = 0
            for (m in 1..12) {
                val monthCode = String.format(Locale.US, "%04d-%02d", year, m)
                val snap = db.collection("payments")
                    .whereEqualTo("month", monthCode)
                    .limit(MAX_MONTH_PAYMENTS_LIMIT)
                    .get()
                    .await()
                val items = snap.toObjects(
                    Payment::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
                dao.replaceMonthPayments(monthCode, items.map { it.toEntity() })
                val now = System.currentTimeMillis()
                duesDao?.replaceMonthDuesKeepingPending(
                    monthCode,
                    items.map { it.toDuesEntity(syncStatus = DuesSyncStatus.SYNCED, lastSyncedAtMillis = now) }
                )
                totalSynced += items.size
            }
            Result.success(totalSynced)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, "payments")
            Result.failure(e)
        }
    }

    suspend fun fetchAllResidentsPaginated(pageSize: Long = RESIDENT_PAGE_SIZE): Result<Int> {
        return try {
            requireUserId()
            val all = mutableListOf<Resident>()
            var lastDoc: DocumentSnapshot? = null
            var pages = 0
            while (pages < 10) {
                var query = db.collection("residents")
                    .orderBy(FieldPath.documentId())
                    .limit(pageSize)
                if (lastDoc != null) {
                    query = query.startAfter(lastDoc)
                }
                val snap = query.get().await()
                if (snap.isEmpty) break
                val batch = snap.toObjects(
                    Resident::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
                all.addAll(batch)
                lastDoc = snap.documents.lastOrNull()
                pages++
                if (snap.size() < pageSize) break
            }
            if (all.isNotEmpty()) {
                val sortedEntities = all.sortedWith(compareBy({ it.house }, { it.name })).map { it.toEntity() }
                dao.replaceAllResidents(sortedEntities)
                residentDao?.replaceAllResidents(sortedEntities)
            }
            Result.success(all.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, "residents")
            Result.failure(e)
        }
    }

    fun observeAnnouncements(): Flow<List<Announcement>> = flow {
        val activeUid = requireUserId()
        val path = "announcements"
        emitAll(
            db.collection("announcements")
                .whereEqualTo("published", true)
                .limit(60L)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Announcement::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .onEach { list -> dao.replaceAnnouncements(list.map { it.toEntity() }) }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == activeUid) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeMonthlySummary(month: String): Flow<MonthlySummary?> = flow {
        val activeUid = requireUserId()
        val path = "monthly_summaries/$month"
        emitAll(
            db.collection("monthly_summaries").document(month)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObject(
                        MonthlySummary::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .onEach { summary ->
                    if (summary != null) dao.upsertMonthlySummary(summary.toEntity())
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == activeUid) {
                        handleFirestoreError(ex, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observeManagedAccounts(): Flow<List<ManagedAccount>> = flow {
        val activeUid = requireUserId()
        val path = "managed_accounts"
        emitAll(
            db.collection("managed_accounts")
                .limit(MAX_RESIDENT_QUERY_LIMIT)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ManagedAccount::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedWith(compareByDescending<ManagedAccount> { it.active }.thenBy { it.house }.thenBy { it.name })
                }
                .onEach { list ->
                    dao.replaceAllManagedAccounts(list.map { it.toEntity() })
                    ensureManualLoginIndexForAccounts(list)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == activeUid) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun adminCreateManagedAccount(
        rawUsername: String,
        initialPassword: String,
        name: String,
        house: String,
        phone: String,
        registeredEmail: String,
        hidmatEnabled: Boolean,
        activateImmediately: Boolean
    ): Result<ManagedAccount> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        if (!isBootstrappedAdmin(auth.currentUser)) {
            return Result.failure(
                IllegalStateException("Hanya Admin Utama ($BOOTSTRAPPED_ADMIN_EMAIL) yang dapat membuat & mengaktifkan akun warga.")
            )
        }
        val username = PasswordHasher.normalizeUsername(rawUsername)
        if (!PasswordHasher.isValidUsername(username)) {
            return Result.failure(IllegalArgumentException("Username min 3 karakter (huruf kecil, angka, ., _, -)."))
        }
        if (initialPassword.length < 4) {
            return Result.failure(IllegalArgumentException("Password awal minimal 4 karakter."))
        }
        val cleanName = name.trim().take(120)
        val cleanHouse = house.trim().take(40)
        val cleanPhone = phone.trim().take(30)
        val cleanEmail = registeredEmail.trim().lowercase(Locale.ROOT).take(120)
        if (cleanEmail.isNotBlank()) {
            val emailValidation = UserAuthService(dao, auth, db).validateEmailRegistration(cleanEmail)
            if (!emailValidation.isValid) {
                return Result.failure(IllegalArgumentException(emailValidation.errorMessage ?: "Format email tidak valid."))
            }
        }
        if (cleanName.isBlank() || cleanHouse.isBlank()) {
            return Result.failure(IllegalArgumentException("Nama lengkap dan nomor rumah wajib diisi."))
        }
        if (!connectivity.isCurrentlyOnline()) {
            return Result.failure(
                IllegalStateException("Perangkat sedang offline. Hubungkan internet agar akun tersimpan ke Cloud dan bisa digunakan masuk dari perangkat warga.")
            )
        }

        val path = "managed_accounts"
        return try {
            val dupSnap = db.collection("managed_accounts")
                .whereEqualTo("username", username)
                .limit(1)
                .get()
                .await()
            if (!dupSnap.isEmpty) {
                return Result.failure(IllegalArgumentException("Username @$username sudah terdaftar di Cloud."))
            }
            if (cleanEmail.isNotBlank()) {
                val dupEmailSnap = db.collection("managed_accounts")
                    .whereEqualTo("registeredEmail", cleanEmail)
                    .limit(1)
                    .get()
                    .await()
                if (!dupEmailSnap.isEmpty) {
                    return Result.failure(IllegalArgumentException("Email $cleanEmail sudah terdaftar pada akun lain di Cloud."))
                }
            }

            val accountId = "acc_${System.currentTimeMillis()}_${Random.nextInt(100, 999)}"
            val salt = PasswordHasher.generateSalt()
            val hash = PasswordHasher.hashPassword(initialPassword, salt)
            val payload = mapOf(
                "accountId" to accountId,
                "username" to username,
                "passwordSalt" to salt,
                "passwordHash" to hash,
                "active" to activateImmediately,
                "name" to cleanName,
                "house" to cleanHouse,
                "phone" to cleanPhone,
                "role" to "member",
                "roleLabel" to "Warga / Member",
                "hidmatEnabled" to hidmatEnabled,
                "registeredEmail" to cleanEmail,
                "emailActivated" to false,
                "boundGoogleUid" to "",
                "createdByUid" to uid,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val created = ManagedAccount(
                id = accountId,
                accountId = accountId,
                username = username,
                passwordSalt = salt,
                passwordHash = hash,
                active = activateImmediately,
                name = cleanName,
                house = cleanHouse,
                phone = cleanPhone,
                role = "member",
                roleLabel = "Warga / Member",
                hidmatEnabled = hidmatEnabled,
                registeredEmail = cleanEmail,
                emailActivated = false,
                boundGoogleUid = "",
                createdByUid = uid
            )
            val batch = db.batch()
            batch.set(db.collection("managed_accounts").document(accountId), payload)
            appendManualLoginIndexWrites(batch, previous = null, updated = created)
            batch.commit().await()
            backfilledManualIndexIds.add(accountId)
            dao.upsertManagedAccount(created.toEntity())
            Result.success(created)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun adminSetManagedAccountActive(accountId: String, active: Boolean): Result<Unit> {
        try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        if (!isBootstrappedAdmin(auth.currentUser)) {
            return Result.failure(IllegalStateException("Hanya Admin Utama yang dapat mengaktifkan atau menonaktifkan akun."))
        }
        if (!connectivity.isCurrentlyOnline()) {
            return Result.failure(IllegalStateException("Perangkat sedang offline. Perubahan status akun membutuhkan koneksi internet."))
        }
        val path = "managed_accounts/$accountId"
        return try {
            val currentAcc = dao.getManagedAccountById(accountId)?.toDomain()
                ?: db.collection("managed_accounts").document(accountId).get().await()
                    .toObject(ManagedAccount::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: return Result.failure(IllegalStateException("Akun terkelola tidak ditemukan di Cloud."))
            val updatedAcc = currentAcc.copy(active = active)
            val batch = db.batch()
            batch.update(
                db.collection("managed_accounts").document(accountId),
                mapOf(
                    "active" to active,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            appendManualLoginIndexWrites(batch, previous = currentAcc, updated = updatedAcc)
            batch.commit().await()
            dao.upsertManagedAccount(updatedAcc.toEntity())
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun adminResetManagedAccountPassword(accountId: String, newPassword: String): Result<Unit> {
        try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        if (!isBootstrappedAdmin(auth.currentUser)) {
            return Result.failure(IllegalStateException("Hanya Admin Utama yang dapat mereset password akun warga."))
        }
        if (newPassword.length < 4) {
            return Result.failure(IllegalArgumentException("Password baru minimal 4 karakter."))
        }
        if (!connectivity.isCurrentlyOnline()) {
            return Result.failure(IllegalStateException("Perangkat sedang offline. Reset password membutuhkan koneksi internet."))
        }
        val path = "managed_accounts/$accountId"
        return try {
            val currentAcc = dao.getManagedAccountById(accountId)?.toDomain()
                ?: db.collection("managed_accounts").document(accountId).get().await()
                    .toObject(ManagedAccount::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: return Result.failure(IllegalStateException("Akun terkelola tidak ditemukan di Cloud."))
            val newSalt = PasswordHasher.generateSalt()
            val newHash = PasswordHasher.hashPassword(newPassword, newSalt)
            val updatedAcc = currentAcc.copy(
                passwordSalt = newSalt,
                passwordHash = newHash
            )
            val batch = db.batch()
            batch.update(
                db.collection("managed_accounts").document(accountId),
                mapOf(
                    "passwordSalt" to newSalt,
                    "passwordHash" to newHash,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            appendManualLoginIndexWrites(batch, previous = currentAcc, updated = updatedAcc)
            batch.commit().await()
            dao.upsertManagedAccount(updatedAcc.toEntity())
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun adminDeleteManagedAccount(accountId: String): Result<Unit> {
        try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        if (!isBootstrappedAdmin(auth.currentUser)) {
            return Result.failure(IllegalStateException("Hanya Admin Utama yang dapat menghapus akun terkelola."))
        }
        if (!connectivity.isCurrentlyOnline()) {
            return Result.failure(IllegalStateException("Perangkat sedang offline. Penghapusan akun membutuhkan koneksi internet."))
        }
        val path = "managed_accounts/$accountId"
        return try {
            val existing = dao.getManagedAccountById(accountId)?.toDomain()
                ?: runCatching {
                    db.collection("managed_accounts").document(accountId).get().await()
                        .toObject(ManagedAccount::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }.getOrNull()
            val batch = db.batch()
            batch.delete(db.collection("managed_accounts").document(accountId))
            if (existing != null) {
                val uDoc = PasswordHasher.usernameLookupId(existing.username)
                if (uDoc.isNotBlank()) {
                    batch.delete(db.collection("manual_login_index").document(uDoc))
                }
                val eDoc = PasswordHasher.emailLookupId(existing.registeredEmail)
                if (eDoc.isNotBlank()) {
                    batch.delete(db.collection("manual_login_index").document(eDoc))
                }
            }
            batch.commit().await()
            backfilledManualIndexIds.remove(accountId)
            dao.deleteManagedAccountById(accountId)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun importAdminActivationToken(rawToken: String): Result<ManagedAccount> {
        val decoded = PasswordHasher.decodeActivationToken(rawToken)
            ?: return Result.failure(
                IllegalArgumentException("Format token akun tidak valid. Minta Token Akun terbaru dari Admin Utama.")
            )
        dao.upsertManagedAccount(decoded.toEntity())
        return Result.success(decoded)
    }

    suspend fun authenticateManualAccount(rawIdentifier: String, password: String): Result<ManagedAccount> {
        return UserAuthService(dao, auth, db)
            .loginManual(rawIdentifier, password)
            .map { it.account }
    }

    suspend fun updateManagedAccountCredentialsAndProfile(
        accountId: String,
        rawUsername: String,
        newPasswordOrNull: String?,
        name: String,
        house: String,
        phone: String
    ): Result<ManagedAccount> {
        val localEntity = dao.getManagedAccountById(accountId)
            ?: return Result.failure(IllegalStateException("Akun tidak ditemukan di penyimpanan lokal."))
        val cleanUsername = PasswordHasher.normalizeUsername(rawUsername)
        if (!PasswordHasher.isValidUsername(cleanUsername)) {
            return Result.failure(IllegalArgumentException("Username min 3 karakter (huruf kecil, angka, ., _, -)."))
        }
        val trimmedPassword = newPasswordOrNull?.takeIf { it.isNotEmpty() }
        if (trimmedPassword != null && trimmedPassword.length < 4) {
            return Result.failure(IllegalArgumentException("Password baru minimal 4 karakter."))
        }
        val cleanName = name.trim().take(120)
        val cleanHouse = house.trim().take(40)
        val cleanPhone = phone.trim().take(30)
        if (cleanName.isBlank() || cleanHouse.isBlank()) {
            return Result.failure(IllegalArgumentException("Nama lengkap dan nomor rumah wajib diisi."))
        }

        val duplicate = dao.getManagedAccountByUsername(cleanUsername)
        if (duplicate != null && duplicate.accountId != accountId) {
            return Result.failure(IllegalArgumentException("Username @$cleanUsername sudah digunakan akun lain."))
        }

        val nextSalt: String
        val nextHash: String
        if (trimmedPassword != null) {
            nextSalt = PasswordHasher.generateSalt()
            nextHash = PasswordHasher.hashPassword(trimmedPassword, nextSalt)
        } else {
            nextSalt = localEntity.passwordSalt
            nextHash = localEntity.passwordHash
        }

        val previousDomain = localEntity.toDomain()
        val currentUser = auth.currentUser
        val canSyncToCloudNow = connectivity.isCurrentlyOnline() &&
            currentUser != null &&
            currentUser.isEmailVerified &&
            (localEntity.boundGoogleUid == currentUser.uid || isBootstrappedAdmin(currentUser))

        var updatedEntity = localEntity.copy(
            username = cleanUsername,
            passwordSalt = nextSalt,
            passwordHash = nextHash,
            name = cleanName,
            house = cleanHouse,
            phone = cleanPhone,
            updatedAtMillis = System.currentTimeMillis(),
            pendingProfileSync = !canSyncToCloudNow
        )
        var updatedDomain = updatedEntity.toDomain()

        if (canSyncToCloudNow && currentUser != null) {
            try {
                if (cleanUsername != localEntity.username) {
                    val uLookup = PasswordHasher.usernameLookupId(cleanUsername)
                    if (uLookup.isNotBlank()) {
                        val existingCloudSnap = runCatching {
                            db.collection("manual_login_index").document(uLookup).get().await()
                        }.getOrNull()
                        val existingOwnerId = existingCloudSnap?.getString("accountId").orEmpty()
                        if (existingCloudSnap?.exists() == true && existingOwnerId.isNotBlank() && existingOwnerId != accountId) {
                            return Result.failure(IllegalArgumentException("Username @$cleanUsername sudah digunakan akun lain."))
                        }
                    }
                }
                val batch = db.batch()
                batch.update(
                    db.collection("managed_accounts").document(accountId),
                    mapOf(
                        "username" to cleanUsername,
                        "passwordSalt" to nextSalt,
                        "passwordHash" to nextHash,
                        "name" to cleanName,
                        "house" to cleanHouse,
                        "phone" to cleanPhone,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                appendManualLoginIndexWrites(batch, previous = previousDomain, updated = updatedDomain)
                batch.commit().await()
                if (localEntity.boundGoogleUid == currentUser.uid) {
                    db.collection("residents").document(currentUser.uid).update(
                        mapOf(
                            "username" to cleanUsername,
                            "name" to cleanName,
                            "house" to cleanHouse,
                            "phone" to cleanPhone,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                    dao.getResidentOnce(currentUser.uid)?.let { r ->
                        val updatedR = r.copy(
                            username = cleanUsername,
                            name = cleanName,
                            house = cleanHouse,
                            phone = cleanPhone
                        )
                        dao.upsertResident(updatedR)
                        residentDao?.upsertResident(updatedR)
                    }
                }
                updatedEntity = updatedEntity.copy(pendingProfileSync = false)
                updatedDomain = updatedEntity.toDomain()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val fsCode = generateSequence(e as Throwable?) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()?.code
                if (fsCode == FirebaseFirestoreException.Code.UNAVAILABLE ||
                    fsCode == FirebaseFirestoreException.Code.DEADLINE_EXCEEDED
                ) {
                    updatedEntity = updatedEntity.copy(pendingProfileSync = true)
                    updatedDomain = updatedEntity.toDomain()
                } else {
                    handleFirestoreError(e, OperationType.UPDATE, "managed_accounts/$accountId")
                    return Result.failure(e)
                }
            }
        }
        dao.upsertManagedAccount(updatedEntity)

        return Result.success(updatedDomain)
    }

    suspend fun bindAndActivateEmailWithGoogle(
        accountId: String,
        typedEmail: String,
        user: FirebaseUser
    ): Result<Resident> {
        val verifiedEmail = user.email?.trim()?.lowercase(Locale.ROOT)
        if (verifiedEmail.isNullOrBlank() || !user.isEmailVerified) {
            return Result.failure(IllegalStateException("Email Google belum terverifikasi."))
        }
        val cleanTyped = typedEmail.trim().lowercase(Locale.ROOT)
        if (cleanTyped.isNotBlank() && cleanTyped != verifiedEmail) {
            return Result.failure(
                IllegalArgumentException("Email Google yang dipilih ($verifiedEmail) harus sama dengan email yang Anda daftarkan ($cleanTyped).")
            )
        }
        val localEntity = dao.getManagedAccountById(accountId)
            ?: return Result.failure(IllegalStateException("Data akun manual tidak ditemukan di perangkat."))
        val managed = localEntity.toDomain()
        if (!managed.active) {
            return Result.failure(IllegalStateException("Akun belum diaktifkan atau dinonaktifkan oleh Admin Utama."))
        }
        if (managed.registeredEmail.isNotBlank() && !managed.registeredEmail.equals(verifiedEmail, ignoreCase = true)) {
            return Result.failure(
                IllegalStateException("Akun ini terdaftar khusus untuk email ${managed.registeredEmail}, bukan $verifiedEmail.")
            )
        }
        if (managed.boundGoogleUid.isNotBlank() && managed.boundGoogleUid != user.uid) {
            return Result.failure(
                IllegalStateException("Akun ini sudah tertaut ke akun Google lain.")
            )
        }

        val path = "managed_accounts/$accountId"
        return try {
            val boundManaged = managed.copy(
                registeredEmail = verifiedEmail,
                emailActivated = true,
                boundGoogleUid = user.uid
            )
            // Update Cloud managed_accounts + manual_login_index atomically
            val batch = db.batch()
            batch.update(
                db.collection("managed_accounts").document(accountId),
                mapOf(
                    "username" to boundManaged.username,
                    "passwordSalt" to boundManaged.passwordSalt,
                    "passwordHash" to boundManaged.passwordHash,
                    "name" to boundManaged.name,
                    "house" to boundManaged.house,
                    "phone" to boundManaged.phone,
                    "registeredEmail" to verifiedEmail,
                    "emailActivated" to true,
                    "boundGoogleUid" to user.uid,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            appendManualLoginIndexWrites(batch, previous = managed, updated = boundManaged)
            batch.commit().await()
            dao.upsertManagedAccount(boundManaged.toEntity(pendingProfileSync = false))

            // Reassign any offline queued payments from manual session UID to Google UID
            dao.reassignPendingPaymentUserId("$MANUAL_UID_PREFIX$accountId", user.uid)
            dao.reassignPendingPaymentUserId(accountId, user.uid)
            duesDao?.reassignPendingDuesUserId("$MANUAL_UID_PREFIX$accountId", user.uid)
            duesDao?.reassignPendingDuesUserId(accountId, user.uid)

            val hasAdminDoc = try {
                db.collection("admins").document(user.uid).get().await().exists()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.GET, "admins/${user.uid}")
                false
            }
            val isPrimary = isBootstrappedAdmin(user)
            val residentRef = db.collection("residents").document(user.uid)
            val resSnap = residentRef.get().await()
            val existingRes = if (resSnap.exists()) {
                resSnap.toObject(Resident::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            } else {
                null
            }
            val status = resolveAdminStatus(
                email = verifiedEmail,
                emailVerified = true,
                hasAdminDoc = hasAdminDoc,
                existingRoleLabel = existingRes?.roleLabel.orEmpty()
            )
            val finalResident: Resident = if (!resSnap.exists()) {
                val safeHidmat = if (isPrimary) boundManaged.hidmatEnabled else false
                val payload = mapOf(
                    "userId" to user.uid,
                    "username" to boundManaged.username,
                    "name" to boundManaged.name,
                    "house" to boundManaged.house,
                    "phone" to boundManaged.phone,
                    "email" to verifiedEmail,
                    "role" to status.effectiveRole,
                    "roleLabel" to status.effectiveRoleLabel,
                    "hidmatEnabled" to safeHidmat,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                residentRef.set(payload).await()
                Resident(
                    id = user.uid,
                    userId = user.uid,
                    username = boundManaged.username,
                    name = boundManaged.name,
                    house = boundManaged.house,
                    phone = boundManaged.phone,
                    email = verifiedEmail,
                    role = status.effectiveRole,
                    roleLabel = status.effectiveRoleLabel,
                    hidmatEnabled = safeHidmat
                )
            } else {
                residentRef.update(
                    mapOf(
                        "username" to boundManaged.username,
                        "name" to boundManaged.name,
                        "house" to boundManaged.house,
                        "phone" to boundManaged.phone,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                (existingRes ?: Resident(id = user.uid, userId = user.uid)).copy(
                    username = boundManaged.username,
                    name = boundManaged.name,
                    house = boundManaged.house,
                    phone = boundManaged.phone
                )
            }
            val resEntity = finalResident.toEntity()
            dao.upsertResident(resEntity)
            residentDao?.upsertResident(resEntity)
            flushOfflinePayments()
            Result.success(finalResident)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    private suspend fun lookupManagedAccountForGoogleUser(user: FirebaseUser): ManagedAccount? {
        val byUidSnap = runCatching {
            db.collection("managed_accounts")
                .whereEqualTo("boundGoogleUid", user.uid)
                .limit(1)
                .get()
                .await()
        }.getOrNull()
        val fromUid = byUidSnap?.toObjects(
            ManagedAccount::class.java,
            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
        )?.firstOrNull()
        if (fromUid != null) {
            dao.upsertManagedAccount(fromUid.toEntity())
            return fromUid
        }

        val email = user.email?.trim()?.lowercase(Locale.ROOT)
        if (!email.isNullOrBlank() && user.isEmailVerified) {
            val byEmailSnap = runCatching {
                db.collection("managed_accounts")
                    .whereEqualTo("registeredEmail", email)
                    .limit(1)
                    .get()
                    .await()
            }.getOrNull()
            val fromEmail = byEmailSnap?.toObjects(
                ManagedAccount::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )?.firstOrNull()
            if (fromEmail != null) {
                dao.upsertManagedAccount(fromEmail.toEntity())
                return fromEmail
            }
        }

        return dao.getManagedAccountByBoundUid(user.uid)?.toDomain()
            ?: email?.let { dao.getManagedAccountByEmail(it)?.toDomain() }
    }

    suspend fun ensureSessionBootstrapped(
        user: FirebaseUser,
        allowInviteBootstrap: Boolean = false
    ): Result<Resident> {
        val path = "residents/${user.uid}"
        return try {
            val isPrimary = isBootstrappedAdmin(user)
            val hasAdminDoc = try {
                db.collection("admins").document(user.uid).get().await().exists()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.GET, "admins/${user.uid}")
                false
            }

            var matchedManaged = if (!isPrimary) lookupManagedAccountForGoogleUser(user) else null
            if (matchedManaged != null && !matchedManaged.active) {
                return Result.failure(
                    IllegalStateException("Akun Anda (@${matchedManaged.username}) belum diaktifkan atau dinonaktifkan oleh Admin Utama.")
                )
            }
            if (matchedManaged != null && connectivity.isCurrentlyOnline()) {
                val pendingSyncEntity = dao.getPendingProfileSyncManagedAccounts().firstOrNull {
                    it.accountId == matchedManaged!!.effectiveId
                }
                if (pendingSyncEntity != null) {
                    val syncedDomain = pendingSyncEntity.toDomain()
                    runCatching {
                        val batch = db.batch()
                        batch.update(
                            db.collection("managed_accounts").document(pendingSyncEntity.accountId),
                            mapOf(
                                "username" to pendingSyncEntity.username,
                                "passwordSalt" to pendingSyncEntity.passwordSalt,
                                "passwordHash" to pendingSyncEntity.passwordHash,
                                "name" to pendingSyncEntity.name,
                                "house" to pendingSyncEntity.house,
                                "phone" to pendingSyncEntity.phone,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                        appendManualLoginIndexWrites(batch, previous = matchedManaged, updated = syncedDomain)
                        batch.commit().await()
                        dao.markManagedAccountProfileSynced(pendingSyncEntity.accountId)
                        matchedManaged = syncedDomain
                    }
                }
            }

            val residentRef = db.collection("residents").document(user.uid)
            val snap = residentRef.get().await()
            val existingObj = if (snap.exists()) {
                snap.toObject(Resident::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            } else {
                null
            }

            // Enforce admin-only account creation: no self-registration via Google unless provisioned or invited
            if (!isPrimary && !hasAdminDoc && !allowInviteBootstrap && matchedManaged == null && !snap.exists()) {
                return Result.failure(
                    IllegalStateException(
                        "Akun Google (${user.email ?: "ini"}) belum terdaftar & diaktifkan oleh Admin Utama. Tidak ada registrasi mandiri — masuk manual dengan Username & Password dari Admin Utama lalu aktivasi email di Profil."
                    )
                )
            }

            // If matched pre-registered ManagedAccount is not yet bound to this verified UID, bind it seamlessly
            if (matchedManaged != null &&
                matchedManaged.active &&
                user.isEmailVerified &&
                matchedManaged.boundGoogleUid.isBlank()
            ) {
                val verifiedEmail = user.email?.trim()?.lowercase(Locale.ROOT).orEmpty()
                if (verifiedEmail.isNotBlank() &&
                    (matchedManaged.registeredEmail.isBlank() || matchedManaged.registeredEmail.equals(verifiedEmail, ignoreCase = true))
                ) {
                    val autoBound = matchedManaged.copy(
                        boundGoogleUid = user.uid,
                        emailActivated = true,
                        registeredEmail = verifiedEmail
                    )
                    runCatching {
                        val batch = db.batch()
                        batch.update(
                            db.collection("managed_accounts").document(matchedManaged.effectiveId),
                            mapOf(
                                "boundGoogleUid" to user.uid,
                                "emailActivated" to true,
                                "registeredEmail" to verifiedEmail,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                        appendManualLoginIndexWrites(batch, previous = matchedManaged, updated = autoBound)
                        batch.commit().await()
                        dao.upsertManagedAccount(autoBound.toEntity())
                    }
                }
            }

            val status = resolveAdminStatus(
                email = user.email,
                emailVerified = user.isEmailVerified,
                hasAdminDoc = hasAdminDoc,
                existingRoleLabel = existingObj?.roleLabel.orEmpty()
            )
            val isAdmin = status.isAdmin

            val resident: Resident = if (!snap.exists()) {
                val email = (user.email?.trim()?.takeIf { it.isNotEmpty() } ?: "${user.uid}@blokcepsa.id").take(120)
                val rawUsername = matchedManaged?.username?.takeIf { it.isNotBlank() }
                    ?: email.substringBefore("@")
                        .lowercase(Locale.ROOT)
                        .replace(Regex("[^a-z0-9._-]"), "")
                        .ifBlank { "warga" }
                        .take(60)
                val displayName = matchedManaged?.name?.takeIf { it.isNotBlank() }
                    ?: (user.displayName?.trim()?.takeIf { it.isNotEmpty() } ?: rawUsername)
                        .ifBlank { "Warga Blok CE" }
                        .take(120)
                val houseVal = matchedManaged?.house?.takeIf { it.isNotBlank() }
                    ?: if (isAdmin) "Pos Admin CE" else "Blok CE-??"
                val phoneVal = matchedManaged?.phone.orEmpty()
                val role = status.effectiveRole
                val roleLabel = status.effectiveRoleLabel
                val safeHidmat = if (isPrimary) (matchedManaged?.hidmatEnabled ?: false) else false
                val payload = mapOf(
                    "userId" to user.uid,
                    "username" to rawUsername,
                    "name" to displayName,
                    "house" to houseVal,
                    "phone" to phoneVal,
                    "email" to email,
                    "role" to role,
                    "roleLabel" to roleLabel,
                    "hidmatEnabled" to safeHidmat,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                residentRef.set(payload).await()
                Resident(
                    id = user.uid,
                    userId = user.uid,
                    username = rawUsername,
                    name = displayName,
                    house = houseVal,
                    phone = phoneVal,
                    email = email,
                    role = role,
                    roleLabel = roleLabel,
                    hidmatEnabled = safeHidmat
                )
            } else {
                val existing = existingObj ?: Resident(id = user.uid, userId = user.uid)
                val mergedUsername = matchedManaged?.username?.takeIf { it.isNotBlank() } ?: existing.username
                val mergedName = matchedManaged?.name?.takeIf { it.isNotBlank() } ?: existing.name
                val mergedHouse = matchedManaged?.house?.takeIf { it.isNotBlank() && !it.contains("??") } ?: existing.house
                val mergedPhone = matchedManaged?.phone?.takeIf { it.isNotBlank() } ?: existing.phone

                val needsRoleSync = existing.role != status.effectiveRole
                val needsManagedSync = matchedManaged != null && (
                    existing.username != mergedUsername ||
                        existing.name != mergedName ||
                        existing.house != mergedHouse ||
                        existing.phone != mergedPhone
                    )
                if (needsRoleSync || needsManagedSync) {
                    val updates = mutableMapOf<String, Any>("updatedAt" to FieldValue.serverTimestamp())
                    if (needsRoleSync) {
                        updates["role"] = status.effectiveRole
                        updates["roleLabel"] = status.effectiveRoleLabel
                    }
                    if (needsManagedSync) {
                        updates["username"] = mergedUsername
                        updates["name"] = mergedName
                        updates["house"] = mergedHouse
                        updates["phone"] = mergedPhone
                    }
                    try {
                        residentRef.update(updates).await()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        handleFirestoreError(e, OperationType.UPDATE, path)
                    }
                    existing.copy(
                        username = mergedUsername,
                        name = mergedName,
                        house = mergedHouse,
                        phone = mergedPhone,
                        role = status.effectiveRole,
                        roleLabel = status.effectiveRoleLabel
                    )
                } else {
                    existing
                }
            }

            val resEntity = resident.toEntity()
            dao.upsertResident(resEntity)
            residentDao?.upsertResident(resEntity)

            if (isPrimary) {
                seedInitialAdminDocsIfMissing(user)
            }

            Result.success(resident)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val fsCode = generateSequence(e as Throwable?) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()?.code
            val isNetworkOrUnavailable = !connectivity.isCurrentlyOnline() ||
                fsCode == FirebaseFirestoreException.Code.UNAVAILABLE ||
                fsCode == FirebaseFirestoreException.Code.DEADLINE_EXCEEDED

            if (isNetworkOrUnavailable) {
                val cached = dao.getResidentOnce(user.uid)?.toDomain()
                if (cached != null) {
                    return Result.success(cached)
                }
                val cachedManaged = (dao.getManagedAccountByBoundUid(user.uid)
                    ?: user.email?.let { dao.getManagedAccountByEmail(it.trim().lowercase(Locale.ROOT)) })
                    ?.toDomain()
                if (cachedManaged != null) {
                    if (!cachedManaged.active) {
                        return Result.failure(
                            IllegalStateException("Akun @${cachedManaged.username} dinonaktifkan oleh Admin Utama.")
                        )
                    }
                    val offlineFromManaged = cachedManaged.toResident(user.uid)
                    val offlineEntity = offlineFromManaged.toEntity()
                    dao.upsertResident(offlineEntity)
                    residentDao?.upsertResident(offlineEntity)
                    return Result.success(offlineFromManaged)
                }
                val isPrimary = isBootstrappedAdmin(user)
                if (!isPrimary) {
                    return Result.failure(
                        IllegalStateException("Profil Google belum tersinkron secara offline. Silakan masuk manual dengan Username & Password dari Admin Utama.")
                    )
                }
                val fallbackEmail = (user.email?.trim()?.takeIf { it.isNotEmpty() } ?: "${user.uid}@blokcepsa.id").take(120)
                val fallbackUsername = fallbackEmail.substringBefore("@")
                    .lowercase(Locale.ROOT)
                    .replace(Regex("[^a-z0-9._-]"), "")
                    .ifBlank { "warga" }
                    .take(60)
                val fallbackName = (user.displayName?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackUsername)
                    .ifBlank { "Warga Blok CE" }
                    .take(120)
                val status = resolveAdminStatus(
                    email = user.email,
                    emailVerified = user.isEmailVerified,
                    hasAdminDoc = false,
                    existingRoleLabel = ""
                )
                val offlineResident = Resident(
                    id = user.uid,
                    userId = user.uid,
                    username = fallbackUsername,
                    name = fallbackName,
                    house = "Pos Admin CE",
                    phone = "",
                    email = fallbackEmail,
                    role = status.effectiveRole,
                    roleLabel = status.effectiveRoleLabel,
                    hidmatEnabled = false
                )
                val offlineEntity = offlineResident.toEntity()
                dao.upsertResident(offlineEntity)
                residentDao?.upsertResident(offlineEntity)
                return Result.success(offlineResident)
            }

            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun ensurePrimaryAdminDocument(user: FirebaseUser? = auth.currentUser): Result<Boolean> {
        if (user == null || !isBootstrappedAdmin(user)) {
            return Result.success(false)
        }
        val path = "admins/${user.uid}"
        return try {
            val adminRef = db.collection("admins").document(user.uid)
            val adminSnap = adminRef.get().await()
            if (!adminSnap.exists()) {
                val cleanEmail = (user.email?.trim()?.takeIf { it.isNotEmpty() } ?: BOOTSTRAPPED_ADMIN_EMAIL).take(120)
                adminRef.set(
                    mapOf(
                        "userId" to user.uid,
                        "email" to cleanEmail,
                        "roleLabel" to "Admin Utama Blok CE",
                        "inviteCode" to "",
                        "grantedByUid" to user.uid,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    private suspend fun seedInitialAdminDocsIfMissing(user: FirebaseUser) {
        ensurePrimaryAdminDocument(user)

        val configRef = db.collection("system_settings").document("config")
        val configSnap = configRef.get().await()
        if (!configSnap.exists()) {
            val defaults = SystemSettings()
            val payload = mapOf(
                "blokName" to defaults.blokName,
                "subtitle" to defaults.subtitle,
                "danaNumber" to defaults.danaNumber,
                "danaAccountName" to defaults.danaAccountName,
                "customQrisData" to defaults.customQrisData,
                "iuranAmount" to defaults.iuranAmount,
                "hidmatAmount" to defaults.hidmatAmount,
                "reminderEnabled" to defaults.reminderEnabled,
                "reminderTitle" to defaults.reminderTitle,
                "reminderMessage" to defaults.reminderMessage,
                "pushBlastId" to defaults.pushBlastId,
                "pushTargetUserId" to defaults.pushTargetUserId,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            configRef.set(payload).await()
            dao.upsertSettings(defaults.toEntity())
        }

        val kasSummaryRef = db.collection("system_settings").document("kas_summary")
        if (!kasSummaryRef.get().await().exists()) {
            runCatching { recomputeAndPublishGlobalKasSummary(user.displayName ?: "Admin Utama") }
        }

        val infoSnap = db.collection("announcements")
            .whereEqualTo("published", true)
            .limit(1)
            .get()
            .await()
        if (infoSnap.isEmpty) {
            val info1 = mapOf(
                "title" to "Kerja Bakti & Pembersihan Saluran Air Blok CE",
                "category" to "Berita Kegiatan",
                "imageUrl" to "",
                "content" to "Dihimbau kepada seluruh warga Blok CE PSA untuk berpartisipasi dalam kerja bakti rutin hari Minggu pukul 07.00 WIB. Titik kumpul di Pos Keamanan Blok CE.",
                "urgent" to true,
                "published" to true,
                "displayDate" to formattedToday(),
                "authorId" to user.uid,
                "authorName" to (user.displayName ?: "Admin Blok CE PSA"),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("announcements").document("info_welcome_1").set(info1).await()
        }
    }

    suspend fun submitPayment(
        month: String,
        types: List<Pair<String, Long>>,
        method: String,
        note: String,
        receiptImageUrl: String = "",
        receiptOcrText: String = "",
        manualUserId: String? = null
    ): Result<SubmissionOutcome> {
        val firebaseUid = auth.currentUser?.uid
        val effectiveUid = firebaseUid ?: manualUserId?.takeIf { it.isNotBlank() }
            ?: return Result.failure(IllegalStateException("Pengguna harus masuk terlebih dahulu."))

        if (types.isEmpty()) {
            return Result.failure(IllegalArgumentException("Tidak ada tagihan yang dipilih."))
        }
        val dateLabel = formattedToday()
        val cleanMethod = method.trim().take(50).ifBlank { "Transfer DANA" }
        val cleanNote = note.trim().take(200)
        val cleanReceiptUrl = receiptImageUrl.trim().take(250000)
        val cleanReceiptOcr = receiptOcrText.trim().take(500)

        if (firebaseUid == null || !connectivity.isCurrentlyOnline()) {
            val now = System.currentTimeMillis()
            for ((type, amount) in types) {
                val payId = "${effectiveUid}_${month}_${type}"
                val pendingEntity = PendingPaymentEntity(
                    id = payId,
                    userId = effectiveUid,
                    month = month,
                    type = type,
                    amount = amount,
                    dateLabel = dateLabel,
                    method = cleanMethod,
                    note = cleanNote,
                    receiptImageUrl = cleanReceiptUrl,
                    receiptOcrText = cleanReceiptOcr,
                    queuedAtMillis = now
                )
                dao.upsertPendingPayment(pendingEntity)
                duesDao?.upsertDues(pendingEntity.toDuesEntity())
            }
            return Result.success(SubmissionOutcome.QUEUED_OFFLINE)
        }
        val uid = firebaseUid

        return try {
            for ((type, amount) in types) {
                val payId = "${uid}_${month}_${type}"
                val docRef = db.collection("payments").document(payId)
                val existing = docRef.get().await()
                val noteValue = cleanNote.ifBlank { "Konfirmasi warga" }
                if (existing.exists()) {
                    val existingStatus = existing.getString("status") ?: ""
                    val existingMethod = existing.getString("method") ?: ""
                    if (existingStatus == "paid") continue
                    if (existingStatus == "pending" && existingMethod != AUTO_BILL_METHOD) continue
                    val updates = mutableMapOf<String, Any>(
                        "status" to "pending",
                        "amount" to amount,
                        "dateLabel" to dateLabel,
                        "method" to cleanMethod,
                        "note" to noteValue,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    if (cleanReceiptUrl.isNotBlank()) updates["receiptImageUrl"] = cleanReceiptUrl
                    if (cleanReceiptOcr.isNotBlank()) updates["receiptOcrText"] = cleanReceiptOcr
                    docRef.update(updates).await()
                } else {
                    val payload = mutableMapOf<String, Any>(
                        "userId" to uid,
                        "month" to month,
                        "type" to type,
                        "amount" to amount,
                        "status" to "pending",
                        "dateLabel" to dateLabel,
                        "method" to cleanMethod,
                        "note" to noteValue,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    if (cleanReceiptUrl.isNotBlank()) payload["receiptImageUrl"] = cleanReceiptUrl
                    if (cleanReceiptOcr.isNotBlank()) payload["receiptOcrText"] = cleanReceiptOcr
                    docRef.set(payload).await()
                }
            }
            Result.success(SubmissionOutcome.SENT_CLOUD)
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFirestoreException) {
            if (e.code == FirebaseFirestoreException.Code.UNAVAILABLE) {
                val now = System.currentTimeMillis()
                for ((type, amount) in types) {
                    val payId = "${uid}_${month}_${type}"
                    val pendingEntity = PendingPaymentEntity(
                        id = payId,
                        userId = uid,
                        month = month,
                        type = type,
                        amount = amount,
                        dateLabel = dateLabel,
                        method = cleanMethod,
                        note = cleanNote,
                        receiptImageUrl = cleanReceiptUrl,
                        receiptOcrText = cleanReceiptOcr,
                        queuedAtMillis = now
                    )
                    dao.upsertPendingPayment(pendingEntity)
                    duesDao?.upsertDues(pendingEntity.toDuesEntity())
                }
                Result.success(SubmissionOutcome.QUEUED_OFFLINE)
            } else {
                handleFirestoreError(e, OperationType.CREATE, "payments")
                Result.failure(e)
            }
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "payments")
            Result.failure(e)
        }
    }

    suspend fun flushOfflinePayments(): Result<Int> {
        val uid = auth.currentUser?.uid ?: return Result.success(0)
        if (!connectivity.isCurrentlyOnline()) return Result.success(0)
        val pending = dao.getPendingPaymentsOnce(uid)
        if (pending.isEmpty()) return Result.success(0)

        var synced = 0
        for (item in pending) {
            try {
                val docRef = db.collection("payments").document(item.id)
                val existing = docRef.get().await()
                val noteValue = item.note.ifBlank { "Sinkronisasi antrean offline" }
                if (!existing.exists()) {
                    val payload = mutableMapOf<String, Any>(
                        "userId" to uid,
                        "month" to item.month,
                        "type" to item.type,
                        "amount" to item.amount,
                        "status" to "pending",
                        "dateLabel" to item.dateLabel,
                        "method" to item.method,
                        "note" to noteValue,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    if (item.receiptImageUrl.isNotBlank()) payload["receiptImageUrl"] = item.receiptImageUrl.take(250000)
                    if (item.receiptOcrText.isNotBlank()) payload["receiptOcrText"] = item.receiptOcrText.take(500)
                    docRef.set(payload).await()
                } else {
                    val existingStatus = existing.getString("status") ?: ""
                    val existingMethod = existing.getString("method") ?: ""
                    if (existingStatus == "unpaid" ||
                        (existingStatus == "pending" && existingMethod == AUTO_BILL_METHOD)
                    ) {
                        val updates = mutableMapOf<String, Any>(
                            "status" to "pending",
                            "amount" to item.amount,
                            "dateLabel" to item.dateLabel,
                            "method" to item.method,
                            "note" to noteValue,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                        if (item.receiptImageUrl.isNotBlank()) updates["receiptImageUrl"] = item.receiptImageUrl.take(250000)
                        if (item.receiptOcrText.isNotBlank()) updates["receiptOcrText"] = item.receiptOcrText.take(500)
                        docRef.update(updates).await()
                    }
                }
                dao.deletePendingPayment(item.id)
                val now = System.currentTimeMillis()
                duesDao?.upsertDues(
                    item.toDuesEntity().copy(
                        syncStatus = DuesSyncStatus.SYNCED,
                        lastSyncedAtMillis = now
                    )
                )
                synced++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.CREATE, "payments/${item.id}")
            }
        }
        return Result.success(synced)
    }

    suspend fun updateOwnProfile(
        username: String,
        name: String,
        house: String,
        phone: String
    ): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        val cleanUsername = PasswordHasher.normalizeUsername(username)
        val cleanName = name.trim().take(120)
        val cleanHouse = house.trim().take(40)
        val cleanPhone = phone.trim().take(30)
        if (!PasswordHasher.isValidUsername(cleanUsername) || cleanName.isBlank() || cleanHouse.isBlank()) {
            return Result.failure(IllegalArgumentException("Username min 3 huruf, nama & nomor rumah wajib diisi."))
        }
        val path = "residents/$uid"
        return try {
            db.collection("residents").document(uid).update(
                mapOf(
                    "username" to cleanUsername,
                    "name" to cleanName,
                    "house" to cleanHouse,
                    "phone" to cleanPhone,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            dao.getResidentOnce(uid)?.let { local ->
                val updatedLocal = local.copy(
                    username = cleanUsername,
                    name = cleanName,
                    house = cleanHouse,
                    phone = cleanPhone
                )
                dao.upsertResident(updatedLocal)
                residentDao?.upsertResident(updatedLocal)
            }
            dao.getManagedAccountByBoundUid(uid)?.let { managed ->
                val updatedManaged = managed.copy(
                    username = cleanUsername,
                    name = cleanName,
                    house = cleanHouse,
                    phone = cleanPhone,
                    updatedAtMillis = System.currentTimeMillis()
                )
                runCatching {
                    val batch = db.batch()
                    batch.update(
                        db.collection("managed_accounts").document(managed.accountId),
                        mapOf(
                            "username" to cleanUsername,
                            "name" to cleanName,
                            "house" to cleanHouse,
                            "phone" to cleanPhone,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                    appendManualLoginIndexWrites(
                        batch,
                        previous = managed.toDomain(),
                        updated = updatedManaged.toDomain()
                    )
                    batch.commit().await()
                }
                dao.upsertManagedAccount(updatedManaged)
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun verifyPayment(paymentId: String): Result<Unit> {
        val path = "payments/$paymentId"
        return try {
            requireUserId()
            db.collection("payments").document(paymentId).update(
                mapOf(
                    "status" to "paid",
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            runCatching { recomputeAndPublishGlobalKasSummary() }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun rejectPayment(paymentId: String): Result<Unit> {
        val path = "payments/$paymentId"
        return try {
            requireUserId()
            db.collection("payments").document(paymentId).delete().await()
            dao.deletePaymentById(paymentId)
            duesDao?.deleteDuesById(paymentId)
            dao.deletePendingPayment(paymentId)
            runCatching { recomputeAndPublishGlobalKasSummary() }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun markPaymentPaid(
        targetUid: String,
        month: String,
        type: String,
        amount: Long
    ): Result<Unit> {
        val paymentId = "${targetUid}_${month}_${type}"
        val path = "payments/$paymentId"
        return try {
            requireUserId()
            val docRef = db.collection("payments").document(paymentId)
            val snap = docRef.get().await()
            val dateLabel = formattedToday()
            if (snap.exists()) {
                docRef.update(
                    mapOf(
                        "status" to "paid",
                        "amount" to amount,
                        "dateLabel" to dateLabel,
                        "method" to "Verifikasi Admin / Tunai",
                        "note" to "Dicatat lunas oleh Admin",
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to targetUid,
                        "month" to month,
                        "type" to type,
                        "amount" to amount,
                        "status" to "paid",
                        "dateLabel" to dateLabel,
                        "method" to "Verifikasi Admin / Tunai",
                        "note" to "Dicatat lunas oleh Admin",
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            val syncedPayment = Payment(
                id = paymentId,
                userId = targetUid,
                month = month,
                type = type,
                amount = amount,
                status = "paid",
                dateLabel = dateLabel,
                method = "Verifikasi Admin / Tunai",
                note = "Dicatat lunas oleh Admin"
            )
            dao.upsertPayments(listOf(syncedPayment.toEntity()))
            duesDao?.upsertDues(
                syncedPayment.toDuesEntity(
                    syncStatus = DuesSyncStatus.SYNCED,
                    lastSyncedAtMillis = System.currentTimeMillis()
                )
            )
            runCatching { recomputeAndPublishGlobalKasSummary() }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun adminFetchPaymentsForResident(targetUid: String): Result<List<Payment>> {
        if (!isBootstrappedAdmin(auth.currentUser)) {
            return Result.failure(IllegalStateException("Hanya Admin Utama yang dapat mengelola seluruh riwayat iuran warga."))
        }
        val resolvedUid = targetUid.trim()
        if (resolvedUid.isBlank()) {
            return Result.failure(IllegalArgumentException("ID warga tidak valid."))
        }
        return try {
            val snap = db.collection("payments")
                .whereEqualTo("userId", resolvedUid)
                .limit(MAX_USER_PAYMENTS_LIMIT)
                .get()
                .await()
            val list = snap.toObjects(
                Payment::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ).sortedByDescending { it.month }
            if (list.isNotEmpty()) {
                dao.upsertPayments(list.map { it.toEntity() })
            }
            Result.success(list)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val cached = dao.getUserPaymentsOnce(resolvedUid).map { it.toDomain() }
            if (cached.isNotEmpty() || !connectivity.isCurrentlyOnline()) {
                Result.success(cached)
            } else {
                handleFirestoreError(e, OperationType.LIST, "payments")
                Result.failure(e)
            }
        }
    }

    suspend fun adminUpdateOrCreatePayment(
        targetUid: String,
        existingPaymentId: String?,
        month: String,
        type: String,
        amount: Long,
        status: String,
        method: String,
        dateLabel: String,
        note: String,
        actorName: String = "Admin Utama"
    ): Result<Payment> {
        val actorUid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        if (!isBootstrappedAdmin(auth.currentUser)) {
            return Result.failure(
                IllegalStateException("Hanya Admin Utama ($BOOTSTRAPPED_ADMIN_EMAIL) yang berwenang mengubah data iuran & uang masuk warga.")
            )
        }
        val cleanUid = targetUid.trim().take(128)
        val cleanMonth = month.trim()
        val cleanType = type.trim().lowercase(Locale.ROOT).takeIf { it == "iuran" || it == "hidmat" } ?: "iuran"
        val cleanStatus = status.trim().lowercase(Locale.ROOT).takeIf { it in listOf("paid", "pending", "unpaid") } ?: "paid"
        val safeAmount = amount.coerceIn(0L, 1_000_000_000L)
        val cleanMethod = method.trim().take(50).ifBlank { "Koreksi Admin Utama" }
        val cleanDate = dateLabel.trim().take(40).ifBlank { formattedToday() }
        val cleanNote = note.trim().take(200).ifBlank { "Diperbarui oleh Admin Utama" }
        if (cleanUid.isBlank() || !isWithinBillingHorizon(cleanMonth)) {
            return Result.failure(IllegalArgumentException("Warga atau periode tagihan (YYYY-MM) tidak valid."))
        }
        val newDocId = "${cleanUid}_${cleanMonth}_${cleanType}"
        val path = "payments/$newDocId"
        return try {
            val oldId = existingPaymentId?.trim()?.takeIf { it.isNotBlank() && it != newDocId }
            val batch = db.batch()
            var oldMonth: String? = null
            if (oldId != null) {
                val oldSnap = db.collection("payments").document(oldId).get().await()
                oldMonth = oldSnap.getString("month")
                if (oldSnap.exists()) {
                    batch.delete(db.collection("payments").document(oldId))
                }
            }
            val newRef = db.collection("payments").document(newDocId)
            val newExists = newRef.get().await().exists()
            if (newExists) {
                batch.update(
                    newRef,
                    mapOf(
                        "amount" to safeAmount,
                        "status" to cleanStatus,
                        "dateLabel" to cleanDate,
                        "method" to cleanMethod,
                        "note" to cleanNote,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            } else {
                batch.set(
                    newRef,
                    mapOf(
                        "userId" to cleanUid,
                        "month" to cleanMonth,
                        "type" to cleanType,
                        "amount" to safeAmount,
                        "status" to cleanStatus,
                        "dateLabel" to cleanDate,
                        "method" to cleanMethod,
                        "note" to cleanNote,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()

            if (oldId != null) {
                dao.deletePaymentById(oldId)
                duesDao?.deleteDuesById(oldId)
                dao.deletePendingPayment(oldId)
            }
            dao.deletePendingPayment(newDocId)
            val savedPayment = Payment(
                id = newDocId,
                userId = cleanUid,
                month = cleanMonth,
                type = cleanType,
                amount = safeAmount,
                status = cleanStatus,
                dateLabel = cleanDate,
                method = cleanMethod,
                note = cleanNote
            )
            dao.upsertPayments(listOf(savedPayment.toEntity()))
            duesDao?.upsertDues(
                savedPayment.toDuesEntity(
                    syncStatus = DuesSyncStatus.SYNCED,
                    lastSyncedAtMillis = System.currentTimeMillis()
                )
            )
            runCatching { recomputeAndPublishGlobalKasSummary(actorName) }
            runCatching {
                val allRes = dao.observeAllResidents().firstOrNull()?.map { it.toDomain() }.orEmpty()
                val allPay = dao.observeAllPayments().firstOrNull()?.map { it.toDomain() }.orEmpty()
                if (allRes.isNotEmpty()) {
                    syncMonthlySummary(cleanMonth, allRes, allPay)
                    if (!oldMonth.isNullOrBlank() && oldMonth != cleanMonth) {
                        syncMonthlySummary(oldMonth, allRes, allPay)
                    }
                }
            }
            val logPayload = mapOf(
                "userId" to actorUid,
                "userName" to actorName.take(120).ifBlank { "Admin Utama" },
                "userEmail" to (auth.currentUser?.email ?: BOOTSTRAPPED_ADMIN_EMAIL).take(120),
                "userRole" to "Admin Utama Blok CE",
                "house" to "Pos Admin CE",
                "actionType" to "PAYMENT_CORRECTION",
                "screen" to "Admin",
                "detail" to "Koreksi $newDocId -> ${cleanStatus.uppercase()} ${formatRupiah(safeAmount)} ($cleanMethod)".take(300),
                "createdAt" to FieldValue.serverTimestamp()
            )
            runCatching {
                db.collection("activity_logs")
                    .document("log_${System.currentTimeMillis()}_${Random.nextInt(1000, 9999)}")
                    .set(logPayload)
                    .await()
            }
            Result.success(savedPayment)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun adminDeletePaymentRecord(
        paymentId: String,
        actorName: String = "Admin Utama"
    ): Result<Unit> {
        val actorUid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        if (!isBootstrappedAdmin(auth.currentUser)) {
            return Result.failure(
                IllegalStateException("Hanya Admin Utama ($BOOTSTRAPPED_ADMIN_EMAIL) yang berwenang menghapus catatan iuran / uang masuk.")
            )
        }
        val cleanId = paymentId.trim()
        if (cleanId.isBlank()) {
            return Result.failure(IllegalArgumentException("ID pembayaran tidak valid."))
        }
        val path = "payments/$cleanId"
        return try {
            val docRef = db.collection("payments").document(cleanId)
            val snap = docRef.get().await()
            val deletedMonth = snap.getString("month").orEmpty()
            val deletedAmount = snap.getLong("amount") ?: 0L
            val deletedType = snap.getString("type").orEmpty()
            if (snap.exists()) {
                docRef.delete().await()
            }
            dao.deletePaymentById(cleanId)
            duesDao?.deleteDuesById(cleanId)
            dao.deletePendingPayment(cleanId)
            runCatching { recomputeAndPublishGlobalKasSummary(actorName) }
            if (deletedMonth.isNotBlank()) {
                runCatching {
                    val allRes = dao.observeAllResidents().firstOrNull()?.map { it.toDomain() }.orEmpty()
                    val allPay = dao.observeAllPayments().firstOrNull()?.map { it.toDomain() }.orEmpty()
                    if (allRes.isNotEmpty()) {
                        syncMonthlySummary(deletedMonth, allRes, allPay)
                    }
                }
            }
            runCatching {
                db.collection("activity_logs")
                    .document("log_${System.currentTimeMillis()}_${Random.nextInt(1000, 9999)}")
                    .set(
                        mapOf(
                            "userId" to actorUid,
                            "userName" to actorName.take(120).ifBlank { "Admin Utama" },
                            "userEmail" to (auth.currentUser?.email ?: BOOTSTRAPPED_ADMIN_EMAIL).take(120),
                            "userRole" to "Admin Utama Blok CE",
                            "house" to "Pos Admin CE",
                            "actionType" to "PAYMENT_DELETE",
                            "screen" to "Admin",
                            "detail" to "Hapus iuran $cleanId (${deletedType.uppercase()} ${formatRupiah(deletedAmount)})".take(300),
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun toggleResidentHidmat(targetUid: String, enabled: Boolean): Result<Unit> {
        val path = "residents/$targetUid"
        return try {
            requireUserId()
            val isPrimary = isBootstrappedAdmin(auth.currentUser)
            val snap = db.collection("residents").document(targetUid).get().await()
            val targetRole = snap.getString("role") ?: "member"
            if (!isPrimary && targetRole == "admin") {
                return Result.failure(
                    IllegalStateException("Hanya Admin Utama yang dapat mengubah status Hidmat Pengurus Blok.")
                )
            }
            db.collection("residents").document(targetUid).update(
                mapOf(
                    "hidmatEnabled" to enabled,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteResident(targetUid: String): Result<Unit> {
        val path = "residents/$targetUid"
        return try {
            val uid = requireUserId()
            if (!isBootstrappedAdmin(auth.currentUser)) {
                return Result.failure(
                    IllegalStateException("Hanya Admin Utama ($BOOTSTRAPPED_ADMIN_EMAIL) yang berhak menghapus akun warga atau pengurus blok.")
                )
            }
            require(targetUid != uid) { "Tidak dapat menghapus akun admin aktif." }
            val adminSnap = db.collection("admins").get().await()
            val currentDelegatedCount = adminSnap.documents.count {
                !(it.getString("email") ?: "").equals(BOOTSTRAPPED_ADMIN_EMAIL, ignoreCase = true)
            }
            val hadAdminRecord = adminSnap.documents.any { it.id == targetUid }
            val batch = db.batch()
            batch.delete(db.collection("residents").document(targetUid))
            if (hadAdminRecord) {
                batch.delete(db.collection("admins").document(targetUid))
                batch.set(
                    db.collection("admin_meta").document("delegated_counter"),
                    mapOf(
                        "count" to (currentDelegatedCount - 1).coerceAtLeast(0),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun saveAnnouncement(
        existingId: String?,
        title: String,
        category: String,
        imageUrl: String,
        content: String,
        urgent: Boolean,
        authorName: String
    ): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        val cleanTitle = title.trim().take(200)
        val cleanCat = category.trim().take(60).ifBlank { "Pengumuman" }
        val cleanImg = imageUrl.trim().take(250000)
        val cleanContent = content.trim().take(2000)
        if (cleanTitle.isBlank() || cleanContent.isBlank()) {
            return Result.failure(IllegalArgumentException("Judul dan isi pengumuman wajib diisi."))
        }
        val docId = existingId?.takeIf { it.isNotBlank() } ?: "info_${System.currentTimeMillis()}"
        val path = "announcements/$docId"
        return try {
            val docRef = db.collection("announcements").document(docId)
            val dateLabel = formattedToday()
            if (existingId != null && docRef.get().await().exists()) {
                docRef.update(
                    mapOf(
                        "title" to cleanTitle,
                        "category" to cleanCat,
                        "imageUrl" to cleanImg,
                        "content" to cleanContent,
                        "urgent" to urgent,
                        "published" to true,
                        "displayDate" to dateLabel,
                        "authorName" to authorName.take(120).ifBlank { "Admin" },
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "title" to cleanTitle,
                        "category" to cleanCat,
                        "imageUrl" to cleanImg,
                        "content" to cleanContent,
                        "urgent" to urgent,
                        "published" to true,
                        "displayDate" to dateLabel,
                        "authorId" to uid,
                        "authorName" to authorName.take(120).ifBlank { "Admin" },
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteAnnouncement(id: String): Result<Unit> {
        val path = "announcements/$id"
        return try {
            requireUserId()
            db.collection("announcements").document(id).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun saveSystemSettings(updated: SystemSettings): Result<Unit> {
        val path = "system_settings/config"
        return try {
            requireUserId()
            val docRef = db.collection("system_settings").document("config")
            val exists = docRef.get().await().exists()
            val clean = updated.copy(
                blokName = updated.blokName.trim().take(80).ifBlank { "Blok CE PSA" },
                subtitle = updated.subtitle.trim().take(150),
                danaNumber = updated.danaNumber.trim().take(30).ifBlank { "085263195072" },
                danaAccountName = updated.danaAccountName.trim().take(100).ifBlank { "Bendahara Blok CE PSA" },
                customQrisData = updated.customQrisData.trim().take(250000),
                iuranAmount = updated.iuranAmount.coerceIn(0L, 10000000L),
                hidmatAmount = updated.hidmatAmount.coerceIn(0L, 10000000L),
                reminderTitle = updated.reminderTitle.trim().take(150),
                reminderMessage = updated.reminderMessage.trim().take(500),
                pushTargetUserId = updated.pushTargetUserId.trim().take(128).ifBlank { "all_unpaid" },
                kasSystemTitle = updated.kasSystemTitle.trim().take(120).ifBlank { "Sistem Kas Blok CE PSA" },
                kasSystemNote = updated.kasSystemNote.trim().take(2000),
                kasSystemUpdatedBy = updated.kasSystemUpdatedBy.trim().take(120),
                kasSystemUpdatedLabel = updated.kasSystemUpdatedLabel.trim().take(60),
                deadlineReminderDay = updated.deadlineReminderDay.coerceIn(1, 28),
                tariffEffectiveMonth = updated.tariffEffectiveMonth.trim()
                    .takeIf { it.matches(Regex("^\\d{4}-\\d{2}$")) && isWithinBillingHorizon(it) } ?: "",
                previousIuranAmount = updated.previousIuranAmount.coerceIn(0L, 10000000L),
                previousHidmatAmount = updated.previousHidmatAmount.coerceIn(0L, 10000000L)
            )
            if (exists) {
                docRef.update(
                    mapOf(
                        "blokName" to clean.blokName,
                        "subtitle" to clean.subtitle,
                        "danaNumber" to clean.danaNumber,
                        "danaAccountName" to clean.danaAccountName,
                        "customQrisData" to clean.customQrisData,
                        "iuranAmount" to clean.iuranAmount,
                        "hidmatAmount" to clean.hidmatAmount,
                        "reminderEnabled" to clean.reminderEnabled,
                        "reminderTitle" to clean.reminderTitle,
                        "reminderMessage" to clean.reminderMessage,
                        "pushBlastId" to clean.pushBlastId,
                        "pushTargetUserId" to clean.pushTargetUserId,
                        "kasSystemTitle" to clean.kasSystemTitle,
                        "kasSystemNote" to clean.kasSystemNote,
                        "kasSystemUpdatedBy" to clean.kasSystemUpdatedBy,
                        "kasSystemUpdatedLabel" to clean.kasSystemUpdatedLabel,
                        "deadlineReminderEnabled" to clean.deadlineReminderEnabled,
                        "deadlineReminderDay" to clean.deadlineReminderDay,
                        "tariffEffectiveMonth" to clean.tariffEffectiveMonth,
                        "previousIuranAmount" to clean.previousIuranAmount,
                        "previousHidmatAmount" to clean.previousHidmatAmount,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "blokName" to clean.blokName,
                        "subtitle" to clean.subtitle,
                        "danaNumber" to clean.danaNumber,
                        "danaAccountName" to clean.danaAccountName,
                        "customQrisData" to clean.customQrisData,
                        "iuranAmount" to clean.iuranAmount,
                        "hidmatAmount" to clean.hidmatAmount,
                        "reminderEnabled" to clean.reminderEnabled,
                        "reminderTitle" to clean.reminderTitle,
                        "reminderMessage" to clean.reminderMessage,
                        "pushBlastId" to clean.pushBlastId,
                        "pushTargetUserId" to clean.pushTargetUserId,
                        "kasSystemTitle" to clean.kasSystemTitle,
                        "kasSystemNote" to clean.kasSystemNote,
                        "kasSystemUpdatedBy" to clean.kasSystemUpdatedBy,
                        "kasSystemUpdatedLabel" to clean.kasSystemUpdatedLabel,
                        "deadlineReminderEnabled" to clean.deadlineReminderEnabled,
                        "deadlineReminderDay" to clean.deadlineReminderDay,
                        "tariffEffectiveMonth" to clean.tariffEffectiveMonth,
                        "previousIuranAmount" to clean.previousIuranAmount,
                        "previousHidmatAmount" to clean.previousHidmatAmount,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            dao.upsertSettings(clean.toEntity())
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun saveGeneralSystemSettings(updated: SystemSettings): Result<Unit> {
        val current = runCatching {
            db.collection("system_settings").document("config").get().await()
                .toObject(SystemSettings::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        }.getOrNull() ?: dao.observeSettings().firstOrNull()?.toDomain() ?: SystemSettings()

        val merged = current.copy(
            blokName = updated.blokName,
            subtitle = updated.subtitle,
            danaNumber = updated.danaNumber,
            danaAccountName = updated.danaAccountName,
            customQrisData = updated.customQrisData,
            iuranAmount = updated.iuranAmount,
            hidmatAmount = updated.hidmatAmount,
            reminderEnabled = updated.reminderEnabled,
            reminderTitle = updated.reminderTitle,
            reminderMessage = updated.reminderMessage,
            tariffEffectiveMonth = updated.tariffEffectiveMonth,
            previousIuranAmount = updated.previousIuranAmount,
            previousHidmatAmount = updated.previousHidmatAmount
        )
        return saveSystemSettings(merged)
    }

    suspend fun saveGlobalKasNote(
        title: String,
        note: String,
        actorName: String
    ): Result<SystemSettings> {
        if (!isBootstrappedAdmin(auth.currentUser)) {
            return Result.failure(IllegalStateException("Hanya Admin Utama yang dapat mengatur Sistem Kas Global."))
        }
        val current = runCatching {
            db.collection("system_settings").document("config").get().await()
                .toObject(SystemSettings::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        }.getOrNull() ?: dao.observeSettings().firstOrNull()?.toDomain() ?: SystemSettings()

        val updated = current.copy(
            kasSystemTitle = title.trim().take(120).ifBlank { "Sistem Kas Blok CE PSA" },
            kasSystemNote = note.trim().take(2000),
            kasSystemUpdatedBy = actorName.trim().take(120).ifBlank { "Admin Utama" },
            kasSystemUpdatedLabel = formattedToday()
        )
        return saveSystemSettings(updated).map { updated }
    }

    suspend fun saveGlobalDeadlinePolicy(
        enabled: Boolean,
        dueDay: Int
    ): Result<SystemSettings> {
        if (!isBootstrappedAdmin(auth.currentUser)) {
            return Result.failure(IllegalStateException("Hanya Admin Utama yang dapat mengatur jadwal jatuh tempo global."))
        }
        val current = runCatching {
            db.collection("system_settings").document("config").get().await()
                .toObject(SystemSettings::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        }.getOrNull() ?: dao.observeSettings().firstOrNull()?.toDomain() ?: SystemSettings()

        val updated = current.copy(
            deadlineReminderEnabled = enabled,
            deadlineReminderDay = dueDay.coerceIn(1, 28)
        )
        return saveSystemSettings(updated).map { updated }
    }

    suspend fun saveReminderEnabled(enabled: Boolean): Result<SystemSettings> {
        if (!isBootstrappedAdmin(auth.currentUser)) {
            return Result.failure(IllegalStateException("Hanya Admin Utama yang dapat mengubah status himbauan global."))
        }
        val current = runCatching {
            db.collection("system_settings").document("config").get().await()
                .toObject(SystemSettings::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        }.getOrNull() ?: dao.observeSettings().firstOrNull()?.toDomain() ?: SystemSettings()

        val updated = current.copy(reminderEnabled = enabled)
        return saveSystemSettings(updated).map { updated }
    }

    suspend fun dispatchReminderPushBlast(targetUserId: String): Result<SystemSettings> {
        if (!isBootstrappedAdmin(auth.currentUser)) {
            return Result.failure(IllegalStateException("Hanya Admin Utama yang dapat mengirim push himbauan global."))
        }
        val current = runCatching {
            db.collection("system_settings").document("config").get().await()
                .toObject(SystemSettings::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        }.getOrNull() ?: dao.observeSettings().firstOrNull()?.toDomain() ?: SystemSettings()

        val updated = current.copy(
            pushBlastId = System.currentTimeMillis(),
            pushTargetUserId = targetUserId.trim().take(128).ifBlank { "all_unpaid" },
            reminderEnabled = true
        )
        return saveSystemSettings(updated).map { updated }
    }

    suspend fun syncMonthlySummary(
        month: String,
        residents: List<Resident>,
        payments: List<Payment>
    ): Result<Unit> {
        val path = "monthly_summaries/$month"
        return try {
            requireUserId()
            val members = residents.filter { !it.adminRole }
            val paidIuran = members.count { member ->
                val memberPays = payments.filter { it.userId == member.id }
                computeMonthSummary(member, memberPays, month).iuranStatus == DuesStatus.PAID
            }
            val pending = payments.count {
                it.month == month && it.status == "pending" && it.method != AUTO_BILL_METHOD
            }
            db.collection("monthly_summaries").document(month).set(
                mapOf(
                    "month" to month,
                    "totalMembers" to members.size.toLong(),
                    "paidIuranCount" to paidIuran.toLong(),
                    "pendingCount" to pending.toLong(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            runCatching { recomputeAndPublishGlobalKasSummary() }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    fun buildMonthlyCsv(
        month: String,
        residents: List<Resident>,
        payments: List<Payment>
    ): String {
        val sb = StringBuilder()
        sb.append('\uFEFF')
        sb.appendLine("Nama Warga,Nomor Rumah,No HP,Bulan,Status Iuran,Status Hidmat")
        val label = monthLabel(month)
        residents.filter { !it.adminRole }.forEach { u ->
            val userPays = payments.filter { it.userId == u.id }
            val sum = computeMonthSummary(u, userPays, month)
            val iuranTxt = when (sum.iuranStatus) {
                DuesStatus.PAID -> "LUNAS"
                DuesStatus.PENDING -> "MENUNGGU"
                else -> "BELUM BAYAR"
            }
            val hidmatTxt = when {
                !u.hidmatEnabled -> "TIDAK AKTIF"
                sum.hidmatStatus == DuesStatus.PAID -> "LUNAS"
                sum.hidmatStatus == DuesStatus.PENDING -> "MENUNGGU"
                else -> "BELUM BAYAR"
            }
            val safeName = u.name.replace("\"", "\"\"")
            val safeHouse = u.house.replace("\"", "\"\"")
            val safePhone = u.phone.replace("\"", "\"\"")
            sb.appendLine("\"$safeName\",\"$safeHouse\",\"$safePhone\",\"$label\",\"$iuranTxt\",\"$hidmatTxt\"")
        }
        return sb.toString()
    }

    fun buildFundRecapCsv(
        month: String,
        residents: List<Resident>,
        payments: List<Payment>,
        settings: SystemSettings
    ): String {
        val sb = StringBuilder()
        sb.append('\uFEFF')
        val recap = computeFundRecap(month, residents, payments, settings)
        val label = monthLabel(month)
        sb.appendLine("REKAPITULASI DANA BLOK CE PSA - $label")
        sb.appendLine("Total Warga Aktif,${recap.totalResidentsCount}")
        sb.appendLine("Dana Iuran Masuk (Lunas),${recap.paidIuranAmount}")
        sb.appendLine("Dana Hidmat Masuk (Lunas),${recap.paidHidmatAmount}")
        sb.appendLine("Total Dana Masuk Bulan Ini,${recap.totalCollectedMonth}")
        sb.appendLine("Menunggu Verifikasi,${recap.pendingVerificationAmount}")
        sb.appendLine("Sisa Tagihan Belum Lunas,${recap.unpaidOutstandingAmount}")
        sb.appendLine("Akumulasi Lunas Tahun ${month.take(4)},${recap.yearTotalCollected}")
        sb.appendLine("Persentase Realisasi,${recap.collectionPercent}%")
        sb.appendLine()
        sb.appendLine("Rincian Metode Pembayaran,Jumlah Transaksi,Total Nominal")
        recap.methodBreakdowns.forEach { m ->
            val safeMethod = m.method.replace("\"", "\"\"")
            sb.appendLine("\"$safeMethod\",${m.count},${m.totalAmount}")
        }
        sb.appendLine()
        sb.appendLine("Nama Warga,Nomor Rumah,Nominal Iuran Lunas,Nominal Hidmat Lunas,Total Lunas")
        residents.filter { !it.adminRole }.forEach { u ->
            val paidUser = payments.filter { it.userId == u.id && it.month == month && it.status == "paid" }
            val iuranSum = paidUser.filter { it.type == "iuran" }.sumOf { it.amount }
            val hidmatSum = paidUser.filter { it.type == "hidmat" }.sumOf { it.amount }
            val safeName = u.name.replace("\"", "\"\"")
            val safeHouse = u.house.replace("\"", "\"\"")
            sb.appendLine("\"$safeName\",\"$safeHouse\",$iuranSum,$hidmatSum,${iuranSum + hidmatSum}")
        }
        return sb.toString()
    }

    fun observeAdminInvites(): Flow<List<AdminInvite>> = flow {
        val activeUid = requireUserId()
        val path = "admin_invites"
        emitAll(
            db.collection("admin_invites")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        AdminInvite::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == activeUid) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeDelegatedAdmins(): Flow<List<AdminRecord>> = flow {
        val activeUid = requireUserId()
        val path = "admins"
        emitAll(
            db.collection("admins")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        AdminRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == activeUid) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun createAdminInvite(
        label: String,
        targetEmail: String,
        expiresInDays: Int = 0
    ): Result<AdminInvite> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        val cleanLabel = label.trim().take(60).ifBlank { "Admin / Pengurus Blok" }
        val cleanTargetEmail = targetEmail.trim().lowercase(Locale.ROOT).take(120)
        val suffix = (1..4).map { "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"[Random.nextInt(32)] }.joinToString("")
        val code = "CE-ADM-$suffix"
        val path = "admin_invites/$code"
        val expiresAtMillis = if (expiresInDays > 0) {
            System.currentTimeMillis() + expiresInDays.coerceAtMost(365).toLong() * 86_400_000L
        } else {
            0L
        }
        return try {
            val payload = mapOf(
                "code" to code,
                "targetEmail" to cleanTargetEmail,
                "label" to cleanLabel,
                "used" to false,
                "usedByUid" to "",
                "usedByEmail" to "",
                "createdByUid" to uid,
                "expiresAtMillis" to expiresAtMillis,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("admin_invites").document(code).set(payload).await()
            Result.success(
                AdminInvite(
                    id = code,
                    code = code,
                    targetEmail = cleanTargetEmail,
                    label = cleanLabel,
                    used = false,
                    createdByUid = uid,
                    expiresAtMillis = expiresAtMillis
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteAdminInvite(code: String): Result<Unit> {
        val path = "admin_invites/$code"
        return try {
            requireUserId()
            db.collection("admin_invites").document(code).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun setResidentRole(
        targetUid: String,
        makeAdmin: Boolean,
        roleLabel: String = "Admin / Pengurus Blok"
    ): Result<Unit> {
        val actorUid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        val isActorPrimary = isBootstrappedAdmin(auth.currentUser)
        if (targetUid == actorUid && !makeAdmin) {
            return Result.failure(IllegalArgumentException("Tidak dapat menurunkan role akun admin Anda sendiri."))
        }
        val path = "residents/$targetUid"
        return try {
            val residentRef = db.collection("residents").document(targetUid)
            val snap = residentRef.get().await()
            if (!snap.exists()) {
                return Result.failure(IllegalArgumentException("Dokumen profil warga tidak ditemukan."))
            }
            val target = snap.toObject(
                Resident::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ) ?: return Result.failure(IllegalArgumentException("Data warga tidak valid."))

            if (target.isPermanentPrimaryEmail && !makeAdmin) {
                return Result.failure(
                    IllegalStateException("Admin Utama ($BOOTSTRAPPED_ADMIN_EMAIL) bersifat tetap dan tidak dapat diturunkan.")
                )
            }

            val existingAdminsSnap = db.collection("admins").get().await()
            val delegatedAdminIds = existingAdminsSnap.documents
                .filter { !(it.getString("email") ?: "").equals(BOOTSTRAPPED_ADMIN_EMAIL, ignoreCase = true) }
                .map { it.id }
                .toSet()
            val alreadyDelegated = targetUid in delegatedAdminIds

            if (!isActorPrimary && makeAdmin && !alreadyDelegated &&
                delegatedAdminIds.size >= MAX_DELEGATED_ADMINS_BY_PENGURUS
            ) {
                return Result.failure(
                    IllegalStateException("Pengurus Blok maksimal hanya dapat memilih $MAX_DELEGATED_ADMINS_BY_PENGURUS akun admin tambahan.")
                )
            }

            val nextCount = when {
                makeAdmin && !alreadyDelegated -> delegatedAdminIds.size + 1
                !makeAdmin && alreadyDelegated -> (delegatedAdminIds.size - 1).coerceAtLeast(0)
                else -> delegatedAdminIds.size
            }

            val cleanRole = if (makeAdmin) "admin" else "member"
            val cleanLabel = if (makeAdmin) {
                roleLabel.trim().take(60).ifBlank { "Admin / Pengurus Blok" }
            } else {
                "Warga / Member"
            }

            val batch = db.batch()
            batch.update(
                residentRef,
                mapOf(
                    "role" to cleanRole,
                    "roleLabel" to cleanLabel,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            val adminRef = db.collection("admins").document(targetUid)
            if (makeAdmin) {
                batch.set(
                    adminRef,
                    mapOf(
                        "userId" to targetUid,
                        "email" to target.email.ifBlank { "$targetUid@blokcepsa.id" }.take(120),
                        "roleLabel" to cleanLabel,
                        "inviteCode" to "DIRECT_ASSIGN",
                        "grantedByUid" to actorUid,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
            } else {
                batch.delete(adminRef)
            }
            batch.set(
                db.collection("admin_meta").document("delegated_counter"),
                mapOf(
                    "count" to nextCount,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
            val updatedEntity = target.copy(role = cleanRole, roleLabel = cleanLabel).toEntity()
            dao.upsertResident(updatedEntity)
            residentDao?.upsertResident(updatedEntity)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun adminEditResidentProfile(
        targetUid: String,
        username: String,
        name: String,
        house: String,
        phone: String,
        hidmatEnabled: Boolean,
        makeAdmin: Boolean,
        roleLabel: String,
        newPasswordOrNull: String? = null,
        active: Boolean? = null
    ): Result<Unit> {
        val actorUid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        val isActorPrimary = isBootstrappedAdmin(auth.currentUser)
        val cleanUsername = PasswordHasher.normalizeUsername(username)
        val cleanName = name.trim().take(120)
        val cleanHouse = house.trim().take(40)
        val cleanPhone = phone.trim().take(30)
        val trimmedPassword = newPasswordOrNull?.trim()?.takeIf { it.isNotEmpty() }
        if (trimmedPassword != null && trimmedPassword.length < 4) {
            return Result.failure(IllegalArgumentException("Password baru minimal 4 karakter."))
        }
        if (!PasswordHasher.isValidUsername(cleanUsername) || cleanName.isBlank() || cleanHouse.isBlank()) {
            return Result.failure(IllegalArgumentException("Username min 3 huruf, nama & nomor rumah wajib diisi."))
        }
        val isManualTarget = targetUid.startsWith(MANUAL_UID_PREFIX)
        val path = if (isManualTarget) {
            "managed_accounts/${targetUid.removePrefix(MANUAL_UID_PREFIX)}"
        } else {
            "residents/$targetUid"
        }
        return try {
            if (isManualTarget) {
                if (!isActorPrimary) {
                    return Result.failure(
                        IllegalStateException("Hanya Admin Utama yang dapat menyunting akun terkelola yang belum aktif.")
                    )
                }
                val accountId = targetUid.removePrefix(MANUAL_UID_PREFIX)
                val existingManaged = dao.getManagedAccountById(accountId)?.toDomain()
                    ?: db.collection("managed_accounts").document(accountId).get().await()
                        .toObject(ManagedAccount::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    ?: return Result.failure(IllegalArgumentException("Data akun warga tidak ditemukan."))

                if (cleanUsername != existingManaged.username) {
                    val dupLocal = dao.getManagedAccountByUsername(cleanUsername)
                    if (dupLocal != null && dupLocal.accountId != existingManaged.effectiveId) {
                        return Result.failure(IllegalArgumentException("Username @$cleanUsername sudah digunakan akun lain."))
                    }
                    val uLookup = PasswordHasher.usernameLookupId(cleanUsername)
                    if (uLookup.isNotBlank()) {
                        val cloudDup = runCatching {
                            db.collection("manual_login_index").document(uLookup).get().await()
                        }.getOrNull()
                        val ownerId = cloudDup?.getString("accountId").orEmpty()
                        if (cloudDup?.exists() == true && ownerId.isNotBlank() && ownerId != existingManaged.effectiveId) {
                            return Result.failure(IllegalArgumentException("Username @$cleanUsername sudah digunakan akun lain."))
                        }
                    }
                }

                val nextSalt = if (trimmedPassword != null) PasswordHasher.generateSalt() else existingManaged.passwordSalt
                val nextHash = if (trimmedPassword != null) PasswordHasher.hashPassword(trimmedPassword, nextSalt) else existingManaged.passwordHash
                val nextActive = active ?: existingManaged.active
                val updatedManaged = existingManaged.copy(
                    username = cleanUsername,
                    passwordSalt = nextSalt,
                    passwordHash = nextHash,
                    active = nextActive,
                    name = cleanName,
                    house = cleanHouse,
                    phone = cleanPhone,
                    hidmatEnabled = hidmatEnabled
                )
                val batch = db.batch()
                batch.update(
                    db.collection("managed_accounts").document(existingManaged.effectiveId),
                    mapOf(
                        "username" to cleanUsername,
                        "passwordSalt" to nextSalt,
                        "passwordHash" to nextHash,
                        "active" to nextActive,
                        "name" to cleanName,
                        "house" to cleanHouse,
                        "phone" to cleanPhone,
                        "hidmatEnabled" to hidmatEnabled,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                appendManualLoginIndexWrites(batch, previous = existingManaged, updated = updatedManaged)
                if (updatedManaged.boundGoogleUid.isNotBlank()) {
                    val resRef = db.collection("residents").document(updatedManaged.boundGoogleUid)
                    if (runCatching { resRef.get().await().exists() }.getOrDefault(false)) {
                        batch.update(
                            resRef,
                            mapOf(
                                "username" to cleanUsername,
                                "name" to cleanName,
                                "house" to cleanHouse,
                                "phone" to cleanPhone,
                                "hidmatEnabled" to hidmatEnabled,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    }
                }
                batch.commit().await()
                dao.upsertManagedAccount(updatedManaged.toEntity(pendingProfileSync = false))
                if (updatedManaged.boundGoogleUid.isNotBlank()) {
                    dao.getResidentOnce(updatedManaged.boundGoogleUid)?.let { cachedRes ->
                        val updatedRes = cachedRes.copy(
                            username = cleanUsername,
                            name = cleanName,
                            house = cleanHouse,
                            phone = cleanPhone,
                            hidmatEnabled = hidmatEnabled
                        )
                        dao.upsertResident(updatedRes)
                        residentDao?.upsertResident(updatedRes)
                    }
                }
                return Result.success(Unit)
            }

            val residentRef = db.collection("residents").document(targetUid)
            val snap = residentRef.get().await()
            if (!snap.exists()) {
                val managedByUid = dao.getManagedAccountByBoundUid(targetUid)?.toDomain()
                    ?: db.collection("managed_accounts")
                        .whereEqualTo("boundGoogleUid", targetUid)
                        .limit(1)
                        .get()
                        .await()
                        .toObjects(ManagedAccount::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .firstOrNull()
                    ?: return Result.failure(IllegalArgumentException("Data warga tidak ditemukan."))
                return adminEditResidentProfile(
                    targetUid = "$MANUAL_UID_PREFIX${managedByUid.effectiveId}",
                    username = cleanUsername,
                    name = cleanName,
                    house = cleanHouse,
                    phone = cleanPhone,
                    hidmatEnabled = hidmatEnabled,
                    makeAdmin = makeAdmin,
                    roleLabel = roleLabel,
                    newPasswordOrNull = trimmedPassword,
                    active = active
                )
            }
            val target = snap.toObject(
                Resident::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ) ?: return Result.failure(IllegalArgumentException("Data warga tidak valid."))

            if (!isActorPrimary && target.adminRole) {
                return Result.failure(
                    IllegalStateException("Hanya Admin Utama yang dapat menyunting profil Pengurus Blok.")
                )
            }
            if (target.isPermanentPrimaryEmail && !makeAdmin) {
                return Result.failure(
                    IllegalStateException("Admin Utama ($BOOTSTRAPPED_ADMIN_EMAIL) bersifat tetap dan tidak dapat diturunkan.")
                )
            }
            if (targetUid == actorUid && !makeAdmin) {
                return Result.failure(IllegalArgumentException("Tidak dapat menurunkan role akun Anda sendiri."))
            }

            val existingAdminsSnap = runCatching { db.collection("admins").get().await() }.getOrNull()
            val delegatedAdminIds = existingAdminsSnap?.documents
                ?.filter { !(it.getString("email") ?: "").equals(BOOTSTRAPPED_ADMIN_EMAIL, ignoreCase = true) }
                ?.map { it.id }
                ?.toSet()
                ?: emptySet()
            val alreadyDelegated = targetUid in delegatedAdminIds

            if (!isActorPrimary && makeAdmin && !alreadyDelegated &&
                delegatedAdminIds.size >= MAX_DELEGATED_ADMINS_BY_PENGURUS
            ) {
                return Result.failure(
                    IllegalStateException("Pengurus Blok maksimal hanya dapat memilih $MAX_DELEGATED_ADMINS_BY_PENGURUS akun admin tambahan.")
                )
            }

            val finalRole = if (target.isPermanentPrimaryEmail || makeAdmin) "admin" else "member"
            val finalLabel = when {
                target.isPermanentPrimaryEmail -> "Admin Utama Blok CE"
                finalRole == "admin" -> roleLabel.trim().take(60).ifBlank { "Admin / Pengurus Blok" }
                else -> "Warga / Member"
            }

            val linkedManaged = dao.getManagedAccountByBoundUid(targetUid)?.toDomain()
                ?: if (target.email.isNotBlank()) {
                    dao.getManagedAccountByEmail(target.email.trim().lowercase(Locale.ROOT))?.toDomain()
                } else {
                    null
                }
                ?: runCatching {
                    db.collection("managed_accounts")
                        .whereEqualTo("boundGoogleUid", targetUid)
                        .limit(1)
                        .get()
                        .await()
                        .toObjects(ManagedAccount::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .firstOrNull()
                }.getOrNull()

            if (linkedManaged != null && cleanUsername != linkedManaged.username) {
                val dupLocal = dao.getManagedAccountByUsername(cleanUsername)
                if (dupLocal != null && dupLocal.accountId != linkedManaged.effectiveId) {
                    return Result.failure(IllegalArgumentException("Username @$cleanUsername sudah digunakan akun lain."))
                }
            }

            val batch = db.batch()
            batch.update(
                residentRef,
                mapOf(
                    "username" to cleanUsername,
                    "name" to cleanName,
                    "house" to cleanHouse,
                    "phone" to cleanPhone,
                    "hidmatEnabled" to hidmatEnabled,
                    "role" to finalRole,
                    "roleLabel" to finalLabel,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            if (!target.isPermanentPrimaryEmail) {
                val adminRef = db.collection("admins").document(targetUid)
                val nextCount = when {
                    finalRole == "admin" && !alreadyDelegated -> delegatedAdminIds.size + 1
                    finalRole != "admin" && alreadyDelegated -> (delegatedAdminIds.size - 1).coerceAtLeast(0)
                    else -> delegatedAdminIds.size
                }
                if (finalRole == "admin") {
                    batch.set(
                        adminRef,
                        mapOf(
                            "userId" to targetUid,
                            "email" to target.email.ifBlank { "$targetUid@blokcepsa.id" }.take(120),
                            "roleLabel" to finalLabel,
                            "inviteCode" to "DIRECT_ASSIGN",
                            "grantedByUid" to actorUid,
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                    )
                } else if (alreadyDelegated || target.adminRole) {
                    batch.delete(adminRef)
                }
                if (existingAdminsSnap != null && (finalRole == "admin") != alreadyDelegated) {
                    batch.set(
                        db.collection("admin_meta").document("delegated_counter"),
                        mapOf(
                            "count" to nextCount,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }

            var updatedManagedDomain: ManagedAccount? = null
            if (linkedManaged != null && (isActorPrimary || linkedManaged.boundGoogleUid == actorUid)) {
                val nextSalt = if (isActorPrimary && trimmedPassword != null) PasswordHasher.generateSalt() else linkedManaged.passwordSalt
                val nextHash = if (isActorPrimary && trimmedPassword != null) PasswordHasher.hashPassword(trimmedPassword, nextSalt) else linkedManaged.passwordHash
                val nextActive = if (isActorPrimary && active != null) active else linkedManaged.active
                val nextManaged = linkedManaged.copy(
                    username = cleanUsername,
                    passwordSalt = nextSalt,
                    passwordHash = nextHash,
                    active = nextActive,
                    name = cleanName,
                    house = cleanHouse,
                    phone = cleanPhone,
                    hidmatEnabled = hidmatEnabled,
                    role = finalRole,
                    roleLabel = finalLabel
                )
                updatedManagedDomain = nextManaged
                batch.update(
                    db.collection("managed_accounts").document(linkedManaged.effectiveId),
                    mapOf(
                        "username" to cleanUsername,
                        "passwordSalt" to nextSalt,
                        "passwordHash" to nextHash,
                        "active" to nextActive,
                        "name" to cleanName,
                        "house" to cleanHouse,
                        "phone" to cleanPhone,
                        "hidmatEnabled" to hidmatEnabled,
                        "role" to finalRole,
                        "roleLabel" to finalLabel,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                appendManualLoginIndexWrites(batch, previous = linkedManaged, updated = nextManaged)
            }

            batch.commit().await()
            val updatedEntity = target.copy(
                username = cleanUsername,
                name = cleanName,
                house = cleanHouse,
                phone = cleanPhone,
                hidmatEnabled = hidmatEnabled,
                role = finalRole,
                roleLabel = finalLabel
            ).toEntity()
            dao.upsertResident(updatedEntity)
            residentDao?.upsertResident(updatedEntity)
            updatedManagedDomain?.let { dao.upsertManagedAccount(it.toEntity(pendingProfileSync = false)) }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun revokeDelegatedAdmin(targetUid: String): Result<Unit> {
        return setResidentRole(targetUid, makeAdmin = false, roleLabel = "Warga / Member")
    }

    suspend fun redeemAdminInvite(rawCode: String): Result<String> {
        val user = auth.currentUser
            ?: return Result.failure(IllegalStateException("Silakan masuk dengan Google terlebih dahulu."))
        if (!user.isEmailVerified || user.email.isNullOrBlank()) {
            return Result.failure(IllegalStateException("Email Google harus terverifikasi untuk aktivasi admin."))
        }
        val code = rawCode.trim().uppercase(Locale.ROOT)
        if (!code.matches(Regex("^[A-Z0-9\\-]{6,32}$"))) {
            return Result.failure(IllegalArgumentException("Format kode undangan admin tidak valid."))
        }
        val userEmail = user.email!!
        val path = "admin_invites/$code"
        return try {
            val inviteRef = db.collection("admin_invites").document(code)
            val inviteSnap = inviteRef.get().await()
            if (!inviteSnap.exists()) {
                return Result.failure(IllegalArgumentException("Kode undangan admin tidak ditemukan."))
            }
            val invite = inviteSnap.toObject(AdminInvite::class.java)
                ?: return Result.failure(IllegalArgumentException("Data kode undangan tidak valid."))
            if (invite.used) {
                return Result.failure(IllegalStateException("Kode undangan ini sudah pernah digunakan."))
            }
            if (invite.isExpired) {
                return Result.failure(
                    IllegalStateException("Kode undangan admin ini sudah kedaluwarsa. Minta Admin Utama membuat kode baru.")
                )
            }
            if (invite.targetEmail.isNotBlank() && !invite.targetEmail.equals(userEmail, ignoreCase = true)) {
                return Result.failure(IllegalStateException("Kode ini khusus untuk akun ${invite.targetEmail}."))
            }

            val residentRef = db.collection("residents").document(user.uid)
            val residentSnap = residentRef.get().await()
            val adminRef = db.collection("admins").document(user.uid)
            val assignedLabel = invite.label.ifBlank { "Admin / Pengurus Blok" }.take(60)

            val batch = db.batch()
            batch.update(
                inviteRef,
                mapOf(
                    "used" to true,
                    "usedByUid" to user.uid,
                    "usedByEmail" to userEmail,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.set(
                adminRef,
                mapOf(
                    "userId" to user.uid,
                    "email" to userEmail,
                    "roleLabel" to assignedLabel,
                    "inviteCode" to code,
                    "grantedByUid" to invite.createdByUid,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            )
            val updatedResident: Resident? = if (residentSnap.exists()) {
                batch.update(
                    residentRef,
                    mapOf(
                        "role" to "admin",
                        "roleLabel" to assignedLabel,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                residentSnap.toObject(
                    Resident::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )?.copy(role = "admin", roleLabel = assignedLabel)
            } else {
                val rawUsername = userEmail.substringBefore("@")
                    .lowercase(Locale.ROOT)
                    .replace(Regex("[^a-z0-9._-]"), "")
                    .ifBlank { "admin" }
                    .take(60)
                val displayName = (user.displayName ?: rawUsername).take(120)
                batch.set(
                    residentRef,
                    mapOf(
                        "userId" to user.uid,
                        "username" to rawUsername,
                        "name" to displayName,
                        "house" to "Pos Admin CE",
                        "phone" to "",
                        "email" to userEmail,
                        "role" to "admin",
                        "roleLabel" to assignedLabel,
                        "hidmatEnabled" to false,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                Resident(
                    id = user.uid,
                    userId = user.uid,
                    username = rawUsername,
                    name = displayName,
                    house = "Pos Admin CE",
                    phone = "",
                    email = userEmail,
                    role = "admin",
                    roleLabel = assignedLabel,
                    hidmatEnabled = false
                )
            }
            batch.commit().await()
            if (updatedResident != null) {
                val updatedEntity = updatedResident.toEntity()
                dao.upsertResident(updatedEntity)
                residentDao?.upsertResident(updatedEntity)
            }
            Result.success(assignedLabel)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    /**
     * Generates `'unpaid'` monthly payment records (`iuran` and, when enabled, `hidmat`)
     * for the given `YYYY-MM` period (2026..2050) based on current [SystemSettings].
     *
     * - When executed under Primary Admin credentials, generates missing `'unpaid'` records
     *   for ALL active residents (`role != "admin"`).
     * - When executed under a regular resident session, ensures their own `'unpaid'` records
     *   exist without touching other residents (respecting zero-trust Firestore rules).
     */
    suspend fun generateMonthlyUnpaidPayments(targetMonth: String): Result<Int> {
        val user = auth.currentUser ?: return Result.success(0)
        if (!isWithinBillingHorizon(targetMonth)) {
            return Result.failure(IllegalArgumentException("Periode di luar rentang 2026-2050: $targetMonth"))
        }
        val path = "payments"
        return try {
            val settingsSnap = db.collection("system_settings").document("config").get().await()
            val settings = settingsSnap.toObject(
                SystemSettings::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ) ?: SystemSettings()
            dao.upsertSettings(settings.toEntity())

            val dateLabel = formattedToday()
            val autoNote = "Tagihan otomatis tgl 1 (${monthLabel(targetMonth)})".take(200)
            val isPrimary = isBootstrappedAdmin(user)
            val isAdmin = isPrimary || try {
                db.collection("admins").document(user.uid).get().await().exists()
            } catch (_: Exception) {
                false
            }

            val targetResidents: List<Resident>
            val existingPaymentIds: Set<String>
            val existingMonthPayments: List<Payment>

            if (isAdmin) {
                val resSnap = db.collection("residents").get().await()
                val allRes = resSnap.toObjects(
                    Resident::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
                val allEntities = allRes.map { it.toEntity() }
                dao.replaceAllResidents(allEntities)
                residentDao?.replaceAllResidents(allEntities)
                targetResidents = allRes.filter { !it.adminRole && it.userId.isNotBlank() }

                val paySnap = db.collection("payments")
                    .whereEqualTo("month", targetMonth)
                    .get()
                    .await()
                existingMonthPayments = paySnap.toObjects(
                    Payment::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
                existingPaymentIds = existingMonthPayments.map { it.id }.toSet()
            } else {
                val ownSnap = db.collection("residents").document(user.uid).get().await()
                val ownResident = ownSnap.toObject(
                    Resident::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
                targetResidents = if (ownResident != null && !ownResident.adminRole) {
                    listOf(ownResident)
                } else {
                    emptyList()
                }
                val ownPaySnap = db.collection("payments")
                    .whereEqualTo("userId", user.uid)
                    .get()
                    .await()
                existingMonthPayments = ownPaySnap.toObjects(
                    Payment::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ).filter { it.month == targetMonth }
                existingPaymentIds = existingMonthPayments.map { it.id }.toSet()
            }

            data class UnpaidBillSpec(
                val docId: String,
                val userId: String,
                val type: String,
                val amount: Long
            )

            val (monthIuranTariff, monthHidmatTariff) = resolveTariffForMonth(targetMonth, settings)
            val toCreate = mutableListOf<UnpaidBillSpec>()
            for (resident in targetResidents) {
                val residentUid = resident.id.ifBlank { resident.userId }
                val iuranId = "${residentUid}_${targetMonth}_iuran"
                if (iuranId !in existingPaymentIds) {
                    toCreate.add(UnpaidBillSpec(iuranId, residentUid, "iuran", monthIuranTariff))
                }
                if (resident.hidmatEnabled) {
                    val hidmatId = "${residentUid}_${targetMonth}_hidmat"
                    if (hidmatId !in existingPaymentIds) {
                        toCreate.add(UnpaidBillSpec(hidmatId, residentUid, "hidmat", monthHidmatTariff))
                    }
                }
            }

            if (toCreate.isNotEmpty()) {
                val createdDomain = mutableListOf<Payment>()
                // Firestore WriteBatch limit is 500 operations; chunk at 450
                for (chunk in toCreate.chunked(450)) {
                    val batch = db.batch()
                    for (spec in chunk) {
                        val payload = mapOf(
                            "userId" to spec.userId,
                            "month" to targetMonth,
                            "type" to spec.type,
                            "amount" to spec.amount,
                            "status" to "unpaid",
                            "dateLabel" to dateLabel,
                            "method" to AUTO_BILL_METHOD,
                            "note" to autoNote,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                        batch.set(db.collection("payments").document(spec.docId), payload)
                        createdDomain.add(
                            Payment(
                                id = spec.docId,
                                userId = spec.userId,
                                month = targetMonth,
                                type = spec.type,
                                amount = spec.amount,
                                status = "unpaid",
                                dateLabel = dateLabel,
                                method = AUTO_BILL_METHOD,
                                note = autoNote
                            )
                        )
                    }
                    batch.commit().await()
                }
                dao.upsertPayments(createdDomain.map { it.toEntity() })
                val now = System.currentTimeMillis()
                duesDao?.upsertDuesList(
                    createdDomain.map { it.toDuesEntity(syncStatus = DuesSyncStatus.SYNCED, lastSyncedAtMillis = now) }
                )
            }

            if (isAdmin && targetResidents.isNotEmpty()) {
                val paidIuran = targetResidents.count { member ->
                    val memberUid = member.id.ifBlank { member.userId }
                    existingMonthPayments.any {
                        it.userId == memberUid && it.type == "iuran" && it.status == "paid"
                    }
                }
                val pendingVerificationCount = existingMonthPayments.count {
                    it.status == "pending" && it.method != AUTO_BILL_METHOD
                }
                db.collection("monthly_summaries").document(targetMonth).set(
                    mapOf(
                        "month" to targetMonth,
                        "totalMembers" to targetResidents.size.toLong(),
                        "paidIuranCount" to paidIuran.toLong(),
                        "pendingCount" to pendingVerificationCount.toLong(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            Result.success(toCreate.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    /**
     * Matches an incoming live DANA app notification against open resident payments.
     * Supports:
     * 1. Unique pending confirmation matching exact `amount` or matching resident `senderHint`.
     * 2. Unambiguous `'unpaid'` bill for `senderHint` with matching `amount`.
     * Updates matched Firestore payment(s) to `"paid"` automatically and logs the result in Room.
     */
    suspend fun processLiveDanaNotification(
        eventId: Long,
        amount: Long,
        senderHint: String,
        methodLabel: String,
        autoVerifyEnabled: Boolean
    ): Result<String> {
        val user = auth.currentUser ?: return Result.failure(IllegalStateException("Belum login."))
        return try {
            val isPrimary = isBootstrappedAdmin(user)
            val hasAdminDoc = if (!isPrimary) {
                db.collection("admins").document(user.uid).get().await().exists()
            } else {
                false
            }
            if (!isPrimary && !hasAdminDoc) {
                dao.updateDanaLiveEventStatus(eventId, "IGNORED", "Akun aktif bukan Admin")
                return Result.success("Akun bukan Admin.")
            }

            if (!autoVerifyEnabled) {
                dao.updateDanaLiveEventStatus(
                    eventId,
                    "NEED_REVIEW",
                    "Auto-verifikasi nonaktif • ${formatRupiah(amount)}"
                )
                return Result.success("Menunggu konfirmasi manual admin.")
            }

            val resSnap = db.collection("residents").get().await()
            val residents = resSnap.toObjects(
                Resident::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )
            val resById = residents.associateBy { it.id }

            val pendingSnap = db.collection("payments")
                .whereEqualTo("status", "pending")
                .get()
                .await()
            val openPending = pendingSnap.toObjects(
                Payment::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ).filter { it.method != AUTO_BILL_METHOD }

            val cleanHint = senderHint.trim().lowercase(Locale.ROOT)
            fun matchesSender(r: Resident?): Boolean {
                if (cleanHint.length < 3 || r == null) return false
                val rName = r.name.lowercase(Locale.ROOT)
                val rUser = r.username.lowercase(Locale.ROOT)
                return rName.contains(cleanHint) || cleanHint.contains(rName) ||
                    (rUser.length >= 3 && cleanHint.contains(rUser))
            }

            // 1. Check single pending doc with matching amount (preferring sender hint match)
            val exactSingleMatches = openPending.filter { it.amount == amount }
            val chosenSingle = when {
                exactSingleMatches.size == 1 -> exactSingleMatches.first()
                exactSingleMatches.size > 1 && cleanHint.isNotBlank() -> {
                    val hintFiltered = exactSingleMatches.filter { matchesSender(resById[it.userId]) }
                    if (hintFiltered.size == 1) hintFiltered.first() else null
                }
                else -> null
            }

            // 2. Check combined Iuran + Hidmat pending bundle for one resident in same month
            val chosenBundle: List<Payment>? = if (chosenSingle == null) {
                val bundles = openPending.groupBy { it.userId to it.month }
                    .values
                    .filter { group -> group.size >= 2 && group.sumOf { it.amount } == amount }
                when {
                    bundles.size == 1 -> bundles.first()
                    bundles.size > 1 && cleanHint.isNotBlank() -> {
                        val hintBundles = bundles.filter { group ->
                            matchesSender(resById[group.first().userId])
                        }
                        if (hintBundles.size == 1) hintBundles.first() else null
                    }
                    else -> null
                }
            } else {
                null
            }

            // 3. Fallback: unambiguous `'unpaid'` bill if senderHint identifies resident + exact amount
            val chosenUnpaid: Payment? = if (chosenSingle == null && chosenBundle == null && cleanHint.length >= 3) {
                val unpaidSnap = db.collection("payments")
                    .whereEqualTo("status", "unpaid")
                    .get()
                    .await()
                val unpaidMatches = unpaidSnap.toObjects(
                    Payment::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ).filter { it.amount == amount && matchesSender(resById[it.userId]) }
                if (unpaidMatches.size == 1) unpaidMatches.first() else null
            } else {
                null
            }

            val targets = chosenBundle ?: listOfNotNull(chosenSingle ?: chosenUnpaid)
            if (targets.isEmpty()) {
                val statusLabel = if (exactSingleMatches.size > 1) "NEED_REVIEW" else "UNMATCHED"
                val detail = if (exactSingleMatches.size > 1) {
                    "${exactSingleMatches.size} konfirmasi nominal ${formatRupiah(amount)} cocok — pilih manual"
                } else {
                    "Belum ada tagihan cocok untuk ${formatRupiah(amount)}"
                }
                dao.updateDanaLiveEventStatus(eventId, statusLabel, detail)
                return Result.success(detail)
            }

            val noteText = buildString {
                append("Verifikasi DANA Live otomatis")
                if (senderHint.isNotBlank()) append(" • Dari: $senderHint")
            }.take(200)
            val dateLabel = formattedToday()

            val batch = db.batch()
            for (pay in targets) {
                batch.update(
                    db.collection("payments").document(pay.id),
                    mapOf(
                        "status" to "paid",
                        "dateLabel" to dateLabel,
                        "method" to methodLabel.take(50),
                        "note" to noteText,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
            runCatching { recomputeAndPublishGlobalKasSummary() }

            val residentName = resById[targets.first().userId]?.name ?: targets.first().userId
            val summaryMsg = "LUNAS OTOMATIS: $residentName (${targets.joinToString("+") { it.type.uppercase() }} ${monthLabel(targets.first().month)})"
            dao.updateDanaLiveEventStatus(eventId, "AUTO_VERIFIED", summaryMsg)
            Result.success(summaryMsg)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            dao.updateDanaLiveEventStatus(eventId, "ERROR", e.localizedMessage ?: "Gagal sinkron DANA live")
            handleFirestoreError(e, OperationType.WRITE, "payments")
            Result.failure(e)
        }
    }

    suspend fun verifyLiveDanaForPayment(eventId: Long, paymentId: String, senderHint: String): Result<Unit> {
        val path = "payments/$paymentId"
        return try {
            requireUserId()
            val noteText = buildString {
                append("Verifikasi DANA Live (Konfirmasi Admin)")
                if (senderHint.isNotBlank()) append(" • Dari: $senderHint")
            }.take(200)
            db.collection("payments").document(paymentId).update(
                mapOf(
                    "status" to "paid",
                    "dateLabel" to formattedToday(),
                    "method" to "DANA Live",
                    "note" to noteText,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            dao.updateDanaLiveEventStatus(eventId, "AUTO_VERIFIED", "Diverifikasi manual dari mutasi DANA live")
            runCatching { recomputeAndPublishGlobalKasSummary() }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    private data class WebhookMatchOutcome(
        val status: String,
        val targets: List<Payment>,
        val summary: String
    )

    private fun matchOpenPayments(
        amount: Long,
        senderName: String,
        senderPhone: String,
        houseHint: String,
        monthHint: String,
        paymentTypeHint: String,
        residents: List<Resident>,
        allOpenPayments: List<Payment>
    ): WebhookMatchOutcome {
        val resById = residents.associateBy { it.id }
        val cleanName = senderName.trim().lowercase(Locale.ROOT)
        val cleanHouse = houseHint.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), "")
        val cleanPhone = senderPhone.filter { it.isDigit() }
        val cleanMonth = monthHint.trim()
        val cleanType = paymentTypeHint.trim().lowercase(Locale.ROOT)

        fun matchesResident(r: Resident?): Boolean {
            if (r == null) return false
            if (cleanName.length >= 3) {
                val rName = r.name.lowercase(Locale.ROOT)
                val rUser = r.username.lowercase(Locale.ROOT)
                if ((rName.isNotBlank() && (rName.contains(cleanName) || cleanName.contains(rName))) ||
                    (rUser.length >= 3 && cleanName.contains(rUser))
                ) {
                    return true
                }
            }
            if (cleanHouse.length >= 2) {
                val rHouse = r.house.lowercase(Locale.ROOT).replace(Regex("\\s+"), "")
                if (rHouse.isNotBlank() && (rHouse.contains(cleanHouse) || cleanHouse.contains(rHouse))) {
                    return true
                }
            }
            if (cleanPhone.length >= 6) {
                val rPhone = r.phone.filter { it.isDigit() }
                if (rPhone.isNotBlank() && rPhone.endsWith(cleanPhone.takeLast(6))) {
                    return true
                }
            }
            return false
        }

        fun applyHints(list: List<Payment>): List<Payment> = list.filter { p ->
            val monthOk = cleanMonth.isBlank() || p.month == cleanMonth
            val typeOk = cleanType.isBlank() || cleanType == "both" || p.type == cleanType
            monthOk && typeOk
        }

        val openPending = applyHints(
            allOpenPayments.filter { it.status == "pending" && it.method != AUTO_BILL_METHOD }
        )
        val openUnpaid = applyHints(
            allOpenPayments.filter {
                it.status == "unpaid" || (it.status == "pending" && it.method == AUTO_BILL_METHOD)
            }
        )

        val exactSingle = openPending.filter { it.amount == amount }
        val chosenSingle = when {
            exactSingle.size == 1 -> exactSingle.first()
            exactSingle.size > 1 -> {
                val hinted = exactSingle.filter { matchesResident(resById[it.userId]) }
                if (hinted.size == 1) hinted.first() else null
            }
            else -> null
        }

        val chosenBundle: List<Payment>? = if (chosenSingle == null) {
            val bundles = openPending.groupBy { it.userId to it.month }
                .values
                .filter { grp -> grp.size >= 2 && grp.sumOf { it.amount } == amount }
            when {
                bundles.size == 1 -> bundles.first()
                bundles.size > 1 -> {
                    val hintedBundles = bundles.filter { grp -> matchesResident(resById[grp.first().userId]) }
                    if (hintedBundles.size == 1) hintedBundles.first() else null
                }
                else -> null
            }
        } else {
            null
        }

        val hasIdentityHint = cleanName.length >= 3 || cleanHouse.length >= 2 || cleanPhone.length >= 6
        val chosenUnpaidTargets: List<Payment> = if (chosenSingle == null && chosenBundle == null && hasIdentityHint) {
            val resUnpaid = openUnpaid.filter { matchesResident(resById[it.userId]) }
            val singleUnpaid = resUnpaid.filter { it.amount == amount }
            if (singleUnpaid.size == 1) {
                singleUnpaid
            } else {
                val bundlesUnpaid = resUnpaid.groupBy { it.userId to it.month }
                    .values
                    .filter { grp -> grp.size >= 2 && grp.sumOf { it.amount } == amount }
                if (bundlesUnpaid.size == 1) bundlesUnpaid.first() else emptyList()
            }
        } else {
            emptyList()
        }

        val targets = chosenBundle ?: if (chosenSingle != null) listOf(chosenSingle) else chosenUnpaidTargets
        if (targets.isEmpty()) {
            return if (exactSingle.size > 1) {
                WebhookMatchOutcome(
                    status = "NEED_REVIEW",
                    targets = emptyList(),
                    summary = "${exactSingle.size} konfirmasi nominal ${formatRupiah(amount)} cocok — pilih manual"
                )
            } else {
                WebhookMatchOutcome(
                    status = "UNMATCHED",
                    targets = emptyList(),
                    summary = "Belum ada tagihan cocok untuk ${formatRupiah(amount)}"
                )
            }
        }

        val ownerName = resById[targets.first().userId]?.name ?: targets.first().userId
        val summaryMsg = "LUNAS WEBHOOK: $ownerName (${targets.joinToString("+") { it.type.uppercase() }} ${monthLabel(targets.first().month)})".take(250)
        return WebhookMatchOutcome(
            status = "AUTO_VERIFIED",
            targets = targets,
            summary = summaryMsg
        )
    }

    fun observeDanaWebhookConfig(): Flow<DanaWebhookConfig> = flow {
        val activeUid = requireUserId()
        val path = "admin_configs/dana_webhook"
        emitAll(
            db.collection("admin_configs").document("dana_webhook")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObject(
                        DanaWebhookConfig::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ) ?: DanaWebhookConfig()
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == activeUid) {
                        handleFirestoreError(ex, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    suspend fun saveDanaWebhookConfig(config: DanaWebhookConfig): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        val path = "admin_configs/dana_webhook"
        return try {
            val docRef = db.collection("admin_configs").document("dana_webhook")
            val exists = docRef.get().await().exists()
            val cleanUrl = config.webhookUrl.trim().take(500)
            val cleanSecret = config.webhookSecret.trim().take(200)
            if (exists) {
                docRef.update(
                    mapOf(
                        "webhookUrl" to cleanUrl,
                        "webhookSecret" to cleanSecret,
                        "relayFromAndroidEnabled" to config.relayFromAndroidEnabled,
                        "autoVerifyWebhookEvents" to config.autoVerifyWebhookEvents,
                        "updatedByUid" to uid,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "webhookUrl" to cleanUrl,
                        "webhookSecret" to cleanSecret,
                        "relayFromAndroidEnabled" to config.relayFromAndroidEnabled,
                        "autoVerifyWebhookEvents" to config.autoVerifyWebhookEvents,
                        "updatedByUid" to uid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    fun observeDanaWebhookEvents(): Flow<List<DanaWebhookEvent>> = flow {
        val activeUid = requireUserId()
        val path = "dana_webhook_events"
        emitAll(
            db.collection("dana_webhook_events")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        DanaWebhookEvent::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == activeUid) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun claimAndVerifyWebhookEvent(event: DanaWebhookEvent): Result<String> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        val docId = event.id.ifBlank { event.referenceId }
        if (docId.isBlank()) {
            return Result.failure(IllegalArgumentException("ID event webhook tidak valid."))
        }
        val path = "dana_webhook_events/$docId"
        return try {
            val resSnap = db.collection("residents").get().await()
            val residents = resSnap.toObjects(
                Resident::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )
            val openSnap = db.collection("payments")
                .whereIn("status", listOf("pending", "unpaid"))
                .get()
                .await()
            val openPayments = openSnap.toObjects(
                Payment::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )

            val outcome = matchOpenPayments(
                amount = event.amount,
                senderName = event.senderName,
                senderPhone = event.senderPhone,
                houseHint = event.houseHint,
                monthHint = event.monthHint,
                paymentTypeHint = event.paymentTypeHint,
                residents = residents,
                allOpenPayments = openPayments
            )

            val batch = db.batch()
            val dateLabel = formattedToday()
            val noteText = buildString {
                append("Verifikasi DANA Webhook (${event.referenceId.ifBlank { docId }})")
                if (event.senderName.isNotBlank()) append(" • Dari: ${event.senderName}")
            }.take(200)

            for (pay in outcome.targets) {
                batch.update(
                    db.collection("payments").document(pay.id),
                    mapOf(
                        "status" to "paid",
                        "dateLabel" to dateLabel,
                        "method" to "DANA Webhook Live",
                        "note" to noteText,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }

            batch.update(
                db.collection("dana_webhook_events").document(docId),
                mapOf(
                    "status" to outcome.status,
                    "matchedPaymentId" to (outcome.targets.firstOrNull()?.id ?: ""),
                    "matchedSummary" to outcome.summary.take(250),
                    "verifiedByUid" to uid,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
            if (outcome.targets.isNotEmpty()) {
                runCatching { recomputeAndPublishGlobalKasSummary() }
            }
            Result.success(outcome.summary)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun verifyWebhookEventForPayment(
        eventId: String,
        paymentId: String,
        senderName: String
    ): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        val path = "dana_webhook_events/$eventId"
        return try {
            val noteText = buildString {
                append("Verifikasi DANA Webhook (Manual Admin)")
                if (senderName.isNotBlank()) append(" • Dari: $senderName")
            }.take(200)
            val batch = db.batch()
            batch.update(
                db.collection("payments").document(paymentId),
                mapOf(
                    "status" to "paid",
                    "dateLabel" to formattedToday(),
                    "method" to "DANA Webhook Live",
                    "note" to noteText,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.update(
                db.collection("dana_webhook_events").document(eventId),
                mapOf(
                    "status" to "AUTO_VERIFIED",
                    "matchedPaymentId" to paymentId.take(128),
                    "matchedSummary" to "Diverifikasi manual dari event webhook ($paymentId)".take(250),
                    "verifiedByUid" to uid,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
            runCatching { recomputeAndPublishGlobalKasSummary() }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteDanaWebhookEvent(eventId: String): Result<Unit> {
        val path = "dana_webhook_events/$eventId"
        return try {
            requireUserId()
            db.collection("dana_webhook_events").document(eventId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- LIVE ONLINE PRESENCE & ACTIVITY ANALYTICS (ADMIN UTAMA MONITOR) ---

    suspend fun upsertUserPresence(
        resident: Resident?,
        activeScreen: String,
        online: Boolean
    ) {
        val user = auth.currentUser ?: return
        val uid = user.uid
        val now = System.currentTimeMillis()
        // Write throttling for 1,000+ concurrent user stability: skip redundant heartbeats
        val shouldSkip = online &&
            lastPresenceOnline == true &&
            lastPresenceScreen == activeScreen &&
            (now - lastPresenceHeartbeatAtMs) < PRESENCE_HEARTBEAT_COOLDOWN_MS
        if (shouldSkip) return

        val path = "user_presence/$uid"
        try {
            val safeName = (
                resident?.name?.trim()?.takeIf { it.isNotEmpty() }
                    ?: user.displayName?.trim()?.takeIf { it.isNotEmpty() }
                    ?: "Warga"
                ).take(120)
            val payload = mapOf(
                "userId" to uid,
                "name" to safeName,
                "house" to (resident?.house?.ifBlank { null } ?: "-").take(40),
                "email" to (resident?.email?.ifBlank { null } ?: user.email ?: "").take(120),
                "role" to (resident?.role ?: "member"),
                "roleLabel" to (resident?.roleLabel?.ifBlank { null } ?: "Warga / Member").take(60),
                "online" to online,
                "activeScreen" to activeScreen.take(60),
                "lastSeenMillis" to now,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("user_presence").document(uid).set(payload).await()
            lastPresenceHeartbeatAtMs = now
            lastPresenceScreen = activeScreen
            lastPresenceOnline = online
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Presence heartbeat failures should remain silent so UX is uninterrupted
        }
    }

    fun observeOnlinePresence(): Flow<List<UserPresence>> = flow {
        val activeUid = requireUserId()
        val path = "user_presence"
        emitAll(
            db.collection("user_presence")
                .orderBy("lastSeenMillis", Query.Direction.DESCENDING)
                .limit(1000L)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        UserPresence::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedWith(
                        compareByDescending<UserPresence> { it.isEffectivelyOnline() }
                            .thenByDescending { it.lastSeenMillis }
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == activeUid) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun logActivity(
        resident: Resident?,
        actionType: String,
        screen: String,
        detail: String
    ) {
        val user = auth.currentUser ?: return
        val now = System.currentTimeMillis()
        if (actionType == "NAVIGATE" &&
            lastNavLogScreen == screen &&
            (now - lastNavLogAtMs) < NAV_LOG_COOLDOWN_MS
        ) {
            return
        }
        val logId = "log_${now}_${Random.nextInt(1000, 9999)}"
        try {
            val safeUserName = (
                resident?.name?.trim()?.takeIf { it.isNotEmpty() }
                    ?: user.displayName?.trim()?.takeIf { it.isNotEmpty() }
                    ?: "Pengguna"
                ).take(120)
            val payload = mapOf(
                "userId" to user.uid,
                "userName" to safeUserName,
                "userEmail" to (resident?.email?.ifBlank { null } ?: user.email ?: "").take(120),
                "userRole" to (resident?.roleLabel?.ifBlank { null } ?: "Warga").take(60),
                "house" to (resident?.house?.ifBlank { null } ?: "-").take(40),
                "actionType" to actionType.take(40),
                "screen" to screen.take(60),
                "detail" to detail.take(300),
                "createdAt" to FieldValue.serverTimestamp()
            )
            db.collection("activity_logs").document(logId).set(payload).await()
            if (actionType == "NAVIGATE") {
                lastNavLogAtMs = now
                lastNavLogScreen = screen
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Best-effort audit logging
        }
    }

    fun observeActivityLogs(): Flow<List<ActivityLog>> = flow {
        val activeUid = requireUserId()
        val path = "activity_logs"
        emitAll(
            db.collection("activity_logs")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(100)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ActivityLog::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == activeUid) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    // --- KEUANGAN BLOK & RENCANA ANGGARAN (READ-ALL, WRITE ADMIN UTAMA ONLY) ---

    fun observeFinanceEntries(): Flow<List<FinanceEntry>> = flow {
        val activeUid = requireUserId()
        val path = "finance_entries"
        emitAll(
            db.collection("finance_entries")
                .limit(500L)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        FinanceEntry::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedWith(
                        compareByDescending<FinanceEntry> { it.createdAt?.seconds ?: 0L }
                            .thenByDescending { it.month }
                            .thenByDescending { it.id }
                    )
                }
                .onEach { list ->
                    dao.replaceAllFinanceEntries(list.map { it.toEntity() })
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == activeUid) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun saveFinanceEntry(
        existingId: String?,
        kind: String,
        title: String,
        category: String,
        amount: Long,
        month: String,
        note: String,
        actorName: String
    ): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        if (!isBootstrappedAdmin(auth.currentUser)) {
            return Result.failure(
                IllegalStateException("Hanya Admin Utama yang dapat mencatat atau mengubah data Keuangan & Kas Blok.")
            )
        }
        val cleanTitle = title.trim().take(120)
        val cleanCat = category.trim().take(60).ifBlank { "Umum" }
        val cleanNote = note.trim().take(300)
        if (cleanTitle.isBlank() || amount <= 0L) {
            return Result.failure(IllegalArgumentException("Judul transaksi dan nominal > Rp 0 wajib diisi."))
        }
        val validKind = kind.takeIf { it in listOf("masuk", "keluar", "kas_blok") } ?: "masuk"
        val docId = existingId?.takeIf { it.isNotBlank() } ?: "fin_${System.currentTimeMillis()}"
        val path = "finance_entries/$docId"
        return try {
            val docRef = db.collection("finance_entries").document(docId)
            val dateLabel = formattedToday()
            if (existingId != null && docRef.get().await().exists()) {
                docRef.update(
                    mapOf(
                        "kind" to validKind,
                        "title" to cleanTitle,
                        "category" to cleanCat,
                        "amount" to amount.coerceAtMost(1_000_000_000L),
                        "month" to month,
                        "dateLabel" to dateLabel,
                        "note" to cleanNote,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "kind" to validKind,
                        "title" to cleanTitle,
                        "category" to cleanCat,
                        "amount" to amount.coerceAtMost(1_000_000_000L),
                        "month" to month,
                        "dateLabel" to dateLabel,
                        "note" to cleanNote,
                        "createdByUid" to uid,
                        "createdByName" to actorName.take(120).ifBlank { "Admin Utama" },
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteFinanceEntry(entryId: String): Result<Unit> {
        val path = "finance_entries/$entryId"
        return try {
            requireUserId()
            if (!isBootstrappedAdmin(auth.currentUser)) {
                return Result.failure(IllegalStateException("Hanya Admin Utama yang dapat menghapus catatan keuangan."))
            }
            db.collection("finance_entries").document(entryId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    fun observeBudgetPlans(): Flow<List<BudgetPlan>> = flow {
        val activeUid = requireUserId()
        val path = "budget_plans"
        emitAll(
            db.collection("budget_plans")
                .limit(150L)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        BudgetPlan::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.month }
                }
                .onEach { list ->
                    dao.replaceAllBudgetPlans(list.map { it.toEntity() })
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == activeUid) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun saveBudgetPlan(
        existingId: String?,
        title: String,
        category: String,
        month: String,
        plannedAmount: Long,
        realizedAmount: Long,
        status: String,
        note: String,
        actorName: String
    ): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        if (!isBootstrappedAdmin(auth.currentUser)) {
            return Result.failure(
                IllegalStateException("Hanya Admin Utama yang dapat mengelola Rencana Anggaran Blok.")
            )
        }
        val cleanTitle = title.trim().take(120)
        val cleanCat = category.trim().take(60).ifBlank { "Infrastruktur" }
        val cleanNote = note.trim().take(300)
        if (cleanTitle.isBlank() || plannedAmount <= 0L) {
            return Result.failure(IllegalArgumentException("Nama program dan target anggaran > Rp 0 wajib diisi."))
        }
        val validStatus = status.takeIf { it in listOf("planned", "in_progress", "completed") } ?: "planned"
        val docId = existingId?.takeIf { it.isNotBlank() } ?: "plan_${System.currentTimeMillis()}"
        val path = "budget_plans/$docId"
        return try {
            val docRef = db.collection("budget_plans").document(docId)
            val safePlanned = plannedAmount.coerceIn(1L, 1_000_000_000L)
            val safeRealized = realizedAmount.coerceIn(0L, 1_000_000_000L)
            val safeActor = actorName.take(120).ifBlank { "Admin Utama" }
            if (existingId != null && docRef.get().await().exists()) {
                docRef.update(
                    mapOf(
                        "title" to cleanTitle,
                        "category" to cleanCat,
                        "month" to month,
                        "plannedAmount" to safePlanned,
                        "realizedAmount" to safeRealized,
                        "status" to validStatus,
                        "note" to cleanNote,
                        "updatedByName" to safeActor,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "title" to cleanTitle,
                        "category" to cleanCat,
                        "month" to month,
                        "plannedAmount" to safePlanned,
                        "realizedAmount" to safeRealized,
                        "status" to validStatus,
                        "note" to cleanNote,
                        "createdByUid" to uid,
                        "updatedByName" to safeActor,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteBudgetPlan(planId: String): Result<Unit> {
        val path = "budget_plans/$planId"
        return try {
            requireUserId()
            if (!isBootstrappedAdmin(auth.currentUser)) {
                return Result.failure(IllegalStateException("Hanya Admin Utama yang dapat menghapus rencana anggaran."))
            }
            db.collection("budget_plans").document(planId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    /**
     * Bidirectional Room <-> Cloud Firestore synchronization for WorkManager & manual sync.
     * Protected by [syncMutex] so concurrent UI/background triggers never cause write races.
     */
    suspend fun synchronizeRoomAndFirestore(
        user: FirebaseUser,
        targetMonth: String = currentBillingPeriodCode()
    ): Result<SyncSummary> = syncMutex.withLock {
        if (!connectivity.isCurrentlyOnline()) {
            return Result.failure(
                FirebaseFirestoreException(
                    "Perangkat sedang offline",
                    FirebaseFirestoreException.Code.UNAVAILABLE
                )
            )
        }
        return try {
            var downloadedCount = 0

            // 1. Upstream: flush queued offline payments & pending profile updates to Cloud Firestore
            val uploaded = flushOfflinePayments().getOrElse { 0 }
            val remainingPending = dao.getPendingPaymentsCountOnce(user.uid)
            runCatching {
                dao.getPendingProfileSyncManagedAccounts().forEach { pending ->
                    if (pending.boundGoogleUid == user.uid || isBootstrappedAdmin(user)) {
                        val batch = db.batch()
                        batch.update(
                            db.collection("managed_accounts").document(pending.accountId),
                            mapOf(
                                "username" to pending.username,
                                "passwordSalt" to pending.passwordSalt,
                                "passwordHash" to pending.passwordHash,
                                "name" to pending.name,
                                "house" to pending.house,
                                "phone" to pending.phone,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                        val domain = pending.toDomain()
                        appendManualLoginIndexWrites(batch, previous = domain, updated = domain)
                        batch.commit().await()
                        dao.markManagedAccountProfileSynced(pending.accountId)
                    }
                }
            }

            // 2. Downstream: ensure profile & role bootstrapped
            val residentResult = ensureSessionBootstrapped(user)
            val resident = residentResult.getOrNull()
            if (resident != null) downloadedCount++

            // 3. Refresh system_settings/config & system_settings/kas_summary
            runCatching {
                val cfgSnap = db.collection("system_settings").document("config").get().await()
                val cfg = cfgSnap.toObject(
                    SystemSettings::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
                if (cfg != null) {
                    dao.upsertSettings(cfg.toEntity())
                    downloadedCount++
                }
            }
            runCatching {
                val kasSnap = db.collection("system_settings").document("kas_summary").get().await()
                val kas = kasSnap.toObject(
                    GlobalKasSummary::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
                if (kas != null) {
                    dao.upsertGlobalKasSummary(kas.toEntity())
                    downloadedCount++
                }
            }

            // 4. Refresh finance_entries, budget_plans, and announcements (read-all shared blok data)
            runCatching {
                val finSnap = db.collection("finance_entries").limit(500L).get().await()
                val finItems = finSnap.toObjects(
                    FinanceEntry::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ).sortedWith(
                    compareByDescending<FinanceEntry> { it.createdAt?.seconds ?: 0L }
                        .thenByDescending { it.month }
                        .thenByDescending { it.id }
                )
                dao.replaceAllFinanceEntries(finItems.map { it.toEntity() })
                downloadedCount += finItems.size
            }
            runCatching {
                val rabSnap = db.collection("budget_plans").limit(150L).get().await()
                val rabItems = rabSnap.toObjects(
                    BudgetPlan::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ).sortedByDescending { it.month }
                dao.replaceAllBudgetPlans(rabItems.map { it.toEntity() })
                downloadedCount += rabItems.size
            }
            runCatching {
                val annSnap = db.collection("announcements")
                    .whereEqualTo("published", true)
                    .limit(60L)
                    .get()
                    .await()
                val items = annSnap.toObjects(
                    Announcement::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ).sortedByDescending { it.createdAt?.seconds ?: 0L }
                dao.replaceAnnouncements(items.map { it.toEntity() })
                downloadedCount += items.size
            }

            // 5. Refresh monthly summary
            runCatching {
                val summarySnap = db.collection("monthly_summaries").document(targetMonth).get().await()
                val summary = summarySnap.toObject(
                    MonthlySummary::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
                if (summary != null) {
                    dao.upsertMonthlySummary(summary.toEntity())
                    downloadedCount++
                }
            }

            // 6. Role-scoped payment, resident, and managed account sync
            if (isBootstrappedAdmin(user)) {
                runCatching {
                    val managedSnap = db.collection("managed_accounts")
                        .limit(MAX_RESIDENT_QUERY_LIMIT)
                        .get()
                        .await()
                    val managedList = managedSnap.toObjects(
                        ManagedAccount::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                    dao.replaceAllManagedAccounts(managedList.map { it.toEntity() })
                    ensureManualLoginIndexForAccounts(managedList)
                    downloadedCount += managedList.size
                }
            } else {
                runCatching {
                    val ownManaged = lookupManagedAccountForGoogleUser(user)
                    if (ownManaged != null) downloadedCount++
                }
            }

            if (resident?.adminRole == true) {
                fetchAllResidentsPaginated().onSuccess { downloadedCount += it }
                val monthSnap = db.collection("payments")
                    .whereEqualTo("month", targetMonth)
                    .limit(MAX_MONTH_PAYMENTS_LIMIT)
                    .get()
                    .await()
                val monthPayments = monthSnap.toObjects(
                    Payment::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
                dao.replaceMonthPayments(targetMonth, monthPayments.map { it.toEntity() })
                val syncNow = System.currentTimeMillis()
                duesDao?.replaceMonthDuesKeepingPending(
                    targetMonth,
                    monthPayments.map { it.toDuesEntity(syncStatus = DuesSyncStatus.SYNCED, lastSyncedAtMillis = syncNow) }
                )
                downloadedCount += monthPayments.size

                runCatching {
                    val pendingSnap = db.collection("payments")
                        .whereEqualTo("status", "pending")
                        .limit(500L)
                        .get()
                        .await()
                    val pendingDocs = pendingSnap.toObjects(
                        Payment::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                    if (pendingDocs.isNotEmpty()) {
                        dao.upsertPayments(pendingDocs.map { it.toEntity() })
                        duesDao?.upsertDuesList(
                            pendingDocs.map { it.toDuesEntity(syncStatus = DuesSyncStatus.SYNCED, lastSyncedAtMillis = syncNow) }
                        )
                        downloadedCount += pendingDocs.size
                    }
                }
                runCatching { recomputeAndPublishGlobalKasSummary(resident.name) }
            } else {
                val userPaySnap = db.collection("payments")
                    .whereEqualTo("userId", user.uid)
                    .limit(MAX_USER_PAYMENTS_LIMIT)
                    .get()
                    .await()
                val userPayments = userPaySnap.toObjects(
                    Payment::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ).sortedByDescending { it.month }
                dao.replaceUserPayments(user.uid, userPayments.map { it.toEntity() })
                val syncNow = System.currentTimeMillis()
                duesDao?.replaceUserDuesKeepingPending(
                    user.uid,
                    userPayments.map { it.toDuesEntity(syncStatus = DuesSyncStatus.SYNCED, lastSyncedAtMillis = syncNow) }
                )
                downloadedCount += userPayments.size
            }

            Result.success(
                SyncSummary(
                    uploadedCount = uploaded,
                    remainingPendingCount = remainingPending,
                    downloadedRecordsCount = downloadedCount
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "sync/$targetMonth")
            Result.failure(e)
        }
    }

    fun observePushNotifications(): Flow<List<PushNotificationDispatch>> = flow {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            emit(emptyList())
            return@flow
        }
        val flow = db.collection("push_notifications")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(30L)
            .snapshots()
            .map { snap ->
                snap.toObjects(
                    PushNotificationDispatch::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            }
            .catch { err ->
                if (err is CancellationException) throw err
                handleFirestoreError(err, OperationType.LIST, "push_notifications")
                emit(emptyList())
            }
        emitAll(flow)
    }

    suspend fun upsertFcmDeviceToken(
        token: String,
        isAdmin: Boolean,
        announcementsEnabled: Boolean,
        paymentRemindersEnabled: Boolean,
        systemUpdatesEnabled: Boolean
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Pengguna belum masuk ke Cloud."))
        val cleanToken = token.trim().take(512)
        if (cleanToken.isBlank()) {
            return Result.failure(IllegalArgumentException("Token FCM perangkat belum tersedia."))
        }
        val path = "fcm_tokens/$uid"
        return try {
            db.collection("fcm_tokens")
                .document(uid)
                .set(
                    mapOf(
                        "uid" to uid,
                        "token" to cleanToken,
                        "platform" to "android",
                        "role" to if (isAdmin) "admin" else "member",
                        "announcementsEnabled" to announcementsEnabled,
                        "paymentRemindersEnabled" to paymentRemindersEnabled,
                        "systemUpdatesEnabled" to systemUpdatesEnabled,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun dispatchPushNotificationEvent(
        title: String,
        message: String,
        eventType: PushEventType,
        targetScope: String,
        authorName: String,
        targetTab: String = eventType.defaultTargetTab
    ): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        val cleanTitle = title.trim().take(150)
        val cleanMessage = message.trim().take(600)
        if (cleanTitle.isBlank() || cleanMessage.isBlank()) {
            return Result.failure(IllegalArgumentException("Judul dan pesan notifikasi wajib diisi."))
        }
        val safeScope = when (targetScope) {
            "all", "unpaid", "pending", "admins" -> targetScope
            else -> "all"
        }
        val safeTab = when (targetTab) {
            "HOME", "PAY", "FINANCE", "INFO", "ADMIN_WARGA", "ACCOUNT" -> targetTab
            else -> eventType.defaultTargetTab
        }
        val docId = "push_${System.currentTimeMillis()}_${Random.nextInt(100, 999)}"
        val path = "push_notifications/$docId"
        return try {
            db.collection("push_notifications")
                .document(docId)
                .set(
                    mapOf(
                        "title" to cleanTitle,
                        "message" to cleanMessage,
                        "eventType" to eventType.wireValue,
                        "targetScope" to safeScope,
                        "targetTab" to safeTab,
                        "authorUid" to uid,
                        "authorName" to authorName.trim().take(120).ifBlank { "Admin Blok CE" },
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }
}
