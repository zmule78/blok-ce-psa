package com.example.worker

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.data.local.AppDatabase
import com.example.data.local.ManualSessionStore
import com.example.data.model.MANUAL_UID_PREFIX
import com.example.data.model.Payment
import com.example.data.model.Resident
import com.example.data.model.SystemSettings
import com.example.data.model.currentBillingPeriodCode
import com.example.data.remote.FirestoreProvider
import com.example.notification.HimbauanNotificationHelper
import com.example.notification.evaluateDuesDeadlineNotification
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.tasks.await
import java.util.Calendar

class DuesDeadlineNotificationWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    private companion object {
        const val TAG = "DuesDeadlineWorker"
    }

    override suspend fun doWork(): Result {
        val forceNotify = inputData.getBoolean(DuesDeadlineNotificationScheduler.KEY_FORCE_NOTIFY, false)

        return try {
            val firebaseUser = try {
                if (FirebaseApp.getApps(applicationContext).isEmpty()) {
                    FirebaseApp.initializeApp(applicationContext)
                }
                if (FirebaseApp.getApps(applicationContext).isNotEmpty()) {
                    Firebase.auth.currentUser
                } else {
                    null
                }
            } catch (e: IllegalStateException) {
                Log.w(TAG, "FirebaseApp unavailable during dues deadline check.", e)
                null
            }

            val manualSession = ManualSessionStore.read(applicationContext)
            val resolvedUid = firebaseUser?.uid
                ?: manualSession.activeAccountId?.let { "$MANUAL_UID_PREFIX$it" }

            if (resolvedUid.isNullOrBlank()) {
                return Result.success()
            }

            val dao = AppDatabase.getInstance(applicationContext).blokCeDao()
            val db = if (firebaseUser != null) {
                runCatching { FirestoreProvider.getDb(applicationContext) }.getOrNull()
            } else {
                null
            }

            val settings = runCatching {
                db?.collection("system_settings")?.document("config")?.get()?.await()
                    ?.toObject(SystemSettings::class.java)
            }.getOrNull()
                ?: dao.observeSettings().firstOrNull()?.toDomain()
                ?: SystemSettings()

            val effectiveEnabled = settings.deadlineReminderEnabled &&
                DuesDeadlineNotificationScheduler.isServiceEnabled(applicationContext)
            if (!forceNotify && !effectiveEnabled) {
                return Result.success()
            }

            val calendar = Calendar.getInstance()
            val currentMonth = currentBillingPeriodCode(calendar)
            val dayOfMonth = calendar.get(Calendar.DAY_OF_MONTH)
            val dueDayOfMonth = settings.deadlineReminderDay
                .takeIf { it in 1..28 }
                ?: DuesDeadlineNotificationScheduler.getDueDayOfMonth(applicationContext)

            DuesDeadlineNotificationScheduler.setDueDayOfMonth(applicationContext, dueDayOfMonth)

            val resident: Resident? = if (firebaseUser != null) {
                runCatching {
                    db?.collection("residents")?.document(resolvedUid)?.get()?.await()
                        ?.toObject(Resident::class.java)
                }.getOrNull()
                    ?: dao.observeResident(resolvedUid).firstOrNull()?.toDomain()
            } else {
                val accountId = manualSession.activeAccountId.orEmpty()
                dao.observeResident(resolvedUid).firstOrNull()?.toDomain()
                    ?: dao.getManagedAccountById(accountId)?.toDomain()?.toResident(resolvedUid)
            }

            if (resident == null) {
                DuesDeadlineNotificationScheduler.recordCheckResult(applicationContext, currentMonth, 0)
                return Result.success()
            }

            val userMonthPayments = if (firebaseUser != null) {
                runCatching {
                    db?.collection("payments")
                        ?.whereEqualTo("userId", resolvedUid)
                        ?.whereEqualTo("month", currentMonth)
                        ?.get()?.await()
                        ?.toObjects(Payment::class.java)
                }.getOrNull()
                    ?: dao.observeUserPayments(resolvedUid).firstOrNull()?.map { it.toDomain() }.orEmpty()
            } else {
                dao.observeUserPayments(resolvedUid).firstOrNull()?.map { it.toDomain() }.orEmpty()
            }

            val payload = evaluateDuesDeadlineNotification(
                resident = resident,
                monthPayments = userMonthPayments,
                currentMonth = currentMonth,
                dayOfMonth = dayOfMonth,
                settings = settings,
                dueDayOfMonth = dueDayOfMonth
            )

            var notified = false
            if (payload != null) {
                // Only remind proactively on or after H-5 before due date unless user clicked manual test
                val daysRemaining = dueDayOfMonth - dayOfMonth
                if (forceNotify || daysRemaining <= 5) {
                    notified = HimbauanNotificationHelper.dispatchDuesDeadlineNotification(
                        context = applicationContext,
                        alertKey = payload.alertKey,
                        title = payload.title,
                        message = payload.message,
                        targetTabName = payload.targetTabName,
                        forceNotify = forceNotify
                    )
                }
            }

            DuesDeadlineNotificationScheduler.recordCheckResult(
                context = applicationContext,
                period = currentMonth,
                outstandingCount = payload?.pendingCount ?: 0
            )

            Result.success(
                workDataOf(
                    "period" to currentMonth,
                    "outstanding_count" to (payload?.pendingCount ?: 0),
                    "notified" to notified
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Error checking upcoming community dues deadline.", e)
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }
}
