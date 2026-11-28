package com.solerunner26.zeusreader.ui.reader

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.solerunner26.zeusreader.reader.pdf.PdfPageSize
import com.solerunner26.zeusreader.reader.pdf.PdfPageText
import com.solerunner26.zeusreader.reader.pdf.PdfTextChar
import com.solerunner26.zeusreader.ui.preview.PreviewTheme
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Drives the Zeus PDF viewer with a fake document: pages of "word" bars with matching letter boxes. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h760dp-xxhdpi")
class ZeusPdfViewerTest {
    @get:Rule
    val rule = createComposeRule()

    private val lines = listOf("Reading opens doors", "every single day", "and books change lives")

    /** Letters 0.022 wide from x=0.1, lines every 0.06 from y=0.1, each 0.035 tall. */
    private fun fakeText(): PdfPageText {
        val chars = ArrayList<PdfTextChar>()
        lines.forEachIndexed { ln, text ->
            text.forEachIndexed { i, ch ->
                val l = 0.1f + i * 0.022f
                val t = 0.1f + ln * 0.06f
                chars += PdfTextChar(ch.code, l, t, l + 0.022f, t + 0.035f, ln, 0)
            }
        }
        return PdfPageText(chars)
    }

    private val text = fakeText()

    private fun page(w: Int, h: Int): Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
        val c = Canvas(this)
        c.drawColor(android.graphics.Color.WHITE)
        val p = Paint().apply { color = android.graphics.Color.rgb(40, 40, 40) }
        text.chars.forEach { ch ->
            if (ch.code != ' '.code) c.drawRect(ch.left * w, ch.top * h, ch.right * w, ch.bottom * h, p)
        }
    }

    private val source = PdfViewerSource(
        renderPage = { _, w, h -> page(w, h) },
        renderRegion = { _, w, h, _, _, _, _ -> page(w, h) },
        pageText = { text },
        searchMarks = { emptyList() }
    )

    private var tapped: WordTap? = null
    private var action: Pair<SelectionAction, String>? = null
    private var turned: Boolean? = null
    private var lastZoom = 1f

    private fun show(layout: PdfLayout) {
        rule.setContent {
            PreviewTheme {
                ZeusPdfViewer(
                    pageCount = 4,
                    sizes = List(4) { PdfPageSize(600f, 800f) },
                    layout = layout,
                    currentPage = 0,
                    initialZoom = 1f,
                    jumps = MutableSharedFlow(),
                    marks = mapOf(0 to listOf(PdfMark("m", 0, 20, 35, MarkColor.GREEN))),
                    searchQuery = "",
                    colorFilter = null,
                    source = source,
                    onPageChanged = { _, z -> lastZoom = z },
                    onTurn = { turned = it },
                    onWordTap = { tapped = it },
                    onTapEmpty = {},
                    onSelectionAction = { a, _, t, _, _, _, _ -> action = a to t }
                )
            }
        }
        rule.waitForIdle()
    }

    /** Screen position of the middle of letter [i] on page 1 (page fills the width in Scroll layout). */
    private fun letterCenter(i: Int): Offset {
        val root = rule.onRoot().fetchSemanticsNode().size
        val w = root.width.toFloat()
        val h = w / 0.75f
        val c = text.chars[i]
        return Offset((c.left + c.right) / 2f * w, (c.top + c.bottom) / 2f * h)
    }

    @Test
    fun scrollLayoutRendersPagesWithHighlight() {
        show(PdfLayout.SCROLL)
        rule.onRoot().captureRoboImage("src/test/snapshots/sunset/pdf_viewer_scroll.png")
        assertTrue(rule.onAllNodesWithContentDescription("Page 1").fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun tapOnAWordReportsTheWord() {
        show(PdfLayout.SCROLL)
        rule.onNodeWithTag("zeus_pdf_viewer").performTouchInput { click(letterCenter(9)) }
        rule.mainClock.advanceTimeBy(600)
        rule.waitForIdle()
        assertEquals("opens", tapped?.word)
        assertEquals("Reading opens doors", lines[0])
    }

    @Test
    fun longPressSelectsAndToolbarHighlights() {
        show(PdfLayout.SCROLL)
        rule.onNodeWithTag("zeus_pdf_viewer").performTouchInput { longClick(letterCenter(2)) }
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("src/test/snapshots/sunset/pdf_viewer_selection.png")
        rule.onNodeWithTag("pdf_selection_toolbar").assertExists()
        rule.onNodeWithContentDescription("Highlight Yellow").performTouchInput { click() }
        rule.waitForIdle()
        assertEquals(SelectionAction.HIGHLIGHT, action?.first)
        assertEquals("Reading", action?.second)
    }

    @Test
    fun doubleTapZoomsIn() {
        show(PdfLayout.SCROLL)
        rule.onNodeWithTag("zeus_pdf_viewer").performTouchInput { doubleClick(letterCenter(30)) }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        assertEquals(2.5f, lastZoom, 0.01f)
        rule.onRoot().captureRoboImage("src/test/snapshots/sunset/pdf_viewer_zoomed.png")
    }

    @Test
    fun pagesLayoutSwipeTurns() {
        show(PdfLayout.PAGES)
        rule.onNodeWithTag("zeus_pdf_viewer").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertEquals(true, turned)
        rule.onRoot().captureRoboImage("src/test/snapshots/sunset/pdf_viewer_pages.png")
    }
}
