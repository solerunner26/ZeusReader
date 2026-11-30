package com.solerunner26.zeusreader.ui.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BookMetadataTest {
    @Test
    fun cleansFileNameTitles() {
        assertEquals("2 States (Gujarati Edition)", BookMetadata.cleanTitle("2 States (Gujarati Edition) (1)"))
        assertEquals("Homo Deus A Brief History of Tomorrow", BookMetadata.cleanTitle("Homo_Deus_A_Brief_History_of_Tomorrow_(z-lib.org).epub"))
        assertEquals("Sapiens", BookMetadata.cleanTitle("Sapiens - OceanofPDF.com.pdf"))
        assertEquals("Aaj ke Prasidh Shayar - Nida Fazli", BookMetadata.cleanTitle("Aaj ke Prasidh Shayar - Nida Fazli"))
    }

    @Test
    fun judgesEmbeddedTitles() {
        assertTrue(BookMetadata.isPlausibleTitle("Homo Deus"))
        assertFalse(BookMetadata.isPlausibleTitle("Microsoft Word - final.docx"))
        assertFalse(BookMetadata.isPlausibleTitle("untitled"))
        assertFalse(BookMetadata.isPlausibleTitle("12345"))
        assertFalse(BookMetadata.isPlausibleAuthor("Administrator"))
        assertEquals("2 States", BookMetadata.bestTitle("2 States (Gujarati Edition) (1)", "2 States"))
        assertEquals("2 States (Gujarati Edition)", BookMetadata.bestTitle("2 States (Gujarati Edition) (1)", "Untitled"))
    }
}
