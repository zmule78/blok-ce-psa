package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.local.AppDatabase
import com.example.data.local.BlokCeDao
import com.example.data.local.DuesDao
import com.example.data.local.DuesEntity
import com.example.data.local.DuesSyncStatus
import com.example.data.local.PendingPaymentEntity
import com.example.data.local.ResidentDao
import com.example.data.local.toDuesEntity
import com.example.data.local.toEntity
import com.example.data.model.AUTO_BILL_METHOD
import com.example.data.model.Payment
import com.example.data.model.Resident
import com.example.data.remote.FirestoreProvider
import com.example.data.remote.OperationType
import com.example.data.remote.handleFirestoreError
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Offline-first repository layer synchronizing local Room cache ([ResidentDao] and [DuesDao])
 * with Cloud Firestore for resident profiles and monthly community dues data.
 */
class DuesSyncRepository(
    private val db: FirebaseFirestore,
    private val residentDao: ResidentDao,
    private val duesDao: DuesDao,
    private val connectivity: ConnectivityObserver,
    private val legacyDao: BlokCeDao? = null,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        db = FirestoreProvider.getDb(context.applicationContext),
        residentDao = AppDatabase.getInstance(context.applicationContext).residentDao(),
        duesDao = AppDatabase.getInstance(context.applicationContext).duesDao(),
        connectivity = ConnectivityObserver(context.applicationContext),
        legacyDao = AppDatabase.getInstance(context.applicationContext).blokCeDao(),
        auth = Firebase.auth
    ) {
        // Ensures R.string.firestore_database_id is always resolved via FirestoreProvider
        context.applicationContext.getString(R.string.firestore_database_id)
    }

    private val syncMutex = Mutex()

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("Pengguna harus masuk terlebih dahulu sebelum mengakses Firestore.")
    }

    private fun formattedToday(): String =
        SimpleDateFormat("dd MMM yyyy", Locale("id", "ID")).format(Date())

    // --- LOCAL ROOM CACHE STREAMS (ALWAYS AVAILABLE OFFLINE) ---

    fun observeLocalResident(uid: String): Flow<Resident?> =
        residentDao.observeResident(uid).map { it?.toDomain() }

    fun observeLocalAllResidents(): Flow<List<Resident>> =
        residentDao.observeAllResidents().map { list -> list.map { it.toDomain() } }

    fun observeLocalDuesForUser(uid: String): Flow<List<Payment>> =
        duesDao.observeDuesForUser(uid).map { list -> list.map { it.toDomain() } }

    fun observeLocalDuesForMonth(month: String): Flow<List<Payment>> =
        duesDao.observeDuesForMonth(month).map { list -> list.map { it.toDomain() } }

    fun observeLocalAllDues(): Flow<List<Payment>> =
        duesDao.observeAllDues().map { list -> list.map { it.toDomain() } }

    fun observePendingSyncCount(uid: String): Flow<Int> =
        duesDao.observePendingSyncCount(uid)

    // --- CLOUD FIRESTORE REALTIME -> ROOM SYNCHRONIZATION STREAMS ---

    fun observeAndSyncResident(uid: String): Flow<Resident?> = flow {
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
                        residentDao.upsertResident(resident.toEntity())
                    }
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    val ex = fsErr ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == activeUid) {
                        handleFirestoreError(ex, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observeAndSyncAllResidents(limit: Long = 2500L): Flow<List<Resident>> = flow {
        val activeUid = requireUserId()
        val path = "residents"
        emitAll(
            db.collection(path)
                .limit(limit)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Resident::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedWith(compareBy({ it.house }, { it.name }))
                }
                .onEach { list ->
                    residentDao.replaceAllResidents(list.map { it.toEntity() })
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    val ex = fsErr ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == activeUid) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeAndSyncUserDues(uid: String, limit: Long = 300L): Flow<List<Payment>> = flow {
        val activeUid = requireUserId()
        val path = "payments"
        emitAll(
            db.collection(path)
                .whereEqualTo("userId", uid)
                .limit(limit)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Payment::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.month }
                }
                .onEach { remoteList ->
                    val now = System.currentTimeMillis()
                    duesDao.replaceUserDuesKeepingPending(
                        uid = uid,
                        remoteDues = remoteList.map {
                            it.toDuesEntity(syncStatus = DuesSyncStatus.SYNCED, lastSyncedAtMillis = now)
                        }
                    )
                    legacyDao?.replaceUserPayments(uid, remoteList.map { it.toEntity() })
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    val ex = fsErr ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == activeUid) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeAndSyncMonthDues(month: String, limit: Long = 4000L): Flow<List<Payment>> = flow {
        val activeUid = requireUserId()
        val path = "payments"
        emitAll(
            db.collection(path)
                .whereEqualTo("month", month)
                .limit(limit)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Payment::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.dateLabel }
                }
                .onEach { remoteList ->
                    val now = System.currentTimeMillis()
                    duesDao.replaceMonthDuesKeepingPending(
                        month = month,
                        remoteDues = remoteList.map {
                            it.toDuesEntity(syncStatus = DuesSyncStatus.SYNCED, lastSyncedAtMillis = now)
                        }
                    )
                    legacyDao?.replaceMonthPayments(month, remoteList.map { it.toEntity() })
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    val ex = fsErr ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == activeUid) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    // --- OFFLINE-FIRST WRITES & BIDIRECTIONAL SYNC ---

    suspend fun queueDuesOffline(
        effectiveUid: String,
        month: String,
        types: List<Pair<String, Long>>,
        dateLabel: String = formattedToday(),
        method: String,
        note: String,
        receiptImageUrl: String = "",
        receiptOcrText: String = ""
    ) {
        val cleanMethod = method.trim().take(50).ifBlank { "Transfer DANA" }
        val cleanNote = note.trim().take(200)
        val cleanReceiptUrl = receiptImageUrl.trim().take(250000)
        val cleanReceiptOcr = receiptOcrText.trim().take(500)
        val now = System.currentTimeMillis()

        for ((type, amount) in types) {
            val payId = "${effectiveUid}_${month}_${type}"
            duesDao.upsertDues(
                DuesEntity(
                    id = payId,
                    userId = effectiveUid,
                    month = month,
                    type = type,
                    amount = amount,
                    status = "pending",
                    dateLabel = dateLabel,
                    method = cleanMethod,
                    note = cleanNote,
                    receiptImageUrl = cleanReceiptUrl,
                    receiptOcrText = cleanReceiptOcr,
                    syncStatus = DuesSyncStatus.PENDING_UPLOAD,
                    lastSyncedAtMillis = 0L,
                    localUpdatedAtMillis = now
                )
            )
            legacyDao?.upsertPendingPayment(
                PendingPaymentEntity(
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
            )
        }
    }

    suspend fun submitDuesPaymentOfflineFirst(
        month: String,
        types: List<Pair<String, Long>>,
        method: String,
        note: String,
        receiptImageUrl: String = "",
        receiptOcrText: String = "",
        manualUserId: String? = null
    ): Result<SubmissionOutcome> = syncMutex.withLock {
        val firebaseUid = auth.currentUser?.uid
        val effectiveUid = firebaseUid ?: manualUserId?.takeIf { it.isNotBlank() }
            ?: return@withLock Result.failure(IllegalStateException("Pengguna harus masuk terlebih dahulu."))
        if (types.isEmpty()) {
            return@withLock Result.failure(IllegalArgumentException("Tidak ada tagihan yang dipilih."))
        }

        val dateLabel = formattedToday()
        val cleanMethod = method.trim().take(50).ifBlank { "Transfer DANA" }
        val cleanNote = note.trim().take(200)
        val cleanReceiptUrl = receiptImageUrl.trim().take(250000)
        val cleanReceiptOcr = receiptOcrText.trim().take(500)

        if (firebaseUid == null || !connectivity.isCurrentlyOnline()) {
            queueDuesOffline(
                effectiveUid = effectiveUid,
                month = month,
                types = types,
                dateLabel = dateLabel,
                method = cleanMethod,
                note = cleanNote,
                receiptImageUrl = cleanReceiptUrl,
                receiptOcrText = cleanReceiptOcr
            )
            return@withLock Result.success(SubmissionOutcome.QUEUED_OFFLINE)
        }

        val uid = firebaseUid
        return try {
            val now = System.currentTimeMillis()
            val syncedEntities = mutableListOf<DuesEntity>()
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
                syncedEntities.add(
                    DuesEntity(
                        id = payId,
                        userId = uid,
                        month = month,
                        type = type,
                        amount = amount,
                        status = "pending",
                        dateLabel = dateLabel,
                        method = cleanMethod,
                        note = noteValue,
                        receiptImageUrl = cleanReceiptUrl,
                        receiptOcrText = cleanReceiptOcr,
                        syncStatus = DuesSyncStatus.SYNCED,
                        lastSyncedAtMillis = now,
                        localUpdatedAtMillis = now
                    )
                )
            }
            if (syncedEntities.isNotEmpty()) {
                duesDao.upsertDuesList(syncedEntities)
            }
            Result.success(SubmissionOutcome.SENT_CLOUD)
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFirestoreException) {
            if (e.code == FirebaseFirestoreException.Code.UNAVAILABLE) {
                queueDuesOffline(
                    effectiveUid = uid,
                    month = month,
                    types = types,
                    dateLabel = dateLabel,
                    method = cleanMethod,
                    note = cleanNote,
                    receiptImageUrl = cleanReceiptUrl,
                    receiptOcrText = cleanReceiptOcr
                )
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

    /**
     * Flushes any locally queued [DuesSyncStatus.PENDING_UPLOAD] dues records to Cloud Firestore.
     */
    suspend fun flushPendingDues(uid: String): Result<Int> = syncMutex.withLock {
        flushPendingDuesInternal(uid)
    }

    private suspend fun flushPendingDuesInternal(uid: String): Result<Int> {
        val currentUid = auth.currentUser?.uid ?: return Result.success(0)
        if (currentUid != uid || !connectivity.isCurrentlyOnline()) return Result.success(0)

        val queuedInDues = duesDao.getPendingSyncDuesOnce(uid)
        val queuedInLegacy = legacyDao?.getPendingPaymentsOnce(uid).orEmpty()
        val combinedById = linkedMapOf<String, DuesEntity>()
        queuedInDues.forEach { combinedById[it.id] = it }
        queuedInLegacy.forEach { legacy ->
            combinedById.putIfAbsent(legacy.id, legacy.toDuesEntity())
        }
        if (combinedById.isEmpty()) return Result.success(0)

        var uploaded = 0
        for (item in combinedById.values) {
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
                val now = System.currentTimeMillis()
                duesDao.upsertDues(
                    item.copy(
                        syncStatus = DuesSyncStatus.SYNCED,
                        lastSyncedAtMillis = now
                    )
                )
                legacyDao?.deletePendingPayment(item.id)
                uploaded++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                duesDao.updateSyncMetadata(item.id, DuesSyncStatus.SYNC_ERROR, item.lastSyncedAtMillis)
                handleFirestoreError(e, OperationType.WRITE, "payments/${item.id}")
            }
        }
        return Result.success(uploaded)
    }

    /**
     * Full bidirectional Room <-> Cloud Firestore synchronization for Residents and Dues data.
     */
    suspend fun synchronize(
        uid: String,
        targetMonth: String,
        isAdmin: Boolean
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
            requireUserId()
            val uploaded = flushPendingDuesInternal(uid).getOrDefault(0)
            var downloaded = 0
            val now = System.currentTimeMillis()

            // Pull current user's resident profile into ResidentDao
            val ownResidentSnap = db.collection("residents").document(uid).get().await()
            val ownResident = ownResidentSnap.toObject(
                Resident::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )
            if (ownResident != null) {
                residentDao.upsertResident(ownResident.toEntity())
                downloaded++
            }

            if (isAdmin) {
                val allResidents = fetchAllResidentsPaginatedInternal()
                if (allResidents.isNotEmpty()) {
                    residentDao.replaceAllResidents(allResidents.map { it.toEntity() })
                    downloaded += allResidents.size
                }

                val monthSnap = db.collection("payments")
                    .whereEqualTo("month", targetMonth)
                    .limit(4000L)
                    .get()
                    .await()
                val monthDues = monthSnap.toObjects(
                    Payment::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
                duesDao.replaceMonthDuesKeepingPending(
                    month = targetMonth,
                    remoteDues = monthDues.map {
                        it.toDuesEntity(syncStatus = DuesSyncStatus.SYNCED, lastSyncedAtMillis = now)
                    }
                )
                legacyDao?.replaceMonthPayments(targetMonth, monthDues.map { it.toEntity() })
                downloaded += monthDues.size
            } else {
                val userSnap = db.collection("payments")
                    .whereEqualTo("userId", uid)
                    .limit(300L)
                    .get()
                    .await()
                val userDues = userSnap.toObjects(
                    Payment::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
                duesDao.replaceUserDuesKeepingPending(
                    uid = uid,
                    remoteDues = userDues.map {
                        it.toDuesEntity(syncStatus = DuesSyncStatus.SYNCED, lastSyncedAtMillis = now)
                    }
                )
                legacyDao?.replaceUserPayments(uid, userDues.map { it.toEntity() })
                downloaded += userDues.size
            }

            val remainingPending = duesDao.getPendingSyncDuesOnce(uid).size
            Result.success(
                SyncSummary(
                    uploadedCount = uploaded,
                    remainingPendingCount = remainingPending,
                    downloadedRecordsCount = downloaded,
                    syncedAtMillis = now
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "sync_dues/$targetMonth")
            Result.failure(e)
        }
    }

    suspend fun migrateManualPendingDues(oldUid: String, newUid: String) {
        duesDao.reassignPendingDuesUserId(oldUid, newUid)
        legacyDao?.reassignPendingPaymentUserId(oldUid, newUid)
    }

    suspend fun clearCaches() {
        residentDao.clearResidents()
        duesDao.clearAllDues()
    }

    private suspend fun fetchAllResidentsPaginatedInternal(pageSize: Long = 500L): List<Resident> {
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
            all.addAll(
                snap.toObjects(
                    Resident::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            )
            lastDoc = snap.documents.lastOrNull()
            pages++
            if (snap.size() < pageSize) break
        }
        return all.sortedWith(compareBy({ it.house }, { it.name }))
    }
}
