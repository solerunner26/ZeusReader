package com.solerunner26.zeusreader.ui.passages

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.text.Layout
import android.text.SpannableString
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.text.style.LeadingMarginSpan
import androidx.core.content.res.ResourcesCompat
import com.solerunner26.zeusreader.R
import com.solerunner26.zeusreader.ui.theme.ArtPalette
import com.solerunner26.zeusreader.ui.theme.CardAccent
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random

/**
 * Quote card designs. All are light, print-like and built for reading first: dark ink on paper
 * (≥ 7:1), no photos behind the words, the quote set as one aligned block, and the book title and
 * author styled as a proper credit. Bolt the owl signs every card.
 */
enum class ArtStyle(val label: String, val blurb: String) {
    PAPERBACK("Paperback", "Cream paper, coloured spine, big quote mark"),
    BOOK_PAGE("Book page", "Typeset like a real page, with a drop cap"),
    HIGHLIGHTER("Highlighter", "Marker strokes behind your line"),
    INDEX_CARD("Index card", "Words sitting on ruled lines"),
    LIBRARY_CARD("Library card", "Vintage card with a 'read & loved' stamp"),
    OWL_FRAME("Bolt's frame", "Bolt peeks over a clean white card")
}

/** Colours the reader can see in the studio preview to judge readability. */
data class CardInk(val text: Int, val paper: Int)

fun ArtStyle.ink(accent: CardAccent = CardAccent.SUNSET): CardInk = when (this) {
    ArtStyle.PAPERBACK -> CardInk(ArtPalette.INK, ArtPalette.CREAM)
    ArtStyle.BOOK_PAGE -> CardInk(ArtPalette.INK, ArtPalette.PAGE)
    ArtStyle.HIGHLIGHTER -> CardInk(ArtPalette.INK, accent.marker)
    ArtStyle.INDEX_CARD -> CardInk(ArtPalette.INK, ArtPalette.CARD)
    ArtStyle.LIBRARY_CARD -> CardInk(ArtPalette.BROWN, ArtPalette.MANILA)
    ArtStyle.OWL_FRAME -> CardInk(ArtPalette.INK, ArtPalette.WHITE)
}

/** Strip wrapping quote marks and squeeze whitespace; the design adds its own typographic quotes. */
internal fun cleanQuoteText(raw: String): String =
    raw.replace(Regex("\\s+"), " ").trim().trim('"', '“', '”', '„', '«', '»', '\'', '‘', '’', ' ').trim()

private fun scriptOf(q: QuoteShare): String = when {
    q.text.any { it in '઀'..'૿' } -> "gu"
    q.text.any { it in 'ऀ'..'ॿ' } -> "hi"
    else -> q.language.ifBlank { "en" }
}

private class Fonts(context: Context?, lang: String) {
    val serif: Typeface = font(context, when (lang) { "hi" -> R.font.noto_serif_devanagari_regular; "gu" -> R.font.noto_serif_gujarati_regular; else -> R.font.fraunces_regular }, Typeface.SERIF)
    val book: Typeface = font(context, when (lang) { "hi" -> R.font.noto_serif_devanagari_regular; "gu" -> R.font.noto_serif_gujarati_regular; else -> R.font.literata_regular }, Typeface.SERIF)
    val italic: Typeface = font(context, R.font.fraunces_italic, Typeface.create(Typeface.SERIF, Typeface.ITALIC))
    val bold: Typeface = font(context, when (lang) { "hi" -> R.font.noto_sans_devanagari_regular; "gu" -> R.font.noto_sans_gujarati_regular; else -> R.font.plus_jakarta_bold }, Typeface.DEFAULT_BOLD)
    val heavy: Typeface = font(context, R.font.plus_jakarta_extrabold, Typeface.DEFAULT_BOLD)
    val sans: Typeface = font(context, R.font.plus_jakarta_semibold, Typeface.DEFAULT)
}

/**
 * Renders a quote card (1080 px wide; square, 4:5 or 9:16). Pure Android canvas, offline, any language
 * (Hindi/Gujarati get Noto). Text shrinks to fit; only extremely long quotes are trimmed with "…".
 * [cover] is ignored on purpose: photos behind text hurt reading.
 */
@Suppress("UNUSED_PARAMETER")
fun renderArtCard(
    context: Context?,
    q: QuoteShare,
    style: ArtStyle,
    size: CardSize = CardSize.PORTRAIT_4_5,
    cover: Bitmap? = null,
    accent: CardAccent = CardAccent.SUNSET
): Bitmap {
    val w = size.widthPx
    val h = size.heightPx
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val lang = scriptOf(q)
    val f = Fonts(context, lang)
    val text = cleanQuoteText(q.text)
    val card = Credit(q.author.trim(), q.bookTitle.trim())
    val tall = h.toFloat() / w
    when (style) {
        ArtStyle.PAPERBACK -> paperback(c, w, h, tall, text, card, f, accent, context)
        ArtStyle.BOOK_PAGE -> bookPage(c, w, h, tall, text, card, f, accent, lang, context)
        ArtStyle.HIGHLIGHTER -> highlighter(c, w, h, tall, text, card, f, accent, context)
        ArtStyle.INDEX_CARD -> indexCard(c, w, h, text, card, f, accent, context)
        ArtStyle.LIBRARY_CARD -> libraryCard(c, w, h, tall, text, card, f, accent, context)
        ArtStyle.OWL_FRAME -> owlFrame(c, w, h, tall, text, card, f, accent, context)
    }
    return bmp
}

private data class Credit(val author: String, val title: String)

/* ------------------------------------------------------------------ designs */

private fun paperback(c: Canvas, w: Int, h: Int, tall: Float, text: String, cr: Credit, f: Fonts, a: CardAccent, ctx: Context?) {
    c.drawColor(ArtPalette.CREAM)
    grain(c, w, h, 2600)
    val spine = w * 0.05f
    c.drawRect(0f, 0f, spine, h.toFloat(), Paint().apply { shader = LinearGradient(0f, 0f, 0f, h.toFloat(), a.strong, a.soft, Shader.TileMode.CLAMP) })
    c.drawRect(spine, 0f, spine + 5f, h.toFloat(), Paint().apply { color = 0x22000000 })
    val left = spine + 92f
    val right = w - 92f
    val maxW = (right - left).toInt()
    val markSize = 230f
    val attrH = creditHeight(cr)
    val maxQuoteH = (h - 190f - 230f - markSize * 0.55f - attrH - 90f).toInt()
    val body = fitText(text, f.serif, maxW, maxQuoteH, if (tall > 1.5f) 92f else 74f, ArtPalette.INK, Layout.Alignment.ALIGN_NORMAL, 1.28f)
    val blockH = markSize * 0.55f + body.height + 56f + 6f + 40f + attrH
    var y = ((h - 120f) - blockH) / 2f + 20f
    // Hanging quote mark in the accent colour.
    c.drawText("“", left - 12f, y + markSize * 0.78f, textPaint(f.serif, markSize, a.strong))
    y += markSize * 0.55f
    drawLayout(c, body, left, y)
    y += body.height + 56f
    c.drawRoundRect(RectF(left, y, left + 96f, y + 7f), 4f, 4f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = a.strong })
    y += 6f + 40f
    drawCredit(c, cr, left, y, maxW.toFloat(), f, ArtPalette.INK, ArtPalette.INK_SOFT, Paint.Align.LEFT)
    owlSignature(c, ctx, left, h - 78f, f, ArtPalette.INK_SOFT, Paint.Align.LEFT, w)
}

private fun bookPage(c: Canvas, w: Int, h: Int, tall: Float, text: String, cr: Credit, f: Fonts, a: CardAccent, lang: String, ctx: Context?) {
    c.drawColor(ArtPalette.PAGE)
    grain(c, w, h, 1800)
    // Gutter shadow on the left, like the inside edge of a real book.
    c.drawRect(0f, 0f, 70f, h.toFloat(), Paint().apply { shader = LinearGradient(0f, 0f, 70f, 0f, 0x26000000, 0, Shader.TileMode.CLAMP) })
    val left = 110f
    val right = w - 100f
    val maxW = (right - left).toInt()
    // Running head: title left, author right, hairline beneath.
    val headY = 118f
    val headP = textPaint(f.heavy, 24f, ArtPalette.INK_SOFT).apply { letterSpacing = 0.18f }
    c.drawText(ellipsize(cr.title.uppercase(), headP, maxW * 0.58f), left, headY, headP)
    val authP = textPaint(f.italic, 27f, ArtPalette.INK_SOFT).apply { textAlign = Paint.Align.RIGHT }
    c.drawText(ellipsize(cr.author, authP, maxW * 0.4f), right, headY, authP)
    c.drawLine(left, headY + 26f, right, headY + 26f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ArtPalette.RULE; strokeWidth = 2f })

    val top = headY + 110f
    val bottomLimit = h - 230f
    val dropCap = lang == "en" && text.length >= 60 && text.first().isLetter()
    val start = if (tall > 1.5f) 66f else 56f
    var size = start
    var layout: StaticLayout
    var capSize = 0f
    var shown = text
    while (true) {
        val built = buildBookLayout(shown, f, size, maxW, dropCap)
        layout = built.first
        capSize = built.second
        if (layout.height <= bottomLimit - top || (size <= 30f && shown.length < 60)) break
        if (size > 30f) size -= 3f else shown = shown.take((shown.length * 0.88f).toInt()).trimEnd() + "…"
    }
    // Sit the paragraph in the optical centre of the page rather than hugging the running head.
    val bodyTop = top + maxOf(0f, ((bottomLimit - top) - layout.height) * 0.42f)
    drawLayout(c, layout, left, bodyTop)
    if (dropCap && capSize > 0f) {
        val baseline = bodyTop + layout.getLineBaseline(minOf(2, layout.lineCount - 1))
        c.drawText(shown.first().uppercase(), left - 4f, baseline, textPaint(f.serif, capSize, a.ink))
    }
    // Folio ornament and credit at the foot of the page.
    val footY = bodyTop + layout.height + 80f
    val orn = textPaint(f.serif, 40f, a.ink).apply { textAlign = Paint.Align.CENTER }
    c.drawText("❦", w / 2f, minOf(footY, h - 150f), orn)
    owlSignature(c, ctx, left, h - 70f, f, ArtPalette.INK_SOFT, Paint.Align.LEFT, w)
}

/** Body text with room for a three-line drop cap; returns the layout and the cap's font size. */
private fun buildBookLayout(text: String, f: Fonts, size: Float, maxW: Int, dropCap: Boolean): Pair<StaticLayout, Float> {
    val p = textPaint(f.book, size, ArtPalette.INK)
    // Justify only real paragraphs: on a few short lines it opens ugly gaps between words.
    val justify = text.length > 220
    if (!dropCap) return layoutOf(text, p, maxW, Layout.Alignment.ALIGN_NORMAL, 1.45f, justify = justify) to 0f
    val lineH = size * 1.45f
    val capSize = (lineH * 2f + size * 0.72f) / 0.7f
    val capW = textPaint(f.serif, capSize, ArtPalette.INK).measureText(text.first().uppercase()) + 18f
    val rest = SpannableString(text.drop(1))
    rest.setSpan(object : LeadingMarginSpan.LeadingMarginSpan2 {
        override fun getLeadingMargin(first: Boolean) = if (first) capW.toInt() else 0
        override fun drawLeadingMargin(c: Canvas?, p: Paint?, x: Int, dir: Int, top: Int, baseline: Int, bottom: Int, text: CharSequence?, start: Int, end: Int, first: Boolean, layout: Layout?) {}
        override fun getLeadingMarginLineCount() = 3
    }, 0, rest.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    return layoutOf(rest, p, maxW, Layout.Alignment.ALIGN_NORMAL, 1.45f, justify = justify) to capSize
}

private fun highlighter(c: Canvas, w: Int, h: Int, tall: Float, text: String, cr: Credit, f: Fonts, a: CardAccent, ctx: Context?) {
    c.drawColor(ArtPalette.WHITE)
    // Faint dot grid, like a notebook page.
    val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x14000000 }
    var gy = 40f
    while (gy < h) { var gx = 40f; while (gx < w) { c.drawCircle(gx, gy, 2.2f, dot); gx += 48f }; gy += 48f }
    val left = 100f
    val maxW = (w - 200f).toInt()
    val attrH = creditHeight(cr)
    val body = fitText(text, f.bold, maxW, (h - 300f - 170f - attrH).toInt(), if (tall > 1.5f) 88f else 70f, ArtPalette.INK, Layout.Alignment.ALIGN_NORMAL, 1.42f)
    val blockH = 70f + body.height + 64f + attrH
    var y = ((h - 140f) - blockH) / 2f + 10f
    val eyebrow = textPaint(f.heavy, 26f, a.ink).apply { letterSpacing = 0.2f }
    c.drawText("A LINE I LOVED", left, y + 26f, eyebrow)
    y += 70f
    // Marker strokes behind each line, slightly uneven like a real highlighter.
    val rnd = Random(text.hashCode())
    val marker = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = a.marker; alpha = 235 }
    val ts = body.paint.textSize
    for (i in 0 until body.lineCount) {
        val base = y + body.getLineBaseline(i)
        val l = left + body.getLineLeft(i) - 14f
        val r = left + body.getLineRight(i) + 14f
        c.save()
        c.rotate((rnd.nextFloat() - 0.5f) * 1.2f, (l + r) / 2f, base)
        c.drawRoundRect(RectF(l, base - ts * 0.58f, r, base + ts * 0.2f), 12f, 12f, marker)
        c.restore()
    }
    drawLayout(c, body, left, y)
    y += body.height + 64f
    drawCredit(c, cr, left, y, maxW.toFloat(), f, ArtPalette.INK, ArtPalette.INK_SOFT, Paint.Align.LEFT, dash = true)
    owlSignature(c, ctx, left, h - 70f, f, ArtPalette.INK_SOFT, Paint.Align.LEFT, w)
    // Bolt reading in the corner.
    owlBitmap(ctx, withBook = true)?.let { owl -> drawOwl(c, owl, w - 250f, h - 330f, 300f) }
}

private fun indexCard(c: Canvas, w: Int, h: Int, text: String, cr: Credit, f: Fonts, a: CardAccent, ctx: Context?) {
    c.drawColor(a.wash)
    grain(c, w, h, 1500)
    val card = RectF(70f, 90f, w - 70f, h - 170f)
    c.save()
    c.rotate(-1.2f, w / 2f, h / 2f)
    c.drawRoundRect(card, 10f, 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ArtPalette.CARD; setShadowLayer(34f, 0f, 16f, ArtPalette.SHADOW) })
    val marginX = card.left + 110f
    val headerY = card.top + 128f
    // Header: title in caps, then the red double rule.
    val headP = textPaint(f.heavy, 28f, ArtPalette.INK).apply { letterSpacing = 0.12f }
    c.drawText(ellipsize(cr.title.ifBlank { "From my reading" }.uppercase(), headP, card.width() - 160f), marginX, headerY - 30f, headP)
    val red = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ArtPalette.MARGIN_RED; strokeWidth = 2.5f }
    c.drawLine(card.left, headerY, card.right, headerY, red)
    c.drawLine(card.left, headerY + 7f, card.right, headerY + 7f, red)
    c.drawLine(marginX - 26f, card.top, marginX - 26f, card.bottom, red)
    // Pick the biggest rule spacing at which the whole quote sits on the lines.
    val maxW = (card.right - 60f - marginX).toInt()
    val firstRule = headerY + 7f
    val linesBottom = card.bottom - 40f
    var spacing = if (h.toFloat() / w > 1.5f) 120f else 96f
    var layout: StaticLayout
    var shown = text
    while (true) {
        val ts = spacing * 0.56f
        val p = textPaint(f.book, ts, ArtPalette.INK)
        val natural = p.fontMetrics.let { it.descent - it.ascent }
        layout = layoutOf(shown, p, maxW, Layout.Alignment.ALIGN_NORMAL, 1f, add = spacing - natural)
        val linesAvailable = ((linesBottom - firstRule) / spacing).toInt() - 2
        if (layout.lineCount <= linesAvailable) break
        if (spacing > 40f) spacing -= 4f else { shown = shown.take((shown.length * 0.88f).toInt()).trimEnd() + "…"; if (shown.length < 40) break }
    }
    val rule = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ArtPalette.RULE_BLUE; strokeWidth = 2f }
    var ry = firstRule + spacing
    while (ry < linesBottom) { c.drawLine(card.left, ry, card.right, ry, rule); ry += spacing }
    // Baseline of line i sits 10 px above rule i+1.
    val top = firstRule + spacing - 10f - layout.getLineBaseline(0)
    drawLayout(c, layout, marginX, top)
    val creditBase = firstRule + spacing * (layout.lineCount + 2) - 10f
    if (cr.author.isNotBlank()) {
        val ap = textPaint(f.italic, spacing * 0.56f, a.ink).apply { textAlign = Paint.Align.RIGHT }
        c.drawText(ellipsize("— ${cr.author}", ap, card.width() - 200f), card.right - 60f, creditBase, ap)
    }
    c.restore()
    owlSignature(c, ctx, 90f, h - 62f, f, ArtPalette.INK_SOFT, Paint.Align.LEFT, w)
}

private fun libraryCard(c: Canvas, w: Int, h: Int, tall: Float, text: String, cr: Credit, f: Fonts, a: CardAccent, ctx: Context?) {
    c.drawColor(ArtPalette.MANILA)
    val rnd = Random(5)
    val fiber = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x147A5A2E; strokeWidth = 1.4f }
    repeat(900) {
        val x = rnd.nextFloat() * w
        val y = rnd.nextFloat() * h
        c.drawLine(x, y, x + rnd.nextFloat() * 18f - 9f, y + rnd.nextFloat() * 6f - 3f, fiber)
    }
    val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = ArtPalette.BROWN_SOFT; strokeWidth = 3f }
    c.drawRect(RectF(48f, 48f, w - 48f, h - 48f), frame)
    c.drawRect(RectF(60f, 60f, w - 60f, h - 60f), frame.apply { strokeWidth = 1.2f })
    val cx = w / 2f
    c.drawText("ZEUSREADER LENDING LIBRARY", cx, 150f, textPaint(f.heavy, 30f, ArtPalette.BROWN).apply { letterSpacing = 0.2f; textAlign = Paint.Align.CENTER })
    c.drawText("a card of borrowed wisdom", cx, 196f, textPaint(f.italic, 28f, ArtPalette.BROWN_SOFT).apply { textAlign = Paint.Align.CENTER })
    val left = 120f
    val right = w - 120f
    var y = 290f
    val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ArtPalette.BROWN_SOFT; strokeWidth = 1.6f }
    listOf("TITLE" to cr.title.ifBlank { "—" }, "AUTHOR" to cr.author.ifBlank { "—" }).forEach { (label, value) ->
        c.drawText(label, left, y, textPaint(f.heavy, 22f, ArtPalette.BROWN_SOFT).apply { letterSpacing = 0.16f })
        val vp = textPaint(f.serif, 38f, ArtPalette.BROWN)
        c.drawText(ellipsize(value, vp, right - left - 170f), left + 170f, y, vp)
        c.drawLine(left + 160f, y + 14f, right, y + 14f, line)
        y += 86f
    }
    // The quote, with typographic quotes, above the stamp.
    val stampR = 128f
    val bottom = h - 120f - stampR * 2f - 30f
    val body = fitText("“$text”", f.serif, (right - left).toInt(), (bottom - y - 40f).toInt(), if (tall > 1.5f) 76f else 60f, ArtPalette.BROWN, Layout.Alignment.ALIGN_NORMAL, 1.34f)
    val by = y + 30f + ((bottom - y - 40f) - body.height) / 2f
    drawLayout(c, body, left, by)
    stamp(c, w - 120f - stampR, h - 110f - stampR, stampR, f)
    owlSignature(c, ctx, left, h - 92f, f, ArtPalette.BROWN_SOFT, Paint.Align.LEFT, w)
}

private fun stamp(c: Canvas, x: Float, y: Float, r: Float, f: Fonts) {
    c.save()
    c.rotate(-14f, x, y)
    val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = ArtPalette.STAMP_RED; alpha = 215 }
    c.drawCircle(x, y, r, ink.apply { strokeWidth = 6f })
    c.drawCircle(x, y, r - 46f, ink.apply { strokeWidth = 3f })
    val ring = Path().apply { addCircle(x, y, r - 30f, Path.Direction.CW) }
    val tp = textPaint(f.heavy, 22f, ArtPalette.STAMP_RED).apply { alpha = 215; letterSpacing = 0.1f }
    c.drawTextOnPath("★ READ & LOVED ★ ZEUSREADER", ring, 0f, 8f, tp)
    val date = SimpleDateFormat("dd MMM yyyy", Locale.ENGLISH).format(Date()).uppercase()
    c.drawText(date, x, y + 9f, textPaint(f.heavy, 21f, ArtPalette.STAMP_RED).apply { alpha = 215; textAlign = Paint.Align.CENTER })
    c.restore()
}

private fun owlFrame(c: Canvas, w: Int, h: Int, tall: Float, text: String, cr: Credit, f: Fonts, a: CardAccent, ctx: Context?) {
    c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), a.strong, a.soft, Shader.TileMode.CLAMP) })
    glowAt(c, w * 0.85f, h * 0.12f, w * 0.5f, 0x55FFFFFF)
    glowAt(c, w * 0.1f, h * 0.9f, w * 0.6f, 0x44FFFFFF)
    val owlSize = 760f
    val cardTop = if (tall > 1.5f) h * 0.26f else 300f
    // Bolt stands behind the card so only his head and shoulders peek over the top edge.
    owlBitmap(ctx, withBook = false)?.let { owl -> drawOwl(c, owl, w / 2f - owlSize / 2f, cardTop - owlSize * 0.545f, owlSize) }
    val card = RectF(70f, cardTop, w - 70f, h - 130f)
    c.drawRoundRect(card, 52f, 52f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ArtPalette.WHITE; setShadowLayer(40f, 0f, 18f, ArtPalette.SHADOW) })
    val maxW = (card.width() - 150f).toInt()
    val attrH = creditHeight(cr)
    val body = fitText(text, f.serif, maxW, (card.height() - 170f - attrH - 70f).toInt(), if (tall > 1.5f) 84f else 64f, ArtPalette.INK, Layout.Alignment.ALIGN_CENTER, 1.3f)
    val blockH = 70f + body.height + 52f + attrH
    var y = card.top + (card.height() - blockH) / 2f
    c.drawText("“", w / 2f, y + 96f, textPaint(f.serif, 150f, a.strong).apply { textAlign = Paint.Align.CENTER })
    y += 70f
    drawLayout(c, body, w / 2f - body.width / 2f, y)
    y += body.height + 52f
    drawCredit(c, cr, w / 2f, y, maxW.toFloat(), f, ArtPalette.INK, ArtPalette.INK_SOFT, Paint.Align.CENTER)
    val brand = textPaint(f.heavy, 28f, ArtPalette.INK).apply { letterSpacing = 0.2f; textAlign = Paint.Align.CENTER }
    c.drawText("ZEUSREADER", w / 2f, h - 56f, brand)
}

/* ------------------------------------------------------------------ shared pieces */

private fun creditHeight(cr: Credit): Float = (if (cr.author.isNotBlank()) 44f else 0f) + (if (cr.title.isNotBlank()) 46f else 0f)

/** "AUTHOR NAME" in tracked caps, then the book title in italic serif beneath. */
private fun drawCredit(c: Canvas, cr: Credit, x: Float, top: Float, maxW: Float, f: Fonts, ink: Int, soft: Int, align: Paint.Align, dash: Boolean = false) {
    var y = top
    if (cr.author.isNotBlank()) {
        val p = textPaint(f.heavy, 30f, ink).apply { letterSpacing = 0.14f; textAlign = align }
        val label = (if (dash) "— " else "") + cr.author.uppercase()
        c.drawText(ellipsize(label, p, maxW), x, y + 30f, p)
        y += 44f
    }
    if (cr.title.isNotBlank()) {
        val p = textPaint(f.italic, 34f, soft).apply { textAlign = align }
        c.drawText(ellipsize(cr.title, p, maxW), x, y + 34f, p)
    }
}

/** Small Bolt + wordmark: the signature on every card. */
private fun owlSignature(c: Canvas, ctx: Context?, x: Float, baseline: Float, f: Fonts, color: Int, align: Paint.Align, w: Int) {
    val owl = owlBitmap(ctx, withBook = false)
    val label = textPaint(f.heavy, 24f, color).apply { letterSpacing = 0.2f }
    val text = "ZEUSREADER"
    val tw = label.measureText(text)
    val owlSize = 96f
    val total = (if (owl != null) owlSize * 0.62f + 10f else 0f) + tw
    val startX = when (align) { Paint.Align.CENTER -> w / 2f - total / 2f; Paint.Align.RIGHT -> x - total; else -> x }
    var cx = startX
    if (owl != null) {
        // Crop the frame's empty margins so the little owl lines up with the text.
        drawOwl(c, owl, cx - owlSize * 0.19f, baseline - owlSize * 0.86f, owlSize)
        cx += owlSize * 0.62f + 10f
    }
    c.drawText(text, cx, baseline, label)
}

private fun drawOwl(c: Canvas, owl: Bitmap, left: Float, top: Float, size: Float) {
    c.drawBitmap(owl, null, RectF(left, top, left + size, top + size), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
}

@Volatile private var owlPlain: Bitmap? = null
@Volatile private var owlReading: Bitmap? = null

/** Bolt's front frame from the 3D renders (optionally holding the open book). */
private fun owlBitmap(ctx: Context?, withBook: Boolean): Bitmap? {
    if (ctx == null) return null
    (if (withBook) owlReading else owlPlain)?.let { return it }
    return runCatching {
        val base = ctx.assets.open("owl/owl/classic/00.webp").use { BitmapFactory.decodeStream(it) } ?: return null
        val out = base.copy(Bitmap.Config.ARGB_8888, true)
        if (withBook) {
            ctx.assets.open("owl/acc/relic_book/00.webp").use { BitmapFactory.decodeStream(it) }?.let { book ->
                Canvas(out).drawBitmap(book, null, Rect(0, 0, out.width, out.height), Paint(Paint.FILTER_BITMAP_FLAG))
            }
        }
        out.also { if (withBook) owlReading = it else owlPlain = it }
    }.getOrNull()
}

private fun font(context: Context?, res: Int, fallback: Typeface): Typeface =
    context?.let { runCatching { ResourcesCompat.getFont(it, res) }.getOrNull() } ?: fallback

private fun textPaint(tf: Typeface, size: Float, color: Int) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = tf; textSize = size; this.color = color }

private fun grain(c: Canvas, w: Int, h: Int, n: Int) {
    val rnd = Random(11)
    val p = Paint().apply { color = ArtPalette.GRAIN }
    repeat(n) { c.drawPoint(rnd.nextFloat() * w, rnd.nextFloat() * h, p) }
}

private fun glowAt(c: Canvas, x: Float, y: Float, r: Float, color: Int) {
    c.drawCircle(x, y, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = RadialGradient(x, y, r, color, 0, Shader.TileMode.CLAMP) })
}

private fun ellipsize(text: String, p: TextPaint, max: Float) = TextUtils.ellipsize(text, p, max, TextUtils.TruncateAt.END).toString()

private fun layoutOf(text: CharSequence, p: TextPaint, maxW: Int, align: Layout.Alignment, spacing: Float, justify: Boolean = false, add: Float = 0f): StaticLayout {
    val b = StaticLayout.Builder.obtain(text, 0, text.length, p, maxW)
        .setAlignment(align)
        .setLineSpacing(add, spacing)
        .setIncludePad(false)
        .setBreakStrategy(Layout.BREAK_STRATEGY_HIGH_QUALITY)
        .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
    if (justify && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) b.setJustificationMode(Layout.JUSTIFICATION_MODE_INTER_WORD)
    return b.build()
}

/** Largest font size (down to 30 px) at which [text] fits in [maxW]×[maxH]; trims with "…" only as a last resort. */
private fun fitText(text: String, tf: Typeface, maxW: Int, maxH: Int, start: Float, color: Int, align: Layout.Alignment, spacing: Float): StaticLayout {
    var size = start
    var shown = text.trim()
    while (true) {
        val l = layoutOf(shown, textPaint(tf, size, color), maxW, align, spacing)
        if (l.height <= maxH) return l
        if (size > 30f) size -= 2f else {
            if (shown.length < 40) return l
            shown = shown.take((shown.length * 0.88f).toInt()).trimEnd() + "…"
        }
    }
}

private fun drawLayout(c: Canvas, l: StaticLayout, x: Float, y: Float) {
    c.save(); c.translate(x, y); l.draw(c); c.restore()
}

/** True when the design will have to shrink the quote a lot (studio shows a gentle hint). */
fun quoteIsLong(text: String): Boolean = cleanQuoteText(text).length > 420
