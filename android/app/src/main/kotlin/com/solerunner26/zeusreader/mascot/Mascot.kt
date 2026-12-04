package com.solerunner26.zeusreader.mascot

import android.content.Context
import com.solerunner26.zeusreader.ui.stats.ReadingTimeStore

/**
 * Bolt — the one ZeusReader mascot: a 3D owl reading assistant (rendered from the owner's
 * `ZeusReader_Owl.glb`, see `design/mascot/`). Every item below has a real 3D render layer
 * (`assets/owl/acc/<id>/NN.webp`) or a plumage colour set (`assets/owl/owl/<palette>/NN.webp`),
 * except Auras, which are drawn behind the owl in Compose.
 */
data class WardrobeItem(
    val id: String,
    val name: String,
    val category: String,
    val costSparks: Int,
    /** Short description shown in the wardrobe. */
    val blurb: String,
    /** Plumage palette id for the "Plumage" category; null otherwise. */
    val palette: String? = null
)

enum class MascotStage(val label: String, val nextAtMinutes: Int?) {
    HATCHLING("Owlet", 300),
    FLEDGLING("Scholar", 1200),
    MYTHIC("Sage of Olympus", null)
}

object MascotCatalog {
    const val NAME = "Bolt"
    const val TITLE = "Your reading owl"

    const val PLUMAGE = "Plumage"
    const val HEAD = "Headwear"
    const val EYES = "Eyewear"
    const val NECK = "Neck & Capes"
    const val RELIC = "Relics"
    const val AURA = "Auras"

    val categories = listOf(PLUMAGE, HEAD, EYES, NECK, RELIC, AURA)

    val items: List<WardrobeItem> = listOf(
        WardrobeItem("plume_classic", "Honey Classic", PLUMAGE, 0, "Warm caramel feathers", palette = "classic"),
        WardrobeItem("plume_snowy", "Snowy Owl", PLUMAGE, 80, "Arctic white with soft grey", palette = "snowy"),
        WardrobeItem("plume_sage", "Sage Grove", PLUMAGE, 100, "Calm green of old libraries", palette = "sage"),
        WardrobeItem("plume_midnight", "Midnight Reader", PLUMAGE, 120, "Slate blue for night owls", palette = "midnight"),
        WardrobeItem("plume_ember", "Ember", PLUMAGE, 120, "Fiery copper feathers", palette = "ember"),
        WardrobeItem("plume_iris", "Iris Dream", PLUMAGE, 160, "Lavender with a magic glow", palette = "iris"),

        WardrobeItem("hat_laurel", "Golden Laurel", HEAD, 50, "A victor's wreath"),
        WardrobeItem("hat_mortar", "Scholar's Cap", HEAD, 100, "Graduation mortarboard with tassel"),
        WardrobeItem("hat_wizard", "Wizard Hat", HEAD, 150, "Starry violet hat"),
        WardrobeItem("hat_halo", "Astral Halo", HEAD, 250, "A softly glowing halo"),
        WardrobeItem("hat_crown", "Zeus Crown", HEAD, 300, "Gold crown with a lightning jewel"),

        WardrobeItem("eye_brass", "Reading Glasses", EYES, 40, "Round brass frames"),
        WardrobeItem("eye_halfmoon", "Half-Moon Specs", EYES, 80, "For peering over pages"),
        WardrobeItem("eye_monocle", "Crystal Monocle", EYES, 120, "With a gold chain"),
        WardrobeItem("eye_shades", "Star Shades", EYES, 150, "For bestseller days"),

        WardrobeItem("neck_scarf", "Scholar Scarf", NECK, 60, "Striped knit scarf"),
        WardrobeItem("neck_medallion", "Thunder Medallion", NECK, 110, "Gold with a blue bolt"),
        WardrobeItem("neck_cape", "Royal Cape", NECK, 200, "Velvet cape with gold clasps"),

        WardrobeItem("relic_book", "Open Book", RELIC, 0, "Always reading with you"),
        WardrobeItem("relic_books", "Book Stack", RELIC, 70, "Three favourites at its feet"),
        WardrobeItem("relic_scroll", "Ancient Scroll", RELIC, 90, "Tied with a red ribbon"),
        WardrobeItem("relic_quill", "Feather Quill", RELIC, 110, "Tucked behind an ear tuft"),
        WardrobeItem("relic_lantern", "Lantern of Wisdom", RELIC, 175, "Glows for night reading"),

        WardrobeItem("aura_marble", "Marble Pedestal", AURA, 0, "A temple plinth"),
        WardrobeItem("aura_cloud", "Olympus Cloud", AURA, 120, "Floats on a cloud"),
        WardrobeItem("aura_pages", "Floating Pages", AURA, 200, "Golden pages drift around"),
        WardrobeItem("aura_lightning", "Lightning Ring", AURA, 350, "Crackling sparks of Zeus")
    )

    /** Items from older versions that no longer exist; their Sparks are refunded once. */
    internal val retiredCosts: Map<String, Int> = mapOf(
        "neck_hermes" to 180,
        "sig_owl" to 250, "sig_pegasus" to 250, "sig_phoenix" to 250, "sig_cerberus" to 250, "sig_sphinx" to 250,
        "sig_minotaur" to 250, "sig_chimera" to 250, "sig_centaur" to 250, "sig_kraken" to 250, "sig_dragon" to 250
    )

    val defaults: Map<String, String> = mapOf(PLUMAGE to "plume_classic", RELIC to "relic_book", AURA to "aura_marble")

    fun itemById(id: String): WardrobeItem? = items.firstOrNull { it.id == id }
}

/** What the owl is wearing right now (render input). */
data class OwlLook(
    val palette: String = "classic",
    val layers: List<String> = emptyList(),
    val aura: String? = null
) {
    val key: String get() = palette + "|" + layers.joinToString(",")
}

/** Pure reward math (unit-tested): +10 Sparks / 10 reading minutes, +25 per active day streak bonus. */
fun sparksEarned(totalReadingMinutes: Int, activeDays: Int): Int =
    (totalReadingMinutes.coerceAtLeast(0) / 10) * 10 + activeDays.coerceAtLeast(0) * 25

fun stageForMinutes(totalReadingMinutes: Int): MascotStage = when {
    totalReadingMinutes >= 1200 -> MascotStage.MYTHIC
    totalReadingMinutes >= 300 -> MascotStage.FLEDGLING
    else -> MascotStage.HATCHLING
}

/** Bolt's state: name, Sparks wallet and what it wears (one item per category). */
class MascotStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    init {
        migrate()
    }

    val hasSelected: Boolean get() = prefs.getBoolean(KEY_SELECTED, false)
    val nickname: String get() = prefs.getString(KEY_NICKNAME, "") ?: ""
    val displayName: String get() = nickname.ifBlank { MascotCatalog.NAME }

    fun totalReadingMinutes(): Int =
        (ReadingTimeStore.load(appContext).values.sum() / 60L).toInt()

    fun activeDays(): Int = ReadingTimeStore.load(appContext).size

    fun todayMinutes(): Int = ReadingTimeStore.minutesOn(appContext)

    fun sparkBalance(): Int =
        (sparksEarned(totalReadingMinutes(), activeDays()) + prefs.getInt(KEY_BONUS, 0) - prefs.getInt(KEY_SPENT, 0)).coerceAtLeast(0)

    /** Word games add a few Sparks, at most [GAME_DAILY_CAP] a day. Returns what was actually added. */
    fun addGameSparks(amount: Int): Int {
        val today = java.time.LocalDate.now().toString()
        val usedToday = if (prefs.getString(KEY_BONUS_DAY, "") == today) prefs.getInt(KEY_BONUS_TODAY, 0) else 0
        val add = amount.coerceAtLeast(0).coerceAtMost(GAME_DAILY_CAP - usedToday)
        if (add <= 0) return 0
        prefs.edit()
            .putInt(KEY_BONUS, prefs.getInt(KEY_BONUS, 0) + add)
            .putString(KEY_BONUS_DAY, today)
            .putInt(KEY_BONUS_TODAY, usedToday + add)
            .apply()
        return add
    }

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

    fun equippedItemId(category: String): String? =
        prefs.getString("equip_$category", null)?.takeIf { MascotCatalog.itemById(it) != null }

    fun equip(item: WardrobeItem) {
        if (!isUnlocked(item)) return
        prefs.edit().putString("equip_${item.category}", item.id).apply()
    }

    fun unequip(category: String) {
        // Plumage always has a colour: removing it goes back to the classic feathers.
        if (category == MascotCatalog.PLUMAGE) {
            prefs.edit().putString("equip_$category", "plume_classic").apply()
        } else {
            prefs.edit().remove("equip_$category").apply()
        }
    }

    /** The current look, optionally with [preview] tried on top. */
    fun look(preview: WardrobeItem? = null): OwlLook {
        fun pick(cat: String): WardrobeItem? =
            if (preview?.category == cat) preview else equippedItemId(cat)?.let { MascotCatalog.itemById(it) }
        val palette = pick(MascotCatalog.PLUMAGE)?.palette ?: "classic"
        val layers = listOf(MascotCatalog.NECK, MascotCatalog.RELIC, MascotCatalog.HEAD, MascotCatalog.EYES)
            .mapNotNull { pick(it)?.id }
        return OwlLook(palette, layers, pick(MascotCatalog.AURA)?.id)
    }

    fun rename(nickname: String) {
        prefs.edit()
            .putString(KEY_NICKNAME, nickname.trim().take(24))
            .putBoolean(KEY_SELECTED, true)
            .apply()
    }

    private fun migrate() {
        if (prefs.getInt(KEY_VERSION, 0) >= VERSION) return
        val edit = prefs.edit()
        // Refund Sparks spent on items that no longer exist (other species' signatures etc.).
        val unlocked = unlockedIds()
        val refund = unlocked.sumOf { MascotCatalog.retiredCosts[it] ?: 0 }
        if (refund > 0) edit.putInt(KEY_SPENT, (prefs.getInt(KEY_SPENT, 0) - refund).coerceAtLeast(0))
        edit.putStringSet(KEY_UNLOCKED, unlocked.filter { MascotCatalog.itemById(it) != null }.toSet())
        MascotCatalog.categories.forEach { cat ->
            val current = prefs.getString("equip_$cat", null)
            if (current != null && MascotCatalog.itemById(current) == null) edit.remove("equip_$cat")
        }
        edit.remove("equip_Signature")
        // Bolt arrives as a reading owl: classic feathers, open book, marble pedestal.
        MascotCatalog.defaults.forEach { (cat, id) ->
            val current = prefs.getString("equip_$cat", null)
            if (current == null || MascotCatalog.itemById(current) == null) edit.putString("equip_$cat", id)
        }
        // Old species names ("Mini Dragon") are replaced by Bolt unless the reader chose a nickname.
        val oldName = prefs.getString(KEY_NICKNAME, "") ?: ""
        if (oldName in LEGACY_SPECIES_NAMES) edit.putString(KEY_NICKNAME, "")
        edit.putInt(KEY_VERSION, VERSION).apply()
    }

    private companion object {
        const val PREFS = "zeus_mascot"
        const val KEY_SELECTED = "has_selected"
        const val KEY_NICKNAME = "nickname"
        const val KEY_SPENT = "sparks_spent"
        const val KEY_UNLOCKED = "unlocked_items"
        const val KEY_VERSION = "owl_version"
        const val KEY_BONUS = "game_sparks"
        const val KEY_BONUS_DAY = "game_sparks_day"
        const val KEY_BONUS_TODAY = "game_sparks_today"
        const val GAME_DAILY_CAP = 40
        const val VERSION = 1
        val LEGACY_SPECIES_NAMES = setOf(
            "Athena's Owl", "Mini Pegasus", "Baby Griffin", "Baby Phoenix", "Mini Cerberus", "Little Sphinx",
            "Baby Minotaur", "Mini Chimera", "Little Centaur", "Baby Kraken", "Mini Dragon"
        )
    }
}
