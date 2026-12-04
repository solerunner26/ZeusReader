package com.solerunner26.zeusreader.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.solerunner26.zeusreader.data.local.LibraryBookSummary
import com.solerunner26.zeusreader.ui.components.AccentBadge
import com.solerunner26.zeusreader.ui.components.BookCover
import com.solerunner26.zeusreader.ui.components.Eyebrow
import com.solerunner26.zeusreader.ui.components.PrimaryButton
import com.solerunner26.zeusreader.ui.components.ProgressBar
import com.solerunner26.zeusreader.ui.components.SectionCard
import com.solerunner26.zeusreader.ui.components.ZeusCard
import com.solerunner26.zeusreader.ui.components.ZeusTopBar
import com.solerunner26.zeusreader.ui.components.rememberNavBarClearance
import com.solerunner26.zeusreader.ui.mascot.OwlMascot
import com.solerunner26.zeusreader.ui.theme.ZeusSizes
import com.solerunner26.zeusreader.ui.theme.ZeusSpacing
import com.solerunner26.zeusreader.ui.theme.ZeusTheme

/**
 * Book info: shows that ZeusReader really fetched each book's cover, author, genre and description,
 * where they came from, live progress while it works, and a button to look everything up again.
 */
@Composable
fun BookInfoScreen(viewModel: LibraryViewModel, onBack: () -> Unit) {
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val records by viewModel.bookInfo.collectAsStateWithLifecycle()
    val progress by viewModel.bookInfoProgress.collectAsStateWithLifecycle()
    val books = (ui as? LibraryUiState.Populated)?.books.orEmpty()
    BookInfoContent(books, records, progress, onRefresh = { viewModel.refreshCoversAndMetadata(books, force = true) }, onBack = onBack)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BookInfoContent(
    books: List<LibraryBookSummary>,
    records: Map<String, BookInfoRecord>,
    progress: BookInfoProgress,
    onRefresh: () -> Unit,
    onBack: () -> Unit
) {
    val c = ZeusTheme.colors
    val type = ZeusTheme.type
    var open by remember { mutableStateOf<String?>(null) }
    val complete = books.count { b -> !b.coverPath.isNullOrBlank() && b.authors.isNotBlank() && b.category != "General" }
    Column(Modifier.fillMaxSize().statusBarsPadding().testTag("book_info")) {
        ZeusTopBar(title = "Book info", subtitle = "Covers & details for your library", onBack = onBack)
        LazyColumn(
            contentPadding = PaddingValues(start = ZeusSpacing.gutter, end = ZeusSpacing.gutter, bottom = rememberNavBarClearance()),
            verticalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)
        ) {
            item(key = "summary") {
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.md)) {
                        OwlMascot(ZeusSizes.mascotMedium - ZeusSpacing.xl, float = false)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ZeusSpacing.xxs)) {
                            Eyebrow(if (progress.running) "Fetching book details" else "Library details")
                            Text("$complete of ${books.size} books fully dressed", style = type.headline, color = c.ink)
                            Text(
                                if (progress.running) "Looking up “${progress.current}” (${progress.done + 1} of ${progress.total})…"
                                else "Covers come from the book file first, then Open Library and Google Books.",
                                style = type.caption, color = c.muted, maxLines = 2, overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    ProgressBar(if (progress.running && progress.total > 0) progress.done.toFloat() / progress.total else if (books.isEmpty()) 0f else complete.toFloat() / books.size)
                    PrimaryButton(
                        if (progress.running) "Working…" else "Refresh book info",
                        onRefresh,
                        icon = Icons.Rounded.Refresh,
                        enabled = !progress.running && books.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            items(books, key = { it.editionId }) { b ->
                val r = records[b.editionId]
                val expanded = open == b.editionId
                ZeusCard(Modifier.fillMaxWidth(), onClick = { open = if (expanded) null else b.editionId }) {
                    Row(horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.md)) {
                        BookCover(b.title, Modifier.width(ZeusSizes.coverShelfWidth / 2 + ZeusSpacing.md).aspectRatio(2f / 3f), authors = b.authors, format = b.primaryFormat, coverPath = b.coverPath, compact = true)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ZeusSpacing.xxs)) {
                            Text(b.title, style = type.label, color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(b.authors.ifBlank { "Author unknown" }, style = type.caption, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.xs), verticalArrangement = Arrangement.spacedBy(ZeusSpacing.xxs)) {
                                Check("Cover", !b.coverPath.isNullOrBlank())
                                Check("Author", b.authors.isNotBlank())
                                Check(b.category.takeIf { it != "General" } ?: "Genre", b.category != "General")
                                Check("About", !r?.description.isNullOrBlank())
                            }
                            Text(
                                r?.status ?: if (progress.running) "Waiting in line…" else "Not checked yet",
                                style = type.caption, color = c.accentInk, maxLines = 2, overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (expanded && r != null) {
                        if (r.coverSource.isNotBlank()) Text("Cover: ${r.coverSource}", style = type.caption, color = c.muted)
                        if (r.detailsSource.isNotBlank()) Text("Details: ${r.detailsSource}" + if (r.year.isNotBlank()) " · first published ${r.year}" else "", style = type.caption, color = c.muted)
                        if (r.description.isNotBlank()) Text(r.description, style = type.body, color = c.ink)
                        if (r.checkedAtMs > 0) Text("Checked ${android.text.format.DateUtils.getRelativeTimeSpanString(r.checkedAtMs)}", style = type.caption, color = c.muted)
                    }
                }
            }
        }
    }
}

@Composable
private fun Check(label: String, ok: Boolean) {
    if (ok) {
        AccentBadge("✓ $label")
    } else {
        val c = ZeusTheme.colors
        Text(
            "– $label",
            style = ZeusTheme.type.caption,
            color = c.muted,
            modifier = Modifier
                .clip(com.solerunner26.zeusreader.ui.theme.ZeusShapes.pill)
                .background(c.line)
                .padding(horizontal = ZeusSpacing.sm, vertical = ZeusSpacing.xxs)
        )
    }
}
