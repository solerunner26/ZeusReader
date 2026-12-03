package com.solerunner26.zeusreader.account

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
    }

    private val profile = UserProfile("Riya", "Shah", "Ahmedabad", "9876543210", "Graduate", "riya")

    @Test
    fun hashesAreSaltedSlowAndNeverPlaintext() {
        val a = PasswordHasher.hash("secret123")
        val b = PasswordHasher.hash("secret123")
        assertTrue(a.startsWith("pbkdf2_sha256$120000$"))
        assertNotEquals("same password, different salt → different hash", a, b)
        assertFalse(a.contains("secret123"))
        assertTrue(PasswordHasher.verify("secret123", a, "riya"))
        assertFalse(PasswordHasher.verify("secret124", a, "riya"))
    }

    @Test
    fun registerStoresOnlyTheNewHash() {
        val store = UserAccountStore(ctx)
        assertEquals(null, store.register(profile, "secret123"))
        val stored = ctx.getSharedPreferences("zeus_user_account", Context.MODE_PRIVATE).all.values.map { it.toString() }
        assertFalse(stored.any { it.contains("secret123") })
        assertTrue(stored.any { it.startsWith("pbkdf2_sha256$") })
    }

    @Test
    fun legacyHashStillLogsInAndIsUpgraded() {
        val prefs = ctx.getSharedPreferences("zeus_user_account", Context.MODE_PRIVATE)
        prefs.edit().putString("username", "riya").putString("password_hash", PasswordHasher.legacySha256("riya", "secret123")).commit()
        val store = UserAccountStore(ctx)
        assertTrue(store.login("riya", "secret123"))
        assertTrue(prefs.getString("password_hash", "")!!.startsWith("pbkdf2_sha256$"))
        store.logout()
        assertTrue(store.login("Riya", "secret123"))
    }

    @Test
    fun repeatedWrongPasswordsLockLogin() {
        val store = UserAccountStore(ctx)
        store.register(profile, "secret123")
        store.logout()
        repeat(5) { assertFalse(store.login("riya", "nope$it")) }
        assertTrue(store.lockedForSeconds() in 1..30)
        assertFalse("locked even with the right password", store.login("riya", "secret123"))
        assertEquals(null, store.resetPassword("riya", "9876543210", "newpass1"))
        assertEquals(0, store.lockedForSeconds())
        assertTrue(store.login("riya", "newpass1"))
    }
}
