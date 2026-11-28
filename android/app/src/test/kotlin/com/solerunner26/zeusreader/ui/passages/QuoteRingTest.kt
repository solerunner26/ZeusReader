package com.solerunner26.zeusreader.ui.passages

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.solerunner26.zeusreader.ui.preview.PreviewTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-xxhdpi")
class QuoteRingTest {
    @get:Rule
    val rule = createComposeRule()

    private val quotes = listOf(
        "So many books, so little time." to "Frank Zappa",
        "A reader lives a thousand lives before he dies." to "George R.R. Martin",
        "Reading is to the mind what exercise is to the body." to "Joseph Addison",
        "Once you learn to read, you will be forever free." to "Frederick Douglass",
        "Books are a uniquely portable magic." to "Stephen King"
    ).mapIndexed { i, (q, a) -> RingQuote("q$i", QuoteShare(q, "Book $i", a, "en")) }

    @Test
    fun ringMathWrapsEndlessly() {
        assertEquals(45f, ringStep(5))
        assertEquals(30f, ringStep(12))
        assertEquals(0, frontIndex(0f, 5))
        assertEquals(1, frontIndex(-45f, 5))
        assertEquals(0, frontIndex(-225f, 5)) // slot 5 repeats card 0
        assertEquals(0, frontIndex(-3600f, 5)) // ten full turns later
        assertEquals(-45f, rotationFor(1, 0f, 5))
        assertEquals(45f - 45f, rotationFor(0, 45f, 5)) // shortest way back
    }

    @Test
    fun swipeSpinsTapOpensAndShares() {
        var shared: String? = null
        rule.setContent {
            PreviewTheme {
                var focused by remember { mutableStateOf<RingQuote?>(null) }
                Box(Modifier.fillMaxSize()) {
                    QuoteRing(quotes, onShare = { shared = it.id }, onOpen = { focused = it })
                    QuoteFocusOverlay(focused, { focused = null }, { shared = it.id }, {})
                }
            }
        }
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("src/test/snapshots/sunset/quote_ring.png")
        rule.onNodeWithTag("quote_ring").performTouchInput { swipeLeft() }
        rule.mainClock.advanceTimeBy(3_000)
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("src/test/snapshots/sunset/quote_ring_spun.png")
        rule.onAllNodesWithContentDescription("Open quote")[0].performClick()
        rule.mainClock.advanceTimeBy(800)
        rule.waitForIdle()
        rule.onNodeWithTag("quote_focus").assertIsDisplayed()
        rule.onRoot().captureRoboImage("src/test/snapshots/sunset/quote_focus.png")
        rule.onNodeWithText("Share").performClick()
        assertNotEquals(null, shared)
    }
}
