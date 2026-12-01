package com.solerunner26.zeusreader.ui.reader

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import com.solerunner26.zeusreader.reader.pdf.NormalizedSearchQuad
import com.solerunner26.zeusreader.reader.pdf.PdfPageSize
import com.solerunner26.zeusreader.reader.pdf.PdfPageText
import com.solerunner26.zeusreader.ui.theme.ZeusPalette
import com.solerunner26.zeusreader.ui.theme.ZeusShapes
import com.solerunner26.zeusreader.ui.theme.ZeusSizes
import com.solerunner26.zeusreader.ui.theme.ZeusSpacing
import com.solerunner26.zeusreader.ui.theme.ZeusTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** How PDF pages are laid out. */
enum class PdfLayout(val label: String) { SCROLL("Scroll"), PAGES("Pages"), BOOK("Book") }

/** Letters [anchor]..[focus] selected on [page]. */
data class PdfSelection(val page: Int, val anchor: Int, val focus: Int) {
    val from: Int get() = min(anchor, focus)
    val to: Int get() = max(anchor, focus)
}

/** What the selection toolbar can do. */
enum class SelectionAction { COPY, HIGHLIGHT, QUOTE, TRANSLATE, LISTEN }

/** Everything the viewer needs from the document (kept as lambdas so the viewer is testable). */
class PdfViewerSource(
    val renderPage: suspend (page: Int, widthPx: Int, heightPx: Int) -> Bitmap?,
    val renderRegion: suspend (page: Int, outW: Int, outH: Int, left: Float, top: Float, right: Float, bottom: Float) -> Bitmap?,
    val pageText: suspend (page: Int) -> PdfPageText,
    val searchMarks: suspend (page: Int) -> List<NormalizedSearchQuad>
)

private const val MAX_ZOOM = 5f
private const val TILE_MIN_ZOOM = 1.25f
private const val MAX_TILE_PIXELS = 4_200_000L

/** Viewer-owned bitmap caches: full pages at screen width and small placeholders. */
private class PdfBitmapCaches(maxPageBytes: Int) {
    val pages = object : LruCache<Int, Bitmap>(maxPageBytes) {
        override fun sizeOf(key: Int, value: Bitmap) = value.byteCount
    }
    val thumbs = object : LruCache<Int, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: Int, value: Bitmap) = value.byteCount
    }
}

/**
 * Zeus PDF viewer: MuPDF only turns pages into pixels and letters; everything else is ours.
 * - Scroll (continuous) or Pages layout; pinch zoom (smooth while pinching, re-laid out when you let go),
 *   double-tap zoom, sharp tiles for whatever is on screen when zoomed in, low-res placeholders while loading.
 * - Tap a word → [onWordTap]; long-press → select (drag to extend, handles to adjust) with a toolbar;
 *   coloured highlights and search marks drawn on the exact letters.
 */
@Composable
fun ZeusPdfViewer(
    pageCount: Int,
    sizes: List<PdfPageSize?>,
    layout: PdfLayout,
    currentPage: Int,
    initialZoom: Float,
    jumps: Flow<Int>,
    marks: Map<Int, List<PdfMark>>,
    searchQuery: String,
    colorFilter: ColorFilter?,
    source: PdfViewerSource,
    onPageChanged: (page: Int, zoom: Float) -> Unit,
    onTurn: (forward: Boolean) -> Unit,
    onWordTap: (WordTap) -> Unit,
    onTapEmpty: () -> Unit,
    onSelectionAction: (action: SelectionAction, page: Int, text: String, sentence: String, color: MarkColor?, from: Int, to: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    BoxWithConstraints(modifier.fillMaxSize().testTag("zeus_pdf_viewer")) {
        val vw = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val vh = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val gapPx = with(density) { ZeusSpacing.sm.toPx() }
        val fallbackAspect = sizes.firstOrNull { it != null }?.aspect ?: 0.707f
        fun aspect(i: Int) = sizes.getOrNull(i)?.aspect ?: fallbackAspect
        val caches = remember { PdfBitmapCaches((Runtime.getRuntime().maxMemory() / 6).coerceAtMost(PAGE_CACHE_MAX_BYTES).toInt()) }

        var zoom by remember { mutableFloatStateOf(initialZoom.coerceIn(1f, MAX_ZOOM)) }
        var panX by remember { mutableFloatStateOf(0f) }
        // Visual transform while pinching / animating double-tap (committed into zoom + scroll afterwards).
        var gScale by remember { mutableFloatStateOf(1f) }
        var gOffset by remember { mutableStateOf(Offset.Zero) }
        var gestureActive by remember { mutableStateOf(false) }
        var selection by remember { mutableStateOf<PdfSelection?>(null) }
        var selectionBox by remember { mutableStateOf<Rect?>(null) }
        var rootOrigin by remember { mutableStateOf(Offset.Zero) }
        val listState = rememberLazyListState(initialFirstVisibleItemIndex = if (layout == PdfLayout.SCROLL) currentPage.coerceIn(0, (pageCount - 1).coerceAtLeast(0)) else 0)
        val latestPage by rememberUpdatedState(currentPage)
        val latestOnPageChanged by rememberUpdatedState(onPageChanged)

        fun pageWidth(i: Int, z: Float) = if (layout == PdfLayout.SCROLL) vw * z else min(vw, vh * aspect(i)) * z
        fun pageHeight(i: Int, z: Float) = pageWidth(i, z) / aspect(i)
        fun contentWidth(z: Float): Float = if (layout == PdfLayout.SCROLL) vw * z else max(vw, pageWidth(currentPage, z))
        fun maxPan(z: Float) = (contentWidth(z) - vw).coerceAtLeast(0f)
        fun indices() = if (layout == PdfLayout.SCROLL) 0 until pageCount else currentPage..currentPage

        fun absoluteScrollY(z: Float): Float {
            val first = listState.firstVisibleItemIndex
            var sum = 0f
            val idx = indices().toList()
            for (k in 0 until first.coerceAtMost(idx.size)) sum += pageHeight(idx[k], z) + gapPx
            return sum + listState.firstVisibleItemScrollOffset
        }

        /** Commits a visual scale [g] / offset [t] (about the top-left of the viewer) into real zoom + scroll. */
        fun commit(g: Float, t: Offset) {
            val oldZoom = zoom
            val newZoom = (oldZoom * g).coerceIn(1f, MAX_ZOOM)
            val realG = newZoom / oldZoom
            val vPre = absoluteScrollY(oldZoom)
            val hTarget = (panX * realG - t.x).coerceIn(0f, maxPan(newZoom))
            var vTarget = (vPre * realG - t.y).coerceAtLeast(0f)
            val idx = indices().toList()
            var item = 0
            while (item < idx.size - 1 && vTarget >= pageHeight(idx[item], newZoom) + gapPx) {
                vTarget -= pageHeight(idx[item], newZoom) + gapPx
                item++
            }
            zoom = newZoom
            panX = hTarget
            listState.requestScrollToItem(item, vTarget.roundToInt())
            gScale = 1f
            gOffset = Offset.Zero
        }

        fun animateZoomTo(target: Float, focus: Offset) {
            scope.launch {
                val g = (target / zoom).coerceIn(1f / MAX_ZOOM, MAX_ZOOM)
                val anim = Animatable(1f)
                gestureActive = true
                anim.animateTo(g, tween(220)) {
                    gScale = value
                    gOffset = Offset(focus.x - focus.x * value, focus.y - focus.y * value)
                }
                commit(g, Offset(focus.x - focus.x * g, focus.y - focus.y * g))
                gestureActive = false
            }
        }

        // Jumps from outline / search / jump sheet / buttons.
        LaunchedEffect(jumps, layout) {
            jumps.collect { page ->
                selection = null
                if (layout == PdfLayout.SCROLL && page in 0 until pageCount) {
                    val near = kotlin.math.abs(page - listState.firstVisibleItemIndex) <= 2
                    if (near) listState.animateScrollToItem(page) else listState.scrollToItem(page)
                }
            }
        }
        // Which page is in the middle of the screen (continuous layout).
        LaunchedEffect(layout, listState) {
            if (layout != PdfLayout.SCROLL) return@LaunchedEffect
            snapshotFlow {
                val info = listState.layoutInfo
                val center = info.viewportStartOffset + (info.viewportEndOffset - info.viewportStartOffset) / 2
                info.visibleItemsInfo.firstOrNull { center >= it.offset && center < it.offset + it.size + gapPx }?.index
                    ?: listState.firstVisibleItemIndex
            }.distinctUntilChanged().collect { page ->
                if (page != latestPage) latestOnPageChanged(page, zoom)
            }
        }
        LaunchedEffect(zoom) {
            delay(400)
            latestOnPageChanged(latestPage, zoom)
        }

        androidx.activity.compose.BackHandler(enabled = selection != null) { selection = null }
        val horizontalScroll = rememberScrollableState { delta ->
            val old = panX
            panX = (panX - delta).coerceIn(0f, maxPan(zoom))
            old - panX
        }
        val pagedSwipe = layout == PdfLayout.PAGES && zoom <= 1.01f

        Box(
            Modifier
                .fillMaxSize()
                .onGloballyPositioned { rootOrigin = it.positionInRoot() }
                .pointerInput(layout) {
                    // Two-finger pinch/pan: smooth visual zoom, committed when the fingers lift.
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        var pinching = false
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val pressed = event.changes.count { it.pressed }
                            if (pressed >= 2) {
                                if (!pinching) {
                                    pinching = true
                                    gestureActive = true
                                    selection = null
                                }
                                val z = event.calculateZoom()
                                val c = event.calculateCentroid(useCurrent = true)
                                val p = event.calculatePan()
                                val newScale = (gScale * z).coerceIn(1f / zoom, MAX_ZOOM / zoom)
                                val applied = newScale / gScale
                                gOffset = Offset(c.x - (c.x - gOffset.x) * applied + p.x, c.y - (c.y - gOffset.y) * applied + p.y)
                                gScale = newScale
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                        if (pinching) {
                            commit(gScale, gOffset)
                            gestureActive = false
                        }
                    }
                }
                .then(
                    if (pagedSwipe) {
                        Modifier.pointerInput(currentPage) {
                            var total = 0f
                            detectHorizontalDragGestures(
                                onDragStart = { total = 0f },
                                onHorizontalDrag = { _, d -> total += d },
                                onDragEnd = { if (total < -SWIPE_PX) onTurn(true) else if (total > SWIPE_PX) onTurn(false) }
                            )
                        }
                    } else {
                        Modifier.scrollable(horizontalScroll, Orientation.Horizontal, enabled = maxPan(zoom) > 0f)
                    }
                )
        ) {
            val contentWidthDp = with(density) { contentWidth(zoom).toDp() }
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .requiredWidth(contentWidthDp)
                    .fillMaxHeight()
                    .align(Alignment.TopStart)
                    .offset { IntOffset(((contentWidth(zoom) - vw) / 2f - panX).roundToInt(), 0) }
                    .graphicsLayer {
                        transformOrigin = TransformOrigin(0f, 0f)
                        // The list's left edge sits at -panX, so scale about the viewer's corner instead of the list's.
                        scaleX = gScale
                        scaleY = gScale
                        translationX = gOffset.x - panX * (gScale - 1f)
                        translationY = gOffset.y
                    },
                verticalArrangement = if (layout == PdfLayout.PAGES) Arrangement.Center else Arrangement.spacedBy(with(density) { gapPx.toDp() }),
                userScrollEnabled = !gestureActive
            ) {
                items(indices().toList(), key = { it }) { page ->
                    val w = pageWidth(page, zoom)
                    val h = pageHeight(page, zoom)
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        PdfPageView(
                            page = page,
                            widthPx = w,
                            heightPx = h,
                            baseWidthPx = vw.roundToInt().coerceIn(480, 1600),
                            aspect = aspect(page),
                            zoom = zoom,
                            settling = gestureActive,
                            viewport = Rect(rootOrigin, Size(vw, vh)),
                            caches = caches,
                            source = source,
                            marks = marks[page].orEmpty(),
                            searchQuery = searchQuery,
                            colorFilter = colorFilter,
                            selection = selection?.takeIf { it.page == page },
                            onSelection = { sel, box ->
                                selection = sel
                                selectionBox = box?.translate(-rootOrigin)
                            },
                            onTap = { pos, pageOrigin, text ->
                                if (selection != null) {
                                    selection = null
                                    return@PdfPageView
                                }
                                val fx = pos.x / w
                                if (layout == PdfLayout.PAGES && zoom <= 1.01f && (fx < EDGE_FRACTION || fx > 1f - EDGE_FRACTION)) {
                                    onTurn(fx > 0.5f)
                                    return@PdfPageView
                                }
                                val i = text?.charAt(pos.x / w, pos.y / h) ?: -1
                                val range = if (i >= 0) text!!.wordRange(i) else IntRange.EMPTY
                                if (range.isEmpty()) {
                                    onTapEmpty()
                                } else {
                                    val word = text!!.textBetween(range.first, range.last).trim('\'', '’', '-')
                                    val box = text.lineBoxes(range.first, range.last).first()
                                    val o = pageOrigin - rootOrigin
                                    onWordTap(
                                        WordTap(
                                            word,
                                            text.sentenceAt(i),
                                            IntRect(
                                                (o.x + box.left * w).roundToInt(), (o.y + box.top * h).roundToInt(),
                                                (o.x + box.right * w).roundToInt(), (o.y + box.bottom * h).roundToInt()
                                            )
                                        )
                                    )
                                }
                            },
                            onDoubleTap = { pos, pageOrigin ->
                                val focus = pageOrigin - rootOrigin + pos
                                animateZoomTo(if (zoom < 1.6f) 2.5f else 1f, focus)
                            }
                        )
                    }
                }
            }

            // Selection toolbar
            val sel = selection
            val box = selectionBox
            if (sel != null && box != null) {
                SelectionToolbar(
                    anchor = box,
                    viewportHeight = vh,
                    onAction = { action, color ->
                        scope.launch {
                            val text = source.pageText(sel.page)
                            val content = text.textBetween(sel.from, sel.to)
                            val sentence = if (action == SelectionAction.QUOTE || action == SelectionAction.TRANSLATE) content else text.sentenceAt(sel.from)
                            onSelectionAction(action, sel.page, content, sentence, color, sel.from, sel.to)
                            selection = null
                        }
                    }
                )
            }
        }
    }
}

private const val SWIPE_PX = 90f
private const val PAGE_CACHE_MAX_BYTES = 96L * 1024 * 1024
private const val EDGE_FRACTION = 0.12f

@Composable
private fun PdfPageView(
    page: Int,
    widthPx: Float,
    heightPx: Float,
    baseWidthPx: Int,
    aspect: Float,
    zoom: Float,
    settling: Boolean,
    viewport: Rect,
    caches: PdfBitmapCaches,
    source: PdfViewerSource,
    marks: List<PdfMark>,
    searchQuery: String,
    colorFilter: ColorFilter?,
    selection: PdfSelection?,
    onSelection: (PdfSelection?, Rect?) -> Unit,
    onTap: (pos: Offset, pageOrigin: Offset, text: PdfPageText?) -> Unit,
    onDoubleTap: (pos: Offset, pageOrigin: Offset) -> Unit
) {
    val density = LocalDensity.current
    val baseHeightPx = (baseWidthPx / aspect).roundToInt().coerceAtLeast(1)
    var base by remember(page) { mutableStateOf(caches.pages.get(page) ?: caches.thumbs.get(page)) }
    var isFull by remember(page) { mutableStateOf(caches.pages.get(page) != null) }
    var text by remember(page) { mutableStateOf<PdfPageText?>(null) }
    var search by remember(page, searchQuery) { mutableStateOf<List<NormalizedSearchQuad>>(emptyList()) }
    var tile by remember(page) { mutableStateOf<Pair<Bitmap, Rect>?>(null) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val coords = remember { arrayOfNulls<LayoutCoordinates>(1) }

    LaunchedEffect(page, baseWidthPx) {
        if (!isFull) {
            if (base == null) {
                val tw = (baseWidthPx / 4).coerceAtLeast(120)
                source.renderPage(page, tw, (tw / aspect).roundToInt().coerceAtLeast(1))?.let { caches.thumbs.put(page, it); base = it }
            }
            source.renderPage(page, baseWidthPx, baseHeightPx)?.let { caches.pages.put(page, it); base = it; isFull = true }
        }
        text = source.pageText(page)
    }
    LaunchedEffect(page, searchQuery) { search = if (searchQuery.isBlank()) emptyList() else source.searchMarks(page) }

    // Sharp tile for the visible part when zoomed in.
    val visible = remember(origin, widthPx, heightPx, viewport) {
        val pageRect = Rect(origin, Size(widthPx, heightPx))
        val v = pageRect.intersect(viewport)
        if (v.width <= 0f || v.height <= 0f) null
        else Rect((v.left - origin.x) / widthPx, (v.top - origin.y) / heightPx, (v.right - origin.x) / widthPx, (v.bottom - origin.y) / heightPx)
    }
    LaunchedEffect(page, zoom, visible?.let { quantize(it) }, settling) {
        if (settling || zoom < TILE_MIN_ZOOM || visible == null) {
            if (zoom < TILE_MIN_ZOOM) tile = null
            return@LaunchedEffect
        }
        delay(160)
        var outW = (visible.width * widthPx).roundToInt()
        var outH = (visible.height * heightPx).roundToInt()
        val pixels = outW.toLong() * outH
        if (pixels > MAX_TILE_PIXELS) {
            val f = kotlin.math.sqrt(MAX_TILE_PIXELS.toDouble() / pixels).toFloat()
            outW = (outW * f).roundToInt()
            outH = (outH * f).roundToInt()
        }
        source.renderRegion(page, outW, outH, visible.left, visible.top, visible.right, visible.bottom)?.let { tile = it to visible }
    }

    val wDp = with(density) { widthPx.toDp() }
    val hDp = with(density) { heightPx.toDp() }
    val latestText by rememberUpdatedState(text)
    val latestSelection by rememberUpdatedState(selection)

    fun selectionRect(sel: PdfSelection, t: PdfPageText): Rect? {
        val boxes = t.lineBoxes(sel.from, sel.to)
        if (boxes.isEmpty()) return null
        return Rect(
            origin.x + boxes.minOf { it.left } * widthPx, origin.y + boxes.minOf { it.top } * heightPx,
            origin.x + boxes.maxOf { it.right } * widthPx, origin.y + boxes.maxOf { it.bottom } * heightPx
        )
    }

    Box(
        Modifier
            .size(wDp, hDp)
            .background(Color.White)
            .onGloballyPositioned {
                coords[0] = it
                origin = it.positionInRoot()
            }
            .semantics { contentDescription = "Page ${page + 1}" }
            .pointerInput(page, widthPx, heightPx) {
                detectTapGestures(
                    onTap = { pos -> onTap(pos, origin, latestText) },
                    onDoubleTap = { pos -> onDoubleTap(pos, origin) },
                    onLongPress = { pos ->
                        val t = latestText ?: return@detectTapGestures
                        val i = t.charAt(pos.x / widthPx, pos.y / heightPx, slop = 0.03f)
                        if (i < 0) return@detectTapGestures
                        val r = t.wordRange(i).takeIf { !it.isEmpty() } ?: i..i
                        val sel = PdfSelection(page, r.first, r.last)
                        onSelection(sel, selectionRect(sel, t))
                    }
                )
            }
            .pointerInput(page, widthPx, heightPx) {
                detectDragGesturesAfterLongPress(
                    onDrag = { change, _ ->
                        val t = latestText ?: return@detectDragGesturesAfterLongPress
                        val sel = latestSelection ?: return@detectDragGesturesAfterLongPress
                        val i = t.charAt(change.position.x / widthPx, change.position.y / heightPx, slop = 0.05f)
                        if (i >= 0) {
                            val next = sel.copy(focus = i)
                            onSelection(next, selectionRect(next, t))
                        }
                    }
                )
            }
    ) {
        base?.let {
            Image(it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.FillBounds, colorFilter = colorFilter, modifier = Modifier.fillMaxSize())
        }
        tile?.let { (bmp, r) ->
            Image(
                bmp.asImageBitmap(), contentDescription = null, contentScale = ContentScale.FillBounds, colorFilter = colorFilter,
                modifier = Modifier
                    .offset { IntOffset((r.left * widthPx).roundToInt(), (r.top * heightPx).roundToInt()) }
                    .size(with(density) { (r.width * widthPx).toDp() }, with(density) { (r.height * heightPx).toDp() })
            )
        }
        val t = text
        Canvas(Modifier.fillMaxSize()) {
            search.forEach { q -> drawRect(ZeusPalette.searchHit.copy(alpha = 0.42f), Offset(q.left * size.width, q.top * size.height), Size((q.right - q.left) * size.width, (q.bottom - q.top) * size.height)) }
            if (t != null) {
                marks.forEach { m ->
                    t.lineBoxes(m.from, m.to).forEach { q ->
                        drawRect(m.color.color.copy(alpha = 0.42f), Offset(q.left * size.width, q.top * size.height), Size((q.right - q.left) * size.width, (q.bottom - q.top) * size.height))
                    }
                }
                selection?.let { sel ->
                    t.lineBoxes(sel.from, sel.to).forEach { q ->
                        drawRect(ZeusPalette.selection.copy(alpha = 0.32f), Offset(q.left * size.width, q.top * size.height), Size((q.right - q.left) * size.width, (q.bottom - q.top) * size.height))
                    }
                }
            }
        }
        // Selection handles
        if (selection != null && t != null) {
            val boxes = t.lineBoxes(selection.from, selection.to)
            if (boxes.isNotEmpty()) {
                val start = boxes.first()
                val end = boxes.last()
                SelectionHandle(Offset(start.left * widthPx, start.bottom * heightPx)) { p ->
                    val i = t.charAt(p.x / widthPx, p.y / heightPx - 0.01f, slop = 0.05f)
                    if (i >= 0) {
                        val next = PdfSelection(page, selection.to, i)
                        onSelection(next, selectionRect(next, t))
                    }
                }
                SelectionHandle(Offset(end.right * widthPx, end.bottom * heightPx)) { p ->
                    val i = t.charAt(p.x / widthPx, p.y / heightPx - 0.01f, slop = 0.05f)
                    if (i >= 0) {
                        val next = PdfSelection(page, selection.from, i)
                        onSelection(next, selectionRect(next, t))
                    }
                }
            }
        }
    }
}

private fun quantize(r: Rect) = listOf(r.left, r.top, r.right, r.bottom).map { (it * 50).roundToInt() }

/** Teardrop handle under a selection end; drag it to move that end. [at] is in page pixels. */
@Composable
private fun SelectionHandle(at: Offset, onMove: (Offset) -> Unit) {
    val density = LocalDensity.current
    val sizePx = with(density) { ZeusSizes.handleTouch.toPx() }
    var dragPos by remember { mutableStateOf<Offset?>(null) }
    val latestAt by rememberUpdatedState(at)
    Box(
        Modifier
            .offset { IntOffset((at.x - sizePx / 2f).roundToInt(), at.y.roundToInt()) }
            .size(ZeusSizes.handleTouch)
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { dragPos = latestAt },
                    onDragEnd = { dragPos = null },
                    onDragCancel = { dragPos = null }
                ) { change, amount ->
                    change.consume()
                    val p = (dragPos ?: latestAt) + amount
                    dragPos = p
                    onMove(p)
                }
            }
            .semantics { contentDescription = "Selection handle" }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(ZeusPalette.selection, radius = ZeusSizes.selectionHandle.toPx() / 2.6f, center = Offset(size.width / 2f, ZeusSizes.selectionHandle.toPx() * 0.58f))
            val stem = ZeusSpacing.hairline.toPx() * 2f
            drawRect(ZeusPalette.selection, Offset(size.width / 2f - stem / 2f, 0f), Size(stem, ZeusSizes.selectionHandle.toPx() * 0.4f))
        }
    }
}

/** Floating bar above (or below) the selection: Copy · 4 highlight inks · Quote · Translate · Listen. */
@Composable
private fun SelectionToolbar(anchor: Rect, viewportHeight: Float, onAction: (SelectionAction, MarkColor?) -> Unit) {
    val c = ZeusTheme.colors
    val density = LocalDensity.current
    val barH = with(density) { ZeusSizes.selectionBarHeight.toPx() }
    val gap = with(density) { ZeusSpacing.sm.toPx() }
    val above = anchor.top - barH - gap > 0f
    val y = if (above) anchor.top - barH - gap else (anchor.bottom + gap * 3).coerceAtMost(viewportHeight - barH)
    Box(Modifier.fillMaxWidth().offset { IntOffset(0, y.roundToInt()) }, contentAlignment = Alignment.TopCenter) {
        androidx.compose.foundation.layout.Row(
            Modifier
                .graphicsLayer { shadowElevation = TOOLBAR_SHADOW; shape = ZeusShapes.pill; clip = false }
                .background(c.ink, ZeusShapes.pill)
                .padding(horizontal = ZeusSpacing.xs)
                .testTag("pdf_selection_toolbar"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ToolbarIcon(Icons.Rounded.ContentCopy, "Copy") { onAction(SelectionAction.COPY, null) }
            MarkColor.entries.forEach { mc ->
                Box(
                    Modifier
                        .size(ZeusSizes.toolbarDot)
                        .pointerInput(mc) { detectTapGestures { onAction(SelectionAction.HIGHLIGHT, mc) } }
                        .semantics { contentDescription = "Highlight ${mc.label}" },
                    contentAlignment = Alignment.Center
                ) {
                    Box(Modifier.size(ZeusSizes.iconSm).background(mc.color, ZeusShapes.circle))
                }
            }
            ToolbarIcon(Icons.Rounded.FormatQuote, "Save as quote") { onAction(SelectionAction.QUOTE, null) }
            ToolbarIcon(Icons.Rounded.Translate, "Translate") { onAction(SelectionAction.TRANSLATE, null) }
            ToolbarIcon(Icons.AutoMirrored.Rounded.VolumeUp, "Listen") { onAction(SelectionAction.LISTEN, null) }
        }
    }
}

@Composable
private fun ToolbarIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(ZeusSpacing.touchMin)
            .pointerInput(label) { detectTapGestures { onClick() } }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        androidx.compose.material3.Icon(icon, contentDescription = null, tint = ZeusTheme.colors.canvas, modifier = Modifier.size(ZeusSizes.iconMd))
    }
}

private const val TOOLBAR_SHADOW = 12f
