package com.solerunner26.zeusreader.ui.reader

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.solerunner26.zeusreader.dictionary.DictionaryLookupResult
import com.solerunner26.zeusreader.ml.StudyTargetLanguage
import com.solerunner26.zeusreader.ui.components.ZeusChip
import com.solerunner26.zeusreader.ui.components.ZeusDivider
import com.solerunner26.zeusreader.ui.components.ZeusLinearProgress
import com.solerunner26.zeusreader.ui.theme.ZeusShapes
import com.solerunner26.zeusreader.ui.theme.ZeusSizes
import com.solerunner26.zeusreader.ui.theme.ZeusSpacing
import com.solerunner26.zeusreader.ui.theme.ZeusTheme
import com.solerunner26.zeusreader.ui.theme.neonBorder
import com.solerunner26.zeusreader.ui.theme.zeusCard
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.math.roundToInt

/** A word the reader tapped: the word, its sentence, and where it sits (px, relative to the page host). */
data class WordTap(val word: String, val sentence: String, val anchor: IntRect)

/** What the bubble shows for the tapped word. */
data class WordMeaning(
    val lookup: DictionaryLookupResult? = null,
    /** Hindi/Gujarati meaning of the word (offline dictionary first, then the on-device model). */
    val gloss: String? = null,
    val loading: Boolean = true,
    val sentenceTranslation: String? = null,
    val sentenceLoading: Boolean = false,
    val saved: Boolean = false
)

/**
 * Kindle-style meaning bubble: appears right next to the tapped word, points at it, and disappears on any
 * tap outside (or Back). Long-press selection keeps working for highlights.
 */
@Composable
fun WordBubble(
    tap: WordTap,
    meaning: WordMeaning,
    language: StudyTargetLanguage,
    onSelectLanguage: (StudyTargetLanguage) -> Unit,
    onTranslateSentence: () -> Unit,
    onSave: () -> Unit,
    onMore: () -> Unit,
    onDismiss: () -> Unit,
    onSaveQuote: (() -> Unit)? = null
) {
    val gapPx = with(androidx.compose.ui.platform.LocalDensity.current) { ZeusSizes.wordBubbleGap.roundToPx() }
    val provider = remember(tap.anchor, gapPx) {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                val word = if (tap.anchor.isEmpty) anchorBounds else tap.anchor.translate(anchorBounds.topLeft)
                val x = (word.center.x - popupContentSize.width / 2).coerceIn(gapPx, (windowSize.width - popupContentSize.width - gapPx).coerceAtLeast(gapPx))
                val fitsBelow = word.bottom + gapPx + popupContentSize.height <= windowSize.height - gapPx
                val below = fitsBelow || word.top - gapPx - popupContentSize.height < gapPx
                val y = if (below) word.bottom + gapPx else word.top - gapPx - popupContentSize.height
                return IntOffset(x, y.coerceAtLeast(gapPx))
            }
        }
    }
    Popup(popupPositionProvider = provider, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true, dismissOnClickOutside = true, dismissOnBackPress = true)) {
        val appear by animateFloatAsState(1f, label = "bubble")
        run {
            BubbleCard(tap, meaning, language, onSelectLanguage, onTranslateSentence, onSave, onMore, onSaveQuote, Modifier.graphicsLayer { alpha = appear })
        }
    }
}

@Composable
internal fun BubbleCard(
    tap: WordTap,
    meaning: WordMeaning,
    language: StudyTargetLanguage,
    onSelectLanguage: (StudyTargetLanguage) -> Unit,
    onTranslateSentence: () -> Unit,
    onSave: () -> Unit,
    onMore: () -> Unit,
    onSaveQuote: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val c = ZeusTheme.colors
    val type = ZeusTheme.type
    val sense = meaning.lookup?.englishSenses?.firstOrNull()
    Column(
        modifier
            .width(ZeusSizes.wordBubbleWidth)
            // Grows with the system text size (no fixed cap that clips scaled text); scrolls beyond that.
            .heightIn(max = ZeusSizes.wordBubbleMaxHeight * androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceIn(1f, 1.8f))
            .zeusCard(ZeusShapes.card, elevation = ZeusSizes.shadowLift)
            .neonBorder(true, ZeusShapes.card)
            .testTag("word_bubble")
    ) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(ZeusSpacing.cardPadding),
            verticalArrangement = Arrangement.spacedBy(ZeusSpacing.xs)
        ) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)) {
                Text(tap.word, style = type.headline, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                sense?.pos?.takeIf { it.isNotBlank() }?.let { Text(it, style = type.caption, color = c.muted, maxLines = 1) }
            }
            if (meaning.loading) {
                ZeusLinearProgress()
            } else {
                Text(
                    modifier = Modifier.semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite },
                    text = sense?.definition?.replaceFirstChar { it.uppercase() }
                        ?: if (meaning.gloss.isNullOrBlank()) "This looks like a name or a rare spelling. Connect to the internet once and Bolt will look it up online." else "",
                    style = type.body, color = if (sense != null) c.ink else c.muted, maxLines = 4, overflow = TextOverflow.Ellipsis
                )
                // A second sense with a different part of speech helps with words like "book" (noun / verb).
                meaning.lookup?.englishSenses?.drop(1)?.firstOrNull { it.pos != sense?.pos || it.definition != sense.definition }?.let { second ->
                    Text("${second.pos.ifBlank { "also" }}: ${second.definition}", style = type.caption, color = c.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                meaning.lookup?.synonyms?.takeIf { it.isNotEmpty() }?.let { syn ->
                    Text("Similar: " + syn.take(4).joinToString(", "), style = type.caption, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                meaning.gloss?.takeIf { it.isNotBlank() }?.let { gloss ->
                    Text(
                        gloss,
                        style = type.bodyStrong.copy(fontWeight = FontWeight.SemiBold),
                        color = c.accentInk,
                        modifier = Modifier.clip(ZeusShapes.tile).background(c.tint).padding(horizontal = ZeusSpacing.sm, vertical = ZeusSpacing.xs)
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.xs)) {
                StudyTargetLanguage.entries.forEach { lang ->
                    ZeusChip(if (lang == StudyTargetLanguage.HINDI) "हिन्दी" else "ગુજરાતી", lang == language, { onSelectLanguage(lang) })
                }
            }
            if (meaning.sentenceLoading) ZeusLinearProgress()
            meaning.sentenceTranslation?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = type.body, color = c.ink, maxLines = 6, overflow = TextOverflow.Ellipsis)
            }
        }
        ZeusDivider()
        Row(
            Modifier.fillMaxWidth().padding(horizontal = ZeusSpacing.sm, vertical = ZeusSpacing.xs),
            horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.xs),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                com.solerunner26.zeusreader.ui.components.CircleIconButton(Icons.Rounded.Translate, "Translate sentence", onTranslateSentence, enabled = tap.sentence.isNotBlank())
                if (onSaveQuote != null) {
                    com.solerunner26.zeusreader.ui.components.CircleIconButton(Icons.Rounded.FormatQuote, "Save this sentence as a quote", onSaveQuote, enabled = tap.sentence.isNotBlank())
                }
                com.solerunner26.zeusreader.ui.components.CircleIconButton(
                    if (meaning.saved) Icons.Rounded.Check else Icons.Rounded.BookmarkAdd,
                    if (meaning.saved) "Saved to Words" else "Save to Words",
                    onSave, enabled = meaning.lookup != null && !meaning.saved
                )
                com.solerunner26.zeusreader.ui.components.CircleIconButton(Icons.Rounded.OpenInFull, "Full dictionary", onMore)
            }
        }
    }
}

/** Finds the word under a tap inside the Readium page and returns its sentence and bounds (device px). */
internal object EpubWordPicker {
    fun script(xPx: Float, yPx: Float): String = """
        (function(X, Y) {
          var d = window.devicePixelRatio || 1, x = X / d, y = Y / d;
          var r = document.caretRangeFromPoint ? document.caretRangeFromPoint(x, y) : null;
          if (!r || !r.startContainer || r.startContainer.nodeType !== 3) return null;
          var n = r.startContainer, t = n.textContent, i = r.startOffset;
          var w = /[\p{L}\p{N}'’\-]/u;
          var s = i, e = i;
          while (s > 0 && w.test(t[s - 1])) s--;
          while (e < t.length && w.test(t[e])) e++;
          if (s === e) return null;
          var wr = document.createRange(); wr.setStart(n, s); wr.setEnd(n, e);
          var b = wr.getBoundingClientRect();
          if (x < b.left - 6 || x > b.right + 6 || y < b.top - 6 || y > b.bottom + 6) return null;
          var block = n.parentElement;
          while (block && block.parentElement && getComputedStyle(block).display.indexOf('inline') === 0) block = block.parentElement;
          var full = block ? block.textContent : t, off = s;
          try { var pre = document.createRange(); pre.setStart(block, 0); pre.setEnd(n, s); off = pre.toString().length; } catch (err) {}
          var a = off, z = off, stop = /[.!?।]/;
          while (a > 0 && !stop.test(full[a - 1])) a--;
          while (z < full.length && !stop.test(full[z])) z++;
          return JSON.stringify({ w: t.slice(s, e), s: full.slice(a, Math.min(full.length, z + 1)).replace(/\s+/g, ' ').trim().slice(0, 700),
            l: b.left * d, t: b.top * d, r: b.right * d, b: b.bottom * d });
        })($xPx, $yPx)
    """.trimIndent()

    /** Parses the WebView result (a JSON-encoded string, or "null") into a [WordTap]; [offset] = page host offset. */
    fun parse(raw: String?, offset: IntOffset = IntOffset.Zero): WordTap? = runCatching {
        if (raw.isNullOrBlank() || raw == "null") return null
        val decoded = JSONTokener(raw).nextValue()
        val obj = when (decoded) {
            is JSONObject -> decoded
            is String -> JSONObject(decoded)
            else -> return null
        }
        val word = obj.optString("w").trim('\'', '’', '-')
        if (word.isBlank()) return null
        WordTap(
            word = word,
            sentence = obj.optString("s"),
            anchor = IntRect(
                obj.optDouble("l").roundToInt() + offset.x,
                obj.optDouble("t").roundToInt() + offset.y,
                obj.optDouble("r").roundToInt() + offset.x,
                obj.optDouble("b").roundToInt() + offset.y
            )
        )
    }.getOrNull()
}
