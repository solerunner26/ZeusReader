package com.solerunner26.zeusreader.ui.online

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ServerConfigStoreTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val url = "https://zeusreader-relay.jaldip-sac.workers.dev"

    @Test
    fun publicTokenIsKeptAcrossRestarts() {
        ServerConfigStore(ctx).save(url, ServerConfigStore.PUBLIC_TOKEN)
        val again = ServerConfigStore(ctx).load()
        assertEquals(url, again.url)
        assertEquals(ServerConfigStore.PUBLIC_TOKEN, again.token)
        assertTrue(again.usesPublicToken)
    }

    @Test
    fun qrJsonIsSavedAndSurvivesLosingTheMainCopy() {
        val store = ServerConfigStore(ctx)
        store.applyPairingJson("""{"url":"$url/","token":"secret-123"}""")
        ctx.getSharedPreferences(ServerConfigStore.PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        val restored = ServerConfigStore(ctx).load()
        assertEquals(url, restored.url)
        assertEquals("secret-123", restored.token)
    }

    @Test
    fun halfTypedEditNeverWipesAWorkingConnection() {
        val store = ServerConfigStore(ctx)
        store.save(url, "secret-123")
        store.save(url, "")
        assertEquals("secret-123", ServerConfigStore(ctx).load().token)
    }
}
