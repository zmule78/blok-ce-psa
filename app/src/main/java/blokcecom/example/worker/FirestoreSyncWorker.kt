package com.example.worker

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.data.local.AppDatabase
import com.example.data.model.currentBillingPeriodCode
import com.example.data.remote.FirestoreProvider
import com.example.data.repository.BlokCeRepository
import com.example.data.repository.ConnectivityObserver
import com.example.data.repository.DuesSyncRepository
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException

class FirestoreSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    private companion object {
        const val TAG = "FirestoreSyncWorker"
        const val MAX_RETRY_ATTEMPTS = 4
    }

    override suspend fun doWork(): Result {
        val targetMonth = inputData.getString(FirestoreSyncScheduler.KEY_TARGET_MONTH)
            ?.takeIf { it.matches(Regex("^\\d{4}-\\d{2}$")) }
            ?: currentBillingPeriodCode()

        return try {
            val user = try {
                if (FirebaseApp.getApps(applicationContext).isEmpty()) {
                    FirebaseApp.initializeApp(applicationContext)
                }
                if (FirebaseApp.getApps(applicationContext).isNotEmpty()) {
                    Firebase.auth.currentUser
                } else {
                    null
                }
            } catch (e: IllegalStateException) {
                Log.w(TAG, "FirebaseApp unavailable during background sync.", e)
                null
            }

            if (user == null) {
                FirestoreSyncScheduler.recordSyncState(
                    context = applicationContext,
                    state = "PAUSED",
                    message = "Menunggu login akun Google untuk sinkronisasi cloud"
                )
                return Result.success()
            }

            val db = FirestoreProvider.getDb(applicationContext)
            val appDb = AppDatabase.getInstance(applicationContext)
            val dao = appDb.blokCeDao()
            val residentDao = appDb.residentDao()
            val duesDao = appDb.duesDao()
            val connectivity = ConnectivityObserver(applicationContext)
            val repository = BlokCeRepository(
                db = db,
                dao = dao,
                connectivity = connectivity,
                auth = Firebase.auth,
                residentDao = residentDao,
                duesDao = duesDao
            )
            val duesSyncRepository = DuesSyncRepository(
                db = db,
                residentDao = residentDao,
                duesDao = duesDao,
                connectivity = connectivity,
                legacyDao = dao,
                auth = Firebase.auth
            )

            duesSyncRepository.flushPendingDues(user.uid)
            val syncResult = repository.synchronizeRoomAndFirestore(
                user = user,
                targetMonth = targetMonth
            )

            if (syncResult.isSuccess) {
                val summary = syncResult.getOrThrow()
                val msg = buildString {
                    append("Sinkron: ${summary.downloadedRecordsCount} data")
                    if (summary.uploadedCount > 0) {
                        append(", ${summary.uploadedCount} antrean terkirim")
                    }
                    if (summary.remainingPendingCount > 0) {
                        append(" (${summary.remainingPendingCount} menunggu)")
                    }
                }
                FirestoreSyncScheduler.recordSyncState(
                    context = applicationContext,
                    state = "SUCCESS",
                    message = msg,
                    syncedAtMillis = summary.syncedAtMillis,
                    uploadedCount = summary.uploadedCount,
                    downloadedCount = summary.downloadedRecordsCount,
                    remainingPendingCount = summary.remainingPendingCount
                )
                Result.success(
                    workDataOf(
                        "uploaded_count" to summary.uploadedCount,
                        "downloaded_count" to summary.downloadedRecordsCount,
                        "remaining_pending" to summary.remainingPendingCount
                    )
                )
            } else {
                val err = syncResult.exceptionOrNull()
                if (isTransientError(err) && runAttemptCount < MAX_RETRY_ATTEMPTS) {
                    FirestoreSyncScheduler.recordSyncState(
                        context = applicationContext,
                        state = "RETRYING",
                        message = "Koneksi terputus, menjadwalkan ulang sinkronisasi..."
                    )
                    Result.retry()
                } else {
                    FirestoreSyncScheduler.recordSyncState(
                        context = applicationContext,
                        state = "FAILED",
                        message = err?.localizedMessage ?: "Sinkronisasi cloud gagal"
                    )
                    Result.failure()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isTransientError(e) && runAttemptCount < MAX_RETRY_ATTEMPTS) {
                FirestoreSyncScheduler.recordSyncState(
                    context = applicationContext,
                    state = "RETRYING",
                    message = "Koneksi tidak stabil, mencoba ulang otomatis..."
                )
                Result.retry()
            } else {
                Log.e(TAG, "FirestoreSyncWorker failed permanently.", e)
                FirestoreSyncScheduler.recordSyncState(
                    context = applicationContext,
                    state = "FAILED",
                    message = e.localizedMessage ?: "Terjadi kesalahan saat sinkronisasi"
                )
                Result.failure()
            }
        }
    }

    private fun isTransientError(error: Throwable?): Boolean {
        val fsErr = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        return fsErr?.code == FirebaseFirestoreException.Code.UNAVAILABLE ||
            fsErr?.code == FirebaseFirestoreException.Code.DEADLINE_EXCEEDED ||
            fsErr?.code == FirebaseFirestoreException.Code.ABORTED ||
            fsErr?.code == FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED
    }
}
