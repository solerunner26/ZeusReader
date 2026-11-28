package com.solerunner26.zeusreader.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.solerunner26.zeusreader.ui.preview.PreviewTheme
import com.solerunner26.zeusreader.ui.theme.ZeusSpacing
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import androidx.test.ext.junit.runners.AndroidJUnit4

/** Renders the paper fold half-way through a "next page" turn (old page = solid card with text stripes). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h700dp-xxhdpi")
class PageTurnSnapshotTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun foldHalfway() {
        val old = android.graphics.Bitmap.createBitmap(390, 700, android.graphics.Bitmap.Config.ARGB_8888).apply {
            val c = android.graphics.Canvas(this)
            c.drawColor(android.graphics.Color.rgb(250, 246, 236))
            val p = android.graphics.Paint().apply { color = android.graphics.Color.rgb(60, 60, 60) }
            for (i in 0 until 24) c.drawRect(30f, 40f + i * 26f, 360f - (i % 3) * 40f, 50f + i * 26f, p)
        }.asImageBitmap()
        val state = PageTurnState()
        rule.setContent {
            PreviewTheme {
                LaunchedEffect(Unit) { state.freezeAt(old, isForward = true, at = 0.38f) }
                Box(Modifier.fillMaxSize().background(Color.White)) {
                    Text("Next page", modifier = Modifier.padding(ZeusSpacing.xl))
                    PageTurnOverlay(state)
                }
            }
        }
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("src/test/snapshots/sunset/page_turn_halfway.png")
    }
}
