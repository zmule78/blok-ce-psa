package com.example.auth

import com.example.data.model.AdminRecord
import com.example.data.model.PRIMARY_ADMIN_EMAIL
import com.example.data.repository.AuthLogSeverity
import com.example.data.repository.AuthLoggingService
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await

enum class AdminUnauthorizedReason {
    NOT_SIGNED_IN,
    MANUAL_SESSION_ONLY,
    EMAIL_NOT_VERIFIED,
    MISSING_ADMINS_DOCUMENT,
    PERMISSION_DENIED,
    VERIFICATION_ERROR
}

sealed interface AdminVerificationResult {
    data object Checking : AdminVerificationResult

    data class Authorized(
        val uid: String,
        val email: String,
        val roleLabel: String,
        val isPrimaryAdmin: Boolean,
        val hasAdminsDocument: Boolean,
        val verifiedAtMillis: Long
    ) : AdminVerificationResult

    data class Unauthorized(
        val uid: String?,
        val email: String?,
        val reasonCode: AdminUnauthorizedReason,
        val title: String,
        val feedbackMessage: String,
        val technicalDetail: String? = null
    ) : AdminVerificationResult
}

data class AuthUserSnapshot(
    val uid: String,
    val email: String,
    val isEmailVerified: Boolean
)

data class AdminCollectionDocStatus(
    val exists: Boolean,
    val userId: String = "",
    val email: String = "",
    val roleLabel: String = "",
    val inviteCode: String = ""
)

fun interface AdminCollectionLookup {
    suspend fun fetchAdminDocument(uid: String): AdminCollectionDocStatus
}

class FirestoreAdminCollectionLookup(
    private val firestore: FirebaseFirestore?
) : AdminCollectionLookup {
    override suspend fun fetchAdminDocument(uid: String): AdminCollectionDocStatus {
        val db = firestore ?: throw IllegalStateException("Instance Firestore tidak tersedia.")
        val snap = db.collection("admins").document(uid).get().await()
        if (!snap.exists()) {
            return AdminCollectionDocStatus(exists = false)
        }
        val record = snap.toObject(
            AdminRecord::class.java,
            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
        )
        return AdminCollectionDocStatus(
            exists = true,
            userId = record?.userId?.ifBlank { uid } ?: uid,
            email = record?.email.orEmpty(),
            roleLabel = record?.roleLabel.orEmpty(),
            inviteCode = record?.inviteCode.orEmpty()
        )
    }
}

/**
 * Verifies whether the currently logged-in user exists in the Firestore `admins` collection
 * before allowing access to administrative screens, recording detailed auth & permission
 * diagnostics via [AuthLoggingService] and returning clear unauthorized feedback.
 */
class UserSessionManager(
    private val firebaseAuth: FirebaseAuth? = null,
    firestore: FirebaseFirestore? = null,
    private val loggingService: AuthLoggingService = AuthLoggingService.shared,
    private val adminLookup: AdminCollectionLookup = FirestoreAdminCollectionLookup(firestore),
    private val currentUserProvider: () -> AuthUserSnapshot? = {
        firebaseAuth?.currentUser?.let { user ->
            AuthUserSnapshot(
                uid = user.uid,
                email = user.email.orEmpty(),
                isEmailVerified = user.isEmailVerified
            )
        }
    },
    private val ensurePrimaryAdminRecord: (suspend () -> Result<Boolean>)? = null,
    private val clockMillis: () -> Long = System::currentTimeMillis
) {
    private val _verificationState = MutableStateFlow<AdminVerificationResult>(AdminVerificationResult.Checking)
    val verificationState: StateFlow<AdminVerificationResult> = _verificationState.asStateFlow()

    fun resetVerificationState() {
        _verificationState.value = AdminVerificationResult.Checking
    }

    suspend fun verifyAdminAccess(
        isManualSession: Boolean = false
    ): AdminVerificationResult {
        if (isManualSession) {
            val result = AdminVerificationResult.Unauthorized(
                uid = null,
                email = null,
                reasonCode = AdminUnauthorizedReason.MANUAL_SESSION_ONLY,
                title = "Akses Admin Memerlukan Google Sign-In",
                feedbackMessage = "Anda sedang masuk dengan mode manual (username & password) tanpa sesi Firebase Google. Untuk membuka layar admin, masuk melalui tab 'Khusus Admin' dengan akun Google yang terdaftar di koleksi Firestore 'admins'.",
                technicalDetail = "Manual-only session has request.auth == null in Firestore."
            )
            loggingService.recordAdminAccessCheck(
                event = "ADMIN_DENIED_MANUAL_SESSION",
                detail = result.feedbackMessage,
                severity = AuthLogSeverity.WARNING,
                firestorePath = "admins",
                diagnosticHint = "Sesi manual tidak memiliki token Firebase Auth; koleksi 'admins' mewajibkan sesi Google terverifikasi."
            )
            _verificationState.value = result
            return result
        }

        val user = currentUserProvider()
        if (user == null || user.uid.isBlank()) {
            val result = AdminVerificationResult.Unauthorized(
                uid = null,
                email = null,
                reasonCode = AdminUnauthorizedReason.NOT_SIGNED_IN,
                title = "Belum Login ke Firebase Auth",
                feedbackMessage = "Sesi akun tidak ditemukan. Silakan masuk terlebih dahulu dengan akun Google yang terdaftar di koleksi Firestore 'admins'.",
                technicalDetail = "FirebaseAuth.currentUser is null."
            )
            loggingService.recordAdminAccessCheck(
                event = "ADMIN_DENIED_NOT_SIGNED_IN",
                detail = result.feedbackMessage,
                severity = AuthLogSeverity.WARNING,
                firestorePath = "admins",
                diagnosticHint = "request.auth bernilai null sehingga akses ke 'admins' dan layar admin diblokir."
            )
            _verificationState.value = result
            return result
        }

        if (!user.isEmailVerified) {
            val result = AdminVerificationResult.Unauthorized(
                uid = user.uid,
                email = user.email,
                reasonCode = AdminUnauthorizedReason.EMAIL_NOT_VERIFIED,
                title = "Email Belum Terverifikasi",
                feedbackMessage = "Email Google (${user.email.ifBlank { user.uid }}) belum berstatus terverifikasi di Firebase Auth, sehingga akses administrasi ditolak.",
                technicalDetail = "isEmailVerified=false for uid=${user.uid}"
            )
            loggingService.recordAdminAccessCheck(
                event = "ADMIN_DENIED_EMAIL_UNVERIFIED",
                detail = result.feedbackMessage,
                severity = AuthLogSeverity.WARNING,
                uid = user.uid,
                email = user.email,
                emailVerified = false,
                firestorePath = "admins/${user.uid}",
                diagnosticHint = "Aturan keamanan Firebase mensyaratkan email_verified == true untuk hak akses Admin."
            )
            _verificationState.value = result
            return result
        }

        val adminPath = "admins/${user.uid}"
        return try {
            var docStatus = adminLookup.fetchAdminDocument(user.uid)

            val isVerifiedPrimaryEmail = user.email.equals(PRIMARY_ADMIN_EMAIL, ignoreCase = true)
            if (!docStatus.exists && isVerifiedPrimaryEmail && ensurePrimaryAdminRecord != null) {
                val provisionRes = ensurePrimaryAdminRecord.invoke()
                if (provisionRes.isSuccess) {
                    docStatus = adminLookup.fetchAdminDocument(user.uid)
                } else {
                    val err = provisionRes.exceptionOrNull()
                    loggingService.recordAdminAccessCheck(
                        event = "PRIMARY_ADMIN_DOC_SEED_FAILED",
                        detail = err?.localizedMessage ?: "Gagal menyiapkan dokumen admins/${user.uid}.",
                        severity = AuthLogSeverity.ERROR,
                        uid = user.uid,
                        email = user.email,
                        emailVerified = true,
                        firestorePath = adminPath,
                        diagnosticHint = "Akun Admin Utama gagal membuat dokumen di koleksi 'admins'."
                    )
                }
            }

            if (docStatus.exists) {
                val effectiveEmail = docStatus.email.ifBlank { user.email }
                val isPrimary = effectiveEmail.equals(PRIMARY_ADMIN_EMAIL, ignoreCase = true)
                val effectiveLabel = docStatus.roleLabel.ifBlank {
                    if (isPrimary) "Admin Utama Blok CE" else "Admin / Pengurus Blok"
                }
                val authorized = AdminVerificationResult.Authorized(
                    uid = user.uid,
                    email = effectiveEmail,
                    roleLabel = effectiveLabel,
                    isPrimaryAdmin = isPrimary,
                    hasAdminsDocument = true,
                    verifiedAtMillis = clockMillis()
                )
                loggingService.recordAdminAccessCheck(
                    event = "ADMIN_VERIFIED_IN_COLLECTION",
                    detail = "Akses admin disetujui: $effectiveEmail ($effectiveLabel) terverifikasi di $adminPath.",
                    severity = AuthLogSeverity.INFO,
                    uid = user.uid,
                    email = effectiveEmail,
                    emailVerified = true,
                    firestorePath = adminPath
                )
                _verificationState.value = authorized
                authorized
            } else {
                val accountDisplay = user.email.ifBlank { user.uid }
                val unauthorized = AdminVerificationResult.Unauthorized(
                    uid = user.uid,
                    email = user.email,
                    reasonCode = AdminUnauthorizedReason.MISSING_ADMINS_DOCUMENT,
                    title = "Akun Tidak Terdaftar sebagai Admin",
                    feedbackMessage = "Akun $accountDisplay tidak ditemukan pada koleksi Firestore 'admins'. Hanya pengguna yang memiliki dokumen terdaftar di koleksi 'admins' yang dapat mengakses layar administrasi.",
                    technicalDetail = "Document $adminPath does not exist in Firestore."
                )
                loggingService.recordAdminAccessCheck(
                    event = "ADMIN_DENIED_MISSING_DOCUMENT",
                    detail = unauthorized.feedbackMessage,
                    severity = AuthLogSeverity.WARNING,
                    uid = user.uid,
                    email = user.email,
                    emailVerified = user.isEmailVerified,
                    firestorePath = adminPath,
                    errorCode = "MISSING_ADMINS_DOC",
                    diagnosticHint = "Tambahkan pengguna melalui Kode Undangan Admin atau kenaikan peran oleh Admin Utama agar dokumen admins/${user.uid} dibuat."
                )
                _verificationState.value = unauthorized
                unauthorized
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val fsException = generateSequence(e as Throwable?) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            val code = fsException?.code
            loggingService.recordFirestoreException(
                exception = fsException ?: e,
                operation = "get",
                path = adminPath,
                uid = user.uid,
                email = user.email,
                emailVerified = user.isEmailVerified
            )
            val isPermissionIssue = code == FirebaseFirestoreException.Code.PERMISSION_DENIED ||
                code == FirebaseFirestoreException.Code.UNAUTHENTICATED
            val reason = if (isPermissionIssue) {
                AdminUnauthorizedReason.PERMISSION_DENIED
            } else {
                AdminUnauthorizedReason.VERIFICATION_ERROR
            }
            val codeLabel = code?.name ?: e::class.java.simpleName
            val feedback = if (isPermissionIssue) {
                "Izin Firestore ditolak saat memverifikasi keanggotaan di koleksi 'admins' ($codeLabel). Periksa status verifikasi Google dan aturan keamanan Firebase."
            } else {
                "Gagal memverifikasi keanggotaan koleksi 'admins' di Firestore ($codeLabel). Periksa koneksi internet lalu coba lagi."
            }
            val unauthorized = AdminVerificationResult.Unauthorized(
                uid = user.uid,
                email = user.email,
                reasonCode = reason,
                title = if (isPermissionIssue) "Izin Firestore Ditolak ($codeLabel)" else "Verifikasi Admin Gagal",
                feedbackMessage = feedback,
                technicalDetail = "$codeLabel: ${fsException?.localizedMessage ?: e.localizedMessage ?: e.message}"
            )
            _verificationState.value = unauthorized
            unauthorized
        }
    }
}
