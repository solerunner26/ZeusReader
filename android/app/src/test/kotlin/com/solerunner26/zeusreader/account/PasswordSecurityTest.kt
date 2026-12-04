package com.solerunner26.zeusreader.account

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class PasswordSecurityTest {
    private lateinit var ctx: Context

    @Before
    fun setup() {
        ctx = ApplicationProvider.getApplicationContext()
        ctx.getSharedPreferences("zeus_user_account", Context.MODE_PRIVATE).edit().clear().commit()
        AppLock.unlocked.value = false
    }

    private val profile = UserProfile("Riya", "Shah", "Ahmedabad", "9876543210", "Graduate", birthDdMmYy = "050895")

    @Test
    fun hashesAreSaltedSlowAndNeverPlaintext() {
        val a = PasswordHasher.hash("2580")
        val b = PasswordHasher.hash("2580")
        assertTrue(a.startsWith("pbkdf2_sha256$120000$"))
        assertNotEquals("same PIN, different salt → different hash", a, b)
        assertFalse(a.contains("2580"))
        assertTrue(PasswordHasher.verify("2580", a, ""))
        assertFalse(PasswordHasher.verify("2581", a, ""))
    }

    @Test
    fun registeringNeedsMatchingPinsAndARealBirthdate() {
        val store = UserAccountStore(ctx)
        assertNotNull(store.registerWithPin(profile, "2580", "2581"))
        assertNotNull(store.registerWithPin(profile.copy(birthDdMmYy = "310295"), "2580", "2580"))
        assertNotNull(store.registerWithPin(profile, "1111", "1111"))
        assertEquals(null, store.registerWithPin(profile, "2580", "2580"))
        assertEquals(AuthState.READY, store.authState())
        val stored = ctx.getSharedPreferences("zeus_user_account", Context.MODE_PRIVATE).all.values.map { it.toString() }
        assertFalse(stored.any { it == "2580" })
    }

    @Test
    fun appStartsLockedAndUnlocksWithThePin() {
        val store = UserAccountStore(ctx)
        store.registerWithPin(profile, "2580", "2580")
        store.lockNow()
        assertEquals(AuthState.LOCKED, store.authState())
        assertFalse(store.unlock("0000"))
        assertTrue(store.unlock("2580"))
        assertEquals(AuthState.READY, store.authState())
    }

    @Test
    fun wrongPinsBackOffAndResetNeedsMobileAndBirthdate() {
        val store = UserAccountStore(ctx)
        store.registerWithPin(profile, "2580", "2580")
        store.lockNow()
        repeat(5) { assertFalse(store.unlock("000$it")) }
        assertTrue(store.lockedForSeconds() in 1..30)
        assertFalse("locked even with the right PIN", store.unlock("2580"))
        assertNotNull(store.resetPin("9876543210", "010101", "3691", "3691"))
        assertNotNull(store.resetPin("1111111111", "050895", "3691", "3691"))
        assertEquals(null, store.resetPin("98765 43210", "050895", "3691", "3691"))
        assertEquals(0, store.lockedForSeconds())
        store.lockNow()
        assertTrue(store.unlock("3691"))
    }

    @Test
    fun oldPasswordAccountsMoveToAPin() {
        ctx.getSharedPreferences("zeus_user_account", Context.MODE_PRIVATE).edit()
            .putString("username", "riya").putString("first_name", "Riya").putString("mobile", "9876543210")
            .putString("password_hash", PasswordHasher.legacySha256("riya", "secret123")).commit()
        val store = UserAccountStore(ctx)
        assertEquals(AuthState.NEED_PIN_SETUP, store.authState())
        assertNotNull(store.setupPin("0000000000", "050895", "2580", "2580"))
        assertEquals(null, store.setupPin("9876543210", "050895", "2580", "2580"))
        assertEquals(AuthState.READY, store.authState())
    }

    @Test
    fun birthdateRules() {
        assertEquals(null, UserAccountStore.birthdateError("290200"))
        assertNotNull(UserAccountStore.birthdateError("290201"))
        assertNotNull(UserAccountStore.birthdateError("1234"))
    }
}
