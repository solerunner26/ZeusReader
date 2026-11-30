package com.solerunner26.zeusreader.reader.pdf

import android.graphics.Bitmap
import com.artifex.mupdf.fitz.Cookie
import com.artifex.mupdf.fitz.Document
import com.artifex.mupdf.fitz.Matrix
import com.artifex.mupdf.fitz.Outline
import com.artifex.mupdf.fitz.android.AndroidDrawDevice
import com.solerunner26.zeusreader.reader.core.ReaderCapabilities
import com.solerunner26.zeusreader.reader.core.ReaderEngine
import com.solerunner26.zeusreader.reader.core.ReaderEngineType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class PdfOutlineEntry(
    val title: String,
    val pageIndex: Int,
    val depth: Int
)

data class PdfSearchHit(
    val pageIndex: Int,
    val matchCount: Int
)

data class NormalizedSearchQuad(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

interface PdfSession : ReaderEngine, AutoCloseable {
    val pageCount: Int
    suspend fun renderPage(pageIndex: Int, targetWidthPx: Int, autoCropMargins: Boolean = false): Result<Bitmap>
    suspend fun extractReflowedPageText(pageIndex: Int): Result<String>
    suspend fun loadOutline(): List<PdfOutlineEntry>
    suspend fun searchText(query: String, maxHits: Int = 50): List<PdfSearchHit>
    suspend fun findNormalizedSearchQuads(pageIndex: Int, query: String): List<NormalizedSearchQuad> = emptyList()

    /** Word under a point given as fractions (0..1) of the page, with its sentence; null on blank space. */
    suspend fun wordAt(pageIndex: Int, normalizedX: Float, normalizedY: Float): PdfWordHit? = null
}

/** Page size in PDF points. */
data class PdfPageSize(val width: Float, val height: Float) {
    val aspect: Float get() = if (height <= 0f) 0.7f else width / height
}

/** One letter on a page with its box as page fractions (0..1); [line] groups letters of one text line. */
data class PdfTextChar(val code: Int, val left: Float, val top: Float, val right: Float, val bottom: Float, val line: Int, val block: Int)

/** Every letter of a page in reading order, for on-page selection, highlights and tap-a-word. */
data class PdfPageText(val chars: List<PdfTextChar>) {
    /** Text of letters [from]..[to] (inclusive), with spaces between lines and blank lines between blocks. */
    fun textBetween(from: Int, to: Int): String {
        if (chars.isEmpty()) return ""
        val a = from.coerceIn(0, chars.lastIndex)
        val b = to.coerceIn(0, chars.lastIndex)
        val sb = StringBuilder()
        for (i in minOf(a, b)..maxOf(a, b)) {
            val ch = chars[i]
            if (i > minOf(a, b)) {
                val prev = chars[i - 1]
                if (prev.block != ch.block) sb.append("\n") else if (prev.line != ch.line && !sb.endsWith(" ") && !sb.endsWith("-")) sb.append(' ')
                if (prev.line != ch.line && sb.endsWith("-")) sb.setLength(sb.length - 1)
            }
            sb.appendCodePoint(ch.code)
        }
        return com.solerunner26.zeusreader.text.IndicText.clean(sb.toString().replace(Regex("[ \\t]+"), " ").trim())
    }

    /** Index of the letter under (or nearest on the same line to) a point, or -1 when nothing is close. */
    fun charAt(x: Float, y: Float, slop: Float = 0.012f): Int {
        var best = -1
        var bestDist = Float.MAX_VALUE
        chars.forEachIndexed { i, c ->
            if (y < c.top - slop || y > c.bottom + slop) return@forEachIndexed
            val dx = when {
                x < c.left -> c.left - x
                x > c.right -> x - c.right
                else -> 0f
            }
            val dy = when {
                y < c.top -> c.top - y
                y > c.bottom -> y - c.bottom
                else -> 0f
            }
            val d = dx + dy * 2f
            if (d < bestDist) {
                bestDist = d
                best = i
            }
        }
        return if (bestDist <= slop * 3f) best else -1
    }

    /** Letter range of the word containing letter [i]. */
    fun wordRange(i: Int): IntRange {
        if (i !in chars.indices || !isWordCode(chars[i].code)) return IntRange.EMPTY
        var a = i
        var b = i
        while (a > 0 && chars[a - 1].line == chars[i].line && isWordCode(chars[a - 1].code)) a--
        while (b < chars.lastIndex && chars[b + 1].line == chars[i].line && isWordCode(chars[b + 1].code)) b++
        return a..b
    }

    /** One box per line covering letters [from]..[to] — what a selection or highlight paints. */
    fun lineBoxes(from: Int, to: Int): List<NormalizedSearchQuad> {
        if (chars.isEmpty()) return emptyList()
        val a = minOf(from, to).coerceIn(0, chars.lastIndex)
        val b = maxOf(from, to).coerceIn(0, chars.lastIndex)
        return (a..b).groupBy { chars[it].line }.values.map { idx ->
            NormalizedSearchQuad(idx.minOf { chars[it].left }, idx.minOf { chars[it].top }, idx.maxOf { chars[it].right }, idx.maxOf { chars[it].bottom })
        }
    }

    /** Sentence around letter [i] (for quotes and translation). */
    fun sentenceAt(i: Int): String {
        if (i !in chars.indices) return ""
        val blockIdx = chars[i].block
        val first = chars.indexOfFirst { it.block == blockIdx }
        val last = chars.indexOfLast { it.block == blockIdx }
        val blockText = textBetween(first, last)
        val prefix = textBetween(first, i).length
        return MuPdfDocumentSession.sentenceAround(blockText, (prefix - 1).coerceAtLeast(0))
    }

    companion object {
        fun isWordCode(c: Int): Boolean = Character.isLetterOrDigit(c) || c == '\''.code || c == 0x2019 || c == '-'.code
    }
}

/** A word found on a PDF page by [PdfSession.wordAt]; [bounds] are page fractions. */
data class PdfWordHit(
    val word: String,
    val sentence: String,
    val bounds: NormalizedSearchQuad
)

/**
 * MuPDF-backed PDF renderer with:
 * - Serialized native access via [Mutex]
 * - Max 3 cached page bitmaps + 48 MB memory budget via [PageBitmapCache]
 * - Per-page decoded-bitmap budget downsampling, optional auto-crop, structured-text reflow,
 *   and [OutOfMemoryError] recovery.
 */
class MuPdfDocumentSession(
    private val filePath: String,
    private val cache: PageBitmapCache<Bitmap> = PageBitmapCache.forAndroidBitmaps(),
    private val maxSinglePageBytes: Long = MAX_SINGLE_PAGE_BITMAP_BYTES
) : PdfSession {

    override val engineType: ReaderEngineType = ReaderEngineType.PDF_MUPDF
    override val capabilities: ReaderCapabilities = ReaderCapabilities.PDF

    private val mutex = Mutex()
    private var document: Document? = null
    private var cachedPageCount: Int = -1

    override val pageCount: Int
        get() = cachedPageCount.coerceAtLeast(0)

    suspend fun open(): Result<Int> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                val doc = document ?: Document.openDocument(filePath).also { document = it }
                val count = doc.countPages()
                cachedPageCount = count
                count
            }
        }
    }

    override suspend fun renderPage(
        pageIndex: Int,
        targetWidthPx: Int,
        autoCropMargins: Boolean
    ): Result<Bitmap> = withContext(Dispatchers.IO) {
        val cacheKey = if (autoCropMargins) -(pageIndex + 1) else pageIndex
        cache.get(cacheKey)?.let { existing ->
            if (!existing.isRecycled) return@withContext Result.success(existing)
        }

        mutex.withLock {
            cache.get(cacheKey)?.let { existing ->
                if (!existing.isRecycled) return@withLock Result.success(existing)
            }

            try {
                val doc = document ?: Document.openDocument(filePath).also {
                    document = it
                    cachedPageCount = it.countPages()
                }
                val count = if (cachedPageCount >= 0) cachedPageCount else doc.countPages().also { cachedPageCount = it }
                if (pageIndex < 0 || pageIndex >= count) {
                    return@withLock Result.failure(IndexOutOfBoundsException("Invalid page $pageIndex of $count"))
                }

                val page = doc.loadPage(pageIndex)
                var drawDevice: AndroidDrawDevice? = null
                try {
                    val bounds = page.bounds
                    val pageW = max(1f, bounds.x1 - bounds.x0)
                    val pageH = max(1f, bounds.y1 - bounds.y0)

                    val (outW, outH) = computeBoundedDimensions(
                        pageWidthPts = pageW,
                        pageHeightPts = pageH,
                        requestedWidthPx = targetWidthPx,
                        maxBytes = maxSinglePageBytes
                    )
                    val scale = outW.toFloat() / pageW

                    val rawBitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                    val ctm = Matrix(scale, scale).translate(-bounds.x0, -bounds.y0)
                    drawDevice = AndroidDrawDevice(rawBitmap, 0, 0, 0, 0, outW, outH)
                    page.run(drawDevice, ctm, Cookie())
                    drawDevice.close()

                    val finalBitmap = if (autoCropMargins) cropLightMargins(rawBitmap) else rawBitmap
                    cache.put(cacheKey, finalBitmap)
                    Result.success(finalBitmap)
                } finally {
                    runCatching { drawDevice?.destroy() }
                    runCatching { page.destroy() }
                }
            } catch (oom: OutOfMemoryError) {
                cache.evictAll()
                Result.failure(IllegalStateException("Insufficient memory to decode PDF page", oom))
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }
    }

    override suspend fun extractReflowedPageText(pageIndex: Int): Result<String> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                val doc = document ?: Document.openDocument(filePath).also {
                    document = it
                    cachedPageCount = it.countPages()
                }
                val count = if (cachedPageCount >= 0) cachedPageCount else doc.countPages()
                if (pageIndex < 0 || pageIndex >= count) {
                    error("Invalid page $pageIndex")
                }
                val page = doc.loadPage(pageIndex)
                var sText: com.artifex.mupdf.fitz.StructuredText? = null
                try {
                    sText = page.toStructuredText()
                    val blocks = sText.blocks ?: emptyArray()
                    val paragraphs = blocks.mapNotNull { block ->
                        val lines = block.lines?.mapNotNull { line ->
                            line.chars?.joinToString("") { ch -> ch.c.toChar().toString() }?.trim()
                        }.orEmpty().filter { it.isNotBlank() }
                        if (lines.isEmpty()) null else dehyphenateLines(lines)
                    }
                    paragraphs.joinToString("\n\n").ifBlank {
                        "No selectable text detected on this page (scanned image)."
                    }
                } finally {
                    runCatching { sText?.destroy() }
                    runCatching { page.destroy() }
                }
            }
        }
    }

    override suspend fun loadOutline(): List<PdfOutlineEntry> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val doc = document ?: return@withLock emptyList()
            val out = mutableListOf<PdfOutlineEntry>()
            fun walk(nodes: Array<Outline>?, depth: Int) {
                if (nodes == null) return
                for (node in nodes) {
                    val loc = runCatching { doc.resolveLink(node) }.getOrNull()
                    val pageIdx = loc?.page ?: 0
                    if (!node.title.isNullOrBlank()) {
                        out.add(PdfOutlineEntry(title = node.title, pageIndex = pageIdx, depth = depth))
                    }
                    walk(node.down, depth + 1)
                }
            }
            runCatching { walk(doc.loadOutline(), 0) }
            out
        }
    }

    override suspend fun searchText(query: String, maxHits: Int): List<PdfSearchHit> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        mutex.withLock {
            val doc = document ?: return@withLock emptyList()
            val count = if (cachedPageCount >= 0) cachedPageCount else doc.countPages()
            val hits = mutableListOf<PdfSearchHit>()
            for (idx in 0 until count) {
                if (hits.size >= maxHits) break
                val page = doc.loadPage(idx)
                try {
                    val quads = page.search(query)
                    if (!quads.isNullOrEmpty()) {
                        hits.add(PdfSearchHit(pageIndex = idx, matchCount = quads.size))
                    }
                } finally {
                    runCatching { page.destroy() }
                }
            }
            hits
        }
    }

    override suspend fun findNormalizedSearchQuads(pageIndex: Int, query: String): List<NormalizedSearchQuad> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()
            mutex.withLock {
                val doc = document ?: return@withLock emptyList()
                val count = if (cachedPageCount >= 0) cachedPageCount else doc.countPages()
                if (pageIndex < 0 || pageIndex >= count) return@withLock emptyList()
                val page = doc.loadPage(pageIndex)
                try {
                    val bounds = page.bounds
                    val w = max(1f, bounds.x1 - bounds.x0)
                    val h = max(1f, bounds.y1 - bounds.y0)
                    val hits = page.search(query) ?: return@withContext emptyList()
                    hits.flatMap { it.toList() }.map { q ->
                        val r = q.toRect()
                        NormalizedSearchQuad(
                            left = ((r.x0 - bounds.x0) / w).coerceIn(0f, 1f),
                            top = ((r.y0 - bounds.y0) / h).coerceIn(0f, 1f),
                            right = ((r.x1 - bounds.x0) / w).coerceIn(0f, 1f),
                            bottom = ((r.y1 - bounds.y0) / h).coerceIn(0f, 1f)
                        )
                    }
                } finally {
                    runCatching { page.destroy() }
                }
            }
        }

    /** Size of one page in points (cheap; loads only that page's bounds). */
    suspend fun pageSize(pageIndex: Int): PdfPageSize? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val doc = document ?: return@withLock null
            val count = if (cachedPageCount >= 0) cachedPageCount else doc.countPages()
            if (pageIndex < 0 || pageIndex >= count) return@withLock null
            val page = doc.loadPage(pageIndex)
            try {
                val b = page.bounds
                PdfPageSize(max(1f, b.x1 - b.x0), max(1f, b.y1 - b.y0))
            } catch (t: Throwable) {
                null
            } finally {
                runCatching { page.destroy() }
            }
        }
    }

    /**
     * Renders only part of a page (fractions [left]..[right], [top]..[bottom]) into an [outW]×[outH] bitmap —
     * used for sharp zoom tiles. Not cached: the viewer keeps its own tiles.
     */
    suspend fun renderRegion(pageIndex: Int, outW: Int, outH: Int, left: Float, top: Float, right: Float, bottom: Float): Bitmap? =
        withContext(Dispatchers.IO) {
            if (outW <= 0 || outH <= 0 || right <= left || bottom <= top) return@withContext null
            if (outW.toLong() * outH * 4 > maxSinglePageBytes) return@withContext null
            mutex.withLock {
                val doc = document ?: return@withLock null
                val count = if (cachedPageCount >= 0) cachedPageCount else doc.countPages()
                if (pageIndex < 0 || pageIndex >= count) return@withLock null
                val page = doc.loadPage(pageIndex)
                var device: AndroidDrawDevice? = null
                try {
                    val b = page.bounds
                    val w = max(1f, b.x1 - b.x0)
                    val h = max(1f, b.y1 - b.y0)
                    val scale = outW / (w * (right - left))
                    val bitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(android.graphics.Color.WHITE)
                    val ctm = Matrix(scale, scale).translate(-(b.x0 + left * w), -(b.y0 + top * h))
                    device = AndroidDrawDevice(bitmap, 0, 0, 0, 0, outW, outH)
                    page.run(device, ctm, Cookie())
                    device.close()
                    bitmap
                } catch (oom: OutOfMemoryError) {
                    null
                } catch (t: Throwable) {
                    null
                } finally {
                    runCatching { device?.destroy() }
                    runCatching { page.destroy() }
                }
            }
        }

    /** Every letter of a page with its position (page fractions), in reading order. */
    suspend fun pageText(pageIndex: Int): PdfPageText = withContext(Dispatchers.IO) {
        mutex.withLock {
            val doc = document ?: return@withLock PdfPageText(emptyList())
            val count = if (cachedPageCount >= 0) cachedPageCount else doc.countPages()
            if (pageIndex < 0 || pageIndex >= count) return@withLock PdfPageText(emptyList())
            val page = doc.loadPage(pageIndex)
            var sText: com.artifex.mupdf.fitz.StructuredText? = null
            try {
                val b = page.bounds
                val w = max(1f, b.x1 - b.x0)
                val h = max(1f, b.y1 - b.y0)
                sText = page.toStructuredText()
                val out = ArrayList<PdfTextChar>()
                var lineNo = 0
                (sText.blocks ?: emptyArray()).forEachIndexed { blockNo, block ->
                    block.lines?.forEach { line ->
                        line.chars?.forEach { ch ->
                            val r = ch.quad.toRect()
                            out.add(
                                PdfTextChar(
                                    code = ch.c,
                                    left = ((r.x0 - b.x0) / w).coerceIn(0f, 1f),
                                    top = ((r.y0 - b.y0) / h).coerceIn(0f, 1f),
                                    right = ((r.x1 - b.x0) / w).coerceIn(0f, 1f),
                                    bottom = ((r.y1 - b.y0) / h).coerceIn(0f, 1f),
                                    line = lineNo,
                                    block = blockNo
                                )
                            )
                        }
                        lineNo++
                    }
                }
                PdfPageText(out)
            } catch (t: Throwable) {
                PdfPageText(emptyList())
            } finally {
                runCatching { sText?.destroy() }
                runCatching { page.destroy() }
            }
        }
    }

    override suspend fun wordAt(pageIndex: Int, normalizedX: Float, normalizedY: Float): PdfWordHit? =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val doc = document ?: return@withLock null
                val count = if (cachedPageCount >= 0) cachedPageCount else doc.countPages()
                if (pageIndex < 0 || pageIndex >= count) return@withLock null
                val page = doc.loadPage(pageIndex)
                var sText: com.artifex.mupdf.fitz.StructuredText? = null
                try {
                    val bounds = page.bounds
                    val w = max(1f, bounds.x1 - bounds.x0)
                    val h = max(1f, bounds.y1 - bounds.y0)
                    val px = bounds.x0 + normalizedX * w
                    val py = bounds.y0 + normalizedY * h
                    sText = page.toStructuredText()
                    for (block in sText.blocks ?: emptyArray()) {
                        val lines = block.lines ?: continue
                        for (line in lines) {
                            val chars = line.chars ?: continue
                            val hit = chars.indexOfFirst { ch ->
                                val r = ch.quad.toRect()
                                px >= r.x0 - WORD_HIT_SLOP && px <= r.x1 + WORD_HIT_SLOP && py >= r.y0 - WORD_HIT_SLOP && py <= r.y1 + WORD_HIT_SLOP
                            }
                            if (hit < 0 || !isWordChar(chars[hit].c)) continue
                            var a = hit
                            var b = hit
                            while (a > 0 && isWordChar(chars[a - 1].c)) a--
                            while (b < chars.lastIndex && isWordChar(chars[b + 1].c)) b++
                            val word = (a..b).joinToString("") { String(Character.toChars(chars[it].c)) }
                            val rects = (a..b).map { chars[it].quad.toRect() }
                            val box = NormalizedSearchQuad(
                                left = ((rects.minOf { it.x0 } - bounds.x0) / w).coerceIn(0f, 1f),
                                top = ((rects.minOf { it.y0 } - bounds.y0) / h).coerceIn(0f, 1f),
                                right = ((rects.maxOf { it.x1 } - bounds.x0) / w).coerceIn(0f, 1f),
                                bottom = ((rects.maxOf { it.y1 } - bounds.y0) / h).coerceIn(0f, 1f)
                            )
                            val lineTexts = lines.map { l -> l.chars?.joinToString("") { ch -> String(Character.toChars(ch.c)) }?.trim().orEmpty() }
                            val prefix = lines.takeWhile { it !== line }.indices.sumOf { lineTexts[it].length + 1 } +
                                chars.take(a).joinToString("") { String(Character.toChars(it.c)) }.trimStart().length
                            val blockText = lineTexts.joinToString(" ")
                            return@withLock PdfWordHit(word, sentenceAround(blockText, prefix), box)
                        }
                    }
                    null
                } catch (t: Throwable) {
                    null
                } finally {
                    runCatching { sText?.destroy() }
                    runCatching { page.destroy() }
                }
            }
        }

    override fun close() {
        cache.evictAll()
        runCatching { document?.destroy() }
        document = null
    }

    companion object {
        const val MAX_SINGLE_PAGE_BITMAP_BYTES = 16L * 1024L * 1024L

        fun computeBoundedDimensions(
            pageWidthPts: Float,
            pageHeightPts: Float,
            requestedWidthPx: Int,
            maxBytes: Long = MAX_SINGLE_PAGE_BITMAP_BYTES
        ): Pair<Int, Int> {
            val safeW = max(1f, pageWidthPts)
            val safeH = max(1f, pageHeightPts)
            val scale = requestedWidthPx.coerceIn(240, 2200).toFloat() / safeW
            var w = max(1, (safeW * scale).roundToInt())
            var h = max(1, (safeH * scale).roundToInt())
            val bytes = w.toLong() * h.toLong() * 4L
            if (bytes > maxBytes) {
                val factor = sqrt(maxBytes.toDouble() / bytes.toDouble())
                w = max(1, (w * factor).roundToInt())
                h = max(1, (h * factor).roundToInt())
            }
            return w to min(h, 8192)
        }

        /** Joins wrapped PDF lines while de-hyphenating line-break word splits cleanly. */
        private const val WORD_HIT_SLOP = 1.5f

        private fun isWordChar(c: Int): Boolean =
            Character.isLetterOrDigit(c) || c == '\''.code || c == 0x2019 || c == '-'.code

        /** Sentence of [text] that contains [offset] (ends at . ! ? or the Devanagari danda). */
        fun sentenceAround(text: String, offset: Int): String {
            if (text.isBlank()) return ""
            val at = offset.coerceIn(0, text.length)
            val stops = setOf('.', '!', '?', '\u0964')
            var a = at
            while (a > 0 && text[a - 1] !in stops) a--
            var z = at
            while (z < text.length && text[z] !in stops) z++
            return com.solerunner26.zeusreader.text.IndicText.clean(text.substring(a, minOf(text.length, z + 1)).replace(Regex("\\s+"), " ").trim()).take(700)
        }

        fun dehyphenateLines(lines: List<String>): String {
            if (lines.isEmpty()) return ""
            val sb = StringBuilder()
            lines.forEachIndexed { idx, rawLine ->
                val line = rawLine.trim()
                if (line.isEmpty()) return@forEachIndexed
                if (idx == 0) {
                    sb.append(line)
                } else if (sb.endsWith("-") && line.first().isLowerCase()) {
                    sb.deleteCharAt(sb.length - 1)
                    sb.append(line)
                } else {
                    sb.append(' ').append(line)
                }
            }
            return sb.toString()
        }

        /** Trims near-white borders from a rendered PDF bitmap with small padding. */
        fun cropLightMargins(source: Bitmap, whiteThreshold: Int = 246, paddingPx: Int = 12): Bitmap {
            val w = source.width
            val h = source.height
            if (w < 64 || h < 64) return source

            val step = 4
            var minX = w
            var minY = h
            var maxX = 0
            var maxY = 0
            val rowPixels = IntArray(w)

            for (y in 0 until h step step) {
                source.getPixels(rowPixels, 0, w, 0, y, w, 1)
                for (x in 0 until w step step) {
                    val px = rowPixels[x]
                    val r = (px shr 16) and 0xFF
                    val g = (px shr 8) and 0xFF
                    val b = px and 0xFF
                    if (r < whiteThreshold || g < whiteThreshold || b < whiteThreshold) {
                        if (x < minX) minX = x
                        if (x > maxX) maxX = x
                        if (y < minY) minY = y
                        if (y > maxY) maxY = y
                    }
                }
            }

            if (minX >= maxX || minY >= maxY) return source
            val left = (minX - paddingPx).coerceAtLeast(0)
            val top = (minY - paddingPx).coerceAtLeast(0)
            val right = (maxX + paddingPx).coerceAtMost(w)
            val bottom = (maxY + paddingPx).coerceAtMost(h)
            val cropW = right - left
            val cropH = bottom - top
            if (cropW <= 32 || cropH <= 32 || (cropW >= w - 16 && cropH >= h - 16)) {
                return source
            }
            return Bitmap.createBitmap(source, left, top, cropW, cropH)
        }
    }
}
