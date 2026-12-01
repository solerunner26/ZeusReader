package com.solerunner26.zeusreader.ui.guidance

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.solerunner26.zeusreader.reader.prefs.ReaderThemeMode
import com.solerunner26.zeusreader.ui.home.OnboardingScreen
import com.solerunner26.zeusreader.ui.passages.QuoteFocusOverlay
import com.solerunner26.zeusreader.ui.passages.QuoteShare
import com.solerunner26.zeusreader.ui.passages.RingQuote
import com.solerunner26.zeusreader.ui.preview.PreviewTheme
import com.solerunner26.zeusreader.ui.reader.PdfLayout
import com.solerunner26.zeusreader.ui.reader.TextChapter
import com.solerunner26.zeusreader.ui.reader.TextLook
import com.solerunner26.zeusreader.ui.reader.TextPos
import com.solerunner26.zeusreader.ui.reader.ZeusTextViewer
import com.solerunner26.zeusreader.ui.theme.ReaderInk
import com.solerunner26.zeusreader.ui.theme.contrastRatio
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Checks the fixes made from the Modern Web Guidance audit (accessibility, contrast, dismiss, motion, measure). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w390dp-h800dp-xxhdpi")
class DesignGuidanceTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun secondaryReaderTextMeetsContrastOnEveryTheme() {
        ReaderThemeMode.entries.forEach { t ->
            val fg = t.textColor.copy(alpha = ReaderInk.SECONDARY).compositeOver(t.backgroundColor)
            val ratio = contrastRatio(fg, t.backgroundColor)
            assertTrue("${t.label}: $ratio", ratio >= 4.5)
        }
    }

    @Test
    fun backGesturePutsTheQuoteCardBack() {
        var open by mutableStateOf<RingQuote?>(RingQuote("q", QuoteShare("Books change lives.", "A Book", "An Author", "en")))
        rule.setContent { PreviewTheme { Box(Modifier.fillMaxSize()) { QuoteFocusOverlay(open, { open = null }, {}, {}) } } }
        rule.waitForIdle()
        rule.onNodeWithTag("quote_focus").assertExists()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        assertEquals(null, open)
    }

    @Test
    fun backGestureClearsATextSelection() {
        val ch = TextChapter(0, "C", listOf("Heading", "Reading opens doors to every single day."))
        var backReachedScreen = false
        rule.setContent {
            PreviewTheme {
                androidx.activity.compose.BackHandler { backReachedScreen = true }
                ZeusTextViewer(
                    chapterCount = 1, chapters = mapOf(0 to ch), requestChapter = {}, layout = PdfLayout.SCROLL, start = TextPos(0, 0),
                    look = TextLook(TextStyle(fontSize = 18.sp, lineHeight = 27.sp), Color.Black, Color.White, 60f),
                    fontScale = 1f, onFontScale = {}, marks = emptyList(), searchQuery = "", jumps = MutableSharedFlow(),
                    onPosition = {}, onTurn = { _, t -> t() }, onWordTap = {}, onTapEmpty = {}, onSelectionAction = { _, _, _, _, _, _, _, _ -> }
                )
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("Reading opens doors to every single day.").performTouchInput { longClick(androidx.compose.ui.geometry.Offset(40f, centerY)) }
        rule.waitForIdle()
        rule.onNodeWithTag("text_selection_toolbar").assertExists()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        rule.onNodeWithTag("text_selection_toolbar").assertDoesNotExist()
        assertFalse("first Back only clears the selection", backReachedScreen)
    }

    @Test
    fun onboardingStopsAutoAdvancingOnceTouched() {
        rule.setContent { PreviewTheme { OnboardingScreen(onFinish = {}) } }
        rule.waitForIdle()
        val first = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)).fetchSemanticsNodes().map { it.config[SemanticsProperties.Text].joinToString() }
        rule.onRoot().performTouchInput { click(center) }
        rule.mainClock.advanceTimeBy(30_000)
        rule.waitForIdle()
        val after = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)).fetchSemanticsNodes().map { it.config[SemanticsProperties.Text].joinToString() }
        assertEquals("slide must not change by itself after a touch", first.firstOrNull { it.length > 12 }, after.firstOrNull { it.length > 12 })
    }
}

/** On a wide (tablet) screen, reflowed lines stay at a comfortable measure. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w1000dp-h800dp-mdpi")
class ReadingMeasureTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun paragraphsAreCappedNear640dp() {
        val long = "Reading opens doors. ".repeat(40)
        rule.setContent {
            PreviewTheme {
                ZeusTextViewer(
                    chapterCount = 1, chapters = mapOf(0 to TextChapter(0, "C", listOf(long, long))), requestChapter = {}, layout = PdfLayout.SCROLL,
                    start = TextPos(0, 0), look = TextLook(TextStyle(fontSize = 18.sp, lineHeight = 27.sp), Color.Black, Color.White, 24f),
                    fontScale = 1f, onFontScale = {}, marks = emptyList(), searchQuery = "", jumps = MutableSharedFlow(),
                    onPosition = {}, onTurn = { _, t -> t() }, onWordTap = {}, onTapEmpty = {}, onSelectionAction = { _, _, _, _, _, _, _, _ -> }
                )
            }
        }
        rule.waitForIdle()
        val widest = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)).fetchSemanticsNodes().maxOf { it.size.width }
        assertTrue("widest paragraph $widest px should be ≤ 640dp (mdpi)", widest <= 641)
    }
}
