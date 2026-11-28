package com.solerunner26.zeusreader.reader.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfPageTextTest {
    /** Lays out [lines] left to right, 0.02 wide letters, one line per 0.05 of height. */
    private fun page(vararg lines: String, blockBreakAfter: Int = Int.MAX_VALUE): PdfPageText {
        val chars = ArrayList<PdfTextChar>()
        lines.forEachIndexed { ln, text ->
            text.forEachIndexed { i, ch ->
                val l = 0.1f + i * 0.02f
                val t = 0.1f + ln * 0.05f
                chars += PdfTextChar(ch.code, l, t, l + 0.02f, t + 0.03f, ln, if (ln > blockBreakAfter) 1 else 0)
            }
        }
        return PdfPageText(chars)
    }

    @Test
    fun findsLetterAndWordUnderFinger() {
        val p = page("Hello brave world")
        val i = p.charAt(0.1f + 7 * 0.02f + 0.01f, 0.115f)
        assertEquals('r'.code, p.chars[i].code)
        assertEquals("brave", p.textBetween(p.wordRange(i).first, p.wordRange(i).last))
        assertEquals(-1, p.charAt(0.9f, 0.9f))
    }

    @Test
    fun joinsLinesWithSpacesAndUndoesHyphenation() {
        val p = page("The quick", "brown fox", "inter-", "national")
        assertEquals("The quick brown fox internationa".length, p.textBetween(0, p.chars.size - 2).length)
        assertTrue(p.textBetween(0, p.chars.lastIndex).endsWith("international"))
    }

    @Test
    fun oneBoxPerSelectedLine() {
        val p = page("first line", "second line")
        val boxes = p.lineBoxes(3, 14)
        assertEquals(2, boxes.size)
        assertEquals(0.1f + 3 * 0.02f, boxes[0].left, 0.0001f)
    }

    @Test
    fun sentenceAroundALetter() {
        val p = page("One. Two is here. Three")
        assertEquals("Two is here.", p.sentenceAt(7))
    }
}
