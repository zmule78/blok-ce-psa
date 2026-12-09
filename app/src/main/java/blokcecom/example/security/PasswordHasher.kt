package com.example.security

import android.util.Base64
import com.example.data.model.ManagedAccount
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale

object PasswordHasher {
    private const val TOKEN_PREFIX = "BLOKCE-AKUN:"
    private val secureRandom = SecureRandom()

    fun generateSalt(byteCount: Int = 16): String {
        val bytes = ByteArray(byteCount.coerceAtLeast(8))
        secureRandom.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun hashPassword(password: String, salt: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val input = "$salt:$password".toByteArray(StandardCharsets.UTF_8)
        val hashed = digest.digest(input)
        return hashed.joinToString("") { "%02x".format(it) }
    }

    fun verifyPassword(password: String, salt: String, expectedHash: String): Boolean {
        if (password.isEmpty() || salt.length < 8 || expectedHash.length < 32) return false
        val actual = hashPassword(password, salt)
        return MessageDigest.isEqual(
            actual.toByteArray(StandardCharsets.UTF_8),
            expectedHash.lowercase(Locale.ROOT).toByteArray(StandardCharsets.UTF_8)
        )
    }

    fun normalizeUsername(raw: String): String {
        return raw.trim()
            .dropWhile { it == '@' }
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9._-]"), "")
            .take(60)
    }

    fun isValidUsername(username: String): Boolean {
        return username.length in 3..60 && username.matches(Regex("^[a-z0-9._-]+$"))
    }

    fun sha256Hex(raw: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val hashed = digest.digest(raw.toByteArray(StandardCharsets.UTF_8))
        return hashed.joinToString("") { "%02x".format(it) }
    }

    fun usernameLookupId(rawUsername: String): String {
        val normalized = normalizeUsername(rawUsername)
        if (!isValidUsername(normalized)) return ""
        return "u_${sha256Hex("blokcepsa:login:v1:username:$normalized")}"
    }

    fun emailLookupId(rawEmail: String): String {
        val normalized = rawEmail.trim().lowercase(Locale.ROOT)
        if (normalized.isBlank() || !normalized.contains("@")) return ""
        return "e_${sha256Hex("blokcepsa:login:v1:email:$normalized")}"
    }

    /**
     * Produces a portable Admin-issued activation token containing salted hash (never plaintext password)
     * so brand-new devices that have not yet signed into Firebase can import the account shell safely.
     */
    fun encodeActivationToken(account: ManagedAccount): String {
        val json = JSONObject().apply {
            put("accountId", account.accountId)
            put("username", account.username)
            put("passwordSalt", account.passwordSalt)
            put("passwordHash", account.passwordHash)
            put("active", account.active)
            put("name", account.name)
            put("house", account.house)
            put("phone", account.phone)
            put("role", account.role)
            put("roleLabel", account.roleLabel)
            put("hidmatEnabled", account.hidmatEnabled)
            put("registeredEmail", account.registeredEmail)
            put("emailActivated", account.emailActivated)
            put("boundGoogleUid", account.boundGoogleUid)
            put("createdByUid", account.createdByUid)
        }
        val encoded = Base64.encodeToString(
            json.toString().toByteArray(StandardCharsets.UTF_8),
            Base64.NO_WRAP or Base64.URL_SAFE
        )
        return "$TOKEN_PREFIX$encoded"
    }

    fun decodeActivationToken(rawToken: String): ManagedAccount? {
        val trimmed = rawToken.trim()
        val payload = if (trimmed.startsWith(TOKEN_PREFIX)) {
            trimmed.removePrefix(TOKEN_PREFIX).trim()
        } else {
            return null
        }
        return runCatching {
            val decodedBytes = Base64.decode(payload, Base64.URL_SAFE or Base64.DEFAULT)
            val json = JSONObject(String(decodedBytes, StandardCharsets.UTF_8))
            val accountId = json.optString("accountId").trim()
            val username = normalizeUsername(json.optString("username"))
            val salt = json.optString("passwordSalt").trim()
            val hash = json.optString("passwordHash").trim()
            val name = json.optString("name").trim()
            val house = json.optString("house").trim()
            if (accountId.isBlank() || !isValidUsername(username) || salt.length < 8 || hash.length < 32 || name.isBlank() || house.isBlank()) {
                return null
            }
            ManagedAccount(
                id = accountId,
                accountId = accountId,
                username = username,
                passwordSalt = salt,
                passwordHash = hash,
                active = json.optBoolean("active", false),
                name = name.take(120),
                house = house.take(40),
                phone = json.optString("phone").trim().take(30),
                role = json.optString("role", "member").takeIf { it in listOf("admin", "member") } ?: "member",
                roleLabel = json.optString("roleLabel", "Warga / Member").ifBlank { "Warga / Member" }.take(60),
                hidmatEnabled = json.optBoolean("hidmatEnabled", false),
                registeredEmail = json.optString("registeredEmail").trim().lowercase(Locale.ROOT).take(120),
                emailActivated = json.optBoolean("emailActivated", false),
                boundGoogleUid = json.optString("boundGoogleUid").trim().take(128),
                createdByUid = json.optString("createdByUid").trim().take(128)
            )
        }.getOrNull()
    }
}
