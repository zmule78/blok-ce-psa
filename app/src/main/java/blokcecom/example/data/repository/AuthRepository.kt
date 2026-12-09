package com.example.data.repository

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.Credential
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.GetCredentialUnsupportedException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.example.data.remote.authStateFlow
import com.example.data.remote.findActivity
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * Reactive authentication state exposed by [AuthRepository].
 */
sealed interface AuthState {
    data object Loading : AuthState
    data object Unauthenticated : AuthState
    data class Authenticated(
        val uid: String,
        val email: String,
        val displayName: String,
        val isEmailVerified: Boolean,
        val lastAuthenticatedAtMillis: Long
    ) : AuthState

    data class Error(
        val message: String,
        val isCancelled: Boolean = false
    ) : AuthState
}

/**
 * Persisted snapshot of authenticated user metadata stored locally so session details
 * remain observable across cold starts and offline states.
 */
data class StoredAuthSession(
    val uid: String,
    val email: String,
    val displayName: String,
    val isEmailVerified: Boolean,
    val lastAuthenticatedAtMillis: Long
)

sealed interface AuthSignInOutcome {
    data class Success(val session: StoredAuthSession) : AuthSignInOutcome
    data object Cancelled : AuthSignInOutcome
    data class Failure(val message: String) : AuthSignInOutcome
}

interface AuthSessionStorage {
    fun observeSession(): StateFlow<StoredAuthSession?>
    fun readSession(): StoredAuthSession?
    fun saveSession(session: StoredAuthSession)
    fun clearSession()
}

class SharedPrefsAuthSessionStorage(context: Context) : AuthSessionStorage {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _session = MutableStateFlow(readSessionInternal())

    override fun observeSession(): StateFlow<StoredAuthSession?> = _session.asStateFlow()

    override fun readSession(): StoredAuthSession? = _session.value

    override fun saveSession(session: StoredAuthSession) {
        prefs.edit()
            .putString(KEY_UID, session.uid)
            .putString(KEY_EMAIL, session.email)
            .putString(KEY_DISPLAY_NAME, session.displayName)
            .putBoolean(KEY_EMAIL_VERIFIED, session.isEmailVerified)
            .putLong(KEY_LAST_AUTH_MS, session.lastAuthenticatedAtMillis)
            .apply()
        _session.value = session
    }

    override fun clearSession() {
        prefs.edit().clear().apply()
        _session.value = null
    }

    private fun readSessionInternal(): StoredAuthSession? {
        val uid = prefs.getString(KEY_UID, null)?.takeIf { it.isNotBlank() } ?: return null
        return StoredAuthSession(
            uid = uid,
            email = prefs.getString(KEY_EMAIL, "").orEmpty(),
            displayName = prefs.getString(KEY_DISPLAY_NAME, "").orEmpty(),
            isEmailVerified = prefs.getBoolean(KEY_EMAIL_VERIFIED, false),
            lastAuthenticatedAtMillis = prefs.getLong(KEY_LAST_AUTH_MS, 0L)
        )
    }

    private companion object {
        const val PREFS_NAME = "blokce_google_auth_state_prefs"
        const val KEY_UID = "auth_uid"
        const val KEY_EMAIL = "auth_email"
        const val KEY_DISPLAY_NAME = "auth_display_name"
        const val KEY_EMAIL_VERIFIED = "auth_email_verified"
        const val KEY_LAST_AUTH_MS = "auth_last_authenticated_ms"
    }
}

/**
 * Repository managing Google Sign-In via Jetpack Credential Manager (`GetSignInWithGoogleOption`
 * for interactive sign-in and `GetGoogleIdOption` for silent auto sign-in) alongside Firebase
 * Authentication and persisted local user auth state.
 */
class AuthRepository(
    context: Context,
    private val firebaseAuth: FirebaseAuth = Firebase.auth,
    private val sessionStorage: AuthSessionStorage = SharedPrefsAuthSessionStorage(context.applicationContext),
    private val credentialGateway: GoogleCredentialGateway = AndroidCredentialManagerGateway,
    val loggingService: AuthLoggingService = AuthLoggingService.shared
) {
    private val appContext = context.applicationContext
    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _transientState = MutableStateFlow<TransientAuthPhase>(TransientAuthPhase.Idle)

    val storedSession: StateFlow<StoredAuthSession?> = sessionStorage.observeSession()

    val diagnosticLogs: StateFlow<List<AuthDiagnosticLogEntry>> = loggingService.logs

    val authState: StateFlow<AuthState> = combine(
        firebaseAuth.authStateFlow(),
        sessionStorage.observeSession(),
        _transientState
    ) { user, cachedSession, transient ->
        when (transient) {
            TransientAuthPhase.Loading -> AuthState.Loading
            is TransientAuthPhase.Error -> AuthState.Error(transient.message, transient.isCancelled)
            TransientAuthPhase.Idle -> {
                if (user != null) {
                    val synced = StoredAuthSession(
                        uid = user.uid,
                        email = user.email.orEmpty(),
                        displayName = user.displayName.orEmpty(),
                        isEmailVerified = user.isEmailVerified,
                        lastAuthenticatedAtMillis = cachedSession?.takeIf { it.uid == user.uid }
                            ?.lastAuthenticatedAtMillis ?: System.currentTimeMillis()
                    )
                    if (cachedSession == null || cachedSession.uid != synced.uid ||
                        cachedSession.email != synced.email
                    ) {
                        sessionStorage.saveSession(synced)
                    }
                    AuthState.Authenticated(
                        uid = synced.uid,
                        email = synced.email,
                        displayName = synced.displayName,
                        isEmailVerified = synced.isEmailVerified,
                        lastAuthenticatedAtMillis = synced.lastAuthenticatedAtMillis
                    )
                } else {
                    if (cachedSession != null) {
                        sessionStorage.clearSession()
                    }
                    AuthState.Unauthenticated
                }
            }
        }
    }.stateIn(
        scope = repoScope,
        started = SharingStarted.Eagerly,
        initialValue = firebaseAuth.currentUser?.let { user ->
            AuthState.Authenticated(
                uid = user.uid,
                email = user.email.orEmpty(),
                displayName = user.displayName.orEmpty(),
                isEmailVerified = user.isEmailVerified,
                lastAuthenticatedAtMillis = sessionStorage.readSession()?.lastAuthenticatedAtMillis
                    ?: System.currentTimeMillis()
            )
        } ?: AuthState.Unauthenticated
    )

    init {
        observeAuthStateForLogging()
    }

    private fun observeAuthStateForLogging() {
        var initialized = false
        var lastUid: String? = null
        var lastEmail: String? = null
        var lastVerified: Boolean? = null

        repoScope.launch {
            firebaseAuth.authStateFlow().collect { user ->
                val newUid = user?.uid
                val newEmail = user?.email
                val newVerified = user?.isEmailVerified
                val providers = user?.providerData?.map { it.providerId }?.filter { it.isNotBlank() }.orEmpty()

                val changed = !initialized ||
                    lastUid != newUid ||
                    lastEmail != newEmail ||
                    lastVerified != newVerified

                if (changed) {
                    loggingService.recordAuthStateChange(
                        previousUid = lastUid,
                        previousEmail = lastEmail,
                        previousVerified = lastVerified,
                        newUid = newUid,
                        newEmail = newEmail,
                        newVerified = newVerified,
                        providers = providers,
                        isInitialEmission = !initialized
                    )
                    initialized = true
                    lastUid = newUid
                    lastEmail = newEmail
                    lastVerified = newVerified
                }
            }
        }
    }

    fun currentUser(): FirebaseUser? = firebaseAuth.currentUser

    fun recordFirestorePermissionError(
        operation: String,
        path: String?,
        errorCode: String,
        message: String,
        customHint: String? = null
    ) {
        val user = firebaseAuth.currentUser
        loggingService.recordFirestorePermissionError(
            operation = operation,
            path = path,
            errorCode = errorCode,
            message = message,
            uid = user?.uid,
            email = user?.email,
            emailVerified = user?.isEmailVerified,
            customHint = customHint
        )
    }

    fun recordFirestoreException(
        exception: Throwable,
        operation: String,
        path: String?
    ) {
        val user = firebaseAuth.currentUser
        loggingService.recordFirestoreException(
            exception = exception,
            operation = operation,
            path = path,
            uid = user?.uid,
            email = user?.email,
            emailVerified = user?.isEmailVerified
        )
    }

    fun recordAdminCheck(
        event: String,
        detail: String,
        severity: AuthLogSeverity,
        firestorePath: String? = null,
        errorCode: String? = null,
        hint: String? = null
    ) {
        val user = firebaseAuth.currentUser
        loggingService.recordAdminAccessCheck(
            event = event,
            detail = detail,
            severity = severity,
            uid = user?.uid,
            email = user?.email,
            emailVerified = user?.isEmailVerified,
            firestorePath = firestorePath,
            errorCode = errorCode,
            diagnosticHint = hint
        )
    }

    fun exportDiagnosticsReport(limit: Int = 30): String = loggingService.formatReport(limit)

    fun clearDiagnosticLogs() {
        loggingService.clear()
    }

    fun clearError() {
        if (_transientState.value is TransientAuthPhase.Error) {
            _transientState.value = TransientAuthPhase.Idle
        }
    }

    /**
     * Silent startup check using an existing Firebase session or [GetGoogleIdOption]
     * (`setFilterByAuthorizedAccounts(true)`).
     */
    suspend fun attemptAutoSignIn(context: Context = appContext): AuthSignInOutcome {
        val existingUser = firebaseAuth.currentUser
        if (existingUser != null) {
            return try {
                withContext(NonCancellable) {
                    existingUser.getIdToken(false).await()
                }
                val session = persistFirebaseUser(existingUser)
                _transientState.value = TransientAuthPhase.Idle
                loggingService.recordSignInEvent(
                    event = "AUTO_SIGN_IN_EXISTING_SESSION",
                    detail = "Sesi Firebase aktif divalidasi untuk ${session.email.ifBlank { session.uid }}.",
                    severity = AuthLogSeverity.INFO,
                    uid = session.uid,
                    email = session.email,
                    emailVerified = session.isEmailVerified
                )
                AuthSignInOutcome.Success(session)
            } catch (e: FirebaseAuthException) {
                Log.w(TAG, "Existing session rejected (${e.errorCode}): ${e.message}")
                loggingService.recordTokenVerificationError(
                    event = "EXISTING_SESSION_TOKEN_REJECTED",
                    detail = e.localizedMessage ?: e.message ?: "Token sesi ditolak Firebase Auth.",
                    uid = existingUser.uid,
                    email = existingUser.email,
                    errorCode = e.errorCode,
                    diagnosticHint = "Token ID akun ${existingUser.email ?: existingUser.uid} kadaluarsa/dicabut; akun perlu login ulang."
                )
                firebaseAuth.signOut()
                sessionStorage.clearSession()
                _transientState.value = TransientAuthPhase.Idle
                AuthSignInOutcome.Failure(e.localizedMessage ?: "Sesi akun telah berakhir.")
            } catch (_: Exception) {
                // Keep offline cached FirebaseUser intact when device is offline
                val session = persistFirebaseUser(existingUser)
                _transientState.value = TransientAuthPhase.Idle
                loggingService.recordSignInEvent(
                    event = "AUTO_SIGN_IN_OFFLINE_FALLBACK",
                    detail = "Token refresh gagal saat offline; mempertahankan sesi lokal untuk ${session.email.ifBlank { session.uid }}.",
                    severity = AuthLogSeverity.WARNING,
                    uid = session.uid,
                    email = session.email,
                    emailVerified = session.isEmailVerified
                )
                AuthSignInOutcome.Success(session)
            }
        }

        val activity = context.findActivity()
            ?: return AuthSignInOutcome.Cancelled
        val clientId = resolveWebClientId(context)
            ?: return AuthSignInOutcome.Cancelled

        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(true)
            .setServerClientId(clientId)
            .setAutoSelectEnabled(true)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()

        return try {
            _transientState.value = TransientAuthPhase.Loading
            val credential = credentialGateway.getCredential(activity, request)
            authenticateWithGoogleCredential(credential)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _transientState.value = TransientAuthPhase.Idle
            loggingService.recordSignInEvent(
                event = "AUTO_SIGN_IN_SKIPPED",
                detail = e.localizedMessage ?: e.javaClass.simpleName,
                severity = AuthLogSeverity.INFO
            )
            AuthSignInOutcome.Cancelled
        }
    }

    /**
     * Interactive Google Sign-In flow via [GetSignInWithGoogleOption] (one credential option
     * per `GetCredentialRequest` for Android 16 responsiveness), falling back to a separate
     * [GetGoogleIdOption] request only if `NoCredentialException` occurs.
     */
    suspend fun signInWithGoogle(context: Context): AuthSignInOutcome {
        loggingService.recordSignInEvent(
            event = "GOOGLE_SIGN_IN_STARTED",
            detail = "Memulai alur login Google via Jetpack Credential Manager.",
            severity = AuthLogSeverity.INFO
        )
        val clientId = resolveWebClientId(context)
        if (clientId == null) {
            val msg = "Konfigurasi Google Sign-In (default_web_client_id) tidak ditemukan."
            loggingService.recordSignInEvent(
                event = "GOOGLE_SIGN_IN_FAILED",
                detail = msg,
                severity = AuthLogSeverity.ERROR,
                errorCode = "MISSING_WEB_CLIENT_ID",
                diagnosticHint = "Pastikan google-services.json & firebase_applet_config sudah terkonfigurasi."
            )
            _transientState.value = TransientAuthPhase.Error(msg)
            return AuthSignInOutcome.Failure(msg)
        }
        val activity = context.findActivity()
        if (activity == null) {
            val msg = "Activity context tidak tersedia untuk dialog akun Google."
            loggingService.recordSignInEvent(
                event = "GOOGLE_SIGN_IN_FAILED",
                detail = msg,
                severity = AuthLogSeverity.ERROR,
                errorCode = "MISSING_ACTIVITY_CONTEXT"
            )
            _transientState.value = TransientAuthPhase.Error(msg)
            return AuthSignInOutcome.Failure(msg)
        }

        val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
        val primaryRequest = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()

        val fallbackGoogleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(false)
            .setServerClientId(clientId)
            .setAutoSelectEnabled(false)
            .build()
        val fallbackRequest = GetCredentialRequest.Builder()
            .addCredentialOption(fallbackGoogleIdOption)
            .build()

        _transientState.value = TransientAuthPhase.Loading
        val startedAtMs = SystemClock.elapsedRealtime()
        return try {
            val credential = try {
                credentialGateway.getCredential(activity, primaryRequest)
            } catch (_: NoCredentialException) {
                loggingService.recordSignInEvent(
                    event = "GOOGLE_SIGN_IN_FALLBACK_OPTION",
                    detail = "GetSignInWithGoogleOption mengembalikan NoCredentialException; mencoba GetGoogleIdOption.",
                    severity = AuthLogSeverity.WARNING,
                    errorCode = "NO_CREDENTIAL_PRIMARY"
                )
                credentialGateway.getCredential(activity, fallbackRequest)
            }
            authenticateWithGoogleCredential(credential)
        } catch (e: CancellationException) {
            throw e
        } catch (e: NoCredentialException) {
            Log.w(TAG, "No Google account available or allowed: ${e.message}", e)
            val msg = "Tidak ada akun Google yang tersedia atau diizinkan. Pastikan ada akun Google aktif di perangkat dan Google OAuth sudah berstatus 'In Production' (atau akun terdaftar sebagai Test User)."
            loggingService.recordSignInEvent(
                event = "GOOGLE_SIGN_IN_FAILED",
                detail = msg,
                severity = AuthLogSeverity.ERROR,
                errorCode = "NO_CREDENTIAL",
                diagnosticHint = "Tambahkan akun Google Admin ke perangkat atau periksa Test Users / Publishing status di Google OAuth Consent Screen."
            )
            _transientState.value = TransientAuthPhase.Error(msg)
            AuthSignInOutcome.Failure(msg)
        } catch (e: GetCredentialProviderConfigurationException) {
            Log.e(TAG, "Credential provider misconfiguration: ${e.message}", e)
            val msg = "Konfigurasi Google Sign-In/Play Services bermasalah (SHA-1/SHA-256 atau OAuth client belum cocok dengan build aplikasi ini)."
            loggingService.recordSignInEvent(
                event = "GOOGLE_SIGN_IN_FAILED",
                detail = e.message ?: msg,
                severity = AuthLogSeverity.ERROR,
                errorCode = "PROVIDER_CONFIGURATION_ERROR",
                diagnosticHint = "Cocokkan SHA-1 & SHA-256 keystore build APK dengan Firebase Console + Google Cloud OAuth."
            )
            _transientState.value = TransientAuthPhase.Error(msg)
            AuthSignInOutcome.Failure(msg)
        } catch (e: GetCredentialUnsupportedException) {
            Log.e(TAG, "Credential manager unsupported: ${e.message}", e)
            val msg = "Layanan Google Play Services di perangkat ini tidak mendukung Credential Manager."
            loggingService.recordSignInEvent(
                event = "GOOGLE_SIGN_IN_FAILED",
                detail = e.message ?: msg,
                severity = AuthLogSeverity.ERROR,
                errorCode = "CREDENTIAL_MANAGER_UNSUPPORTED"
            )
            _transientState.value = TransientAuthPhase.Error(msg)
            AuthSignInOutcome.Failure(msg)
        } catch (e: GetCredentialCancellationException) {
            val elapsed = SystemClock.elapsedRealtime() - startedAtMs
            Log.w(TAG, "Google Sign-In flow cancelled or dismissed (${elapsed}ms): ${e.message}", e)
            if (elapsed < 700L) {
                val msg = "Dialog Google langsung tertutup (${elapsed}ms). Umumnya terjadi karena status OAuth Google Cloud masih 'Testing' (dibatasi 100 akun) atau SHA-1 APK (Release/Play Signing) belum terdaftar di Firebase Console."
                loggingService.recordSignInEvent(
                    event = "GOOGLE_SIGN_IN_INSTANT_CANCEL",
                    detail = msg,
                    severity = AuthLogSeverity.ERROR,
                    errorCode = "INSTANT_CANCELLATION_${elapsed}MS",
                    diagnosticHint = "Indikasi kuat ketidakcocokan SHA-1 APK atau akun Google Admin belum masuk daftar Test Users OAuth."
                )
                _transientState.value = TransientAuthPhase.Error(msg, isCancelled = false)
                AuthSignInOutcome.Failure(msg)
            } else {
                loggingService.recordSignInEvent(
                    event = "GOOGLE_SIGN_IN_CANCELLED",
                    detail = "Pengguna menutup dialog pemilihan akun Google (${elapsed}ms).",
                    severity = AuthLogSeverity.INFO,
                    errorCode = "USER_CANCELLED"
                )
                _transientState.value = TransientAuthPhase.Idle
                AuthSignInOutcome.Cancelled
            }
        } catch (e: FirebaseNetworkException) {
            Log.e(TAG, "Network error during Firebase Auth", e)
            val msg = "Koneksi internet bermasalah saat memverifikasi akun Google ke Firebase."
            loggingService.recordSignInEvent(
                event = "GOOGLE_SIGN_IN_FAILED",
                detail = e.message ?: msg,
                severity = AuthLogSeverity.ERROR,
                errorCode = "FIREBASE_NETWORK_ERROR"
            )
            _transientState.value = TransientAuthPhase.Error(msg)
            AuthSignInOutcome.Failure(msg)
        } catch (e: FirebaseAuthException) {
            Log.e(TAG, "Firebase Auth rejected (${e.errorCode}): ${e.message}", e)
            val detail = when (e.errorCode) {
                "ERROR_USER_DISABLED" -> "Akun Google ini dinonaktifkan di Firebase Authentication."
                "ERROR_INVALID_CREDENTIAL" -> "Token Google ditolak (periksa Web Client ID & OAuth di Firebase Console)."
                else -> "Autentikasi Firebase gagal (${e.errorCode}): ${e.localizedMessage ?: ""}".trim()
            }
            loggingService.recordSignInEvent(
                event = "FIREBASE_AUTH_REJECTED",
                detail = detail,
                severity = AuthLogSeverity.ERROR,
                errorCode = e.errorCode,
                diagnosticHint = "Firebase Auth menolak penukaran token Google dengan kode ${e.errorCode}."
            )
            _transientState.value = TransientAuthPhase.Error(detail)
            AuthSignInOutcome.Failure(detail)
        } catch (e: Exception) {
            Log.e(TAG, "Google Sign-In failed", e)
            val msg = e.localizedMessage ?: "Gagal masuk dengan Google."
            loggingService.recordSignInEvent(
                event = "GOOGLE_SIGN_IN_FAILED",
                detail = msg,
                severity = AuthLogSeverity.ERROR,
                errorCode = e.javaClass.simpleName
            )
            _transientState.value = TransientAuthPhase.Error(msg)
            AuthSignInOutcome.Failure(msg)
        }
    }

    private suspend fun authenticateWithGoogleCredential(credential: Credential): AuthSignInOutcome {
        if (credential is CustomCredential && credential.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            val idToken = GoogleIdTokenCredential.createFrom(credential.data).idToken
            return exchangeGoogleIdToken(idToken)
        }
        val msg = "Tipe kredensial Google tidak dikenali oleh aplikasi."
        loggingService.recordSignInEvent(
            event = "UNSUPPORTED_CREDENTIAL_TYPE",
            detail = "$msg (type=${credential.type})",
            severity = AuthLogSeverity.ERROR,
            errorCode = "INVALID_CREDENTIAL_TYPE"
        )
        _transientState.value = TransientAuthPhase.Error(msg)
        return AuthSignInOutcome.Failure(msg)
    }

    internal suspend fun exchangeGoogleIdToken(idToken: String): AuthSignInOutcome {
        if (idToken.isBlank()) {
            val msg = "Token ID Google kosong."
            loggingService.recordSignInEvent(
                event = "GOOGLE_TOKEN_BLANK",
                detail = msg,
                severity = AuthLogSeverity.ERROR,
                errorCode = "BLANK_ID_TOKEN"
            )
            _transientState.value = TransientAuthPhase.Error(msg)
            return AuthSignInOutcome.Failure(msg)
        }
        val session = withContext(NonCancellable) {
            val authResult = firebaseAuth.signInWithCredential(
                GoogleAuthProvider.getCredential(idToken, null)
            ).await()
            authResult.user?.getIdToken(true)?.await()
            val user = authResult.user ?: firebaseAuth.currentUser
                ?: throw IllegalStateException("Sesi Firebase tidak tersedia setelah login Google.")
            persistFirebaseUser(user)
        }
        _transientState.value = TransientAuthPhase.Idle
        loggingService.recordSignInEvent(
            event = "GOOGLE_SIGN_IN_SUCCEEDED",
            detail = "Autentikasi Firebase berhasil untuk ${session.email.ifBlank { session.uid }}.",
            severity = AuthLogSeverity.INFO,
            uid = session.uid,
            email = session.email,
            emailVerified = session.isEmailVerified
        )
        return AuthSignInOutcome.Success(session)
    }

    /**
     * Clears Credential Manager state and persisted auth session inside [NonCancellable]
     * before signing out of Firebase Authentication so active listeners tear down cleanly.
     */
    suspend fun signOut(
        context: Context = appContext,
        onBeforeSignOut: suspend () -> Unit = {}
    ) {
        val prevUser = firebaseAuth.currentUser
        withContext(NonCancellable) {
            try {
                onBeforeSignOut()
            } catch (e: Exception) {
                Log.w(TAG, "Pre-signout cleanup warning: ${e.message}")
            }
            try {
                credentialGateway.clearCredentialState(context)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to clear credential state: ${e.message}")
            } finally {
                sessionStorage.clearSession()
                _transientState.value = TransientAuthPhase.Idle
                firebaseAuth.signOut()
                loggingService.recordSignInEvent(
                    event = "MANUAL_SIGN_OUT",
                    detail = "Pengguna keluar dan cache kredensial dibersihkan.",
                    severity = AuthLogSeverity.INFO,
                    uid = prevUser?.uid,
                    email = prevUser?.email,
                    emailVerified = prevUser?.isEmailVerified
                )
            }
        }
    }

    fun dispose() {
        repoScope.cancel()
    }

    private fun persistFirebaseUser(user: FirebaseUser): StoredAuthSession {
        val session = StoredAuthSession(
            uid = user.uid,
            email = user.email.orEmpty(),
            displayName = user.displayName.orEmpty(),
            isEmailVerified = user.isEmailVerified,
            lastAuthenticatedAtMillis = System.currentTimeMillis()
        )
        sessionStorage.saveSession(session)
        return session
    }

    private fun resolveWebClientId(context: Context): String? {
        return try {
            context.getString(R.string.default_web_client_id).takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    private sealed interface TransientAuthPhase {
        data object Idle : TransientAuthPhase
        data object Loading : TransientAuthPhase
        data class Error(val message: String, val isCancelled: Boolean = false) : TransientAuthPhase
    }

    companion object {
        private const val TAG = "Auth"
    }
}

interface GoogleCredentialGateway {
    suspend fun getCredential(activity: Activity, request: GetCredentialRequest): Credential
    suspend fun clearCredentialState(context: Context)
}

object AndroidCredentialManagerGateway : GoogleCredentialGateway {
    override suspend fun getCredential(activity: Activity, request: GetCredentialRequest): Credential {
        return CredentialManager.create(activity).getCredential(activity, request).credential
    }

    override suspend fun clearCredentialState(context: Context) {
        CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
    }
}
