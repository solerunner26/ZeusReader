package com.solerunner26.zeusreader.ml

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.mlkit.common.sdkinternal.MlKitContext
import com.solerunner26.zeusreader.ZeusReaderApplication
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The reader runs in its own ":reader" process, where ML Kit's start-up content provider never runs.
 * The application must start ML Kit itself, or every translation from the reader fails.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = ZeusReaderApplication::class)
class MlKitProcessInitTest {
    @Test
    fun applicationStartsMlKitInEveryProcess() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        assertTrue(app is ZeusReaderApplication)
        assertNotNull(MlKitContext.getInstance())
    }
}
