package com.example.worker

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.notification.DEFAULT_DUES_DUE_DAY
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

data class DuesDeadlineNotifierStatus(
    val enabled: Boolean = true,
    val dueDayOfMonth: Int = DEFAULT_DUES_DUE_DAY,
    val lastCheckAtMillis: Long = 0L,
    val lastNotifiedPeriod: String = "",
    val lastOutstandingCount: Int = 0
)

object DuesDeadlineNotificationScheduler {
    const val UNIQUE_PERIODIC_WORK_NAME = "blokce_dues_deadline_periodic_notifier"
    const val UNIQUE_IMMEDIATE_WORK_NAME = "blokce_dues_deadline_immediate_notifier"
    const val TAG_DEADLINE_NOTIFIER = "dues_deadline_notifier"
    const val KEY_FORCE_NOTIFY = "force_notify"

    private const val PREFS_NAME = "blokce_dues_deadline_notifier_prefs"
    private const val PREF_ENABLED = "service_enabled"
    private const val PREF_DUE_DAY = "due_day_of_month"
    private const val PREF_LAST_CHECK_MILLIS = "last_check_at_millis"
    private const val PREF_LAST_PERIOD = "last_notified_period"
    private const val PREF_LAST_OUTSTANDING_COUNT = "last_outstanding_count"

    fun isServiceEnabled(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(PREF_ENABLED, true)

    fun setServiceEnabled(context: Context, enabled: Boolean) {
        val appContext = context.applicationContext
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(PREF_ENABLED, enabled)
            .apply()
        if (enabled) {
            ensureScheduled(appContext)
        } else {
            WorkManager.getInstance(appContext).cancelUniqueWork(UNIQUE_PERIODIC_WORK_NAME)
        }
    }

    fun getDueDayOfMonth(context: Context): Int =
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(PREF_DUE_DAY, DEFAULT_DUES_DUE_DAY)
            .coerceIn(1, 28)

    fun setDueDayOfMonth(context: Context, day: Int) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(PREF_DUE_DAY, day.coerceIn(1, 28))
            .apply()
    }

    fun ensureScheduled(context: Context) {
        val appContext = context.applicationContext
        if (!isServiceEnabled(appContext)) return

        // Local Room fallback allows deadline reminder notifications even when offline.
        val periodicRequest = PeriodicWorkRequestBuilder<DuesDeadlineNotificationWorker>(
            12, TimeUnit.HOURS
        )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .addTag(TAG_DEADLINE_NOTIFIER)
            .setInputData(workDataOf(KEY_FORCE_NOTIFY to false))
            .build()

        WorkManager.getInstance(appContext).enqueueUniquePeriodicWork(
            UNIQUE_PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            periodicRequest
        )
    }

    fun enqueueImmediateCheck(context: Context, forceNotify: Boolean = true) {
        val appContext = context.applicationContext
        val request = OneTimeWorkRequestBuilder<DuesDeadlineNotificationWorker>()
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.MINUTES)
            .addTag(TAG_DEADLINE_NOTIFIER)
            .setInputData(workDataOf(KEY_FORCE_NOTIFY to forceNotify))
            .build()

        WorkManager.getInstance(appContext).enqueueUniqueWork(
            UNIQUE_IMMEDIATE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun recordCheckResult(
        context: Context,
        period: String,
        outstandingCount: Int,
        checkedAtMillis: Long = System.currentTimeMillis()
    ) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(PREF_LAST_CHECK_MILLIS, checkedAtMillis)
            .putString(PREF_LAST_PERIOD, period)
            .putInt(PREF_LAST_OUTSTANDING_COUNT, outstandingCount)
            .apply()
    }

    fun getStatus(context: Context): DuesDeadlineNotifierStatus {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return DuesDeadlineNotifierStatus(
            enabled = prefs.getBoolean(PREF_ENABLED, true),
            dueDayOfMonth = prefs.getInt(PREF_DUE_DAY, DEFAULT_DUES_DUE_DAY).coerceIn(1, 28),
            lastCheckAtMillis = prefs.getLong(PREF_LAST_CHECK_MILLIS, 0L),
            lastNotifiedPeriod = prefs.getString(PREF_LAST_PERIOD, "") ?: "",
            lastOutstandingCount = prefs.getInt(PREF_LAST_OUTSTANDING_COUNT, 0)
        )
    }

    fun formatLastCheck(millis: Long): String {
        if (millis <= 0L) return "Belum berjalan"
        return SimpleDateFormat("dd MMM yyyy HH:mm", Locale("id", "ID")).format(Date(millis))
    }
}
