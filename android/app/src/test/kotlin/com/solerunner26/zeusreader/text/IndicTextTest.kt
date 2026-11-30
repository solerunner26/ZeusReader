package com.solerunner26.zeusreader.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class IndicTextTest {
    @Test
    fun movesGujaratiShortIBackAfterItsConsonant() {
        assertEquals("તેના પિતા MITમાં સિનિયર", IndicText.clean("તેના િપતા MITમાં િસિનયર"))
    }

    @Test
    fun movesHindiShortIAndKeepsClusters() {
        assertEquals("मिलन", IndicText.clean("िमलन"))
        assertEquals("प्रिय", IndicText.clean("िप्रय").let { it }) // ि + प्र + य -> प्रिय
    }

    @Test
    fun removesDiamondsAndOrphanMarks() {
        val out = IndicText.clean("ફેક�ટીની પો�ટ માટે �ાઈવસી")
        assertFalse(out.contains('�'))
        assertFalse(out.contains(" ા"))
        assertEquals("ફેકટીની પોટ માટે ઈવસી", out)
    }

    @Test
    fun leavesGoodTextAlone() {
        val good = "स्वस्थ मिट्टी का हर ग्राम जीवों का एक शहर है। સિનિયર ફેકલ્ટી"
        assertEquals(good, IndicText.clean(good))
        assertEquals("Plain English stays.", IndicText.clean("Plain English stays."))
    }
}
