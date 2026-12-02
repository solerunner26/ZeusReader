package com.solerunner26.zeusreader.mascot

import android.content.Context
import com.solerunner26.zeusreader.ui.stats.ReadingTimeStore

data class MascotSpecies(
    val id: String,
    val name: String,
    val title: String,
    val emoji: String,
    val signatureItemId: String
)

data class WardrobeItem(
    val id: String,
    val name: String,
    val category: String,
    val costSparks: Int,
    val emoji: String,
    /** Non-null when the item is the signature exclusive of one mascot. */
    val mascotId: String? = null
)

enum class MascotStage(val label: String, val nextAtMinutes: Int?) {
    HATCHLING("Hatchling", 300),
    FLEDGLING("Fledgling", 1200),
    MYTHIC("Mythic Ascendant", null)
}

object MascotCatalog {
    val species: List<MascotSpecies> = listOf(
        MascotSpecies("owl", "Athena's Owl", "The Scholar", "🦉", "sig_owl"),
        MascotSpecies("pegasus", "Mini Pegasus", "The Explorer", "🦄", "sig_pegasus"),
        MascotSpecies("griffin", "Baby Griffin", "The Guardian", "🦅", "sig_pegasus"),
        MascotSpecies("phoenix", "Baby Phoenix", "The Reborn", "🔥", "sig_phoenix"),
        MascotSpecies("cerberus", "Mini Cerberus", "The Triple-Reader", "🐶", "sig_cerberus"),
        MascotSpecies("sphinx", "Little Sphinx", "The Riddler", "🗿", "sig_sphinx"),
        MascotSpecies("minotaur", "Baby Minotaur", "The Labyrinth Walker", "🐂", "sig_minotaur"),
        MascotSpecies("chimera", "Mini Chimera", "The Hybrid", "🐐", "sig_chimera"),
        MascotSpecies("centaur", "Little Centaur", "The Archer", "🏹", "sig_centaur"),
        MascotSpecies("kraken", "Baby Kraken", "The Deep-Diver", "🦑", "sig_kraken"),
        MascotSpecies("dragon", "Mini Dragon", "The Hoarder", "🐉", "sig_dragon")
    )

    val categories = listOf("Headwear", "Eyewear", "Neck & Capes", "Relics", "Auras", "Signature")

    val items: List<WardrobeItem> = listOf(
        // Headwear
        WardrobeItem("hat_laurel", "Golden Laurel Wreath", "Headwear", 50, "🌿"),
        WardrobeItem("hat_mortar", "Scholar Mortarboard", "Headwear", 100, "🎓"),
        WardrobeItem("hat_wizard", "Wizard Hat", "Headwear", 150, "🧙"),
        WardrobeItem("hat_crown", "Zeus Lightning Crown", "Headwear", 300, "👑"),
        WardrobeItem("hat_halo", "Astral Halo", "Headwear", 250, "😇"),
        // Eyewear
        WardrobeItem("eye_brass", "Brass Reading Glasses", "Eyewear", 40, "👓"),
        WardrobeItem("eye_halfmoon", "Gold Half-Moon Spectacles", "Eyewear", 80, "🧐"),
        WardrobeItem("eye_monocle", "Crystal Monocle", "Eyewear", 120, "💎"),
        WardrobeItem("eye_shades", "Starlight Shades", "Eyewear", 150, "🕶️"),
        // Neck & Capes
        WardrobeItem("neck_scarf", "Knitted Scholar Scarf", "Neck & Capes", 60, "🧣"),
        WardrobeItem("neck_medallion", "Thunderbolt Medallion", "Neck & Capes", 110, "⚡"),
        WardrobeItem("neck_cape", "Royal Velvet Cape", "Neck & Capes", 200, "🦸"),
        WardrobeItem("neck_hermes", "Winged Hermes Collar", "Neck & Capes", 180, "🪽"),
        // Relics
        WardrobeItem("relic_scroll", "Glowing Papyrus Scroll", "Relics", 70, "📜"),
        WardrobeItem("relic_quill", "Floating Feather Quill", "Relics", 90, "🪶"),
        WardrobeItem("relic_books", "Stacked Mini Spellbooks", "Relics", 130, "📚"),
        WardrobeItem("relic_lantern", "Lantern of Wisdom", "Relics", 175, "🏮"),
        // Auras & Pedestals
        WardrobeItem("aura_marble", "Marble Temple Pedestal", "Auras", 0, "🏛️"),
        WardrobeItem("aura_cloud", "Olympus Cloud Base", "Auras", 120, "☁️"),
        WardrobeItem("aura_pages", "Floating Golden Pages", "Auras", 200, "✨"),
        WardrobeItem("aura_lightning", "Crackling Lightning Ring", "Auras", 350, "🌩️"),
        // Signature exclusives (250 Sparks each)
        WardrobeItem("sig_owl", "Brass Telescope", "Signature", 250, "🔭", mascotId = "owl"),
        WardrobeItem("sig_pegasus", "Golden Wing Cuffs", "Signature", 250, "🪽", mascotId = "pegasus"),
        WardrobeItem("sig_phoenix", "Ember Tail Plumes", "Signature", 250, "🔥", mascotId = "phoenix"),
        WardrobeItem("sig_cerberus", "Triple Spiked Collar", "Signature", 250, "🐶", mascotId = "cerberus"),
        WardrobeItem("sig_sphinx", "Pharaoh Nemes", "Signature", 250, "👑", mascotId = "sphinx"),
        WardrobeItem("sig_minotaur", "Golden Nose Ring", "Signature", 250, "🐂", mascotId = "minotaur"),
        WardrobeItem("sig_chimera", "Tail Fire Lantern", "Signature", 250, "🏮", mascotId = "chimera"),
        WardrobeItem("sig_centaur", "Golden Bow & Quiver", "Signature", 250, "🏹", mascotId = "centaur"),
        WardrobeItem("sig_kraken", "Pearl Tentacle Rings", "Signature", 250, "🦪", mascotId = "kraken"),
        WardrobeItem("sig_dragon", "Scale Armor Vest", "Signature", 250, "🐉", mascotId = "dragon")
    )

    fun speciesById(id: String): MascotSpecies = species.firstOrNull { it.id == id } ?: species.first()
    fun itemById(id: String): WardrobeItem? = items.firstOrNull { it.id == id }
}

/** Pure reward math (unit-tested): +10 Sparks / 10 reading minutes, +25 per active day streak bonus. */
fun sparksEarned(totalReadingMinutes: Int, activeDays: Int): Int =
    (totalReadingMinutes.coerceAtLeast(0) / 10) * 10 + activeDays.coerceAtLeast(0) * 25

fun stageForMinutes(totalReadingMinutes: Int): MascotStage = when {
    totalReadingMinutes >= 1200 -> MascotStage.MYTHIC
    totalReadingMinutes >= 300 -> MascotStage.FLEDGLING
    else -> MascotStage.HATCHLING
}

/**
 * Tome-Keeper companion state. The 3D vision (Filament/SceneView .glb models
 * on attachment sockets) is represented here by the same socket model --
 * equipped items are stored per category socket (head/eyes/neck/relic/aura)
 * and rendered by the Compose stage with 360-degree drag rotation until real
 * .glb assets ship.
 */
class MascotStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    val hasSelected: Boolean get() = prefs.getBoolean(KEY_SELECTED, false)
    val speciesId: String get() = prefs.getString(KEY_SPECIES, "owl") ?: "owl"
    val nickname: String get() = prefs.getString(KEY_NICKNAME, "") ?: ""
    val displayName: String
        get() = nickname.ifBlank { MascotCatalog.speciesById(speciesId).name }

    fun totalReadingMinutes(): Int =
        (ReadingTimeStore.load(appContext).values.sum() / 60L).toInt()

    fun activeDays(): Int = ReadingTimeStore.load(appContext).size

    fun todayMinutes(): Int = ReadingTimeStore.minutesOn(appContext)

    fun sparkBalance(): Int =
        (sparksEarned(totalReadingMinutes(), activeDays()) - prefs.getInt(KEY_SPENT, 0)).coerceAtLeast(0)

    fun stage(): MascotStage = stageForMinutes(totalReadingMinutes())

    fun unlockedIds(): Set<String> =
        prefs.getStringSet(KEY_UNLOCKED, emptySet())?.toSet() ?: emptySet()

    fun isUnlocked(item: WardrobeItem): Boolean =
        item.costSparks <= 0 || item.id in unlockedIds()

    fun unlock(item: WardrobeItem): Boolean {
        if (isUnlocked(item)) return true
        if (sparkBalance() < item.costSparks) return false
        prefs.edit()
            .putInt(KEY_SPENT, prefs.getInt(KEY_SPENT, 0) + item.costSparks)
            .putStringSet(KEY_UNLOCKED, unlockedIds() + item.id)
            .apply()
        return true
    }

    fun equippedItemId(category: String): String? = prefs.getString("equip_$category", null)

    fun equip(item: WardrobeItem) {
        if (!isUnlocked(item)) return
        prefs.edit().putString("equip_${item.category}", item.id).apply()
    }

    fun unequip(category: String) {
        prefs.edit().remove("equip_$category").apply()
    }

    fun select(speciesId: String, nickname: String) {
        prefs.edit()
            .putString(KEY_SPECIES, speciesId)
            .putString(KEY_NICKNAME, nickname.trim().take(24))
            .putBoolean(KEY_SELECTED, true)
            .apply()
    }

    private companion object {
        const val PREFS = "zeus_mascot"
        const val KEY_SELECTED = "has_selected"
        const val KEY_SPECIES = "species_id"
        const val KEY_NICKNAME = "nickname"
        const val KEY_SPENT = "sparks_spent"
        const val KEY_UNLOCKED = "unlocked_items"
    }
}
