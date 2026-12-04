package com.solerunner26.zeusreader.ui.passages

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.solerunner26.zeusreader.ui.components.Eyebrow
import com.solerunner26.zeusreader.ui.components.PrimaryButton
import com.solerunner26.zeusreader.ui.components.SecondaryButton
import com.solerunner26.zeusreader.ui.components.SectionCard
import com.solerunner26.zeusreader.ui.components.SectionHeader
import com.solerunner26.zeusreader.ui.components.ZeusSegmented
import com.solerunner26.zeusreader.ui.components.ZeusSnackbarHost
import com.solerunner26.zeusreader.ui.components.ZeusTextField
import com.solerunner26.zeusreader.ui.components.ZeusTopBar
import com.solerunner26.zeusreader.ui.components.rememberNavBarClearance
import com.solerunner26.zeusreader.ui.theme.CardAccent
import com.solerunner26.zeusreader.ui.theme.ZeusShapes
import com.solerunner26.zeusreader.ui.theme.ZeusSizes
import com.solerunner26.zeusreader.ui.theme.ZeusSpacing
import com.solerunner26.zeusreader.ui.theme.ZeusTheme
import com.solerunner26.zeusreader.ui.theme.contrastRatio
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

enum class CardSize(val label: String, val widthPx: Int, val heightPx: Int) {
    SQUARE_1_1("1:1", 1080, 1080),
    PORTRAIT_4_5("4:5", 1080, 1350),
    STORY_9_16("9:16", 1080, 1920)
}

enum class CardFormat(
    val label: String,
    val mimeType: String,
    val extension: String,
    val compressFormat: Bitmap.CompressFormat,
    val quality: Int
) {
    PNG("PNG", "image/png", "png", Bitmap.CompressFormat.PNG, 100),
    JPG("JPG", "image/jpeg", "jpg", Bitmap.CompressFormat.JPEG, 92)
}

fun encodeCardBytes(bitmap: Bitmap, format: CardFormat): ByteArray {
    val out = ByteArrayOutputStream()
    bitmap.compress(format.compressFormat, format.quality, out)
    return out.toByteArray()
}

/**
 * Quote studio: pick a design, colour and size, tidy the words, then save or share. Every design is a
 * light, print-style card (see [ArtStyle]); the preview is the exact image that gets shared.
 */
@Composable
fun CardStudioScreen(
    passageId: String,
    viewModel: PassagesViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = ZeusTheme.colors
    val type = ZeusTheme.type
    val passage by viewModel.observePassage(passageId).collectAsStateWithLifecycle(initialValue = null)
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val book = passage?.let { bookForPassage(it, uiState.books) }
    var style by remember { mutableStateOf(QuoteStylePrefs.get(context)) }
    var accent by remember { mutableStateOf(QuoteStylePrefs.accent(context)) }
    var size by remember { mutableStateOf(CardSize.PORTRAIT_4_5) }
    var format by remember { mutableStateOf(CardFormat.PNG) }
    var editing by remember { mutableStateOf(false) }
    var edited by remember(passage?.id) { mutableStateOf<String?>(null) }

    val quote = passage?.let { p ->
        QuoteShare(
            text = edited ?: com.solerunner26.zeusreader.text.IndicText.clean(p.text),
            bookTitle = book?.title ?: p.chapterTitle.orEmpty(),
            author = book?.authors.orEmpty(),
            language = p.language
        )
    }
    val rendered by produceState<Bitmap?>(null, quote, style, size, accent) {
        value = quote?.let { q -> withContext(Dispatchers.Default) { renderArtCard(context, q, style, size, accent = accent) } }
    }
    // Small live thumbnails of every design with this quote.
    val thumbs by produceState<Map<ArtStyle, Bitmap>>(emptyMap(), quote, accent) {
        val q = quote ?: return@produceState
        val out = LinkedHashMap<ArtStyle, Bitmap>()
        for (s in ArtStyle.entries) {
            withContext(Dispatchers.Default) {
                val full = renderArtCard(context, q, s, CardSize.PORTRAIT_4_5, accent = accent)
                out[s] = Bitmap.createScaledBitmap(full, 270, 338, true).also { full.recycle() }
            }
            value = LinkedHashMap(out)
        }
    }

    Box(modifier = modifier.fillMaxSize().statusBarsPadding().testTag("card_studio_root")) {
        Column(modifier = Modifier.fillMaxSize()) {
            ZeusTopBar(title = "Quote studio", subtitle = "Make it worth sharing", onBack = onBack)
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = ZeusSpacing.gutter)
                    .padding(bottom = rememberNavBarClearance())
                    .widthIn(max = ZeusSizes.contentMaxWidth),
                verticalArrangement = Arrangement.spacedBy(ZeusSpacing.lg)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = if (size == CardSize.STORY_9_16) ZeusSizes.coverShelfWidth / 2 else ZeusSpacing.none)
                        .aspectRatio(size.widthPx.toFloat() / size.heightPx.toFloat())
                        .clip(ZeusShapes.cardSmall)
                        .background(colors.line),
                    contentAlignment = Alignment.Center
                ) {
                    rendered?.let {
                        Image(bitmap = it.asImageBitmap(), contentDescription = "Quote card preview: ${style.label}", modifier = Modifier.fillMaxSize())
                    }
                }
                val ink = style.ink(accent)
                val ratio = contrastRatio(Color(ink.text), Color(ink.paper))
                Eyebrow(text = "${style.label} · ${style.blurb} · text contrast ${String.format(java.util.Locale.US, "%.1f", ratio)}:1", accent = true, maxLines = 2)

                SectionHeader("Design")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)) {
                    items(ArtStyle.entries.size, key = { ArtStyle.entries[it].name }) { i ->
                        val s = ArtStyle.entries[i]
                        val selected = s == style
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(ZeusSpacing.xs),
                            modifier = Modifier
                                .width(ZeusSizes.gridCoverCompact)
                                .clip(ZeusShapes.cardSmall)
                                .clickable { style = s; QuoteStylePrefs.set(context, s) }
                                .semantics { this.selected = selected; contentDescription = "${s.label} design" }
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(270f / 338f)
                                    .clip(ZeusShapes.cardSmall)
                                    .background(colors.line)
                                    .border(if (selected) ZeusSpacing.selectedBorderWidth * 2 else ZeusSpacing.hairline, if (selected) colors.accent else colors.line, ZeusShapes.cardSmall)
                            ) {
                                thumbs[s]?.let { Image(it.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize()) }
                            }
                            Text(s.label, style = type.caption, color = if (selected) colors.accentInk else colors.ink, maxLines = 1)
                        }
                    }
                }

                SectionCard(title = "Colour, size & words") {
                    Row(horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm), verticalAlignment = Alignment.CenterVertically) {
                        CardAccent.entries.forEach { a ->
                            val selected = a == accent
                            Box(
                                Modifier
                                    .size(ZeusSpacing.touchMin)
                                    .clip(ZeusShapes.circle)
                                    .clickable { accent = a; QuoteStylePrefs.setAccent(context, a) }
                                    .semantics { this.selected = selected; contentDescription = "${a.label} colour" },
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    Modifier
                                        .size(ZeusSizes.iconBox)
                                        .clip(ZeusShapes.circle)
                                        .background(Brush.linearGradient(listOf(Color(a.strong), Color(a.soft))))
                                        .border(if (selected) ZeusSpacing.selectedBorderWidth * 2 else ZeusSpacing.none, colors.ink, ZeusShapes.circle)
                                )
                            }
                        }
                    }
                    ZeusSegmented(
                        options = listOf("Square", "Post 4:5", "Story 9:16"),
                        selectedIndex = CardSize.entries.indexOf(size),
                        onSelect = { size = CardSize.entries[it] }
                    )
                    if (editing && quote != null) {
                        ZeusTextField(
                            value = quote.text,
                            onValueChange = { edited = it },
                            label = "Words on the card (your saved quote is not changed)",
                            singleLine = false,
                            minLines = 3,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)) {
                        SecondaryButton(if (editing) "Done editing" else "Trim the words", { editing = !editing }, icon = Icons.Rounded.Edit, modifier = Modifier.weight(1f))
                        if (edited != null) SecondaryButton("Reset", { edited = null }, modifier = Modifier.weight(1f))
                    }
                    if (quote != null && quoteIsLong(quote.text)) {
                        Text("Long quote — trimming it to the best lines makes a stronger card.", style = type.caption, color = colors.accentInk)
                    }
                    ZeusSegmented(
                        options = CardFormat.entries.map { it.label },
                        selectedIndex = CardFormat.entries.indexOf(format),
                        onSelect = { format = CardFormat.entries[it] }
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.md)) {
                    SecondaryButton(
                        label = "Save",
                        icon = Icons.Rounded.Download,
                        enabled = rendered != null,
                        onClick = {
                            val bmp = rendered ?: return@SecondaryButton
                            scope.launch {
                                val ok = saveToGallery(context, bmp, format)
                                snackbarHostState.showSnackbar(if (ok) "Saved to Pictures/ZeusReader" else "Save failed")
                            }
                        },
                        height = ZeusSpacing.primaryButtonHeight,
                        modifier = Modifier.weight(1f)
                    )
                    PrimaryButton(
                        label = "Share",
                        icon = Icons.Rounded.IosShare,
                        enabled = rendered != null,
                        onClick = {
                            val bmp = rendered ?: return@PrimaryButton
                            val current = passage ?: return@PrimaryButton
                            scope.launch {
                                shareCardViaSheet(context, bmp, format)
                                viewModel.incrementShareCount(current.id)
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
        ZeusSnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(ZeusSpacing.gutter)
                .navigationBarsPadding()
        )
    }
}

private suspend fun saveToGallery(context: Context, bitmap: Bitmap, format: CardFormat): Boolean =
    withContext(Dispatchers.IO) {
        runCatching {
            val filename = "zeus_card_${System.currentTimeMillis()}.${format.extension}"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, filename)
                put(MediaStore.Images.Media.MIME_TYPE, format.mimeType)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/ZeusReader")
                }
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext false
            resolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(format.compressFormat, format.quality, out)
            } ?: return@withContext false
            true
        }.getOrDefault(false)
    }

private suspend fun shareCardViaSheet(context: Context, bitmap: Bitmap, format: CardFormat) {
    val uri = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "share_cards").apply { mkdirs() }
        val file = File(dir, "zeus_card_${System.currentTimeMillis()}.${format.extension}")
        FileOutputStream(file).use { out ->
            bitmap.compress(format.compressFormat, format.quality, out)
        }
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = format.mimeType
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newRawUri("ZeusReader Passage Card", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(sendIntent, "Share passage card"))
}
