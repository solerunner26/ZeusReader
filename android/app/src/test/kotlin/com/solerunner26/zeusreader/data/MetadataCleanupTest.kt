package com.solerunner26.zeusreader.data

import com.solerunner26.zeusreader.data.importer.BookCoverAndMetadataExtractor.Companion.cleanDescription
import com.solerunner26.zeusreader.data.importer.BookCoverAndMetadataExtractor.Companion.normalizeAuthor
import com.solerunner26.zeusreader.data.importer.BookCoverAndMetadataExtractor.Companion.titleSimilarity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MetadataCleanupTest {
    @Test
    fun `best match title scoring`() {
        assertTrue(titleSimilarity("Dune", "Dune") > 0.9)
        assertTrue(titleSimilarity("The Great Gatsby", "Great Gatsby, The") > 0.9)
        assertTrue(titleSimilarity("Dune", "Dune Messiah") < 0.6)
        assertTrue(titleSimilarity("Sapiens", "Cooking for Beginners") < 0.35)
    }

    @Test
    fun `authors and descriptions are tidied`() {
        assertEquals("Frank Herbert", normalizeAuthor("Herbert, Frank"))
        assertEquals("Chetan Bhagat", normalizeAuthor("CHETAN  BHAGAT"))
        assertEquals("A \"great\" read & more", cleanDescription("<p>A &quot;great&quot;   read &amp; more</p>"))
    }
}
