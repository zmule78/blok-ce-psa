package com.example.data.local

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class ManualSessionState(
    val activeAccountId: String? = null,
    val pendingBindAccountId: String? = null,
    val pendingBindEmail: String? = null
)

object ManualSessionStore {
    private const val PREFS_NAME = "blokce_manual_session_prefs"
    private const val KEY_ACTIVE_ACCOUNT_ID = "active_manual_account_id"
    private const val KEY_PENDING_BIND_ACCOUNT_ID = "pending_bind_account_id"
    private const val KEY_PENDING_BIND_EMAIL = "pending_bind_email"

    @Volatile
    private var stateFlow: MutableStateFlow<ManualSessionState>? = null

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun observe(context: Context): StateFlow<ManualSessionState> {
        return stateFlow ?: synchronized(this) {
            stateFlow ?: MutableStateFlow(read(context)).also { stateFlow = it }
        }
    }

    fun read(context: Context): ManualSessionState {
        val p = prefs(context)
        return ManualSessionState(
            activeAccountId = p.getString(KEY_ACTIVE_ACCOUNT_ID, null)?.takeIf { it.isNotBlank() },
            pendingBindAccountId = p.getString(KEY_PENDING_BIND_ACCOUNT_ID, null)?.takeIf { it.isNotBlank() },
            pendingBindEmail = p.getString(KEY_PENDING_BIND_EMAIL, null)?.takeIf { it.isNotBlank() }
        )
    }

    fun setActiveAccount(context: Context, accountId: String) {
        prefs(context).edit()
            .putString(KEY_ACTIVE_ACCOUNT_ID, accountId)
            .remove(KEY_PENDING_BIND_ACCOUNT_ID)
            .remove(KEY_PENDING_BIND_EMAIL)
            .apply()
        emitUpdated(context)
    }

    fun setPendingGoogleBind(context: Context, accountId: String, typedEmail: String) {
        prefs(context).edit()
            .putString(KEY_PENDING_BIND_ACCOUNT_ID, accountId)
            .putString(KEY_PENDING_BIND_EMAIL, typedEmail.trim().lowercase())
            .apply()
        emitUpdated(context)
    }

    fun clearPendingGoogleBind(context: Context) {
        prefs(context).edit()
            .remove(KEY_PENDING_BIND_ACCOUNT_ID)
            .remove(KEY_PENDING_BIND_EMAIL)
            .apply()
        emitUpdated(context)
    }

    fun clearActiveSession(context: Context) {
        prefs(context).edit()
            .remove(KEY_ACTIVE_ACCOUNT_ID)
            .remove(KEY_PENDING_BIND_ACCOUNT_ID)
            .remove(KEY_PENDING_BIND_EMAIL)
            .apply()
        emitUpdated(context)
    }

    private fun emitUpdated(context: Context) {
        stateFlow?.value = read(context)
    }
}
