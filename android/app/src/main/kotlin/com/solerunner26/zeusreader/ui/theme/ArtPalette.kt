package com.solerunner26.zeusreader.ui.theme

/** Colours for share-card artwork (bitmap canvas, so plain ARGB ints). Every text colour is ≥ 7:1 on its paper. */
object ArtPalette {
    const val PAPER: Int = 0xFFF6EEDC.toInt()
    const val CREAM: Int = 0xFFFBF7EF.toInt()
    const val PAGE: Int = 0xFFFFFDF8.toInt()
    const val WHITE: Int = 0xFFFFFFFF.toInt()
    const val CARD: Int = 0xFFFFFEFA.toInt()
    const val MANILA: Int = 0xFFF5E9CF.toInt()

    const val INK: Int = 0xFF1F1D1A.toInt()
    const val INK_SOFT: Int = 0xFF4A453D.toInt()
    const val RULE: Int = 0xFFD9D2C3.toInt()
    const val BROWN: Int = 0xFF4A3520.toInt()
    const val BROWN_SOFT: Int = 0xFF6B5236.toInt()
    const val STAMP_RED: Int = 0xFFB8322A.toInt()
    const val RULE_BLUE: Int = 0xFF9CC3E6.toInt()
    const val MARGIN_RED: Int = 0xFFE88A8A.toInt()
    const val SHADOW: Int = 0x33000000
    const val GRAIN: Int = 0x0F000000
}

/** Accent families for quote cards, matching the app's five theme packs. */
enum class CardAccent(val label: String, val strong: Int, val soft: Int, val ink: Int, val wash: Int, val marker: Int) {
    SUNSET("Sunset", 0xFFFF7A00.toInt(), 0xFFFFB800.toInt(), 0xFF8F3F00.toInt(), 0xFFFFF0E5.toInt(), 0xFFFFE08A.toInt()),
    EMERALD("Emerald", 0xFF10B981.toInt(), 0xFFA3E635.toInt(), 0xFF046C4E.toInt(), 0xFFE3F8EE.toInt(), 0xFFBBF7D0.toInt()),
    OCEAN("Ocean", 0xFF0EA5E9.toInt(), 0xFF67E8F9.toInt(), 0xFF035C8F.toInt(), 0xFFE3F4FD.toInt(), 0xFFBAE6FD.toInt()),
    IRIS("Iris", 0xFF6D28D9.toInt(), 0xFF9333EA.toInt(), 0xFF5B21B6.toInt(), 0xFFF1EAFE.toInt(), 0xFFDDD6FE.toInt()),
    ROSE("Rose", 0xFFF43F5E.toInt(), 0xFFFDBA74.toInt(), 0xFF9F1239.toInt(), 0xFFFFE9EC.toInt(), 0xFFFECDD3.toInt())
}
