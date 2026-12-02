package com.solerunner26.zeusreader.ui.reader

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.solerunner26.zeusreader.ui.preview.PreviewTheme
import com.solerunner26.zeusreader.ui.theme.ZeusType
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h760dp-xxhdpi")
class ZeusTextViewerTest {
    @get:Rule
    val rule = createComposeRule()

    private val gu = TextChapter(
        0, "પ્રકરણ ૧",
        listOf(
            "પ્રકરણ ૧",
            "સાંજે હું તેના રૂમ પર આવ્યો ત્યારે અમે તે બપોરના પ્રકરણ વિશે વાત કરી નહીં. તેણે કપડાં બદલી કાઢ્યાં હતાં અને બ્લેક ટ્રેક પેન્ટ્સ અને મોટી સાઇઝનું ફુલ સ્લીવ બ્લેક ટી-શર્ટ પહેર્યું હતું.",
            "મેં ટાઇટલ વાંચ્યું, 'નિર્દોષ-નિકોટીન ફ્રી સિગારેટ.' તેણે કહ્યું, 'અહીં ક્યા લપોડશંખને તે જોઈએ છે? મને તો સિગારેટ પીવાની ઈચ્છા થઈ છે.'"
        )
    )
    private val en = TextChapter(0, "Chapter 1", listOf("Chapter 1", "Reading opens doors to every single day of your life.", "Books change lives."))

    private var tapped: WordTap? = null
    private var action: Pair<SelectionAction, String>? = null
    private var turned = 0

    private fun show(ch: TextChapter, layout: PdfLayout, size: Float = 18f) {
        rule.setContent {
            PreviewTheme {
                ZeusTextViewer(
                    chapterCount = 1,
                    chapters = mapOf(0 to ch),
                    requestChapter = {},
                    layout = layout,
                    start = TextPos(0, 0),
                    look = TextLook(ZeusType.readingFor(if (ch === gu) "gu" else "en", TextStyle(fontSize = size.sp, lineHeight = (size * 1.5f).sp)), Color(0xFF1C1C19), Color(0xFFFAF8F3), 60f),
                    fontScale = 1f,
                    onFontScale = {},
                    marks = listOf(TextMark("m", 0, 2, 0, 7, MarkColor.GREEN)),
                    searchQuery = "",
                    jumps = MutableSharedFlow(),
                    onPosition = {},
                    onTurn = { _, doTurn -> if (doTurn()) turned++ },
                    onWordTap = { tapped = it },
                    onTapEmpty = {},
                    onSelectionAction = { a, _, _, t, _, _, _, _ -> action = a to t }
                )
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun gujaratiWrapsAtLargeSizeWithoutSideScroll() {
        show(gu, PdfLayout.SCROLL, size = 26f)
        rule.onRoot().captureRoboImage("src/test/snapshots/sunset/text_viewer_gujarati.png")
    }

    @Test
    fun tapWordAndLongPressHighlight() {
        show(en, PdfLayout.SCROLL)
        // Second paragraph starts below the heading; tap near its first word.
        rule.onNodeWithTag("zeus_text_viewer").performTouchInput { click(Offset(120f, 230f)) }
        rule.mainClock.advanceTimeBy(600)
        rule.waitForIdle()
        assertNotNull("tap should find a word", tapped)
        rule.onNodeWithTag("zeus_text_viewer").performTouchInput { longClick(Offset(120f, 230f)) }
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("src/test/snapshots/sunset/text_viewer_selection.png")
        rule.onNodeWithContentDescription("Highlight Yellow").performTouchInput { click() }
        rule.waitForIdle()
        assertEquals(SelectionAction.HIGHLIGHT, action?.first)
        assertTrue(action!!.second.isNotBlank())
    }

    @Test
    fun scrollJumpWaitsForChapterToLoad() {
        var chapters by mutableStateOf<Map<Int, TextChapter>>(emptyMap())
        val jumps = MutableSharedFlow<TextPos>(extraBufferCapacity = 1)
        val positions = mutableListOf<TextPos>()
        val chapter = TextChapter(
            1,
            "Chapter 2",
            listOf("Chapter 2") + List(12) { "Delayed paragraph $it with enough text to be laid out." }
        )
        rule.setContent {
            PreviewTheme {
                ZeusTextViewer(
                    chapterCount = 2,
                    chapters = chapters,
                    requestChapter = {},
                    layout = PdfLayout.SCROLL,
                    start = TextPos(0, 0),
                    look = TextLook(ZeusType.readingFor("en", TextStyle(fontSize = 18f.sp, lineHeight = 27f.sp)), Color(0xFF1C1C19), Color(0xFFFAF8F3), 60f),
                    fontScale = 1f,
                    onFontScale = {},
                    marks = emptyList(),
                    searchQuery = "",
                    jumps = jumps,
                    onPosition = { positions += it },
                    onTurn = { _, doTurn -> doTurn() },
                    onWordTap = {},
                    onTapEmpty = {},
                    onSelectionAction = { _, _, _, _, _, _, _, _ -> }
                )
            }
        }
        rule.waitForIdle()
        chapters = mapOf(1 to chapter)
        rule.waitForIdle()
        assertTrue(jumps.tryEmit(TextPos(1, 4)))
        rule.waitForIdle()
        assertTrue("jump should land in loaded chapter", positions.any { it.chapter == 1 })
    }

    @Test
    fun pagesLayoutTurnsWithSwipe() {
        val long = TextChapter(0, "Long", listOf("Long") + List(40) { "Paragraph $it of a long chapter that needs several pages to read comfortably on a phone." })
        show(long, PdfLayout.PAGES)
        rule.onRoot().captureRoboImage("src/test/snapshots/sunset/text_viewer_pages.png")
        rule.onNodeWithTag("zeus_text_viewer").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertEquals(1, turned)
    }
}
