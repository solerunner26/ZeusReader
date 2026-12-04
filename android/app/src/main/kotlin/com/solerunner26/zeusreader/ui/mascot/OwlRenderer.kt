package com.solerunner26.zeusreader.ui.mascot

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.util.LruCache
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.runtime.mutableFloatStateOf
import com.solerunner26.zeusreader.mascot.MascotStore
import com.solerunner26.zeusreader.mascot.OwlLook
import com.solerunner26.zeusreader.ui.components.floating
import com.solerunner26.zeusreader.ui.theme.ZeusPalette
import com.solerunner26.zeusreader.ui.theme.ZeusTheme
import com.solerunner26.zeusreader.ui.theme.rememberLoopPhase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Bolt the owl, pre-rendered from the owner's `ZeusReader_Owl.glb` into 36 turntable frames
 * (every 10°) per plumage colour, plus one transparent layer per accessory rendered with the owl
 * as an invisible depth mask, so any combination stacks correctly at every angle.
 * See `design/mascot/README.md` for the render pipeline.
 */
object OwlFrames {
    const val COUNT = 36
    private const val SOURCE_PX = 640

    /** Frame image: owl from y=0.239 (head top) to 0.961 (feet), x centred, of a square image. */
    const val FEET_Y = 0.961f
    const val HEAD_TOP_Y = 0.239f

    private val cache = object : LruCache<String, ImageBitmap>((Runtime.getRuntime().maxMemory() / 6).toInt()) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }

    /** Bump when the worn look changes so every visible owl reloads. */
    val lookVersion = mutableIntStateOf(0)

    fun cached(look: OwlLook, frame: Int, px: Int, blink: Boolean = false): ImageBitmap? =
        cache.get(key(look, frame, px, blink))

    private fun key(look: OwlLook, frame: Int, px: Int, blink: Boolean) = "${look.key}#$frame#$px#$blink"

    suspend fun load(context: Context, look: OwlLook, frame: Int, px: Int, blink: Boolean = false): ImageBitmap? {
        val f = ((frame % COUNT) + COUNT) % COUNT
        val size = px.coerceIn(48, SOURCE_PX)
        val k = key(look, f, size, blink)
        cache.get(k)?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(out)
                val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
                val dst = Rect(0, 0, size, size)
                val name = if (blink) "blink" else "%02d".format(f)
                val layers = listOf("owl/owl/${look.palette}/$name.webp") +
                    look.layers.map { "owl/acc/$it/%02d.webp".format(f) }
                layers.forEach { path ->
                    decode(context, path, size)?.let { bmp ->
                        canvas.drawBitmap(bmp, null, dst, paint)
                        bmp.recycle()
                    }
                }
                out.asImageBitmap().also { cache.put(k, it) }
            }.getOrNull()
        }
    }

    private fun decode(context: Context, path: String, target: Int): Bitmap? = runCatching {
        var sample = 1
        while (SOURCE_PX / (sample * 2) >= target) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        context.assets.open(path).use { BitmapFactory.decodeStream(it, null, opts) }
    }.getOrNull()
}

/** The reader's current look, refreshed whenever the wardrobe changes. */
@Composable
fun rememberOwlLook(): OwlLook {
    val context = LocalContext.current
    val version by OwlFrames.lookVersion
    return remember(version) { MascotStore(context).look() }
}

private val grayscale = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })

/**
 * Bolt as a small living mascot: gentle sway left/right, a blink every few seconds and a soft float.
 * [crop] zooms on the bird (for tight spots like the nav button).
 */
@Composable
fun OwlMascot(
    size: Dp,
    modifier: Modifier = Modifier,
    look: OwlLook = rememberOwlLook(),
    crop: Boolean = false,
    float: Boolean = true,
    showAura: Boolean = false,
    contentDescription: String? = null,
    bookText: OwlBookText? = if (size >= BOOK_TEXT_MIN_SIZE) rememberTodayBookText() else null
) {
    val context = LocalContext.current
    val px = with(LocalDensity.current) { size.roundToPx() }
    val reduce = ZeusTheme.reduceMotion
    val eink = ZeusTheme.colors.isEink
    var frame by remember { mutableIntStateOf(0) }
    var blink by remember { mutableStateOf(false) }
    var image by remember(look.key) { mutableStateOf(OwlFrames.cached(look, 0, px)) }

    LaunchedEffect(look.key, px) {
        image = OwlFrames.load(context, look, 0, px) ?: image
        if (reduce) return@LaunchedEffect
        // Warm the few frames the idle sway uses, then: look around, blink, look back.
        listOf(1, 2, 35, 34).forEach { OwlFrames.load(context, look, it, px) }
        OwlFrames.load(context, look, 0, px, blink = true)
        val sway = listOf(0, 1, 2, 2, 1, 0, 0, 35, 34, 34, 35, 0)
        var step = 0
        while (isActive) {
            delay(if (sway[step % sway.size] == 0) 900L else 140L)
            step++
            frame = sway[step % sway.size]
            image = OwlFrames.load(context, look, frame, px) ?: image
            if (frame == 0 && step % 3 == 0) {
                OwlFrames.load(context, look, 0, px, blink = true)?.let { closed ->
                    blink = true
                    image = closed
                    delay(130L)
                    blink = false
                    image = OwlFrames.load(context, look, 0, px) ?: image
                }
            }
        }
    }
    val auraPhase by rememberLoopPhase(6_000, animate = showAura && !reduce)
    Box(
        modifier
            .size(size)
            .then(if (float && !reduce) Modifier.floating(amplitude = 4f) else Modifier)
            .then(
                if (contentDescription != null) Modifier.semantics { this.contentDescription = contentDescription }
                else Modifier.clearAndSetSemantics { }
            )
    ) {
        Canvas(Modifier.fillMaxSize()) {
            if (showAura && !eink) drawAura(look.aura, auraPhase, crop)
            image?.let { drawOwl(it, crop, eink) }
            if (bookText != null && "relic_book" in look.layers) drawBookPages(bookText, frame, crop)
        }
    }
}

/** Big interactive Bolt: drag to turn all the way round (with a fling), double-tap to face you. */
@Composable
fun OwlStage(look: OwlLook, modifier: Modifier = Modifier, autoTurn: Boolean = true, bookText: OwlBookText? = rememberTodayBookText()) {
    val context = LocalContext.current
    val reduce = ZeusTheme.reduceMotion
    val scope = rememberCoroutineScope()
    val angle = remember { Animatable(0f) }
    var touched by remember { mutableStateOf(false) }
    val auraPhase by rememberLoopPhase(6_000, animate = !reduce)
    BoxWithConstraints(modifier) {
        val px = with(LocalDensity.current) { minOf(maxWidth, maxHeight).roundToPx() }.coerceAtMost(640)
        var shown by remember(look.key) { mutableStateOf(OwlFrames.cached(look, 0, px)) }
        var loadedTick by remember { mutableFloatStateOf(0f) }
        // Preload every angle (front first, then outward) so turning is instant.
        LaunchedEffect(look.key, px) {
            shown = OwlFrames.load(context, look, frameFor(angle.value), px) ?: shown
            for (d in 0..OwlFrames.COUNT / 2) {
                OwlFrames.load(context, look, d, px)
                OwlFrames.load(context, look, OwlFrames.COUNT - d, px)
                loadedTick += 1f
            }
        }
        var blinking by remember { mutableStateOf(false) }
        // Entrance: one smooth full turn to say hello, then Bolt calmly looks left and right and blinks.
        LaunchedEffect(autoTurn, touched, reduce) {
            if (!autoTurn || touched || reduce) return@LaunchedEffect
            if (angle.value == 0f) {
                delay(250L)
                angle.animateTo(360f, tween(1_700, easing = androidx.compose.animation.core.FastOutSlowInEasing))
                angle.snapTo(0f)
            }
            var t = 0f
            while (isActive && !touched) {
                delay(2_600L)
                if (touched) break
                t += 1f
                val look = if (t.toInt() % 2 == 0) 0f else if (t.toInt() % 4 == 1) 30f else -30f
                angle.animateTo(look, tween(900, easing = androidx.compose.animation.core.FastOutSlowInEasing))
                if (look == 0f) {
                    blinking = true
                    delay(140L)
                    blinking = false
                }
            }
        }
        val frame = frameFor(angle.value)
        LaunchedEffect(frame, look.key, loadedTick, blinking) {
            val img = if (blinking && frame == 0) OwlFrames.load(context, look, 0, px, blink = true) else OwlFrames.load(context, look, frame, px)
            img?.let { shown = it }
        }
        Canvas(
            Modifier
                .fillMaxSize()
                .semantics { contentDescription = "Bolt the owl. Drag left or right to turn it around." }
                .pointerInput(look.key) {
                    val tracker = VelocityTracker()
                    detectHorizontalDragGestures(
                        onDragStart = { touched = true; tracker.resetTracking(); scope.launch { angle.stop() } },
                        onHorizontalDrag = { change, dx ->
                            change.consume()
                            tracker.addPosition(change.uptimeMillis, change.position)
                            scope.launch { angle.snapTo(angle.value + dx * 0.5f) }
                        },
                        onDragEnd = {
                            val v = tracker.calculateVelocity().x * 0.5f
                            scope.launch { angle.animateDecay(v, exponentialDecay(frictionMultiplier = 2.2f)) }
                        }
                    )
                }
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = {
                        touched = true
                        scope.launch {
                            val target = (angle.value / 360f).roundToInt() * 360f
                            angle.animateTo(target, tween(500))
                        }
                    })
                }
        ) {
            if (look.aura == null) groundShadow()
            drawAura(look.aura, auraPhase, crop = false)
            shown?.let { drawOwl(it, crop = false, eink = false) }
            if (bookText != null && "relic_book" in look.layers) drawBookPages(bookText, frame, crop = false)
        }
    }
}

private fun frameFor(angle: Float): Int {
    val f = (angle / (360f / OwlFrames.COUNT)).roundToInt() % OwlFrames.COUNT
    return if (f < 0) f + OwlFrames.COUNT else f
}

private fun DrawScope.drawOwl(image: ImageBitmap, crop: Boolean, eink: Boolean) {
    val w = image.width
    // Crop to the bird (skip the head-room kept for tall hats) for small badges.
    val src = if (crop) {
        val left = (w * 0.12f).toInt()
        val top = (w * 0.16f).toInt()
        IntOffset(left, top) to IntSize(w - 2 * left, w - 2 * left)
    } else {
        IntOffset.Zero to IntSize(w, image.height)
    }
    // Always square and centred: a tall or wide canvas must never squash Bolt.
    val side = size.minDimension
    drawImage(
        image,
        srcOffset = src.first,
        srcSize = src.second,
        dstOffset = IntOffset(((size.width - side) / 2f).roundToInt(), ((size.height - side) / 2f).roundToInt()),
        dstSize = IntSize(side.roundToInt(), side.roundToInt()),
        colorFilter = if (eink) grayscale else null
    )
}

/** Auras live behind the owl, drawn in owl-image coordinates (feet at [OwlFrames.FEET_Y]). */
private fun DrawScope.drawAura(aura: String?, phase: Float, crop: Boolean) {
    if (aura == null) return
    val s = size.minDimension
    val cx0 = (size.width - s) / 2f
    val cy0 = (size.height - s) / 2f
    // Map image fractions to this canvas, matching drawOwl's crop and centring.
    val (ox, oy, k) = if (crop) Triple(cx0 - 0.12f / 0.76f * s, cy0 - 0.16f / 0.76f * s, s / 0.76f) else Triple(cx0, cy0, s)
    fun p(x: Float, y: Float) = Offset(ox + x * k, oy + y * k)
    val feet = OwlFrames.FEET_Y
    when (aura) {
        "aura_marble" -> {
            val top = p(0.18f, feet - 0.035f)
            val w = 0.64f * k
            val h = 0.07f * k
            drawRect(
                Brush.horizontalGradient(listOf(ZeusPalette.marbleShade, ZeusPalette.marbleLight, ZeusPalette.marbleShade), startX = top.x, endX = top.x + w),
                topLeft = Offset(top.x, top.y + h / 2), size = Size(w, h * 0.6f)
            )
            drawOval(ZeusPalette.marbleShade, topLeft = Offset(top.x, top.y + h * 0.6f), size = Size(w, h))
            drawOval(Brush.radialGradient(listOf(ZeusPalette.white, ZeusPalette.marbleLight), center = Offset(top.x + w / 2, top.y + h / 2), radius = w / 2), topLeft = top, size = Size(w, h))
        }
        "aura_cloud" -> {
            val base = feet + 0.005f
            listOf(0.26f to 0.06f, 0.36f to 0.075f, 0.5f to 0.085f, 0.64f to 0.075f, 0.74f to 0.06f).forEachIndexed { i, (x, r) ->
                val bob = sin((phase * 2f * PI + i).toFloat()) * 0.006f
                drawCircle(Brush.radialGradient(listOf(ZeusPalette.cloudWhite, ZeusPalette.cloudShade), center = p(x, base + bob), radius = r * k), r * k, p(x, base + bob))
            }
        }
        "aura_pages" -> {
            repeat(6) { i ->
                val a = phase * 2f * PI + i * PI / 3
                val c = p(0.5f + cos(a).toFloat() * 0.42f, 0.55f + sin(a * 0.5).toFloat() * 0.18f + i * 0.02f)
                rotate((a * 57.3).toFloat() % 360f, pivot = c) {
                    drawRect(ZeusPalette.goldLight.copy(alpha = 0.9f), topLeft = Offset(c.x - 0.03f * k, c.y - 0.04f * k), size = Size(0.06f * k, 0.08f * k))
                    drawLine(ZeusPalette.goldDeep.copy(alpha = 0.6f), Offset(c.x, c.y - 0.04f * k), Offset(c.x, c.y + 0.04f * k), strokeWidth = 0.004f * k)
                }
            }
        }
        "aura_lightning" -> {
            val c = p(0.5f, feet - 0.01f)
            drawOval(ZeusPalette.boltBlue.copy(alpha = 0.35f), topLeft = Offset(c.x - 0.36f * k, c.y - 0.05f * k), size = Size(0.72f * k, 0.1f * k), style = Stroke(0.012f * k))
            repeat(5) { i ->
                val flicker = abs(sin((phase * 10f + i * 1.7f).toDouble())).toFloat()
                if (flicker < 0.35f) return@repeat
                val a = i * 2 * PI / 5 + phase * PI
                val start = Offset(c.x + cos(a).toFloat() * 0.36f * k, c.y + sin(a).toFloat() * 0.05f * k)
                val bolt = Path().apply {
                    moveTo(start.x, start.y)
                    lineTo(start.x + 0.02f * k, start.y - 0.08f * k)
                    lineTo(start.x - 0.01f * k, start.y - 0.1f * k)
                    lineTo(start.x + 0.015f * k, start.y - 0.18f * k)
                }
                drawPath(bolt, ZeusPalette.boltBlue.copy(alpha = flicker), style = Stroke(0.01f * k))
                drawPath(bolt, ZeusPalette.white.copy(alpha = flicker * 0.8f), style = Stroke(0.004f * k))
            }
        }
    }
}

/** What Bolt's open book shows: today's reading progress. */
data class OwlBookText(val percent: Int, val minutes: Int, val goal: Int)

val BOOK_TEXT_MIN_SIZE = com.solerunner26.zeusreader.ui.theme.ZeusSizes.mascotLarge

/** Today's minutes vs the daily goal, refreshed each time the owl appears. */
@Composable
fun rememberTodayBookText(): OwlBookText {
    val context = LocalContext.current
    return remember {
        val minutes = com.solerunner26.zeusreader.ui.stats.ReadingTimeStore.minutesOn(context)
        val goal = com.solerunner26.zeusreader.ui.stats.ReaderProfile(context).dailyGoalMinutes.coerceAtLeast(1)
        OwlBookText(((minutes * 100) / goal).coerceIn(0, 999), minutes, goal)
    }
}

/**
 * Page corners of the open book (image fractions, TL TR BR BL) for the front frames, measured from the
 * 3D scene so the text sits on the paper in perspective.
 */
private val BOOK_QUADS: Map<Int, Pair<FloatArray, FloatArray>> = mapOf(
    0 to (floatArrayOf(0.3681f, 0.6516f, 0.4982f, 0.671f, 0.4981f, 0.8351f, 0.3617f, 0.8179f) to floatArrayOf(0.5018f, 0.671f, 0.6319f, 0.6516f, 0.6383f, 0.8179f, 0.5019f, 0.8351f)),
    1 to (floatArrayOf(0.4079f, 0.6531f, 0.53f, 0.6708f, 0.548f, 0.8344f, 0.4206f, 0.8209f) to floatArrayOf(0.5335f, 0.6707f, 0.6665f, 0.6496f, 0.691f, 0.8134f, 0.5517f, 0.8343f)),
    2 to (floatArrayOf(0.4516f, 0.654f, 0.5606f, 0.6701f, 0.5957f, 0.8323f, 0.4831f, 0.8223f) to floatArrayOf(0.5639f, 0.67f, 0.6946f, 0.6473f, 0.7355f, 0.8076f, 0.5992f, 0.8321f)),
    34 to (floatArrayOf(0.3054f, 0.6473f, 0.4361f, 0.67f, 0.4008f, 0.8321f, 0.2645f, 0.8076f) to floatArrayOf(0.4394f, 0.6701f, 0.5484f, 0.654f, 0.5169f, 0.8223f, 0.4043f, 0.8323f)),
    35 to (floatArrayOf(0.3335f, 0.6496f, 0.4665f, 0.6707f, 0.4483f, 0.8343f, 0.309f, 0.8134f) to floatArrayOf(0.47f, 0.6708f, 0.5921f, 0.6531f, 0.5794f, 0.8209f, 0.452f, 0.8344f))
)

/** Writes today's % on the left page and "12 / 20 min" with a little bar on the right page. */
private fun DrawScope.drawBookPages(t: OwlBookText, frame: Int, crop: Boolean) {
    val quads = BOOK_QUADS[frame] ?: return
    val s = size.minDimension
    val cx0 = (size.width - s) / 2f
    val cy0 = (size.height - s) / 2f
    val (ox, oy, k) = if (crop) Triple(cx0 - 0.12f / 0.76f * s, cy0 - 0.16f / 0.76f * s, s / 0.76f) else Triple(cx0, cy0, s)
    val ink = ZeusPalette.charcoal.toArgbInt()
    val accent = ZeusPalette.goldDeep.toArgbInt()
    fun page(q: FloatArray, draw: (android.graphics.Canvas) -> Unit) {
        val dst = FloatArray(8) { i -> if (i % 2 == 0) ox + q[i] * k else oy + q[i] * k }
        val m = android.graphics.Matrix()
        m.setPolyToPoly(floatArrayOf(0f, 0f, 100f, 0f, 100f, 130f, 0f, 130f), 0, dst, 0, 4)
        drawContext.canvas.nativeCanvas.apply {
            save()
            concat(m)
            draw(this)
            restore()
        }
    }
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = android.graphics.Paint.Align.CENTER
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }
    page(quads.first) { c ->
        paint.color = accent
        paint.textSize = if (t.percent >= 100) 34f else 40f
        c.drawText("${t.percent}%", 50f, 70f, paint)
        paint.color = ink
        paint.textSize = 15f
        paint.typeface = android.graphics.Typeface.DEFAULT
        c.drawText(if (t.percent >= 100) "goal done!" else "of today", 50f, 96f, paint)
    }
    page(quads.second) { c ->
        paint.typeface = android.graphics.Typeface.DEFAULT_BOLD
        paint.color = ink
        paint.textSize = 22f
        c.drawText("${t.minutes}/${t.goal}", 50f, 56f, paint)
        paint.typeface = android.graphics.Typeface.DEFAULT
        paint.textSize = 15f
        c.drawText("minutes", 50f, 78f, paint)
        val bar = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = ink; alpha = 50 }
        c.drawRoundRect(18f, 92f, 82f, 100f, 4f, 4f, bar)
        bar.color = accent
        c.drawRoundRect(18f, 92f, 18f + 64f * (t.percent.coerceAtMost(100) / 100f), 100f, 4f, 4f, bar)
    }
}

private fun Color.toArgbInt(): Int = android.graphics.Color.argb((alpha * 255).roundToInt(), (red * 255).roundToInt(), (green * 255).roundToInt(), (blue * 255).roundToInt())

/** Soft contact shadow under Bolt's feet so he stands on the card instead of floating. */
private fun DrawScope.groundShadow() {
    val s = size.minDimension
    val c = Offset(size.width / 2f, (size.height - s) / 2f + s * OwlFrames.FEET_Y)
    drawOval(
        Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.22f), Color.Transparent), center = c, radius = s * 0.24f),
        topLeft = Offset(c.x - s * 0.24f, c.y - s * 0.035f),
        size = Size(s * 0.48f, s * 0.07f)
    )
}

/** Soft accent glow behind Bolt on gradient cards. */
fun DrawScope.owlGlow(color: Color) {
    drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.45f), Color.Transparent)), radius = size.minDimension * 0.5f)
}
