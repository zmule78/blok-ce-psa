package com.example.data.repository

import android.util.Log
import com.example.data.model.PRIMARY_ADMIN_EMAIL
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

enum class AuthLogCategory {
    FIREBASE_AUTH_STATE,
    SIGN_IN_FLOW,
    TOKEN_VERIFICATION,
    FIRESTORE_PERMISSION_ERROR,
    ADMIN_ACCESS_CHECK
}

enum class AuthLogSeverity {
    INFO,
    WARNING,
    ERROR
}

data class AuthDiagnosticLogEntry(
    val id: Long,
    val timestampMillis: Long,
    val category: AuthLogCategory,
    val severity: AuthLogSeverity,
    val event: String,
    val detail: String,
    val uid: String? = null,
    val email: String? = null,
    val emailVerified: Boolean? = null,
    val firestorePath: String? = null,
    val firestoreOperation: String? = null,
    val errorCode: String? = null,
    val diagnosticHint: String? = null
)

/**
 * Structured diagnostic logging service owned/exposed by [AuthRepository] to record
 * Firebase Authentication state transitions and Firestore permission errors.
 * Designed to pinpoint why administrative accounts fail to sign in or read protected collections.
 */
class AuthLoggingService(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val clockMillis: () -> Long = System::currentTimeMillis
) {
    private val nextId = AtomicLong(1L)
    private val _logs = MutableStateFlow<List<AuthDiagnosticLogEntry>>(emptyList())
    val logs: StateFlow<List<AuthDiagnosticLogEntry>> = _logs.asStateFlow()

    fun append(
        category: AuthLogCategory,
        severity: AuthLogSeverity,
        event: String,
        detail: String,
        uid: String? = null,
        email: String? = null,
        emailVerified: Boolean? = null,
        firestorePath: String? = null,
        firestoreOperation: String? = null,
        errorCode: String? = null,
        diagnosticHint: String? = null
    ): AuthDiagnosticLogEntry {
        val entry = AuthDiagnosticLogEntry(
            id = nextId.getAndIncrement(),
            timestampMillis = clockMillis(),
            category = category,
            severity = severity,
            event = event,
            detail = detail,
            uid = uid?.takeIf { it.isNotBlank() },
            email = email?.takeIf { it.isNotBlank() },
            emailVerified = emailVerified,
            firestorePath = firestorePath?.takeIf { it.isNotBlank() },
            firestoreOperation = firestoreOperation?.takeIf { it.isNotBlank() },
            errorCode = errorCode?.takeIf { it.isNotBlank() },
            diagnosticHint = diagnosticHint?.takeIf { it.isNotBlank() }
        )

        _logs.update { current ->
            (listOf(entry) + current).take(maxEntries.coerceAtLeast(10))
        }

        val logLine = buildString {
            append("[${entry.category.name}] ${entry.event}: ${entry.detail}")
            entry.uid?.let { append(" | uid=$it") }
            entry.email?.let { append(" | email=$it(verified=${entry.emailVerified})") }
            entry.firestorePath?.let { append(" | path=${entry.firestoreOperation ?: "?"}:$it") }
            entry.errorCode?.let { append(" | code=$it") }
            entry.diagnosticHint?.let { append(" | hint=$it") }
        }
        when (severity) {
            AuthLogSeverity.INFO -> safeLog { Log.i(TAG, logLine) }
            AuthLogSeverity.WARNING -> safeLog { Log.w(TAG, logLine) }
            AuthLogSeverity.ERROR -> safeLog { Log.e(TAG, logLine) }
        }
        return entry
    }

    fun recordAuthStateChange(
        previousUid: String?,
        previousEmail: String?,
        previousVerified: Boolean?,
        newUid: String?,
        newEmail: String?,
        newVerified: Boolean?,
        providers: List<String> = emptyList(),
        isInitialEmission: Boolean = false
    ) {
        val eventName = when {
            isInitialEmission && newUid == null -> "INITIAL_UNAUTHENTICATED"
            isInitialEmission && newUid != null -> "INITIAL_AUTHENTICATED"
            previousUid == null && newUid != null -> "SIGNED_IN"
            previousUid != null && newUid == null -> "SIGNED_OUT"
            previousUid != null && newUid != null && previousUid != newUid -> "ACCOUNT_SWITCHED"
            previousVerified != newVerified -> "EMAIL_VERIFICATION_CHANGED"
            previousEmail != newEmail -> "EMAIL_UPDATED"
            else -> "TOKEN_OR_PROFILE_REFRESHED"
        }

        val isPrimaryCandidate = newEmail?.equals(PRIMARY_ADMIN_EMAIL, ignoreCase = true) == true
        val hint = when {
            newUid != null && isPrimaryCandidate && newVerified == false ->
                "Email Admin Utama ($PRIMARY_ADMIN_EMAIL) terdeteksi namun email_verified=false; Firestore isPrimaryAdmin() akan menolak akses sampai email terverifikasi."
            newUid != null && newEmail.isNullOrBlank() ->
                "FirebaseUser aktif tanpa alamat email; aturan admin berbasis email tidak dapat terpenuhi."
            previousUid != null && newUid == null ->
                "Sesi Firebase Auth berakhir (request.auth menjadi null); pembacaan koleksi terlindungi akan ditolak Firestore."
            else -> null
        }

        val severity = when {
            hint != null && (newVerified == false || newEmail.isNullOrBlank()) -> AuthLogSeverity.WARNING
            else -> AuthLogSeverity.INFO
        }

        val providerSummary = if (providers.isEmpty()) "none" else providers.joinToString(",")
        val detail = when {
            newUid == null && previousUid != null ->
                "Pengguna keluar dari Firebase Auth (sebelumnya uid=$previousUid, email=${previousEmail ?: "-"})."
            newUid == null ->
                "Tidak ada sesi Firebase Auth aktif."
            else ->
                "State Auth aktif: uid=$newUid, email=${newEmail ?: "-"}, verified=$newVerified, providers=[$providerSummary]"
        }

        append(
            category = AuthLogCategory.FIREBASE_AUTH_STATE,
            severity = severity,
            event = eventName,
            detail = detail,
            uid = newUid,
            email = newEmail,
            emailVerified = newVerified,
            diagnosticHint = hint
        )
    }

    fun recordSignInEvent(
        event: String,
        detail: String,
        severity: AuthLogSeverity = AuthLogSeverity.INFO,
        uid: String? = null,
        email: String? = null,
        emailVerified: Boolean? = null,
        errorCode: String? = null,
        diagnosticHint: String? = null
    ) {
        append(
            category = AuthLogCategory.SIGN_IN_FLOW,
            severity = severity,
            event = event,
            detail = detail,
            uid = uid,
            email = email,
            emailVerified = emailVerified,
            errorCode = errorCode,
            diagnosticHint = diagnosticHint
        )
    }

    fun recordTokenVerificationError(
        event: String,
        detail: String,
        uid: String? = null,
        email: String? = null,
        errorCode: String? = null,
        diagnosticHint: String? = null
    ) {
        append(
            category = AuthLogCategory.TOKEN_VERIFICATION,
            severity = AuthLogSeverity.WARNING,
            event = event,
            detail = detail,
            uid = uid,
            email = email,
            errorCode = errorCode,
            diagnosticHint = diagnosticHint
        )
    }

    fun recordAdminAccessCheck(
        event: String,
        detail: String,
        severity: AuthLogSeverity,
        uid: String? = null,
        email: String? = null,
        emailVerified: Boolean? = null,
        firestorePath: String? = null,
        errorCode: String? = null,
        diagnosticHint: String? = null
    ) {
        append(
            category = AuthLogCategory.ADMIN_ACCESS_CHECK,
            severity = severity,
            event = event,
            detail = detail,
            uid = uid,
            email = email,
            emailVerified = emailVerified,
            firestorePath = firestorePath,
            firestoreOperation = if (firestorePath != null) "get" else null,
            errorCode = errorCode,
            diagnosticHint = diagnosticHint
        )
    }

    fun recordFirestorePermissionError(
        operation: String,
        path: String?,
        errorCode: String,
        message: String,
        uid: String? = null,
        email: String? = null,
        emailVerified: Boolean? = null,
        customHint: String? = null
    ) {
        val hint = customHint ?: buildFirestoreDiagnosticHint(
            errorCode = errorCode,
            operation = operation,
            path = path,
            uid = uid,
            email = email,
            emailVerified = emailVerified
        )
        append(
            category = AuthLogCategory.FIRESTORE_PERMISSION_ERROR,
            severity = AuthLogSeverity.ERROR,
            event = "FIRESTORE_${errorCode.uppercase(Locale.ROOT)}",
            detail = message.ifBlank { "Firestore $errorCode pada $operation ${path.orEmpty()}" },
            uid = uid,
            email = email,
            emailVerified = emailVerified,
            firestorePath = path,
            firestoreOperation = operation,
            errorCode = errorCode,
            diagnosticHint = hint
        )
    }

    fun recordFirestoreException(
        exception: Throwable,
        operation: String,
        path: String?,
        uid: String? = null,
        email: String? = null,
        emailVerified: Boolean? = null
    ) {
        val fsException = generateSequence(exception) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        val codeName = fsException?.code?.name ?: exception::class.java.simpleName.uppercase(Locale.ROOT)
        val rawMsg = fsException?.localizedMessage ?: fsException?.message
            ?: exception.localizedMessage ?: exception.message ?: exception.toString()

        if (fsException == null ||
            fsException.code == FirebaseFirestoreException.Code.PERMISSION_DENIED ||
            fsException.code == FirebaseFirestoreException.Code.UNAUTHENTICATED ||
            path?.startsWith("admins") == true ||
            path?.startsWith("managed_accounts") == true ||
            path?.startsWith("admin_") == true ||
            path?.startsWith("residents") == true
        ) {
            recordFirestorePermissionError(
                operation = operation,
                path = path,
                errorCode = codeName,
                message = rawMsg,
                uid = uid,
                email = email,
                emailVerified = emailVerified
            )
        }
    }

    fun recentPermissionErrors(limit: Int = 5): List<AuthDiagnosticLogEntry> =
        _logs.value.filter { it.category == AuthLogCategory.FIRESTORE_PERMISSION_ERROR }.take(limit)

    fun clear() {
        _logs.value = emptyList()
    }

    fun formatReport(limit: Int = 30): String {
        val items = _logs.value.take(limit)
        if (items.isEmpty()) return "Belum ada log Auth atau izin Firestore yang tercatat."
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        return buildString {
            appendLine("=== BLOK CE PSA AUTH & FIRESTORE DIAGNOSTICS (${items.size} entri terbaru) ===")
            items.forEach { entry ->
                appendLine("[${sdf.format(Date(entry.timestampMillis))}] [${entry.severity}] [${entry.category}] ${entry.event}")
                appendLine("  Detail: ${entry.detail}")
                if (entry.uid != null || entry.email != null) {
                    appendLine("  User: uid=${entry.uid ?: "-"} | email=${entry.email ?: "-"} | verified=${entry.emailVerified}")
                }
                if (entry.firestorePath != null || entry.errorCode != null) {
                    appendLine("  Target: ${entry.firestoreOperation ?: "-"} ${entry.firestorePath ?: "-"} | code=${entry.errorCode ?: "-"}")
                }
                entry.diagnosticHint?.let {
                    appendLine("  Analisis: $it")
                }
            }
        }.trim()
    }

    private fun buildFirestoreDiagnosticHint(
        errorCode: String,
        operation: String,
        path: String?,
        uid: String?,
        email: String?,
        emailVerified: Boolean?
    ): String {
        val targetPath = path.orEmpty()
        return when {
            uid.isNullOrBlank() ->
                "Tidak ada sesi Firebase Auth aktif (request.auth == null). Operasi $operation pada '$targetPath' gagal ($errorCode)."
            email.equals(PRIMARY_ADMIN_EMAIL, ignoreCase = true) && emailVerified == false ->
                "Akun $email belum email_verified=true sehingga isPrimaryAdmin() di Firestore Rules menolak $operation pada '$targetPath'."
            targetPath.startsWith("admins") ->
                "Gagal membaca/menulis dokumen '$targetPath' ($errorCode). Pastikan UID=$uid memiliki dokumen di koleksi 'admins' atau email terverifikasi sebagai Admin Utama."
            targetPath.startsWith("managed_accounts") || targetPath.startsWith("admin_") || targetPath.startsWith("system_settings") ->
                "Operasi admin '$operation $targetPath' ditolak ($errorCode) untuk uid=$uid (${email ?: "-"}). Periksa apakah dokumen admins/$uid ada di Firestore."
            errorCode == FirebaseFirestoreException.Code.PERMISSION_DENIED.name ->
                "Firestore PERMISSION_DENIED pada '$operation $targetPath' untuk uid=$uid (${email ?: "-"}, verified=$emailVerified). Periksa keanggotaan koleksi 'admins' dan kecocokan UID."
            errorCode == FirebaseFirestoreException.Code.UNAUTHENTICATED.name ->
                "Token Firebase Auth kadaluarsa atau tidak valid (UNAUTHENTICATED) saat mengakses '$targetPath'. Lakukan login ulang Google."
            else ->
                "Operasi Firestore '$operation $targetPath' gagal ($errorCode) untuk uid=$uid."
        }
    }

    private inline fun safeLog(block: () -> Unit) {
        try {
            block()
        } catch (_: Throwable) {
            // Ignored when running under plain JVM without Android Log stub
        }
    }

    companion object {
        private const val TAG = "AuthLoggingService"
        private const val DEFAULT_MAX_ENTRIES = 120

        val shared: AuthLoggingService by lazy { AuthLoggingService() }
    }
}
