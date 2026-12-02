package com.solerunner26.zeusreader.data.importer

import org.junit.Assert.assertEquals
import org.junit.Test

class NaturalFileNameSortTest {

    @Test
    fun `page numbers sort numerically`() {
        val comparator = naturalFileNameComparator()
        val sorted = listOf("page10.jpg", "Page2.jpg", "page1.jpg", "page02a.jpg")
            .sortedWith { a, b -> comparator.compare(a, b) }
        assertEquals(listOf("page1.jpg", "Page2.jpg", "page02a.jpg", "page10.jpg"), sorted)
    }
}
