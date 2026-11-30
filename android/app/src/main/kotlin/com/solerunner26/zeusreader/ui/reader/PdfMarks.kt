package com.solerunner26.zeusreader.ui.reader

import androidx.compose.ui.graphics.Color
import com.solerunner26.zeusreader.ui.theme.ZeusPalette
import org.json.JSONObject

/** Highlight inks for the PDF viewer. */
enum class MarkColor(val label: String, val color: Color) {
    YELLOW("Yellow", ZeusPalette.markYellow),
    GREEN("Green", ZeusPalette.markGreen),
    BLUE("Blue", ZeusPalette.markBlue),
    PINK("Pink", ZeusPalette.markPink)
}

/** A highlight pinned to exact letters of a PDF page (letters [from]..[to] of that page's text). */
data class PdfMark(val id: String, val page: Int, val from: Int, val to: Int, val color: MarkColor)

/**
 * Stored in HighlightEntity.locatorJson (free text) — no database change. Older highlights keep their
 * UnifiedLocator JSON and simply have no on-page mark.
 */
object PdfMarkCodec {
    private const val KIND = "zeus_pdf_mark_v1"

    fun encode(page: Int, from: Int, to: Int, color: MarkColor): String =
        JSONObject().put("kind", KIND).put("page", page).put("from", from).put("to", to).put("color", color.name).toString()

    fun decode(id: String, raw: String?): PdfMark? = runCatching {
        val o = JSONObject(raw ?: return null)
        if (o.optString("kind") != KIND) return null
        PdfMark(id, o.getInt("page"), o.getInt("from"), o.getInt("to"), runCatching { MarkColor.valueOf(o.optString("color")) }.getOrDefault(MarkColor.YELLOW))
    }.getOrNull()
}

/** Highlights in the text view (EPUB chapters / PDF book mode): chapter + paragraph + character range. */
object TextMarkCodec {
    private const val KIND = "zeus_text_mark_v1"

    fun encode(chapter: Int, paragraph: Int, from: Int, to: Int, color: MarkColor): String =
        JSONObject().put("kind", KIND).put("chapter", chapter).put("para", paragraph).put("from", minOf(from, to)).put("to", maxOf(from, to)).put("color", color.name).toString()

    fun decode(id: String, raw: String?): TextMark? = runCatching {
        val o = JSONObject(raw ?: return null)
        if (o.optString("kind") != KIND) return null
        TextMark(id, o.getInt("chapter"), o.getInt("para"), o.getInt("from"), o.getInt("to"), runCatching { MarkColor.valueOf(o.optString("color")) }.getOrDefault(MarkColor.YELLOW))
    }.getOrNull()
}
