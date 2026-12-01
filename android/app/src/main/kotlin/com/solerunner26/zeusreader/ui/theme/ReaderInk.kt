package com.solerunner26.zeusreader.ui.theme

/**
 * Opacity for secondary text drawn with the reader's ink on its paper. 0.72 keeps ≥ 4.5:1 contrast on
 * every reading theme (Day, Sepia, Night, OLED, E-ink) — 0.5–0.66 failed on Sepia/Day (WCAG 1.4.3).
 */
object ReaderInk {
    const val SECONDARY = 0.72f
}
