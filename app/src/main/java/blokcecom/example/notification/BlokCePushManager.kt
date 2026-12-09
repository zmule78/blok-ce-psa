package com.example.notification

import android.content.Context
import android.util.Log
import com.example.data.model.PushEventType
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.tasks.await

data class PushPreferencesState(
    val announcementsEnabled: Boolean = true,
    val paymentRemindersEnabled: Boolean = true,
    val systemUpdatesEnabled: Boolean = true,
    val cachedToken: String = "",
    val lastSyncedAtMillis: Long = 0L
)

object BlokCePushManager {
    private const val TAG = "BlokCePushManager"
    private const val PREFS_NAME = "blok_ce_fcm_push_prefs"
    private const val KEY_ANNOUNCEMENTS = "pref_fcm_announcements"
    private const val KEY_PAYMENT_REMINDERS = "pref_fcm_payment_reminders"
    private const val KEY_SYSTEM_UPDATES = "pref_fcm_system_updates"
    private const val KEY_CACHED_TOKEN = "pref_fcm_cached_token"
    private const val KEY_LAST_SYNCED_MS = "pref_fcm_last_synced_ms"

    const val TOPIC_ALL = "blok_ce_all"
    const val TOPIC_ANNOUNCEMENTS = "blok_ce_announcements"
    const val TOPIC_PAYMENT_REMINDERS = "blok_ce_payment_reminders"
    const val TOPIC_SYSTEM_UPDATES = "blok_ce_system_updates"
    const val TOPIC_ADMINS = "blok_ce_admins"

    fun getPreferences(context: Context): PushPreferencesState {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return PushPreferencesState(
            announcementsEnabled = prefs.getBoolean(KEY_ANNOUNCEMENTS, true),
            paymentRemindersEnabled = prefs.getBoolean(KEY_PAYMENT_REMINDERS, true),
            systemUpdatesEnabled = prefs.getBoolean(KEY_SYSTEM_UPDATES, true),
            cachedToken = prefs.getString(KEY_CACHED_TOKEN, "").orEmpty(),
            lastSyncedAtMillis = prefs.getLong(KEY_LAST_SYNCED_MS, 0L)
        )
    }

    fun isCategoryEnabled(context: Context, eventType: PushEventType): Boolean {
        val state = getPreferences(context)
        return when (eventType) {
            PushEventType.ANNOUNCEMENT -> state.announcementsEnabled
            PushEventType.PAYMENT_REMINDER -> state.paymentRemindersEnabled
            PushEventType.SYSTEM_UPDATE -> state.systemUpdatesEnabled
        }
    }

    fun setCategoryEnabled(
        context: Context,
        eventType: PushEventType,
        enabled: Boolean
    ): PushPreferencesState {
        val key = when (eventType) {
            PushEventType.ANNOUNCEMENT -> KEY_ANNOUNCEMENTS
            PushEventType.PAYMENT_REMINDER -> KEY_PAYMENT_REMINDERS
            PushEventType.SYSTEM_UPDATE -> KEY_SYSTEM_UPDATES
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(key, enabled)
            .apply()
        return getPreferences(context)
    }

    fun saveTokenLocally(context: Context, token: String) {
        val clean = token.trim()
        if (clean.isBlank()) return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CACHED_TOKEN, clean)
            .putLong(KEY_LAST_SYNCED_MS, System.currentTimeMillis())
            .apply()
    }

    fun markSyncedNow(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_LAST_SYNCED_MS, System.currentTimeMillis())
            .apply()
    }

    suspend fun fetchCurrentTokenSafe(context: Context): String {
        val fetched = runCatching {
            FirebaseMessaging.getInstance().token.await().orEmpty()
        }.onFailure { err ->
            Log.w(TAG, "FCM token fetch skipped/unavailable: ${err.localizedMessage}")
        }.getOrDefault("")
        if (fetched.isNotBlank()) {
            saveTokenLocally(context, fetched)
            return fetched
        }
        return getPreferences(context).cachedToken
    }

    suspend fun syncTopicsSafely(context: Context, isAdmin: Boolean) {
        val prefs = getPreferences(context)
        runCatching {
            val fcm = FirebaseMessaging.getInstance()
            fcm.subscribeToTopic(TOPIC_ALL).await()
            if (prefs.announcementsEnabled) {
                fcm.subscribeToTopic(TOPIC_ANNOUNCEMENTS).await()
            } else {
                fcm.unsubscribeFromTopic(TOPIC_ANNOUNCEMENTS).await()
            }
            if (prefs.paymentRemindersEnabled) {
                fcm.subscribeToTopic(TOPIC_PAYMENT_REMINDERS).await()
            } else {
                fcm.unsubscribeFromTopic(TOPIC_PAYMENT_REMINDERS).await()
            }
            if (prefs.systemUpdatesEnabled) {
                fcm.subscribeToTopic(TOPIC_SYSTEM_UPDATES).await()
            } else {
                fcm.unsubscribeFromTopic(TOPIC_SYSTEM_UPDATES).await()
            }
            if (isAdmin) {
                fcm.subscribeToTopic(TOPIC_ADMINS).await()
            } else {
                fcm.unsubscribeFromTopic(TOPIC_ADMINS).await()
            }
            markSyncedNow(context)
        }.onFailure { err ->
            Log.w(TAG, "FCM topic sync skipped/unavailable: ${err.localizedMessage}")
        }
    }
}
