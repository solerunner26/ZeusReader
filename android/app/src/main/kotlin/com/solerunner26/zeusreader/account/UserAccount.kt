package com.solerunner26.zeusreader.account

import android.content.Context
import java.io.File

/** Simple on-device user profile (single reader per phone, by design). */
data class UserProfile(
    val firstName: String = "",
    val lastName: String = "",
    val city: String = "",
    val mobile: String = "",
    val education: String = "",
    val username: String = "",
    val avatarPath: String = ""
) {
    val displayName: String
        get() = listOf(firstName, lastName).filter { it.isNotBlank() }.joinToString(" ").ifBlank { username }
}

enum class AuthState { NEED_REGISTER, NEED_LOGIN, READY }

/**
 * Local account store: registration, login session, password reset via the
 * registered mobile number, forgot-username lookup, profile edit and account
 * deletion. Passwords are stored only as PBKDF2-HMAC-SHA256 hashes with a random salt
 * ([PasswordHasher]); repeated wrong passwords lock login for a short time.
 */
class UserAccountStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun authState(): AuthState = when {
        !isRegistered() -> AuthState.NEED_REGISTER
        !prefs.getBoolean(KEY_LOGGED_IN, false) -> AuthState.NEED_LOGIN
        else -> AuthState.READY
    }

    fun isRegistered(): Boolean = prefs.getString(KEY_USERNAME, null) != null

    fun profile(): UserProfile = UserProfile(
        firstName = prefs.getString(KEY_FIRST, "") ?: "",
        lastName = prefs.getString(KEY_LAST, "") ?: "",
        city = prefs.getString(KEY_CITY, "") ?: "",
        mobile = prefs.getString(KEY_MOBILE, "") ?: "",
        education = prefs.getString(KEY_EDUCATION, "") ?: "",
        username = prefs.getString(KEY_USERNAME, "") ?: "",
        avatarPath = prefs.getString(KEY_AVATAR, "") ?: ""
    )

    fun register(profile: UserProfile, password: String): String? {
        validate(profile, password)?.let { return it }
        if (isRegistered()) return "An account already exists on this phone. Please log in instead."
        prefs.edit()
            .putString(KEY_FIRST, profile.firstName.trim())
            .putString(KEY_LAST, profile.lastName.trim())
            .putString(KEY_CITY, profile.city.trim())
            .putString(KEY_MOBILE, profile.mobile.filter { it.isDigit() })
            .putString(KEY_EDUCATION, profile.education.trim())
            .putString(KEY_USERNAME, profile.username.trim())
            .putString(KEY_HASH, PasswordHasher.hash(password))
            .putString(KEY_AVATAR, profile.avatarPath)
            .putBoolean(KEY_LOGGED_IN, true)
            .apply()
        return null
    }

    fun login(username: String, password: String): Boolean {
        if (lockedForSeconds() > 0) return false
        val storedUser = prefs.getString(KEY_USERNAME, null) ?: return false
        val stored = prefs.getString(KEY_HASH, "") ?: ""
        val ok = storedUser.equals(username.trim(), ignoreCase = true) && PasswordHasher.verify(password, stored, storedUser)
        if (!ok) {
            val fails = prefs.getInt(KEY_FAILS, 0) + 1
            val edit = prefs.edit().putInt(KEY_FAILS, fails)
            // Slow down guessing: 30 s after 5 misses, doubling up to 15 min.
            if (fails >= MAX_FAILS) {
                val lockMs = (LOCK_BASE_MS shl (fails - MAX_FAILS).coerceAtMost(5)).coerceAtMost(LOCK_MAX_MS)
                edit.putLong(KEY_LOCK_UNTIL, System.currentTimeMillis() + lockMs)
            }
            edit.apply()
            return false
        }
        val edit = prefs.edit().putBoolean(KEY_LOGGED_IN, true).putInt(KEY_FAILS, 0).remove(KEY_LOCK_UNTIL)
        if (PasswordHasher.needsUpgrade(stored)) edit.putString(KEY_HASH, PasswordHasher.hash(password))
        edit.apply()
        return true
    }

    /** Seconds until login is allowed again after too many wrong passwords (0 = not locked). */
    fun lockedForSeconds(): Int {
        val left = prefs.getLong(KEY_LOCK_UNTIL, 0L) - System.currentTimeMillis()
        return if (left > 0) ((left + 999) / 1000).toInt() else 0
    }

    fun logout() {
        prefs.edit().putBoolean(KEY_LOGGED_IN, false).apply()
    }

    /** Forgot username: recover it with the registered mobile number. */
    fun findUsernameByMobile(mobile: String): String? {
        val digits = mobile.filter { it.isDigit() }
        val stored = prefs.getString(KEY_MOBILE, "") ?: ""
        return if (digits.isNotBlank() && digits == stored) prefs.getString(KEY_USERNAME, null) else null
    }

    /** Forgot/reset password: mobile number on the account proves ownership. */
    fun resetPassword(username: String, mobile: String, newPassword: String): String? {
        if (newPassword.length < 6) return "Password must be at least 6 characters."
        val storedUser = prefs.getString(KEY_USERNAME, null) ?: return "No account found."
        if (!storedUser.equals(username.trim(), ignoreCase = true)) return "Username does not match our records."
        if (findUsernameByMobile(mobile) == null) return "Mobile number does not match our records."
        prefs.edit().putString(KEY_HASH, PasswordHasher.hash(newPassword)).putInt(KEY_FAILS, 0).remove(KEY_LOCK_UNTIL).apply()
        return null
    }

    fun updateProfile(profile: UserProfile): String? {
        validate(profile, password = null, checkPassword = false)?.let { return it }
        prefs.edit()
            .putString(KEY_FIRST, profile.firstName.trim())
            .putString(KEY_LAST, profile.lastName.trim())
            .putString(KEY_CITY, profile.city.trim())
            .putString(KEY_MOBILE, profile.mobile.filter { it.isDigit() })
            .putString(KEY_EDUCATION, profile.education.trim())
            .putString(KEY_AVATAR, profile.avatarPath)
            .apply()
        return null
    }

    fun setAvatarPath(path: String) {
        prefs.edit().putString(KEY_AVATAR, path).apply()
    }

    fun avatarFile(): File? = profile().avatarPath.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() }

    fun deleteAccount() {
        avatarFile()?.delete()
        prefs.edit().clear().apply()
    }

    private fun validate(profile: UserProfile, password: String?, checkPassword: Boolean = true): String? {
        if (profile.firstName.isBlank()) return "Please enter your first name."
        if (profile.lastName.isBlank()) return "Please enter your last name."
        if (profile.city.isBlank()) return "Please enter your city."
        val digits = profile.mobile.filter { it.isDigit() }
        if (digits.length < 10) return "Please enter a valid mobile number (at least 10 digits)."
        if (profile.education.isBlank()) return "Please select your education."
        if (profile.username.trim().length < 3) return "Username must be at least 3 characters."
        if (checkPassword && (password == null || password.length < 6)) return "Password must be at least 6 characters."
        return null
    }

    private companion object {
        const val KEY_FAILS = "login_failures"
        const val KEY_LOCK_UNTIL = "login_locked_until"
        const val MAX_FAILS = 5
        const val LOCK_BASE_MS = 30_000L
        const val LOCK_MAX_MS = 15 * 60_000L
        const val PREFS = "zeus_user_account"
        const val KEY_FIRST = "first_name"
        const val KEY_LAST = "last_name"
        const val KEY_CITY = "city"
        const val KEY_MOBILE = "mobile"
        const val KEY_EDUCATION = "education"
        const val KEY_USERNAME = "username"
        const val KEY_HASH = "password_hash"
        const val KEY_AVATAR = "avatar_path"
        const val KEY_LOGGED_IN = "logged_in"
    }
}

/** Largest avatar accepted (bytes); bigger picks are refused instead of filling storage. */
const val MAX_AVATAR_BYTES = 8L * 1024 * 1024

/**
 * Copy a picked image into app storage and return its stable path. Only real images up to
 * [MAX_AVATAR_BYTES] are kept; the copy goes to a temp file first so a bad pick never replaces the
 * current avatar.
 */
fun saveAvatarImage(context: Context, uri: android.net.Uri): String? {
    val dir = File(context.filesDir, "profile").apply { mkdirs() }
    val file = File(dir, "avatar.jpg")
    val tmp = File(dir, "avatar.tmp")
    val result = runCatching {
        var copied = 0L
        val input = context.contentResolver.openInputStream(uri) ?: error("Unreadable image")
        input.use { src ->
            tmp.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = src.read(buf)
                    if (n < 0) break
                    copied += n
                    if (copied > MAX_AVATAR_BYTES) error("Avatar too large")
                    out.write(buf, 0, n)
                }
            }
        }
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(tmp.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) error("Not an image")
        if (!tmp.renameTo(file)) error("Could not save avatar")
        file.absolutePath
    }
    if (result.isFailure && tmp.exists()) tmp.delete()
    return result.getOrNull()
}
