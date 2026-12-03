package com.solerunner26.zeusreader.account

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Password hashing for the on-device account.
 *
 * Format: `pbkdf2_sha256$<iterations>$<base64 salt>$<base64 hash>` — PBKDF2-HMAC-SHA256 with a random
 * 16-byte salt per password and 120 000 iterations, so a copied preferences file can't be brute-forced
 * quickly. Hashes from v0.12/v0.13 (one round of SHA-256 over "zeus:<user>:<password>") are still
 * accepted once and upgraded by the caller ([needsUpgrade]).
 */
object PasswordHasher {
    private const val PREFIX = "pbkdf2_sha256"
    const val ITERATIONS = 120_000
    private const val SALT_BYTES = 16
    private const val KEY_BITS = 256
    private const val SEP = "$"
    private val random = SecureRandom()

    fun hash(password: String, iterations: Int = ITERATIONS): String {
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val derived = derive(password, salt, iterations)
        val b64 = Base64.getEncoder()
        return listOf(PREFIX, iterations.toString(), b64.encodeToString(salt), b64.encodeToString(derived)).joinToString(SEP)
    }

    /** Constant-time check of [password] against a stored value (new format or legacy SHA-256). */
    fun verify(password: String, stored: String, username: String): Boolean {
        val parts = stored.split(SEP)
        if (parts.size == 4 && parts[0] == PREFIX) {
            val iterations = parts[1].toIntOrNull()?.takeIf { it in 1..10_000_000 } ?: return false
            val dec = Base64.getDecoder()
            val salt = runCatching { dec.decode(parts[2]) }.getOrNull() ?: return false
            val expected = runCatching { dec.decode(parts[3]) }.getOrNull() ?: return false
            return MessageDigest.isEqual(derive(password, salt, iterations), expected)
        }
        if (isLegacy(stored)) {
            return MessageDigest.isEqual(legacySha256(username, password).toByteArray(), stored.toByteArray())
        }
        return false
    }

    /** True when [stored] should be re-hashed with the current scheme after a successful login. */
    fun needsUpgrade(stored: String): Boolean =
        isLegacy(stored) || (stored.split(SEP).getOrNull(1)?.toIntOrNull()?.let { it < ITERATIONS } ?: true)

    private fun isLegacy(stored: String) = stored.length == 64 && stored.all { it in '0'..'9' || it in 'a'..'f' }

    private fun derive(password: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, KEY_BITS)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    /** The v0.12/v0.13 scheme, kept only to verify-and-upgrade existing accounts. */
    internal fun legacySha256(username: String, password: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val bytes = digest.digest(("zeus:" + username.lowercase() + ":" + password).toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
