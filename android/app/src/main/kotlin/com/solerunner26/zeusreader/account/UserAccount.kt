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
    val avatarPath: String = "",
    /** Birthdate as DDMMYY (used with the mobile number to reset the PIN). */
    val birthDdMmYy: String = ""
) {
    val displayName: String
        get() = listOf(firstName, lastName).filter { it.isNotBlank() }.joinToString(" ").ifBlank { username }
}

enum class AuthState { NEED_REGISTER, NEED_PIN_SETUP, LOCKED, READY }

/** Process-wide unlock state: the app asks for the PIN on every fresh start and after 5 minutes away. */
object AppLock {
    const val RELOCK_AFTER_MS = 5 * 60_000L
    val unlocked = androidx.compose.runtime.mutableStateOf(false)
    @Volatile var backgroundAtMs: Long = 0L

    @Volatile private var inReader = false

    fun readingStarted() { inReader = true }

    fun onBackground(now: Long = System.currentTimeMillis()) { if (!inReader) backgroundAtMs = now }
    fun onForeground(now: Long = System.currentTimeMillis()) {
        if (backgroundAtMs > 0 && now - backgroundAtMs > RELOCK_AFTER_MS) unlocked.value = false
        backgroundAtMs = 0L
        inReader = false
    }
}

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
        !hasPin() -> AuthState.NEED_PIN_SETUP
        !AppLock.unlocked.value -> AuthState.LOCKED
        else -> AuthState.READY
    }

    fun isRegistered(): Boolean = prefs.getString(KEY_USERNAME, null) != null || prefs.getString(KEY_FIRST, null) != null

    fun hasPin(): Boolean = !prefs.getString(KEY_PIN, null).isNullOrBlank()

    /**
     * New account: profile + birthdate + a 4-digit PIN typed twice. No username or password.
     * Returns an error message, or null on success (the app is then unlocked).
     */
    fun registerWithPin(profile: UserProfile, pin: String, confirmPin: String): String? {
        validate(profile, password = null, checkPassword = false, checkUsername = false)?.let { return it }
        birthdateError(profile.birthDdMmYy)?.let { return it }
        pinError(pin, confirmPin)?.let { return it }
        if (isRegistered()) return "An account already exists on this phone."
        prefs.edit()
            .putString(KEY_FIRST, profile.firstName.trim())
            .putString(KEY_LAST, profile.lastName.trim())
            .putString(KEY_CITY, profile.city.trim())
            .putString(KEY_MOBILE, profile.mobile.filter { it.isDigit() })
            .putString(KEY_EDUCATION, profile.education.trim())
            .putString(KEY_USERNAME, profile.firstName.trim().lowercase())
            .putString(KEY_BIRTH, profile.birthDdMmYy.filter { it.isDigit() })
            .putString(KEY_PIN, PasswordHasher.hash(pin))
            .putString(KEY_AVATAR, profile.avatarPath)
            .commit()
        AppLock.unlocked.value = true
        return null
    }

    /** Existing (password) accounts switch to a PIN after proving the registered mobile number. */
    fun setupPin(mobile: String, birthDdMmYy: String, pin: String, confirmPin: String): String? {
        if (findUsernameByMobile(mobile) == null) return "That mobile number doesn't match this account."
        birthdateError(birthDdMmYy)?.let { return it }
        pinError(pin, confirmPin)?.let { return it }
        prefs.edit()
            .putString(KEY_BIRTH, birthDdMmYy.filter { it.isDigit() })
            .putString(KEY_PIN, PasswordHasher.hash(pin))
            .remove(KEY_HASH)
            .putInt(KEY_FAILS, 0).remove(KEY_LOCK_UNTIL)
            .commit()
        AppLock.unlocked.value = true
        return null
    }

    /** Unlock with the PIN; wrong PINs count towards the same back-off lock as before. */
    fun unlock(pin: String): Boolean {
        if (lockedForSeconds() > 0) return false
        val stored = prefs.getString(KEY_PIN, "") ?: ""
        val ok = stored.isNotBlank() && PasswordHasher.verify(pin, stored, "")
        if (!ok) {
            registerFailure()
            return false
        }
        prefs.edit().putInt(KEY_FAILS, 0).remove(KEY_LOCK_UNTIL).apply()
        AppLock.unlocked.value = true
        return true
    }

    /** Forgot PIN: registered mobile number + birthdate (DDMMYY) prove ownership. */
    fun resetPin(mobile: String, birthDdMmYy: String, newPin: String, confirmPin: String): String? {
        if (findUsernameByMobile(mobile) == null) return "Mobile number does not match our records."
        val stored = prefs.getString(KEY_BIRTH, "") ?: ""
        if (stored.isBlank() || stored != birthDdMmYy.filter { it.isDigit() }) return "Birthdate does not match our records."
        pinError(newPin, confirmPin)?.let { return it }
        prefs.edit().putString(KEY_PIN, PasswordHasher.hash(newPin)).putInt(KEY_FAILS, 0).remove(KEY_LOCK_UNTIL).commit()
        AppLock.unlocked.value = true
        return null
    }

    fun lockNow() {
        AppLock.unlocked.value = false
    }

    private fun registerFailure() {
        val fails = prefs.getInt(KEY_FAILS, 0) + 1
        val edit = prefs.edit().putInt(KEY_FAILS, fails)
        if (fails >= MAX_FAILS) {
            val lockMs = (LOCK_BASE_MS shl (fails - MAX_FAILS).coerceAtMost(5)).coerceAtMost(LOCK_MAX_MS)
            edit.putLong(KEY_LOCK_UNTIL, System.currentTimeMillis() + lockMs)
        }
        edit.apply()
    }

    fun profile(): UserProfile = UserProfile(
        firstName = prefs.getString(KEY_FIRST, "") ?: "",
        lastName = prefs.getString(KEY_LAST, "") ?: "",
        city = prefs.getString(KEY_CITY, "") ?: "",
        mobile = prefs.getString(KEY_MOBILE, "") ?: "",
        education = prefs.getString(KEY_EDUCATION, "") ?: "",
        username = prefs.getString(KEY_USERNAME, "") ?: "",
        avatarPath = prefs.getString(KEY_AVATAR, "") ?: "",
        birthDdMmYy = prefs.getString(KEY_BIRTH, "") ?: ""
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
        AppLock.unlocked.value = false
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
        if (profile.birthDdMmYy.isNotBlank() && birthdateError(profile.birthDdMmYy) == null) {
            prefs.edit().putString(KEY_BIRTH, profile.birthDdMmYy.filter { it.isDigit() }).apply()
        }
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

    private fun validate(profile: UserProfile, password: String?, checkPassword: Boolean = true, checkUsername: Boolean = true): String? {
        if (profile.firstName.isBlank()) return "Please enter your first name."
        if (profile.lastName.isBlank()) return "Please enter your last name."
        if (profile.city.isBlank()) return "Please enter your city."
        val digits = profile.mobile.filter { it.isDigit() }
        if (digits.length < 10) return "Please enter a valid mobile number (at least 10 digits)."
        if (profile.education.isBlank()) return "Please select your education."
        if (checkUsername && profile.username.trim().length < 3) return "Username must be at least 3 characters."
        if (checkPassword && (password == null || password.length < 6)) return "Password must be at least 6 characters."
        return null
    }

    companion object {
        const val PIN_LENGTH = 4

        /** DDMMYY that is a real calendar date (e.g. 310899 is fine, 310299 is not). */
        fun birthdateError(raw: String): String? {
            val d = raw.filter { it.isDigit() }
            if (d.length != 6) return "Enter your birthdate as DDMMYY, e.g. 050895 for 5 August 1995."
            val day = d.substring(0, 2).toInt()
            val month = d.substring(2, 4).toInt()
            val yy = d.substring(4, 6).toInt()
            val year = if (yy <= java.time.LocalDate.now().year % 100) 2000 + yy else 1900 + yy
            return runCatching { java.time.LocalDate.of(year, month, day); null }.getOrElse { "That birthdate isn't a real date. Use DDMMYY." }
        }

        fun pinError(pin: String, confirm: String): String? = when {
            pin.length != PIN_LENGTH || !pin.all { it.isDigit() } -> "PIN must be exactly $PIN_LENGTH digits."
            pin != confirm -> "The two PINs don't match. Please type the same PIN twice."
            pin.toSet().size == 1 || pin in setOf("1234", "4321", "0123") -> "That PIN is too easy to guess. Try another."
            else -> null
        }

        private const val KEY_PIN = "pin_hash"
        private const val KEY_BIRTH = "birth_ddmmyy"
        private const val KEY_FAILS = "login_failures"
        private const val KEY_LOCK_UNTIL = "login_locked_until"
        private const val MAX_FAILS = 5
        private const val LOCK_BASE_MS = 30_000L
        private const val LOCK_MAX_MS = 15 * 60_000L
        private const val PREFS = "zeus_user_account"
        private const val KEY_FIRST = "first_name"
        private const val KEY_LAST = "last_name"
        private const val KEY_CITY = "city"
        private const val KEY_MOBILE = "mobile"
        private const val KEY_EDUCATION = "education"
        private const val KEY_USERNAME = "username"
        private const val KEY_HASH = "password_hash"
        private const val KEY_AVATAR = "avatar_path"
        private const val KEY_LOGGED_IN = "logged_in"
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
