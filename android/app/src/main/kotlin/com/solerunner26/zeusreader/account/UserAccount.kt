package com.solerunner26.zeusreader.account

import android.content.Context
import java.io.File
import java.security.MessageDigest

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
 * deletion. Passwords are stored only as salted SHA-256 hashes.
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
            .putString(KEY_HASH, hash(profile.username.trim(), password))
            .putString(KEY_AVATAR, profile.avatarPath)
            .putBoolean(KEY_LOGGED_IN, true)
            .apply()
        return null
    }

    fun login(username: String, password: String): Boolean {
        val storedUser = prefs.getString(KEY_USERNAME, null) ?: return false
        if (!storedUser.equals(username.trim(), ignoreCase = true)) return false
        val ok = prefs.getString(KEY_HASH, "") == hash(storedUser, password)
        if (ok) prefs.edit().putBoolean(KEY_LOGGED_IN, true).apply()
        return ok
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
        prefs.edit().putString(KEY_HASH, hash(storedUser, newPassword)).apply()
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

    private fun hash(username: String, password: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val bytes = digest.digest(("zeus:" + username.lowercase() + ":" + password).toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private companion object {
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

/** Copy a picked image into app storage and return its stable path. */
fun saveAvatarImage(context: Context, uri: android.net.Uri): String? = runCatching {
    val dir = File(context.filesDir, "profile").apply { mkdirs() }
    val file = File(dir, "avatar.jpg")
    context.contentResolver.openInputStream(uri)?.use { input ->
        file.outputStream().use { out -> input.copyTo(out) }
    } ?: return null
    file.absolutePath
}.getOrNull()
