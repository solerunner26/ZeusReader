package com.solerunner26.zeusreader.ui.passages

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.content.FileProvider
import com.solerunner26.zeusreader.data.local.LibraryBookSummary
import com.solerunner26.zeusreader.data.local.PassageEntity
import com.solerunner26.zeusreader.ui.theme.ZeusShapes
import com.solerunner26.zeusreader.ui.theme.ZeusSizes
import com.solerunner26.zeusreader.ui.theme.ZeusSpacing
import com.solerunner26.zeusreader.ui.theme.ZeusTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/** One quote ready to become a share card. */
data class QuoteShare(
    val text: String,
    val bookTitle: String,
    val author: String,
    val language: String,
    val coverPath: String? = null
)

/** The library book a saved quote came from (reader saves use the edition id, manual ones the work id). */
fun bookForPassage(passage: PassageEntity, books: List<LibraryBookSummary>): LibraryBookSummary? =
    books.firstOrNull { it.editionId == passage.editionId } ?: books.firstOrNull { it.workId == passage.bookId || it.editionId == passage.bookId }

fun PassageEntity.toQuoteShare(books: List<LibraryBookSummary>): QuoteShare {
    val book = bookForPassage(this, books)
    return QuoteShare(
        text = com.solerunner26.zeusreader.text.IndicText.clean(text),
        bookTitle = book?.title ?: chapterTitle.orEmpty(),
        author = book?.authors.orEmpty(),
        language = language,
        coverPath = book?.coverPath
    )
}

/** Plain-text version that travels with the images (WhatsApp shows it as the caption). */
fun quoteShareText(quotes: List<QuoteShare>, collectionName: String? = null): String = buildString {
    if (collectionName != null) appendLine("📚 $collectionName — ${quotes.size} quotes I loved").appendLine()
    quotes.take(10).forEach { q ->
        append("“").append(q.text.trim()).append("”")
        val by = listOf(q.author, q.bookTitle).filter { it.isNotBlank() }.joinToString(", ")
        if (by.isNotBlank()) append("\n— ").append(by)
        appendLine().appendLine()
    }
    append("Read more every day with ZeusReader")
}

/**
 * Renders each quote as a 4:5 card (book title blurred behind, author and title in the footer) and opens
 * the Android share sheet: one image + caption for a single quote, all images for a collection.
 */
/** The card design the reader picked last (used for one-tap sharing too). */
object QuoteStylePrefs {
    private fun prefs(context: Context) = context.getSharedPreferences("zeus_quote_style", Context.MODE_PRIVATE)

    /** Old dark designs from earlier versions fall back to the light Paperback card. */
    fun get(context: Context): ArtStyle = runCatching {
        ArtStyle.valueOf(prefs(context).getString("style", ArtStyle.PAPERBACK.name)!!)
    }.getOrDefault(ArtStyle.PAPERBACK)

    fun set(context: Context, style: ArtStyle) = prefs(context).edit().putString("style", style.name).apply()

    fun accent(context: Context): com.solerunner26.zeusreader.ui.theme.CardAccent = runCatching {
        com.solerunner26.zeusreader.ui.theme.CardAccent.valueOf(prefs(context).getString("accent", "SUNSET")!!)
    }.getOrDefault(com.solerunner26.zeusreader.ui.theme.CardAccent.SUNSET)

    fun setAccent(context: Context, accent: com.solerunner26.zeusreader.ui.theme.CardAccent) =
        prefs(context).edit().putString("accent", accent.name).apply()
}

suspend fun shareQuoteCards(context: Context, quotes: List<QuoteShare>, hue: Float, collectionName: String? = null, style: ArtStyle = QuoteStylePrefs.get(context)) {
    if (quotes.isEmpty()) return
    val uris: List<Uri> = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "share_cards").apply { mkdirs() }
        dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > STALE_CARD_MS }?.forEach { it.delete() }
        quotes.take(MAX_CARDS_PER_SHARE).mapIndexed { i, q ->
            val card = renderArtCard(context, q, style, CardSize.PORTRAIT_4_5, accent = QuoteStylePrefs.accent(context))
            val file = File(dir, "zeus_quote_${System.currentTimeMillis()}_$i.jpg")
            FileOutputStream(file).use { card.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            card.recycle()
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }
    }
    val text = quoteShareText(quotes, collectionName)
    val intent = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uris.first())
        }
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "image/jpeg"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
    }.apply {
        putExtra(Intent.EXTRA_TEXT, text)
        clipData = ClipData.newRawUri("ZeusReader quotes", uris.first()).also { clip ->
            uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
        }
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (context !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(Intent.createChooser(intent, if (uris.size == 1) "Share quote" else "Share ${uris.size} quotes"))
}

private const val MAX_CARDS_PER_SHARE = 30
private const val STALE_CARD_MS = 24 * 60 * 60 * 1000L

/**
 * In-app look of a quote card, matching the shared "Paperback" design: light paper, a coloured spine,
 * a big accent quote mark, the quote in a reading serif, then the author in tracked caps and the
 * book title in italics. Always readable (ink on card), in Day and Night.
 */
@Composable
fun QuoteCardPreview(quote: QuoteShare, modifier: Modifier = Modifier, maxLines: Int = 6) {
    val c = ZeusTheme.colors
    val type = ZeusTheme.type
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = ZeusSizes.quoteCardMinHeight)
            .clip(ZeusShapes.card)
            .background(c.card)
            .border(ZeusSpacing.hairline, c.line, ZeusShapes.card)
            .height(IntrinsicSize.Min)
    ) {
        Box(
            Modifier
                .width(ZeusSpacing.sm)
                .fillMaxHeight()
                .background(if (c.isEink) Brush.linearGradient(listOf(c.ink, c.ink)) else Brush.verticalGradient(listOf(c.accent, c.accent2)))
        )
        Column(Modifier.weight(1f).padding(ZeusSpacing.cardPadding), verticalArrangement = Arrangement.spacedBy(ZeusSpacing.xs)) {
            Text("“", style = type.display, color = c.accentInk, maxLines = 1)
            Text(cleanQuoteText(quote.text), style = type.quote, color = c.ink, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
            if (quote.author.isNotBlank()) {
                Text(
                    quote.author.uppercase(),
                    style = type.eyebrow,
                    color = c.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = ZeusSpacing.xs)
                )
            }
            Text(
                quote.bookTitle.ifBlank { "From my reading" },
                style = type.caption.copy(fontStyle = FontStyle.Italic),
                color = c.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
