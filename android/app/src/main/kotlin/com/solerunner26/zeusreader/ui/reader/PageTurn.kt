package com.solerunner26.zeusreader.ui.reader

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.solerunner26.zeusreader.R
import com.solerunner26.zeusreader.ui.theme.ZeusTheme

/** Reader "feel" switches, stored in the reader process (it owns the reading screen). */
class ReaderFeelPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("zeus_reader_feel", Context.MODE_PRIVATE)
    var pageTurnAnimation: Boolean
        get() = prefs.getBoolean("page_turn_animation", true)
        set(value) = prefs.edit().putBoolean("page_turn_animation", value).apply()
    /** EPUB: show the publisher's own layout (old engine) instead of the Zeus text view. */
    var epubPublisherLayout: Boolean
        get() = prefs.getBoolean("epub_publisher_layout", false)
        set(value) = prefs.edit().putBoolean("epub_publisher_layout", value).apply()
    var epubLayout: PdfLayout
        get() = runCatching { PdfLayout.valueOf(prefs.getString("epub_layout", PdfLayout.PAGES.name)!!) }.getOrDefault(PdfLayout.PAGES)
        set(value) = prefs.edit().putString("epub_layout", value.name).apply()

    /** PDF layout: one long scroll (default) or one page at a time with page turns. */
    var pdfLayout: PdfLayout
        get() = runCatching { PdfLayout.valueOf(prefs.getString("pdf_layout", PdfLayout.SCROLL.name)!!) }.getOrDefault(PdfLayout.SCROLL)
        set(value) = prefs.edit().putString("pdf_layout", value.name).apply()
    var pageTurnSound: Boolean
        get() = prefs.getBoolean("page_turn_sound", true)
        set(value) = prefs.edit().putBoolean("page_turn_sound", value).apply()
}

/**
 * Paper page-turn sounds. Two stereo takes: "forward" sweeps right → left (next page, like turning a
 * real page), "back" sweeps left → right. Plays at the media volume, so silent/vibrate mode is respected.
 */
class PageTurnSounds(private val context: Context) {
    private val pool = SoundPool.Builder()
        .setMaxStreams(2)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()
    private val forward = pool.load(context, R.raw.page_turn_forward, 1)
    private val back = pool.load(context, R.raw.page_turn_back, 1)

    fun play(isForward: Boolean) {
        // Never make noise when the phone is on silent / vibrate, or when the reader muted page sounds.
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
        if (audio != null && audio.ringerMode != android.media.AudioManager.RINGER_MODE_NORMAL) return
        if (!ReaderFeelPrefs(context).pageTurnSound) return
        pool.play(if (isForward) forward else back, VOLUME, VOLUME, 1, 0, 1f)
    }

    fun release() = pool.release()

    private companion object {
        const val VOLUME = 0.55f
    }
}

@Composable
fun rememberPageTurnSounds(): PageTurnSounds {
    val context = LocalContext.current
    val sounds = remember(context) { PageTurnSounds(context) }
    DisposableEffect(sounds) { onDispose { sounds.release() } }
    return sounds
}

/** State of one page turn: the picture of the page being turned and how far it has turned. */
@Stable
class PageTurnState {
    var snapshot by mutableStateOf<ImageBitmap?>(null)
        private set
    var forward by mutableStateOf(true)
        private set
    val progress = Animatable(0f)

    suspend fun play(picture: ImageBitmap?, isForward: Boolean) {
        if (picture == null) return
        snapshot = picture
        forward = isForward
        progress.snapTo(0f)
        try {
            progress.animateTo(1f, tween(TURN_MS, easing = FastOutSlowInEasing))
        } finally {
            snapshot = null
        }
    }

    /** Holds the turn at [at] (0..1) — for previews and screenshot tests. */
    internal suspend fun freezeAt(picture: ImageBitmap, isForward: Boolean, at: Float) {
        snapshot = picture
        forward = isForward
        progress.snapTo(at)
    }

    companion object {
        const val TURN_MS = 460
    }
}

@Composable
fun rememberPageTurnState(): PageTurnState = remember { PageTurnState() }

/**
 * Draws the turning page over the new one: it lifts around the spine (left edge for "next",
 * right edge for "previous"), shades as it curls and casts a fading shadow on the page below.
 */
@Composable
fun BoxScope.PageTurnOverlay(state: PageTurnState) {
    val picture = state.snapshot ?: return
    val p = state.progress.value
    val forward = state.forward
    Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.22f * (1f - p))))
    Image(
        bitmap = picture,
        contentDescription = null,
        contentScale = ContentScale.FillBounds,
        modifier = Modifier
            .matchParentSize()
            .graphicsLayer {
                transformOrigin = TransformOrigin(if (forward) 0f else 1f, 0.5f)
                rotationY = (if (forward) -1f else 1f) * 100f * p
                cameraDistance = 20f * density
                alpha = if (p > 0.86f) ((1f - p) / 0.14f).coerceIn(0f, 1f) else 1f
            }
            .drawWithContent {
                drawContent()
                val shade = Brush.horizontalGradient(
                    if (forward) listOf(Color.Transparent, Color.Black.copy(alpha = 0.45f * p)) else listOf(Color.Black.copy(alpha = 0.45f * p), Color.Transparent)
                )
                drawRect(shade)
            }
    )
}

/** Whether turns animate here: off for Reduce Motion and E-ink (ghosting), or when switched off. */
@Composable
fun pageTurnAnimationAllowed(prefEnabled: Boolean): Boolean =
    prefEnabled && !ZeusTheme.reduceMotion && !ZeusTheme.colors.isEink
