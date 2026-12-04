package com.solerunner26.zeusreader.mascot

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class MascotCatalogTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `every 3D item has 36 rendered frames`() {
        val assets = File("src/main/assets/owl")
        MascotCatalog.items.filter { it.category !in setOf(MascotCatalog.AURA, MascotCatalog.PLUMAGE) }.forEach { item ->
            val dir = File(assets, "acc/${item.id}")
            assertEquals("frames for ${item.id}", 36, dir.listFiles { f -> f.name.endsWith(".webp") }?.size ?: 0)
        }
        MascotCatalog.items.mapNotNull { it.palette }.forEach { p ->
            val dir = File(assets, "owl/$p")
            assertEquals("frames for $p", 37, dir.listFiles { f -> f.name.endsWith(".webp") }?.size ?: 0)
        }
    }

    @Test
    fun `one item per category is worn and defaults make a reading owl`() {
        ctx.getSharedPreferences("zeus_mascot", Context.MODE_PRIVATE).edit().clear().commit()
        val look = MascotStore(ctx).look()
        assertEquals("classic", look.palette)
        assertEquals(listOf("relic_book"), look.layers)
        assertEquals("aura_marble", look.aura)
    }

    @Test
    fun `sparks spent on retired species items are refunded`() {
        ctx.getSharedPreferences("zeus_mascot", Context.MODE_PRIVATE).edit().clear()
            .putInt("sparks_spent", 400)
            .putStringSet("unlocked_items", setOf("sig_dragon", "hat_mortar"))
            .putString("equip_Signature", "sig_dragon")
            .putString("nickname", "Mini Dragon")
            .commit()
        val store = MascotStore(ctx)
        val prefs = ctx.getSharedPreferences("zeus_mascot", Context.MODE_PRIVATE)
        assertEquals(150, prefs.getInt("sparks_spent", -1))
        assertEquals(setOf("hat_mortar"), store.unlockedIds())
        assertEquals("Bolt", store.displayName)
    }

    @Test
    fun `free starters cost nothing and every item resolves`() {
        MascotCatalog.defaults.values.forEach { assertEquals(0, MascotCatalog.itemById(it)!!.costSparks) }
        MascotCatalog.categories.forEach { cat -> assertTrue(MascotCatalog.items.any { it.category == cat }) }
        assertNotNull(MascotCatalog.itemById("hat_crown"))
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
