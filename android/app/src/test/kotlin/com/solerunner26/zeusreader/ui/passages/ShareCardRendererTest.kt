package com.solerunner26.zeusreader.ui.passages

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.solerunner26.zeusreader.ui.theme.CardAccent
import com.solerunner26.zeusreader.ui.theme.contrastRatio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ShareCardRendererTest {

    @Test
    fun `renders exact pixel dimensions across all designs sizes formats and scripts`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val samples = mapOf(
            "en" to "We are what we repeatedly do. Excellence, then, is not an act, but a habit.",
            "hi" to "ज्ञान ही शक्ति है और अभ्यास से ही कौशल निखरता है।",
            "gu" to "જ્ઞાન એ જ સાચી શક્તિ છે અને નિરંતર અભ્યાસથી સિદ્ધિ મળે છે."
        )
        for ((lang, text) in samples) {
            for (style in ArtStyle.entries) {
                for (size in CardSize.entries) {
                    val bmp = renderArtCard(context, QuoteShare(text, "Nicomachean Ethics", "Aristotle", lang), style, size)
                    assertEquals(size.widthPx, bmp.width)
                    assertEquals(size.heightPx, bmp.height)
                    for (format in CardFormat.entries) {
                        assertTrue("Empty bytes for $style $size $format", encodeCardBytes(bmp, format).isNotEmpty())
                    }
                }
            }
        }
    }

    @Test
    fun `every design keeps quote text at 7 to 1 contrast or better`() {
        for (style in ArtStyle.entries) for (accent in CardAccent.entries) {
            val ink = style.ink(accent)
            val ratio = contrastRatio(Color(ink.text), Color(ink.paper))
            assertTrue("$style/$accent contrast $ratio", ratio >= 7.0)
        }
    }

    @Test
    fun `wrapping quote marks are removed so designs never double them`() {
        assertEquals("To be or not to be", cleanQuoteText("  “To be  or not\nto be”  "))
    }
}
