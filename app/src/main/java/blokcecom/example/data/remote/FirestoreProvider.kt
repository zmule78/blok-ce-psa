package com.example.data.remote

import android.content.Context
import android.util.Log
import com.example.R
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.PersistentCacheSettings

/**
 * Thread-safe singleton provider for Cloud Firestore configured with the applet's
 * named database and an expanded 100 MB persistent local disk cache so offline/intermittent
 * devices and high-concurrency workloads reuse cached snapshots cleanly.
 */
object FirestoreProvider {

    private const val TAG = "FirestoreProvider"
    private const val CACHE_SIZE_BYTES = 100L * 1024L * 1024L // 100 MB

    @Volatile
    private var configured = false

    fun getDb(context: Context): FirebaseFirestore {
        val appContext = context.applicationContext
        val databaseId = appContext.getString(R.string.firestore_database_id)
        val db = FirebaseFirestore.getInstance(databaseId)
        if (!configured) {
            synchronized(this) {
                if (!configured) {
                    try {
                        val cacheSettings = PersistentCacheSettings.newBuilder()
                            .setSizeBytes(CACHE_SIZE_BYTES)
                            .build()
                        val settings = FirebaseFirestoreSettings.Builder()
                            .setLocalCacheSettings(cacheSettings)
                            .build()
                        db.firestoreSettings = settings
                    } catch (e: IllegalStateException) {
                        // Firestore instance may already be started by another component
                        Log.w(TAG, "Firestore settings already initialized: ${e.message}")
                    } catch (e: Exception) {
                        Log.w(TAG, "Unable to apply custom cache settings: ${e.message}")
                    }
                    configured = true
                }
            }
        }
        return db
    }
}
