package com.solerunner26.zeusreader.ui.reader

import androidx.compose.ui.unit.IntOffset
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.solerunner26.zeusreader.reader.pdf.MuPdfDocumentSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class WordTapTest {
    @Test
    fun parsesWebViewResultIntoWordTap() {
        val raw = "\"{\\\"w\\\":\\\"serendipity\\\",\\\"s\\\":\\\"It was pure serendipity.\\\",\\\"l\\\":10.4,\\\"t\\\":20,\\\"r\\\":80,\\\"b\\\":44}\""
        val tap = EpubWordPicker.parse(raw, IntOffset(5, 7))!!
        assertEquals("serendipity", tap.word)
        assertEquals("It was pure serendipity.", tap.sentence)
        assertEquals(15, tap.anchor.left)
        assertEquals(27, tap.anchor.top)
        assertEquals(51, tap.anchor.bottom)
    }

    @Test
    fun blankOrNullResultGivesNoBubble() {
        assertNull(EpubWordPicker.parse("null"))
        assertNull(EpubWordPicker.parse(null))
        assertNull(EpubWordPicker.parse("\"{\\\"w\\\":\\\"\\\"}\""))
    }

    @Test
    fun scriptCarriesTapPoint() {
        assertTrue(EpubWordPicker.script(120f, 300f).contains("(120.0, 300.0)"))
    }

    @Test
    fun sentenceAroundFindsTheTappedSentence() {
        val text = "First one. The quick fox jumps! Last part? Done"
        assertEquals("The quick fox jumps!", MuPdfDocumentSession.sentenceAround(text, text.indexOf("quick")))
        assertEquals("Done", MuPdfDocumentSession.sentenceAround(text, text.length - 1))
        assertEquals("यह पहला वाक्य है।", MuPdfDocumentSession.sentenceAround("यह पहला वाक्य है। दूसरा", 3))
    }
}
