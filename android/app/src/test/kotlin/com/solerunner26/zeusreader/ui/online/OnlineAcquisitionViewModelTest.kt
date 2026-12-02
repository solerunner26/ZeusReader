package com.solerunner26.zeusreader.ui.online

import org.junit.Assert.assertEquals
import org.junit.Test

class OnlineAcquisitionViewModelTest {

    @Test
    fun `splits title by author`() {
        assertEquals(
            "Dune" to "Frank Herbert",
            OnlineAcquisitionViewModel.splitTitleAuthor("Dune by Frank Herbert")
        )
        assertEquals(
            "The Hobbit" to "J.R.R. Tolkien",
            OnlineAcquisitionViewModel.splitTitleAuthor("The Hobbit BY J.R.R. Tolkien")
        )
    }

    @Test
    fun `plain title stays title only`() {
        assertEquals("Dune" to "", OnlineAcquisitionViewModel.splitTitleAuthor("Dune"))
        assertEquals("  " to "", OnlineAcquisitionViewModel.splitTitleAuthor("  ").let { it.first.trim() to it.second })
    }
}
