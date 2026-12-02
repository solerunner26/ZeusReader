package com.solerunner26.zeusreader.mascot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MascotCatalogTest {

    @Test
    fun `eleven mascots from the request are available`() {
        assertEquals(11, MascotCatalog.species.size)
        assertTrue(MascotCatalog.species.map { it.name }.contains("Baby Kraken"))
        assertTrue(MascotCatalog.species.map { it.name }.contains("Athena's Owl"))
    }

    @Test
    fun `wardrobe has the seeded starter catalog`() {
        assertEquals(31, MascotCatalog.items.size)
        assertEquals(5, MascotCatalog.items.count { it.category == "Headwear" })
        assertEquals(4, MascotCatalog.items.count { it.category == "Eyewear" })
        assertEquals(4, MascotCatalog.items.count { it.category == "Neck & Capes" })
        assertEquals(4, MascotCatalog.items.count { it.category == "Relics" })
        assertEquals(4, MascotCatalog.items.count { it.category == "Auras" })
        assertEquals(10, MascotCatalog.items.count { it.category == "Signature" })
    }

    @Test
    fun `marble pedestal is free and signature items cost 250`() {
        assertEquals(0, MascotCatalog.itemById("aura_marble")!!.costSparks)
        assertTrue(MascotCatalog.items.filter { it.category == "Signature" }.all { it.costSparks == 250 })
    }

    @Test
    fun `spark rewards match the rules`() {
        assertEquals(0, sparksEarned(0, 0))
        assertEquals(10, sparksEarned(10, 0))
        assertEquals(10, sparksEarned(19, 0))
        assertEquals(50, sparksEarned(0, 2))
    }

    @Test
    fun `evolution stages match reading time`() {
        assertEquals(MascotStage.HATCHLING, stageForMinutes(299))
        assertEquals(MascotStage.FLEDGLING, stageForMinutes(300))
        assertEquals(MascotStage.FLEDGLING, stageForMinutes(1199))
        assertEquals(MascotStage.MYTHIC, stageForMinutes(1200))
    }
}
