package com.solerunner26.zeusreader.ui.reader

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import com.solerunner26.zeusreader.ui.theme.ZeusPalette
import com.solerunner26.zeusreader.ui.theme.ZeusShapes
import com.solerunner26.zeusreader.ui.theme.ZeusSizes
import com.solerunner26.zeusreader.ui.theme.ZeusSpacing
import com.solerunner26.zeusreader.ui.theme.ZeusTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A chapter (EPUB) or page (PDF book mode) as plain paragraphs. */
data class TextChapter(val index: Int, val title: String, val paragraphs: List<String>)

/** Reading position: chapter + paragraph. */
data class TextPos(val chapter: Int, val paragraph: Int)

/** A highlight on characters [from]..[to] of one paragraph. */
data class TextMark(val id: String, val chapter: Int, val paragraph: Int, val from: Int, val to: Int, val color: MarkColor)

private data class TextSel(val chapter: Int, val paragraph: Int, val anchor: Int, val focus: Int) {
    val from get() = min(anchor, focus)
    val to get() = max(anchor, focus)
}

/** Typography for reflowed text. */
data class TextLook(val style: TextStyle, val ink: Color, val paper: Color, val marginPx: Float)

/**
 * The shared Zeus text viewer — EPUB chapters and PDF "Book" mode look and behave exactly like the PDF viewer:
 * Scroll or Pages layout, tap a word for the meaning bubble, long-press to select (drag to extend, handles),
 * the same toolbar (copy · 4 inks · quote · translate · listen), highlights on exact letters, search marks.
 * Text always wraps to the screen; pinch changes the text size instead of scrolling sideways.
 */
@Composable
fun ZeusTextViewer(
    chapterCount: Int,
    chapters: Map<Int, TextChapter>,
    requestChapter: (Int) -> Unit,
    layout: PdfLayout,
    start: TextPos,
    look: TextLook,
    fontScale: Float,
    onFontScale: (Float) -> Unit,
    marks: List<TextMark>,
    searchQuery: String,
    jumps: Flow<TextPos>,
    onPosition: (TextPos) -> Unit,
    onTurn: (forward: Boolean, turnPage: () -> Boolean) -> Unit,
    onWordTap: (WordTap) -> Unit,
    onTapEmpty: () -> Unit,
    onSelectionAction: (action: SelectionAction, chapter: Int, paragraph: Int, text: String, sentence: String, color: MarkColor?, from: Int, to: Int) -> Unit,
    modifier: Modifier = Modifier,
    /** Arrow buttons / volume keys: true = forward. */
    turnRequests: Flow<Boolean> = kotlinx.coroutines.flow.emptyFlow()
) {
    val density = LocalDensity.current
    var selection by remember { mutableStateOf<TextSel?>(null) }
    var selectionBox by remember { mutableStateOf<Rect?>(null) }
    var rootOrigin by remember { mutableStateOf(Offset.Zero) }
    var pinch by remember { mutableFloatStateOf(1f) }
    val style = look.style.copy(fontSize = look.style.fontSize * fontScale, lineHeight = look.style.lineHeight * fontScale)
    val latestOnPosition by rememberUpdatedState(onPosition)
    val latestFontScale by rememberUpdatedState(fontScale)
    val latestOnFontScale by rememberUpdatedState(onFontScale)
    androidx.activity.compose.BackHandler(enabled = selection != null) { selection = null }

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(look.paper)
            .testTag("zeus_text_viewer")
            .onGloballyPositioned { rootOrigin = it.positionInRoot() }
            .pointerInput(Unit) {
                // Pinch = text size (text keeps wrapping to the screen).
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var pinching = false
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.count { it.pressed } >= 2) {
                            pinching = true
                            pinch = (pinch * event.calculateZoom()).coerceIn(0.5f / latestFontScale, 2.6f / latestFontScale)
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                    if (pinching) {
                        latestOnFontScale((latestFontScale * pinch).coerceIn(0.6f, 2.6f))
                        pinch = 1f
                    }
                }
            }
    ) {
        val viewW = constraints.maxWidth.toFloat()
        val viewH = constraints.maxHeight.toFloat()
        // Cap the line length (~65–75 characters) so long lines on tablets / landscape stay easy to track.
        val measurePx = with(density) { ZeusSizes.readingMeasure.toPx() }
        val textWidthPx = minOf(viewW - 2 * look.marginPx, measurePx).roundToInt().coerceAtLeast(100)
        val paragraphGapPx = with(density) { ZeusSpacing.md.toPx() }

        val paraContent: @Composable (TextChapter, Int, Modifier, Int, Int) -> Unit = { ch, p, mod, lineFrom, lineTo ->
            ParagraphView(
                chapter = ch.index,
                paragraph = p,
                text = ch.paragraphs[p],
                style = style.copy(color = look.ink),
                isHeading = p == 0 && ch.paragraphs[p].length < 90 && ch.paragraphs.size > 1,
                marks = marks.filter { it.chapter == ch.index && it.paragraph == p },
                searchQuery = searchQuery,
                selection = selection?.takeIf { it.chapter == ch.index && it.paragraph == p },
                rootOrigin = rootOrigin,
                lineFrom = lineFrom,
                lineTo = lineTo,
                onSelection = { sel, box -> selection = sel; selectionBox = box },
                onWordTap = { tap ->
                    if (selection != null) {
                        selection = null
                    } else {
                        onWordTap(tap)
                    }
                },
                onTapEmpty = {
                    if (selection != null) selection = null else onTapEmpty()
                },
                modifier = mod
            )
        }

        Box(Modifier.fillMaxSize().graphicsLayer { scaleX = pinch; scaleY = pinch }) {
            if (layout == PdfLayout.SCROLL) {
                ScrollLayout(chapterCount, chapters, requestChapter, start, jumps, look, paragraphGapPx, latestOnPosition, paraContent, turnRequests, viewH)
            } else {
                PagesLayout(
                    chapterCount, chapters, requestChapter, start, jumps, look, style, textWidthPx, viewH, paragraphGapPx,
                    latestOnPosition, onTurn, paraContent, turnRequests
                )
            }
        }

        val sel = selection
        val box = selectionBox
        if (sel != null && box != null) {
            TextSelectionToolbar(box.translate(-rootOrigin), viewH) { action, color ->
                val text = chapters[sel.chapter]?.paragraphs?.getOrNull(sel.paragraph).orEmpty()
                val content = text.substring(sel.from.coerceIn(0, text.length), sel.to.coerceIn(0, text.length)).trim()
                val sentence = if (action == SelectionAction.QUOTE || action == SelectionAction.TRANSLATE) content else sentenceAround(text, sel.from)
                onSelectionAction(action, sel.chapter, sel.paragraph, content, sentence, color, sel.from, sel.to)
                selection = null
            }
        }
    }
}

@Composable
private fun ScrollLayout(
    chapterCount: Int,
    chapters: Map<Int, TextChapter>,
    requestChapter: (Int) -> Unit,
    start: TextPos,
    jumps: Flow<TextPos>,
    look: TextLook,
    gapPx: Float,
    onPosition: (TextPos) -> Unit,
    para: @Composable (TextChapter, Int, Modifier, Int, Int) -> Unit,
    turnRequests: Flow<Boolean>,
    viewH: Float
) {
    val density = LocalDensity.current
    // Flat list of (chapter, paragraph) for loaded chapters; neighbours load as you approach them.
    val loaded = chapters.keys.sorted()
    val items = loaded.flatMap { c -> chapters[c]!!.paragraphs.indices.map { c to it } }
    val latestItems by rememberUpdatedState(items)
    val state = rememberLazyListState()
    var startApplied by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { requestChapter(start.chapter) }
    LaunchedEffect(items, start) {
        // The starting chapter usually is not loaded on first composition.
        // Restore the saved paragraph once, as soon as it exists in the list.
        if (!startApplied) {
            val idx = items.indexOfFirst { it.first == start.chapter && it.second >= start.paragraph }
            if (idx >= 0) {
                state.scrollToItem(idx)
                startApplied = true
            }
        }
    }
    LaunchedEffect(jumps) {
        jumps.collect { pos ->
            requestChapter(pos.chapter)
            // Do not capture a stale item list: wait until the target chapter
            // has actually been loaded, then scroll to it.
            val idx = snapshotFlow { latestItems }
                .first { list -> list.any { it.first == pos.chapter && it.second >= pos.paragraph } }
                .indexOfFirst { it.first == pos.chapter && it.second >= pos.paragraph }
            if (idx >= 0) state.scrollToItem(idx)
        }
    }
    LaunchedEffect(turnRequests) {
        turnRequests.collect { forward -> state.animateScrollBy(if (forward) viewH * 0.85f else -viewH * 0.85f) }
    }
    LaunchedEffect(state, items.size) {
        snapshotFlow { state.firstVisibleItemIndex }.distinctUntilChanged().collect { i ->
            val (c, p) = items.getOrNull(i) ?: return@collect
            onPosition(TextPos(c, p))
            if (c + 1 < chapterCount && i > items.size - 30) requestChapter(c + 1)
            if (c > 0 && i < 10) requestChapter(c - 1)
        }
    }
    LazyColumn(
        state = state,
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = with(density) { look.marginPx.toDp() }, vertical = ZeusSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(with(density) { gapPx.toDp() })
    ) {
        items(items, key = { "${it.first}_${it.second}" }) { (c, p) ->
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                para(chapters[c]!!, p, Modifier.widthIn(max = ZeusSizes.readingMeasure).fillMaxWidth(), 0, Int.MAX_VALUE)
            }
        }
    }
}

/** One screen of text: slices of paragraphs (line ranges). */
private data class PageSlice(val paragraph: Int, val lineFrom: Int, val lineTo: Int)

@Composable
private fun PagesLayout(
    chapterCount: Int,
    chapters: Map<Int, TextChapter>,
    requestChapter: (Int) -> Unit,
    start: TextPos,
    jumps: Flow<TextPos>,
    look: TextLook,
    style: TextStyle,
    widthPx: Int,
    viewH: Float,
    gapPx: Float,
    onPosition: (TextPos) -> Unit,
    onTurn: (Boolean, () -> Boolean) -> Unit,
    para: @Composable (TextChapter, Int, Modifier, Int, Int) -> Unit,
    turnRequests: Flow<Boolean>
) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    var chapter by remember { mutableIntStateOf(start.chapter) }
    var page by remember { mutableIntStateOf(-1) }
    var targetParagraph by remember { mutableIntStateOf(start.paragraph) }
    val verticalPad = with(density) { ZeusSpacing.lg.toPx() }
    val usable = viewH - 2 * verticalPad
    LaunchedEffect(chapter) {
        requestChapter(chapter)
        if (chapter + 1 < chapterCount) requestChapter(chapter + 1)
    }
    LaunchedEffect(jumps) {
        jumps.collect { pos ->
            chapter = pos.chapter
            targetParagraph = pos.paragraph
            page = -1
        }
    }
    val current = chapters[chapter]
    val pages = remember(current, style, widthPx, usable) {
        if (current == null) emptyList() else paginate(current, style, widthPx, usable, gapPx) { t, s -> measurer.measure(AnnotatedString(t), s, constraints = Constraints(maxWidth = widthPx)) }
    }
    LaunchedEffect(pages, targetParagraph) {
        if (pages.isNotEmpty() && page < 0) {
            page = if (targetParagraph == Int.MAX_VALUE) {
                pages.lastIndex
            } else {
                pages.indexOfFirst { pg -> pg.any { it.paragraph >= targetParagraph } }.coerceAtLeast(0)
            }
        }
    }
    LaunchedEffect(chapter, page, pages.size) {
        pages.getOrNull(page)?.firstOrNull()?.let { onPosition(TextPos(chapter, it.paragraph)) }
    }
    val turn: (Boolean) -> Boolean = { forward ->
        when {
            forward && page < pages.lastIndex -> { page++; true }
            forward && chapter + 1 < chapterCount -> { chapter++; targetParagraph = 0; page = -1; true }
            !forward && page > 0 -> { page--; true }
            !forward && chapter > 0 -> { chapter--; targetParagraph = Int.MAX_VALUE; page = -1; true }
            else -> false
        }
    }
    val latestTurn by rememberUpdatedState(turn)
    LaunchedEffect(turnRequests) { turnRequests.collect { forward -> onTurn(forward) { latestTurn(forward) } } }
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(chapter, page) {
                var total = 0f
                detectHorizontalDragGestures(
                    onDragStart = { total = 0f },
                    onHorizontalDrag = { _, d -> total += d },
                    onDragEnd = { if (total < -SWIPE) onTurn(true) { turn(true) } else if (total > SWIPE) onTurn(false) { turn(false) } }
                )
            }
            .padding(horizontal = with(density) { look.marginPx.toDp() }, vertical = with(density) { verticalPad.toDp() })
    ) {
        val slices = pages.getOrNull(page.coerceAtLeast(0))
        if (current != null && slices != null) {
            Column(
                Modifier.align(Alignment.TopCenter).widthIn(max = ZeusSizes.readingMeasure).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(with(density) { gapPx.toDp() })
            ) {
                slices.forEach { s -> para(current, s.paragraph, Modifier.fillMaxWidth(), s.lineFrom, s.lineTo) }
            }
            Text(
                "${page + 1} / ${pages.size}",
                style = ZeusTheme.type.tiny,
                color = look.ink.copy(alpha = com.solerunner26.zeusreader.ui.theme.ReaderInk.SECONDARY),
                modifier = Modifier.align(Alignment.BottomCenter).offset { IntOffset(0, verticalPad.roundToInt() / 2) }
            )
        }
        // Edge taps turn pages too.
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(0.12f).pointerInput(chapter, page) { detectTapGestures { onTurn(false) { turn(false) } } })
            Box(Modifier.weight(1f))
            Box(Modifier.fillMaxHeight().fillMaxWidth(0.14f).pointerInput(chapter, page) { detectTapGestures { onTurn(true) { turn(true) } } })
        }
    }
}

/** Packs paragraph lines into screen-high pages. */
private fun paginate(
    ch: TextChapter,
    style: TextStyle,
    widthPx: Int,
    pageHeight: Float,
    gapPx: Float,
    measure: (String, TextStyle) -> TextLayoutResult
): List<List<PageSlice>> {
    val pages = mutableListOf<List<PageSlice>>()
    var cur = mutableListOf<PageSlice>()
    var used = 0f
    ch.paragraphs.forEachIndexed { p, text ->
        val heading = p == 0 && text.length < 90 && ch.paragraphs.size > 1
        val layout = measure(text, if (heading) style.copy(fontWeight = FontWeight.Bold, fontSize = style.fontSize * 1.25f) else style)
        var line = 0
        while (line < layout.lineCount) {
            val gap = if (cur.isEmpty()) 0f else gapPx
            val room = pageHeight - used - gap
            var last = line
            val top = layout.getLineTop(line)
            while (last < layout.lineCount && layout.getLineBottom(last) - top <= room) last++
            if (last == line) {
                if (cur.isEmpty()) last = line + 1 else {
                    pages += cur; cur = mutableListOf(); used = 0f; continue
                }
            }
            cur += PageSlice(p, line, last)
            used += gap + (layout.getLineBottom(last - 1) - top)
            line = last
            if (line < layout.lineCount) { pages += cur; cur = mutableListOf(); used = 0f }
        }
    }
    if (cur.isNotEmpty()) pages += cur
    return pages
}

private const val SWIPE = 90f

@Composable
private fun ParagraphView(
    chapter: Int,
    paragraph: Int,
    text: String,
    style: TextStyle,
    isHeading: Boolean,
    marks: List<TextMark>,
    searchQuery: String,
    selection: TextSel?,
    rootOrigin: Offset,
    lineFrom: Int,
    lineTo: Int,
    onSelection: (TextSel?, Rect?) -> Unit,
    onWordTap: (WordTap) -> Unit,
    onTapEmpty: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val shown = remember(text, searchQuery) {
        if (searchQuery.isBlank()) AnnotatedString(text) else buildAnnotatedString {
            var i = 0
            val lower = text.lowercase()
            val q = searchQuery.lowercase()
            while (i < text.length) {
                val hit = lower.indexOf(q, i)
                if (hit < 0) { append(text.substring(i)); break }
                append(text.substring(i, hit))
                withStyle(SpanStyle(background = ZeusPalette.searchHit.copy(alpha = 0.5f))) { append(text.substring(hit, hit + q.length)) }
                i = hit + q.length
            }
        }
    }
    val st = if (isHeading) style.copy(fontWeight = FontWeight.Bold, fontSize = style.fontSize * 1.25f) else style
    val latestSel by rememberUpdatedState(selection)

    fun box(from: Int, to: Int): Rect? {
        val l = layout ?: return null
        if (to <= from) return null
        val a = l.getBoundingBox(from.coerceIn(0, text.length - 1))
        val b = l.getBoundingBox((to - 1).coerceIn(0, text.length - 1))
        return Rect(min(a.left, b.left) + origin.x, a.top + origin.y, max(a.right, b.right) + origin.x, b.bottom + origin.y)
    }

    // Slice of lines for page layout: shift the paragraph up and clip.
    val sliceTop = layout?.takeIf { lineFrom > 0 && lineFrom < it.lineCount }?.getLineTop(lineFrom) ?: 0f
    val sliceHeight = layout?.let { l ->
        if (lineTo >= l.lineCount && lineFrom == 0) null else l.getLineBottom((lineTo - 1).coerceIn(0, l.lineCount - 1)) - sliceTop
    }
    Box(
        modifier
            .then(if (sliceHeight != null) Modifier.height(with(density) { sliceHeight.toDp() }).clipToBounds() else Modifier)
    ) {
        Text(
            shown,
            style = st,
            onTextLayout = { layout = it },
            modifier = Modifier
                .offset { IntOffset(0, -sliceTop.roundToInt()) }
                .onGloballyPositioned { origin = it.positionInRoot() }
                .drawBehind {
                    val l = layout ?: return@drawBehind
                    marks.forEach { m -> drawPath(l.getPathForRange(m.from.coerceIn(0, text.length), m.to.coerceIn(0, text.length)), m.color.color.copy(alpha = 0.42f)) }
                    selection?.let { s -> drawPath(l.getPathForRange(s.from.coerceIn(0, text.length), s.to.coerceIn(0, text.length)), ZeusPalette.selection.copy(alpha = 0.32f)) }
                }
                .pointerInput(text) {
                    detectTapGestures(
                        onTap = { pos ->
                            val l = layout ?: return@detectTapGestures
                            val off = l.getOffsetForPosition(pos)
                            val r = l.getWordBoundary(off.coerceIn(0, (text.length - 1).coerceAtLeast(0)))
                            val word = text.substring(r.start, r.end).trim { !it.isLetterOrDigit() && it != '-' && it != '\'' }
                            if (word.isBlank() || r.collapsed) onTapEmpty() else {
                                val b = box(r.start, r.end) ?: return@detectTapGestures
                                val o = b.translate(-rootOrigin)
                                onWordTap(WordTap(word, sentenceAround(text, r.start), IntRect(o.left.roundToInt(), o.top.roundToInt(), o.right.roundToInt(), o.bottom.roundToInt())))
                            }
                        },
                        onLongPress = { pos ->
                            val l = layout ?: return@detectTapGestures
                            val r = l.getWordBoundary(l.getOffsetForPosition(pos).coerceIn(0, (text.length - 1).coerceAtLeast(0)))
                            val sel = TextSel(chapter, paragraph, r.start, max(r.end, r.start + 1))
                            onSelection(sel, box(sel.from, sel.to))
                        }
                    )
                }
                .pointerInput(text) {
                    detectDragGesturesAfterLongPress(onDrag = { change, _ ->
                        val l = layout ?: return@detectDragGesturesAfterLongPress
                        val s = latestSel ?: return@detectDragGesturesAfterLongPress
                        val r = l.getWordBoundary(l.getOffsetForPosition(change.position).coerceIn(0, (text.length - 1).coerceAtLeast(0)))
                        val focus = if (r.start >= s.anchor) r.end else r.start
                        val next = s.copy(focus = focus)
                        onSelection(next, box(next.from, next.to))
                    })
                }
        )
        // Handles
        val l = layout
        if (selection != null && l != null && text.isNotEmpty()) {
            val a = l.getBoundingBox(selection.from.coerceIn(0, text.length - 1))
            val b = l.getBoundingBox((selection.to - 1).coerceIn(0, text.length - 1))
            TextHandle(Offset(a.left, a.bottom - sliceTop)) { p ->
                val off = l.getOffsetForPosition(Offset(p.x, p.y + sliceTop - 4f))
                val next = TextSel(chapter, paragraph, selection.to, off)
                onSelection(next, box(next.from, next.to))
            }
            TextHandle(Offset(b.right, b.bottom - sliceTop)) { p ->
                val off = l.getOffsetForPosition(Offset(p.x, p.y + sliceTop - 4f))
                val next = TextSel(chapter, paragraph, selection.from, max(off, selection.from + 1))
                onSelection(next, box(next.from, next.to))
            }
        }
    }
}

@Composable
private fun TextHandle(at: Offset, onMove: (Offset) -> Unit) {
    val density = LocalDensity.current
    val sizePx = with(density) { ZeusSizes.handleTouch.toPx() }
    var dragPos by remember { mutableStateOf<Offset?>(null) }
    val latestAt by rememberUpdatedState(at)
    Box(
        Modifier
            .offset { IntOffset((at.x - sizePx / 2f).roundToInt(), at.y.roundToInt()) }
            .size(ZeusSizes.handleTouch)
            .pointerInput(Unit) {
                detectDragGestures(onDragStart = { dragPos = latestAt }, onDragEnd = { dragPos = null }) { change, amount ->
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
        }
    }
}

@Composable
private fun TextSelectionToolbar(anchor: Rect, viewportHeight: Float, onAction: (SelectionAction, MarkColor?) -> Unit) {
    val c = ZeusTheme.colors
    val density = LocalDensity.current
    val barH = with(density) { ZeusSizes.selectionBarHeight.toPx() }
    val gap = with(density) { ZeusSpacing.sm.toPx() }
    val y = if (anchor.top - barH - gap > 0f) anchor.top - barH - gap else (anchor.bottom + gap * 3).coerceAtMost(viewportHeight - barH)
    Box(Modifier.fillMaxWidth().offset { IntOffset(0, y.roundToInt()) }, contentAlignment = Alignment.TopCenter) {
        Row(
            Modifier
                .graphicsLayer { shadowElevation = 12f; shape = ZeusShapes.pill; clip = false }
                .background(c.ink, ZeusShapes.pill)
                .padding(horizontal = ZeusSpacing.xs)
                .testTag("text_selection_toolbar"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ToolIcon(Icons.Rounded.ContentCopy, "Copy") { onAction(SelectionAction.COPY, null) }
            MarkColor.entries.forEach { mc ->
                Box(
                    Modifier.size(ZeusSizes.toolbarDot).pointerInput(mc) { detectTapGestures { onAction(SelectionAction.HIGHLIGHT, mc) } }
                        .semantics { contentDescription = "Highlight ${mc.label}" },
                    contentAlignment = Alignment.Center
                ) { Box(Modifier.size(ZeusSizes.iconSm).background(mc.color, ZeusShapes.circle)) }
            }
            ToolIcon(Icons.Rounded.FormatQuote, "Save as quote") { onAction(SelectionAction.QUOTE, null) }
            ToolIcon(Icons.Rounded.Translate, "Translate") { onAction(SelectionAction.TRANSLATE, null) }
            ToolIcon(Icons.AutoMirrored.Rounded.VolumeUp, "Listen") { onAction(SelectionAction.LISTEN, null) }
        }
    }
}

@Composable
private fun ToolIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(ZeusSpacing.touchMin).pointerInput(label) { detectTapGestures { onClick() } }.semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) { Icon(icon, null, tint = ZeusTheme.colors.canvas, modifier = Modifier.size(ZeusSizes.iconMd)) }
}

/** The sentence of [text] around [offset]. */
internal fun sentenceAround(text: String, offset: Int): String =
    com.solerunner26.zeusreader.reader.pdf.MuPdfDocumentSession.sentenceAround(text, offset)

/** Splits a chapter's plain text into clean paragraphs. */
fun toParagraphs(plain: String): List<String> =
    plain.split('\n').map { com.solerunner26.zeusreader.text.IndicText.clean(it.replace(Regex("\\s+"), " ").trim()) }.filter { it.isNotBlank() }
