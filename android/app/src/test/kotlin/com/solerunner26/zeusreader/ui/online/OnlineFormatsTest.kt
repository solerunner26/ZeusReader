package com.solerunner26.zeusreader.ui.online

import com.solerunner26.zeusreader.sync.OnlineSearchResultDto
import com.solerunner26.zeusreader.sync.TransferJobDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineFormatsTest {
    private fun r(title: String, format: String, author: String = "Yuval Noah Harari") =
        OnlineSearchResultDto(source = "s", title = title, authors = listOf(author), format = format, download_url = "u", idempotency_key = "$title-$format-$author")

    @Test
    fun groupsEditionsOfTheSameBook() {
        val groups = groupBooks(listOf(r("Homo Deus", "pdf"), r("Homo Deus: A Brief History of Tomorrow", "epub", "Harari, Yuval Noah"), r("Sapiens", "epub")))
        assertEquals(2, groups.size)
        assertEquals(listOf("pdf", "epub"), groups.first().formats)
    }

    @Test
    fun picksAskedFormatWhenAvailable() {
        val pick = pickEdition(listOf(r("Homo Deus", "pdf"), r("Homo Deus", "epub")), FormatChoice.EPUB)!!
        assertEquals("epub", pick.edition.format)
        assertTrue(pick.exact)
    }

    @Test
    fun fallsBackToBestReadableFormat() {
        val pick = pickEdition(listOf(r("Homo Deus", "mobi"), r("Homo Deus", "pdf")), FormatChoice.EPUB)!!
        assertEquals("pdf", pick.edition.format)
        assertFalse(pick.exact)
        assertEquals("epub", pickEdition(listOf(r("A", "pdf"), r("A", "epub")), FormatChoice.ANY)!!.edition.format)
    }

    @Test
    fun neverPicksUnreadableFormats() {
        assertNull(pickEdition(listOf(r("Homo Deus", "mobi"), r("Homo Deus", "azw3")), FormatChoice.PDF))
    }

    @Test
    fun activeTransfersStayOnPageOthersGoToHistory() {
        fun job(state: String) = TransferJobDto(job_id = state, idempotency_key = state, source = "s", title = "t", format = "epub", state = state)
        assertTrue(isActiveTransfer(job("Queued")))
        assertTrue(isActiveTransfer(job("ReadyOnServer")))
        assertFalse(isActiveTransfer(job("Failed")))
        assertFalse(isActiveTransfer(job("Cancelled")))
    }
}
