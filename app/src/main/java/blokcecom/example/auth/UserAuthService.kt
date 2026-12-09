package com.example.auth

import com.example.data.local.BlokCeDao
import com.example.data.local.toEntity
import com.example.data.model.ManagedAccount
import com.example.security.PasswordHasher
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
import java.util.Locale

data class EmailValidationResult(
    val isValid: Boolean,
    val normalizedEmail: String,
    val errorMessage: String? = null,
    val isGoogleAccountEmail: Boolean = false
)

sealed interface AccountActivationCheck {
    data class Active(val account: ManagedAccount) : AccountActivationCheck
    data class Inactive(val account: ManagedAccount, val reason: String) : AccountActivationCheck
    data class NotFound(val identifier: String, val reason: String) : AccountActivationCheck
}

data class ManualLoginResult(
    val account: ManagedAccount,
    val requiresEmailActivation: Boolean,
    val registeredEmail: String
)

/**
 * Handles manual username/email + password login, Admin Utama account activation checks,
 * email registration validation, and Firebase Authentication Google-verified session validation.
 *
 * Security invariant: relies exclusively on Admin-provisioned managed_accounts + Credential Manager
 * Google Sign-In (never Firebase anonymous or email/password auth endpoints).
 */
class UserAuthService(
    private val dao: BlokCeDao,
    private val firebaseAuth: FirebaseAuth? = null,
    private val firestore: FirebaseFirestore? = null,
    private val manualIndexFetcher: (suspend (String) -> ManagedAccount?)? = null
) {

    fun validateEmailRegistration(
        rawEmail: String,
        currentAccountId: String? = null,
        existingAccounts: List<ManagedAccount> = emptyList()
    ): EmailValidationResult = validateEmail(
        rawEmail = rawEmail,
        currentAccountId = currentAccountId,
        existingAccounts = existingAccounts
    )

    fun validatePassword(password: String): Result<String> {
        if (password.isBlank()) {
            return Result.failure(IllegalArgumentException("Password wajib diisi."))
        }
        if (password.length < 4) {
            return Result.failure(IllegalArgumentException("Password minimal 4 karakter."))
        }
        return Result.success(password)
    }

    private fun isEmailIdentifier(trimmed: String): Boolean =
        !trimmed.startsWith("@") && trimmed.contains("@")

    suspend fun findManagedAccount(identifier: String): ManagedAccount? {
        val trimmed = identifier.trim()
        if (trimmed.isBlank()) return null

        val isEmail = isEmailIdentifier(trimmed)
        val normalizedEmail = if (isEmail) trimmed.lowercase(Locale.ROOT) else ""
        val normalizedUser = if (!isEmail) PasswordHasher.normalizeUsername(trimmed) else ""

        if (!isEmail && !PasswordHasher.isValidUsername(normalizedUser)) {
            return null
        }

        val lookupId = if (isEmail) {
            PasswordHasher.emailLookupId(normalizedEmail)
        } else {
            PasswordHasher.usernameLookupId(normalizedUser)
        }

        val db = firestore

        // 1. Cross-device Cloud lookup via exact SHA-256 keyed manual_login_index (works even before Google sign-in)
        if (lookupId.isNotBlank()) {
            val indexMatch = runCatching {
                when {
                    manualIndexFetcher != null -> manualIndexFetcher.invoke(lookupId)
                    db != null -> {
                        val snap = db.collection("manual_login_index")
                            .document(lookupId)
                            .get()
                            .await()
                        if (snap.exists()) {
                            snap.toObject(
                                ManagedAccount::class.java,
                                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                            )
                        } else {
                            null
                        }
                    }
                    else -> null
                }
            }.getOrNull()

            if (indexMatch != null && indexMatch.effectiveId.isNotBlank()) {
                val canonical = indexMatch.copy(id = indexMatch.effectiveId)
                dao.upsertManagedAccount(canonical.toEntity())
                return canonical
            }
        }

        // 2. Fallback Cloud lookup on managed_accounts if Firebase user already has a verified session
        val signedInUser = firebaseAuth?.currentUser
        if (signedInUser != null && db != null) {
            val field = if (isEmail) "registeredEmail" else "username"
            val value = if (isEmail) normalizedEmail else normalizedUser
            val remote = runCatching {
                db.collection("managed_accounts")
                    .whereEqualTo(field, value)
                    .limit(1)
                    .get()
                    .await()
                    .toObjects(ManagedAccount::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .firstOrNull()
            }.getOrNull()
            if (remote != null && remote.effectiveId.isNotBlank()) {
                val canonical = remote.copy(id = remote.effectiveId)
                dao.upsertManagedAccount(canonical.toEntity())
                return canonical
            }
        }

        // 3. Offline / local cache fallback from Room
        return if (isEmail) {
            dao.getManagedAccountByEmail(normalizedEmail)?.toDomain()
        } else {
            dao.getManagedAccountByUsername(normalizedUser)?.toDomain()
        }
    }

    suspend fun checkAccountActivatedByAdmin(identifier: String): AccountActivationCheck {
        val trimmed = identifier.trim()
        if (trimmed.isBlank()) {
            return AccountActivationCheck.NotFound(
                identifier = trimmed,
                reason = "Masukkan Username atau Email terdaftar dari Admin Utama."
            )
        }
        val account = findManagedAccount(trimmed)
            ?: return AccountActivationCheck.NotFound(
                identifier = trimmed,
                reason = "Akun belum dibuat atau belum diaktifkan oleh Admin Utama. Pastikan Username & Password sesuai (tanpa registrasi mandiri)."
            )
        if (!account.active) {
            return AccountActivationCheck.Inactive(
                account = account,
                reason = "Akun @${account.username} belum diaktifkan atau sedang dinonaktifkan oleh Admin Utama."
            )
        }
        return AccountActivationCheck.Active(account)
    }

    suspend fun loginManual(identifier: String, password: String): Result<ManualLoginResult> {
        val trimmed = identifier.trim()
        if (trimmed.isBlank() || password.isBlank()) {
            return Result.failure(
                IllegalArgumentException("Masukkan Email atau Username serta Password dari Admin Utama.")
            )
        }
        if (isEmailIdentifier(trimmed)) {
            val emailCheck = validateEmailRegistration(trimmed)
            if (!emailCheck.isValid) {
                return Result.failure(IllegalArgumentException(emailCheck.errorMessage ?: "Format email tidak valid."))
            }
        } else {
            val normalizedUsername = PasswordHasher.normalizeUsername(trimmed)
            if (!PasswordHasher.isValidUsername(normalizedUsername)) {
                return Result.failure(
                    IllegalArgumentException("Format username minimal 3 karakter (huruf kecil, angka, ., _, -).")
                )
            }
        }

        val activationCheck = checkAccountActivatedByAdmin(trimmed)
        val account = when (activationCheck) {
            is AccountActivationCheck.NotFound ->
                return Result.failure(IllegalStateException(activationCheck.reason))
            is AccountActivationCheck.Inactive ->
                return Result.failure(IllegalStateException(activationCheck.reason))
            is AccountActivationCheck.Active -> activationCheck.account
        }

        if (!PasswordHasher.verifyPassword(password, account.passwordSalt, account.passwordHash)) {
            return Result.failure(
                IllegalArgumentException("Password salah. Periksa kembali password dari Admin Utama.")
            )
        }

        return Result.success(
            ManualLoginResult(
                account = account,
                requiresEmailActivation = !account.emailActivated || account.registeredEmail.isBlank(),
                registeredEmail = account.registeredEmail
            )
        )
    }

    suspend fun validateEmailForActivation(
        accountId: String,
        typedEmail: String,
        firebaseUser: FirebaseUser? = firebaseAuth?.currentUser
    ): Result<String> {
        val emailCheck = validateEmailRegistration(typedEmail)
        if (!emailCheck.isValid) {
            return Result.failure(IllegalArgumentException(emailCheck.errorMessage ?: "Email tidak valid."))
        }
        val account = dao.getManagedAccountById(accountId)?.toDomain()
            ?: return Result.failure(IllegalStateException("Akun terkelola tidak ditemukan."))
        if (!account.active) {
            return Result.failure(IllegalStateException("Akun @${account.username} sedang dinonaktifkan Admin Utama."))
        }
        if (account.registeredEmail.isNotBlank() &&
            !account.registeredEmail.equals(emailCheck.normalizedEmail, ignoreCase = true)
        ) {
            return Result.failure(
                IllegalStateException("Email wajib cocok dengan email yang ditetapkan Admin (${account.registeredEmail}).")
            )
        }
        if (firebaseUser != null) {
            val verifiedGoogleEmail = firebaseUser.email?.trim()?.lowercase(Locale.ROOT)
            if (!firebaseUser.isEmailVerified || verifiedGoogleEmail.isNullOrBlank()) {
                return Result.failure(IllegalStateException("Sesi Google Auth belum memiliki email terverifikasi."))
            }
            if (verifiedGoogleEmail != emailCheck.normalizedEmail) {
                return Result.failure(
                    IllegalArgumentException("Akun Google ($verifiedGoogleEmail) harus sesuai dengan email terdaftar (${emailCheck.normalizedEmail}).")
                )
            }
        }
        return Result.success(emailCheck.normalizedEmail)
    }

    fun isCurrentFirebaseSessionVerified(): Boolean {
        val user = firebaseAuth?.currentUser ?: return false
        return user.isEmailVerified && !user.email.isNullOrBlank()
    }

    companion object {
        private val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

        fun validateEmail(
            rawEmail: String,
            currentAccountId: String? = null,
            existingAccounts: List<ManagedAccount> = emptyList()
        ): EmailValidationResult {
            val normalized = rawEmail.trim().lowercase(Locale.ROOT)
            if (normalized.isBlank()) {
                return EmailValidationResult(
                    isValid = false,
                    normalizedEmail = "",
                    errorMessage = "Alamat email wajib diisi untuk aktivasi Cloud & masuk seamless."
                )
            }
            if (normalized.length > 120 || !EMAIL_REGEX.matches(normalized)) {
                return EmailValidationResult(
                    isValid = false,
                    normalizedEmail = normalized,
                    errorMessage = "Format email tidak valid. Contoh: namaanda@gmail.com"
                )
            }
            val domain = normalized.substringAfter('@')
            if (domain.endsWith(".local") || domain == "blokcepsa.id" || domain == "example.com") {
                return EmailValidationResult(
                    isValid = false,
                    normalizedEmail = normalized,
                    errorMessage = "Gunakan alamat email aktif pribadi Anda, bukan email placeholder."
                )
            }
            val conflict = existingAccounts.firstOrNull { acc ->
                acc.effectiveId != currentAccountId &&
                    acc.registeredEmail.isNotBlank() &&
                    acc.registeredEmail.equals(normalized, ignoreCase = true)
            }
            if (conflict != null) {
                return EmailValidationResult(
                    isValid = false,
                    normalizedEmail = normalized,
                    errorMessage = "Email $normalized sudah terdaftar pada akun @${conflict.username}."
                )
            }
            val isGoogleDomain = domain == "gmail.com" || domain == "googlemail.com"
            return EmailValidationResult(
                isValid = true,
                normalizedEmail = normalized,
                errorMessage = null,
                isGoogleAccountEmail = isGoogleDomain
            )
        }
    }
}
