package com.solerunner26.zeusreader.data.importer

import org.junit.Assert.assertEquals
import org.junit.Test

class CleanTitleTest {

    @Test
    fun `ocean style download titles are cleaned`() {
        assertEquals("Dune", BookCoverAndMetadataExtractor.cleanDisplayTitle("[PDF] [EPUB] Dune Download"))
    }

    @Test
    fun `filename style titles are cleaned`() {
        assertEquals("Dune", BookCoverAndMetadataExtractor.cleanDisplayTitle("Dune_1_-_Frank_Herbert.epub"))
        assertEquals("The Hobbit", BookCoverAndMetadataExtractor.cleanDisplayTitle("the-hobbit.pdf"))
    }

    @Test
    fun `normal titles survive`() {
        assertEquals("Atomic Habits", BookCoverAndMetadataExtractor.cleanDisplayTitle("Atomic Habits"))
    }
}
