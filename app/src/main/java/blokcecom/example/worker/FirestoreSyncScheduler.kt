package com.example.worker

import android.content.Context
import android.content.SharedPreferences
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.data.model.currentBillingPeriodCode
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import java.util.concurrent.TimeUnit

data class SyncWorkerStatus(
    val lastSyncedAtMillis: Long = 0L,
    val lastUploadedCount: Int = 0,
    val lastDownloadedCount: Int = 0,
    val remainingPendingCount: Int = 0,
    val lastState: String = "IDLE",
    val lastMessage: String = "Menunggu jadwal sinkronisasi"
)

object FirestoreSyncScheduler {

    const val UNIQUE_PERIODIC_WORK_NAME = "blokce_firestore_room_periodic_sync"
    const val UNIQUE_IMMEDIATE_WORK_NAME = "blokce_firestore_room_immediate_sync"
    const val KEY_TARGET_MONTH = "sync_target_month"
    const val KEY_REASON = "sync_reason"

    private const val PREFS_NAME = "blokce_sync_worker_prefs"
    private const val PREF_LAST_SYNCED_MS = "last_synced_at_ms"
    private const val PREF_LAST_UPLOADED = "last_uploaded_count"
    private const val PREF_LAST_DOWNLOADED = "last_downloaded_count"
    private const val PREF_REMAINING_PENDING = "remaining_pending_count"
    private const val PREF_LAST_STATE = "last_sync_state"
    private const val PREF_LAST_MESSAGE = "last_sync_message"

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun ensurePeriodicSyncScheduled(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(true)
            .build()

        val request = PeriodicWorkRequestBuilder<FirestoreSyncWorker>(
            15L,
            TimeUnit.MINUTES
        )
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30L, TimeUnit.SECONDS)
            .setInputData(
                workDataOf(
                    KEY_REASON to "periodic_15m"
                )
            )
            .build()

        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            UNIQUE_PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    fun enqueueImmediateSync(
        context: Context,
        targetMonth: String = currentBillingPeriodCode(),
        reason: String = "manual"
    ) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<FirestoreSyncWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 20L, TimeUnit.SECONDS)
            .setInputData(
                workDataOf(
                    KEY_TARGET_MONTH to targetMonth,
                    KEY_REASON to reason
                )
            )
            .build()

        recordSyncState(
            context = context,
            state = "RUNNING",
            message = "Menyinkronkan Room & Cloud Firestore..."
        )

        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            UNIQUE_IMMEDIATE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun recordSyncState(
        context: Context,
        state: String,
        message: String,
        syncedAtMillis: Long? = null,
        uploadedCount: Int? = null,
        downloadedCount: Int? = null,
        remainingPendingCount: Int? = null
    ) {
        val editor = prefs(context).edit()
            .putString(PREF_LAST_STATE, state)
            .putString(PREF_LAST_MESSAGE, message)
        if (syncedAtMillis != null) editor.putLong(PREF_LAST_SYNCED_MS, syncedAtMillis)
        if (uploadedCount != null) editor.putInt(PREF_LAST_UPLOADED, uploadedCount)
        if (downloadedCount != null) editor.putInt(PREF_LAST_DOWNLOADED, downloadedCount)
        if (remainingPendingCount != null) editor.putInt(PREF_REMAINING_PENDING, remainingPendingCount)
        editor.apply()
    }

    fun readStatus(context: Context): SyncWorkerStatus {
        val p = prefs(context)
        return SyncWorkerStatus(
            lastSyncedAtMillis = p.getLong(PREF_LAST_SYNCED_MS, 0L),
            lastUploadedCount = p.getInt(PREF_LAST_UPLOADED, 0),
            lastDownloadedCount = p.getInt(PREF_LAST_DOWNLOADED, 0),
            remainingPendingCount = p.getInt(PREF_REMAINING_PENDING, 0),
            lastState = p.getString(PREF_LAST_STATE, "IDLE") ?: "IDLE",
            lastMessage = p.getString(PREF_LAST_MESSAGE, "Menunggu jadwal sinkronisasi")
                ?: "Menunggu jadwal sinkronisasi"
        )
    }

    fun observeStatus(context: Context): Flow<SyncWorkerStatus> = callbackFlow {
        val appCtx = context.applicationContext
        val p = prefs(appCtx)
        trySend(readStatus(appCtx))
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            trySend(readStatus(appCtx))
        }
        p.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { p.unregisterOnSharedPreferenceChangeListener(listener) }
    }
}
