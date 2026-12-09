package com.example.notification

import android.util.Log
import com.example.R
import com.example.data.model.PushEventType
import com.example.data.remote.FirestoreProvider
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.SetOptions
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

class BlokCeFirebaseMessagingService : FirebaseMessagingService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val clean = token.trim()
        if (clean.isBlank()) return
        BlokCePushManager.saveTokenLocally(applicationContext, clean)
        val user = runCatching { Firebase.auth.currentUser }.getOrNull() ?: return
        val prefs = BlokCePushManager.getPreferences(applicationContext)
        serviceScope.launch {
            runCatching {
                val db = FirestoreProvider.getDb(applicationContext)
                db.collection("fcm_tokens")
                    .document(user.uid)
                    .set(
                        mapOf(
                            "uid" to user.uid,
                            "token" to clean,
                            "platform" to "android",
                            "role" to "member",
                            "announcementsEnabled" to prefs.announcementsEnabled,
                            "paymentRemindersEnabled" to prefs.paymentRemindersEnabled,
                            "systemUpdatesEnabled" to prefs.systemUpdatesEnabled,
                            "updatedAt" to FieldValue.serverTimestamp()
                        ),
                        SetOptions.merge()
                    )
                    .await()
            }.onFailure { err ->
                Log.w(TAG, "Failed to sync refreshed FCM token: ${err.localizedMessage}")
            }
        }
    }

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)
        val data = remoteMessage.data
        val notif = remoteMessage.notification
        val eventType = PushEventType.fromWire(data["eventType"] ?: data["type"] ?: "")
        val title = (data["title"] ?: notif?.title).orEmpty()
            .ifBlank { getString(R.string.app_name) }
        val body = (data["body"] ?: data["message"] ?: notif?.body).orEmpty()
        if (body.isBlank()) return

        val targetTab = data["targetTab"].orEmpty().ifBlank { eventType.defaultTargetTab }
        val alertKey = data["alertKey"].orEmpty().ifBlank {
            remoteMessage.messageId ?: "fcm_${eventType.wireValue}_${title.hashCode()}_${body.hashCode()}"
        }

        HimbauanNotificationHelper.dispatchPushNotification(
            context = applicationContext,
            alertKey = alertKey,
            title = title,
            message = body,
            eventType = eventType,
            targetTabName = targetTab,
            forceNotify = false
        )
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "BlokCeFcmService"
    }
}
