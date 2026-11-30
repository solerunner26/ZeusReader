package com.solerunner26.zeusreader.ui.passages

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import com.solerunner26.zeusreader.R
import kotlin.random.Random

/** Share-card designs. Every one carries the book, the author and a gentle "keep reading" footer. */
enum class ArtStyle(val label: String) {
    MIDNIGHT_GOLD("Night & Gold"),
    SUNRISE("Sunrise"),
    INK_PAPER("Ink & Paper"),
    TITLE_GLOW("Book title"),
    POLAROID("Polaroid")
}

private const val WHITE = 0xFFFFFFFF.toInt()

/**
 * Renders an artistic quote card (1080 px wide). Pure Android canvas, works offline, in any language
 * (Hindi/Gujarati get Noto Serif). Text shrinks to fit; very long quotes are trimmed with "…".
 */
fun renderArtCard(context: Context?, q: QuoteShare, style: ArtStyle, size: CardSize = CardSize.PORTRAIT_4_5, cover: Bitmap? = null): Bitmap {
    val w = size.widthPx
    val h = size.heightPx
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val lang = when {
        q.text.any { it in '઀'..'૿' } -> "gu"
        q.text.any { it in 'ऀ'..'ॿ' } -> "hi"
        else -> q.language
    }
    val serif = font(context, if (lang == "hi") R.font.noto_serif_devanagari_regular else if (lang == "gu") R.font.noto_serif_gujarati_regular else R.font.fraunces_regular, Typeface.SERIF)
    val serifItalic = if (lang == "en") font(context, R.font.fraunces_italic, Typeface.SERIF) else serif
    val sansBold = font(context, R.font.plus_jakarta_extrabold, Typeface.DEFAULT_BOLD)
    val sans = font(context, R.font.plus_jakarta_semibold, Typeface.DEFAULT)
    val pad = w * 0.09f

    when (style) {
        ArtStyle.MIDNIGHT_GOLD -> {
            gradient(c, w, h, intArrayOf(0xFF0B1026.toInt(), 0xFF141B3D.toInt(), 0xFF05060D.toInt()))
            glow(c, w * 0.8f, h * 0.15f, w * 0.7f, 0x55C9A227)
            stars(c, w, h, 0x66FFFFFF, 70)
            val gold = 0xFFD9B45A.toInt()
            val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.style = Paint.Style.STROKE; strokeWidth = 3f; color = gold }
            c.drawRoundRect(RectF(pad * 0.45f, pad * 0.45f, w - pad * 0.45f, h - pad * 0.45f), 28f, 28f, frame)
            c.drawRoundRect(RectF(pad * 0.6f, pad * 0.6f, w - pad * 0.6f, h - pad * 0.6f), 22f, 22f, frame.apply { strokeWidth = 1.2f; alpha = 140 })
            centeredText(c, "✦ ✦ ✦", w / 2f, pad * 1.55f, sans, 30f, gold)
            val body = fitText(q.text, serifItalic, (w - pad * 2.4f).toInt(), (h * 0.52f).toInt(), 62f, WHITE, Layout.Alignment.ALIGN_CENTER, 1.32f)
            drawLayoutCentered(c, body, w, h * 0.46f)
            val y = h * 0.46f + body.height / 2f + 70f
            centeredText(c, "— ❦ —", w / 2f, y, serif, 34f, gold)
            centeredText(c, q.author.ifBlank { "" }, w / 2f, y + 64f, sansBold, 36f, gold, letterSpacing = 0.08f)
            centeredText(c, q.bookTitle, w / 2f, y + 112f, serifItalic, 30f, 0xCCFFFFFF.toInt())
            footer(c, w, h, pad, sans, 0xB3FFFFFF.toInt(), gold)
        }

        ArtStyle.SUNRISE -> {
            gradient(c, w, h, intArrayOf(0xFFFF7A00.toInt(), 0xFFFF3D7F.toInt(), 0xFF6D28D9.toInt()), diagonal = true)
            glow(c, w * 0.15f, h * 0.1f, w * 0.6f, 0x66FFD54F)
            glow(c, w * 0.95f, h * 0.85f, w * 0.7f, 0x553B82F6)
            centeredText(c, "“", w * 0.22f, h * 0.36f, sansBold, w * 0.55f, 0x2EFFFFFF)
            val body = fitText(q.text, if (lang == "en") sansBold else serif, (w - pad * 2f).toInt(), (h * 0.55f).toInt(), 70f, WHITE, Layout.Alignment.ALIGN_NORMAL, 1.22f)
            val top = maxOf(h * 0.2f, (h - body.height - 180f) / 2f)
            c.save(); c.translate(pad, top); body.draw(c); c.restore()
            val y = top + body.height + 70f
            val pill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFFFFF }
            val by = "— ${q.author.ifBlank { q.bookTitle }}"
            val tp = textPaint(sansBold, 34f, WHITE)
            c.drawRoundRect(RectF(pad, y - 44f, pad + tp.measureText(by) + 56f, y + 22f), 40f, 40f, pill)
            c.drawText(by, pad + 28f, y, tp)
            if (q.author.isNotBlank()) c.drawText(ellipsize(q.bookTitle, textPaint(sans, 30f, 0xE6FFFFFF.toInt()), w - pad * 2f), pad, y + 72f, textPaint(sans, 30f, 0xE6FFFFFF.toInt()))
            footer(c, w, h, pad, sans, 0xCCFFFFFF.toInt(), WHITE)
        }

        ArtStyle.INK_PAPER -> {
            c.drawColor(com.solerunner26.zeusreader.ui.theme.ArtPalette.PAPER)
            paperGrain(c, w, h)
            val ink = 0xFF23211F.toInt()
            val red = 0xFFB23A2E.toInt()
            val rule = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; strokeWidth = 2f; alpha = 120 }
            c.drawLine(pad, pad * 1.6f, w - pad, pad * 1.6f, rule)
            c.drawText(q.bookTitle.uppercase(), pad, pad * 1.35f, textPaint(sans, 26f, ink).apply { letterSpacing = 0.18f; alpha = 190 })
            val body = fitText(q.text, serif, (w - pad * 2f).toInt(), (h * 0.56f).toInt(), 60f, ink, Layout.Alignment.ALIGN_NORMAL, 1.38f)
            val top = maxOf(h * 0.2f, (h - body.height - 160f) / 2f)
            c.save(); c.translate(pad, top); body.draw(c); c.restore()
            val y = top + body.height + 80f
            c.drawText("— ${q.author.ifBlank { "Unknown" }}", pad, y, textPaint(serifItalic, 38f, ink))
            // Wax seal with the author's initial
            val sealX = w - pad - 70f
            val sealY = h - pad - 150f
            c.drawCircle(sealX, sealY, 72f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = red })
            c.drawCircle(sealX, sealY, 56f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.style = Paint.Style.STROKE; strokeWidth = 3f; color = 0x66FFFFFF })
            centeredText(c, (q.author.firstOrNull() ?: q.bookTitle.firstOrNull() ?: 'Z').uppercase(), sealX, sealY + 22f, serif, 60f, 0xFFF6EEDC.toInt())
            footer(c, w, h, pad, sans, 0x99231F1C.toInt(), red)
        }

        ArtStyle.TITLE_GLOW -> {
            return renderShareCardBitmap(context, q.text, q.bookTitle, q.author, lang, 30f, CardStyle.TITLE_BLUR, size, cover).bitmap
        }

        ArtStyle.POLAROID -> {
            gradient(c, w, h, intArrayOf(0xFF1E1B2E.toInt(), 0xFF2B2640.toInt()))
            stars(c, w, h, 0x33FFFFFF, 40)
            val photoW = w * 0.48f
            val photoH = photoW * 1.05f
            c.save()
            c.rotate(-4f, w / 2f, h * 0.27f)
            val frame = RectF(w / 2f - photoW / 2f - 22f, h * 0.06f, w / 2f + photoW / 2f + 22f, h * 0.06f + photoH + 110f)
            c.drawRoundRect(frame, 10f, 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFAFAF7.toInt(); setShadowLayer(30f, 0f, 14f, 0x66000000) })
            val photo = RectF(frame.left + 22f, frame.top + 22f, frame.right - 22f, frame.top + 22f + photoH)
            if (cover != null) {
                c.drawBitmap(cover, centerCrop(cover, photo.width() / photo.height()), photo, Paint(Paint.FILTER_BITMAP_FLAG))
            } else {
                c.drawRect(photo, Paint().apply { shader = LinearGradient(photo.left, photo.top, photo.right, photo.bottom, 0xFFFF7A00.toInt(), 0xFF6D28D9.toInt(), Shader.TileMode.CLAMP) })
                val t = fitText(q.bookTitle, sansBold, (photo.width() - 60f).toInt(), (photo.height() - 60f).toInt(), 64f, WHITE, Layout.Alignment.ALIGN_CENTER, 1.1f)
                c.save(); c.translate(photo.left + 30f, photo.centerY() - t.height / 2f); t.draw(c); c.restore()
            }
            centeredText(c, ellipsize(q.bookTitle, textPaint(serifItalic, 34f, 0xFF333333.toInt()), photo.width()), w / 2f, frame.bottom - 40f, serifItalic, 34f, 0xFF333333.toInt())
            c.restore()
            val body = fitText(q.text, serif, (w - pad * 2f).toInt(), (h * 0.24f).toInt(), 50f, WHITE, Layout.Alignment.ALIGN_CENTER, 1.3f)
            drawLayoutCentered(c, body, w, h * 0.76f)
            centeredText(c, if (q.author.isNotBlank()) "— ${q.author}" else "", w / 2f, h * 0.76f + body.height / 2f + 56f, sansBold, 32f, 0xFFFFC56B.toInt())
            footer(c, w, h, pad, sans, 0xB3FFFFFF.toInt(), 0xFFFFC56B.toInt())
        }
    }
    return bmp
}

private fun font(context: Context?, res: Int, fallback: Typeface): Typeface =
    context?.let { runCatching { ResourcesCompat.getFont(it, res) }.getOrNull() } ?: fallback

private fun textPaint(tf: Typeface, size: Float, color: Int) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = tf; textSize = size; this.color = color }

private fun gradient(c: Canvas, w: Int, h: Int, colors: IntArray, diagonal: Boolean = false) {
    c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply {
        shader = LinearGradient(0f, 0f, if (diagonal) w.toFloat() else 0f, h.toFloat(), colors, null, Shader.TileMode.CLAMP)
    })
}

private fun glow(c: Canvas, x: Float, y: Float, r: Float, color: Int) {
    c.drawCircle(x, y, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = RadialGradient(x, y, r, color, 0, Shader.TileMode.CLAMP) })
}

private fun stars(c: Canvas, w: Int, h: Int, color: Int, n: Int) {
    val rnd = Random(7)
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; maskFilter = BlurMaskFilter(1.5f, BlurMaskFilter.Blur.NORMAL) }
    repeat(n) { c.drawCircle(rnd.nextFloat() * w, rnd.nextFloat() * h, 1f + rnd.nextFloat() * 2.4f, p) }
}

private fun paperGrain(c: Canvas, w: Int, h: Int) {
    val rnd = Random(11)
    val p = Paint().apply { color = 0x14000000 }
    repeat(5000) { c.drawPoint(rnd.nextFloat() * w, rnd.nextFloat() * h, p) }
    c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply {
        shader = RadialGradient(w / 2f, h / 2f, h * 0.75f, 0, 0x22704A1E, Shader.TileMode.CLAMP)
    })
}

private fun centeredText(c: Canvas, text: String, x: Float, y: Float, tf: Typeface, size: Float, color: Int, letterSpacing: Float = 0f) {
    if (text.isBlank()) return
    val p = textPaint(tf, size, color).apply { this.letterSpacing = letterSpacing; textAlign = Paint.Align.CENTER }
    c.drawText(text, x, y, p)
}

private fun ellipsize(text: String, p: TextPaint, max: Float) = android.text.TextUtils.ellipsize(text, p, max, android.text.TextUtils.TruncateAt.END).toString()

/** Largest font size (down to 26 px) at which [text] fits in [maxW]×[maxH]. */
private fun fitText(text: String, tf: Typeface, maxW: Int, maxH: Int, start: Float, color: Int, align: Layout.Alignment, spacing: Float): StaticLayout {
    var size = start
    var shown = text.trim()
    while (true) {
        val p = textPaint(tf, size, color)
        val l = StaticLayout.Builder.obtain(shown, 0, shown.length, p, maxW).setAlignment(align).setLineSpacing(0f, spacing).setIncludePad(false).build()
        if (l.height <= maxH) return l
        if (size > 26f) size -= 3f else {
            if (shown.length < 40) return l
            shown = shown.take((shown.length * 0.85f).toInt()).trimEnd() + "…"
        }
    }
}

private fun drawLayoutCentered(c: Canvas, l: StaticLayout, w: Int, centerY: Float) {
    c.save(); c.translate((w - l.width) / 2f, centerY - l.height / 2f); l.draw(c); c.restore()
}

private fun centerCrop(src: Bitmap, aspect: Float): Rect {
    val srcAspect = src.width.toFloat() / src.height
    return if (srcAspect > aspect) {
        val cw = (src.height * aspect).toInt()
        Rect((src.width - cw) / 2, 0, (src.width + cw) / 2, src.height)
    } else {
        val ch = (src.width / aspect).toInt()
        Rect(0, (src.height - ch) / 2, src.width, (src.height + ch) / 2)
    }
}

/** Footer on every card: brand + a nudge to keep reading. */
private fun footer(c: Canvas, w: Int, h: Int, pad: Float, tf: Typeface, color: Int, accent: Int) {
    val y = h - pad * 0.95f
    val brand = textPaint(tf, 26f, accent).apply { letterSpacing = 0.14f }
    c.drawText("ZEUSREADER", pad, y, brand)
    val nudge = textPaint(tf, 24f, color).apply { textAlign = Paint.Align.RIGHT }
    c.drawText("Found a line you love? Keep reading.", w - pad, y, nudge)
}
