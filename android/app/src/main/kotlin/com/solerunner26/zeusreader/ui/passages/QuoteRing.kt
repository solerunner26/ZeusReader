package com.solerunner26.zeusreader.ui.passages

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.calculateTargetValue
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.zIndex
import com.solerunner26.zeusreader.ui.components.CircleIconButton
import com.solerunner26.zeusreader.ui.components.PagerDots
import com.solerunner26.zeusreader.ui.components.PrimaryButton
import com.solerunner26.zeusreader.ui.components.SecondaryButton
import com.solerunner26.zeusreader.ui.theme.ZeusShapes
import com.solerunner26.zeusreader.ui.theme.ZeusSizes
import com.solerunner26.zeusreader.ui.theme.ZeusSpacing
import com.solerunner26.zeusreader.ui.theme.ZeusTheme
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** One card on the ring. */
data class RingQuote(val id: String, val quote: QuoteShare)

/** Angle between neighbouring cards: a full circle for 8+ cards, never closer than 45°. */
internal fun ringStep(count: Int): Float = if (count <= 0) 360f else 360f / count.coerceAtLeast(MIN_RING_SLOTS)

/** Index of the card facing the reader for a ring rotated by [rotation] degrees (wraps endlessly). */
internal fun frontIndex(rotation: Float, count: Int): Int {
    if (count <= 0) return 0
    val step = ringStep(count)
    val slots = (360f / step).roundToInt()
    val slot = ((-rotation / step).roundToInt() % slots + slots) % slots
    return slot % count
}

/** Rotation that brings card [index] to the front by the shortest way from [current]. */
internal fun rotationFor(index: Int, current: Float, count: Int): Float {
    val step = ringStep(count)
    val target = -index * step
    var delta = (target - current) % 360f
    if (delta > 180f) delta -= 360f
    if (delta < -180f) delta += 360f
    return current + delta
}

private const val MIN_RING_SLOTS = 8

/**
 * Quote carousel: every quote card stands on a 3D ring. Swipe to spin it — it never ends, it just goes
 * round — and it settles with the nearest card in front. Tap a side card to bring it round; tap the front
 * card to lift it up front, big, with Share and Style.
 */
@Composable
fun QuoteRing(
    quotes: List<RingQuote>,
    onShare: (RingQuote) -> Unit,
    onOpen: (RingQuote) -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var order by remember(quotes.map { it.id }) { mutableStateOf(quotes) }
    val rotation = remember { Animatable(0f) }
    val count = order.size
    val step = ringStep(count)
    val reduceMotion = ZeusTheme.reduceMotion

    fun settle(velocity: Float = 0f) = scope.launch {
        if (!reduceMotion && abs(velocity) > 50f) {
            val decayTarget = exponentialDecay<Float>(frictionMultiplier = 1.6f).calculateTargetValue(rotation.value, velocity)
            val snapped = (decayTarget / step).roundToInt() * step
            rotation.animateTo(snapped, spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessVeryLow), velocity)
        } else {
            rotation.animateTo((rotation.value / step).roundToInt() * step, spring(stiffness = Spring.StiffnessMediumLow))
        }
    }

    Column(modifier.fillMaxWidth().testTag("quote_ring"), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)) {
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(ZeusSizes.quoteRingHeight)
                .pointerInput(count) {
                    val tracker = VelocityTracker()
                    detectHorizontalDragGestures(
                        onDragStart = { tracker.resetTracking(); scope.launch { rotation.stop() } },
                        onDragEnd = { settle(tracker.calculateVelocity().x * DEGREES_PER_PX) },
                        onDragCancel = { settle() }
                    ) { change, dx ->
                        change.consume()
                        tracker.addPosition(change.uptimeMillis, change.position)
                        scope.launch { rotation.snapTo(rotation.value + dx * DEGREES_PER_PX) }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            val radius = constraints.maxWidth * 0.40f
            val cardW = ZeusSizes.quoteRingCardWidth
            for (slot in 0 until (360f / step).roundToInt()) {
                if (count == 0 || (count == 1 && slot > 0)) continue
                // Fewer than 8 quotes repeat round the ring, so it always spins as a full circle.
                val item = order[slot % count]
                val theta = ((slot * step + rotation.value) % 360f + 360f) % 360f
                val rad = theta * PI.toFloat() / 180f
                val depth = cos(rad) // 1 = front, -1 = back
                val x = sin(rad) * radius
                val scale = 0.5f + 0.5f * ((depth + 1f) / 2f)
                val isFront = abs(depth - 1f) < 0.02f
                Box(
                    Modifier
                        .zIndex(depth)
                        .width(cardW)
                        .graphicsLayer {
                            translationX = x
                            scaleX = scale
                            scaleY = scale
                            rotationY = -sin(rad) * 48f
                            cameraDistance = 14f * density.density
                            alpha = (0.35f + 0.65f * ((depth + 1f) / 2f)).coerceIn(0f, 1f)
                        }
                        .clip(ZeusShapes.card)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            if (isFront) onOpen(item)
                            else scope.launch { rotation.animateTo(rotationFor(slot, rotation.value, count), spring(stiffness = Spring.StiffnessLow)) }
                        }
                        .semantics { contentDescription = if (isFront) "Open quote" else "Bring quote to front" }
                ) {
                    QuoteCardPreview(item.quote, Modifier.height(ZeusSizes.quoteRingCardHeight), maxLines = 7)
                    if (depth < 0.2f) Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.25f * (1f - depth))))
                }
            }
        }
        val front = frontIndex(rotation.value, count)
        if (count > 1) PagerDots(count = count.coerceAtMost(12), current = front.coerceAtMost(11))
        Row(horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm), verticalAlignment = Alignment.CenterVertically) {
            SecondaryButton("Shuffle", {
                scope.launch {
                    order = order.shuffled()
                    if (!reduceMotion) rotation.animateTo(rotation.value - 720f - step * (1..count.coerceAtLeast(1)).random(), spring(stiffness = Spring.StiffnessVeryLow))
                    settle()
                }
            }, icon = Icons.Rounded.Shuffle, enabled = count > 1)
            PrimaryButton("Share this one", { order.getOrNull(front)?.let(onShare) }, icon = Icons.Rounded.Share, leadingIcon = true, enabled = count > 0)
        }
    }
}

/** The chosen quote lifted up front, big, with Share and Style; tap outside to put it back. */
@Composable
fun QuoteFocusOverlay(item: RingQuote?, onDismiss: () -> Unit, onShare: (RingQuote) -> Unit, onStyle: (RingQuote) -> Unit) {
    AnimatedVisibility(
        visible = item != null,
        enter = fadeIn() + scaleIn(initialScale = 0.7f),
        exit = fadeOut() + scaleOut(targetScale = 0.8f)
    ) {
        // Back gesture / button puts the card back, like any dialog (platform dismiss).
        androidx.activity.compose.BackHandler(enabled = item != null, onBack = onDismiss)
        var shown by remember { mutableStateOf(item) }
        if (item != null) shown = item
        val q = shown ?: return@AnimatedVisibility
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.62f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
                .testTag("quote_focus"),
            contentAlignment = Alignment.Center
        ) {
            Column(Modifier.padding(ZeusSpacing.gutter), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(ZeusSpacing.md)) {
                val context = androidx.compose.ui.platform.LocalContext.current
                var style by remember { mutableStateOf(QuoteStylePrefs.get(context)) }
                val preview by androidx.compose.runtime.produceState<android.graphics.Bitmap?>(null, q.id, style) {
                    value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        val cover = q.quote.coverPath?.let { p -> runCatching { android.graphics.BitmapFactory.decodeFile(p, android.graphics.BitmapFactory.Options().apply { inSampleSize = 2 }) }.getOrNull() }
                        renderArtCard(context, q.quote, style, CardSize.PORTRAIT_4_5, cover)
                    }
                }
                Box(
                    Modifier
                        .fillMaxWidth(0.86f)
                        .aspectRatio(CardSize.PORTRAIT_4_5.widthPx.toFloat() / CardSize.PORTRAIT_4_5.heightPx)
                        .clip(ZeusShapes.card)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
                    contentAlignment = Alignment.Center
                ) {
                    preview?.let { androidx.compose.foundation.Image(it.asImageBitmap(), contentDescription = "Quote card", modifier = Modifier.fillMaxSize()) }
                        ?: QuoteCardPreview(q.quote, maxLines = 14)
                }
                androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.xs)) {
                    items(ArtStyle.entries.size) { i ->
                        val s = ArtStyle.entries[i]
                        com.solerunner26.zeusreader.ui.components.ZeusChip(s.label, s == style, { style = s; QuoteStylePrefs.set(context, s) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm), verticalAlignment = Alignment.CenterVertically) {
                    CircleIconButton(Icons.Rounded.Close, "Put it back", onDismiss)
                    SecondaryButton("Style", { onStyle(q) }, icon = Icons.Rounded.Palette)
                    PrimaryButton("Share", { onShare(q) }, icon = Icons.Rounded.Share, leadingIcon = true)
                }
                Text("Tap outside to put it back", style = ZeusTheme.type.caption, color = Color.White.copy(alpha = 0.75f))
            }
        }
    }
}

/** Degrees of spin per pixel of swipe. */
private const val DEGREES_PER_PX = 0.28f
