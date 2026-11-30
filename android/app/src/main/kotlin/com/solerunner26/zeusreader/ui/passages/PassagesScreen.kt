package com.solerunner26.zeusreader.ui.passages

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.ViewCarousel
import androidx.compose.material.icons.automirrored.rounded.ViewList
import com.solerunner26.zeusreader.ui.components.PrimaryButton
import com.solerunner26.zeusreader.ui.theme.neonBorder
import com.solerunner26.zeusreader.ui.theme.pressScale
import com.solerunner26.zeusreader.ui.theme.rememberAccentBrush
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.solerunner26.zeusreader.data.PassageWithTags
import com.solerunner26.zeusreader.data.local.LibraryBookSummary
import com.solerunner26.zeusreader.ui.components.BoltMascot
import com.solerunner26.zeusreader.ui.components.CircleIconButton
import com.solerunner26.zeusreader.ui.components.EmptyState
import com.solerunner26.zeusreader.ui.components.Eyebrow
import com.solerunner26.zeusreader.ui.components.GradientCard
import com.solerunner26.zeusreader.ui.components.SecondaryButton
import com.solerunner26.zeusreader.ui.components.ZeusCard
import com.solerunner26.zeusreader.ui.components.ZeusChip
import com.solerunner26.zeusreader.ui.components.ZeusChipRow
import com.solerunner26.zeusreader.ui.components.ZeusDialog
import com.solerunner26.zeusreader.ui.components.ZeusSegmented
import com.solerunner26.zeusreader.ui.components.ZeusSnackbarHost
import com.solerunner26.zeusreader.ui.components.ZeusTextField
import com.solerunner26.zeusreader.ui.components.ZeusTopBar
import com.solerunner26.zeusreader.ui.components.rememberNavBarClearance
import com.solerunner26.zeusreader.ui.components.staggerIn
import com.solerunner26.zeusreader.ui.theme.ZeusShapes
import com.solerunner26.zeusreader.ui.theme.ZeusSizes
import com.solerunner26.zeusreader.ui.theme.ZeusSpacing
import com.solerunner26.zeusreader.ui.theme.ZeusTheme

@Composable
fun PassagesScreen(
    viewModel: PassagesViewModel,
    onOpenPassage: (String) -> Unit,
    onCreateCard: (String) -> Unit,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val rawState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    val uiState = remember(rawState) { rawState.copy(books = rawState.books.map(com.solerunner26.zeusreader.ui.library.BookDetailsStore.of(context)::apply)) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val hue = com.solerunner26.zeusreader.ui.theme.LocalZeusPalette.current.hueAngle
    LaunchedEffect(viewModel) {
        viewModel.lastDeletedId.collect { deletedId ->
            val result = snackbarHostState.showSnackbar("Highlight deleted", actionLabel = "Undo", duration = SnackbarDuration.Short)
            if (result == SnackbarResult.ActionPerformed) viewModel.restorePassage(deletedId)
        }
    }
    PassagesContent(
        uiState = uiState,
        snackbarHostState = snackbarHostState,
        onBack = onBack,
        onSearchQueryChange = viewModel::onSearchQueryChange,
        onSelectFolder = viewModel::selectFolder,
        onSortMode = viewModel::setSortMode,
        onToggleSelection = viewModel::toggleSelection,
        onClearSelection = viewModel::clearSelection,
        onDeleteSelected = viewModel::deleteSelected,
        onMoveSelected = viewModel::moveSelectedToFolder,
        onCreateFolder = viewModel::createFolder,
        onDeleteFolder = viewModel::deleteFolder,
        onSoftDelete = viewModel::softDeletePassage,
        onSaveManual = { book, text, page, note ->
            viewModel.saveManualPassage(book = book, text = text, pageLabel = page, folderId = uiState.selectedFolderId?.takeIf { it != PassagesViewModel.UNSORTED_FOLDER_KEY }, note = note)
        },
        onOpenPassage = onOpenPassage,
        onCreateCard = onCreateCard,
        onShareQuotes = { ids, collection ->
            val picked = uiState.passages.filter { it.passage.id in ids }.map { it.passage }
            scope.launch {
                runCatching { shareQuoteCards(context, picked.map { it.toQuoteShare(uiState.books) }, hue, collection) }
                picked.forEach { viewModel.incrementShareCount(it.id) }
            }
        },
        modifier = modifier
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PassagesContent(
    uiState: PassagesUiState,
    snackbarHostState: SnackbarHostState,
    onSearchQueryChange: (String) -> Unit,
    onSelectFolder: (String?) -> Unit,
    onSortMode: (PassageSortMode) -> Unit,
    onToggleSelection: (String) -> Unit,
    onClearSelection: () -> Unit,
    onDeleteSelected: () -> Unit,
    onMoveSelected: (String?) -> Unit,
    onCreateFolder: (String) -> Unit,
    onDeleteFolder: (String) -> Unit,
    onSoftDelete: (String) -> Unit,
    onSaveManual: (LibraryBookSummary, String, String?, String?) -> Unit,
    onOpenPassage: (String) -> Unit,
    onCreateCard: (String) -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    onShareQuotes: (ids: List<String>, collectionName: String?) -> Unit = { _, _ -> }
) {
    val c = ZeusTheme.colors
    val type = ZeusTheme.type
    var showSearch by remember { mutableStateOf(uiState.searchQuery.isNotBlank()) }
    var showAddMenu by remember { mutableStateOf(false) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var showNewPassageDialog by remember { mutableStateOf(false) }
    var showMoveDialog by remember { mutableStateOf(false) }
    val selecting = uiState.selectedIds.isNotEmpty()
    val bottom = rememberNavBarClearance()
    var showList by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf<RingQuote?>(null) }

    Box(modifier.fillMaxSize().statusBarsPadding().testTag("passages_screen_root")) {
        Column(Modifier.fillMaxSize()) {
            if (selecting) {
                ZeusTopBar("${uiState.selectedIds.size} selected") {
                    CircleIconButton(Icons.Rounded.Share, "Share selected quotes", { onShareQuotes(uiState.selectedIds.toList(), null); onClearSelection() })
                    CircleIconButton(Icons.AutoMirrored.Rounded.DriveFileMove, "Move to collection", { showMoveDialog = true })
                    CircleIconButton(Icons.Rounded.DeleteOutline, "Delete selected", onDeleteSelected, tint = c.rose)
                    CircleIconButton(Icons.Rounded.Close, "Cancel selection", onClearSelection)
                }
            } else {
                ZeusTopBar("Quotes", subtitle = "${plural(uiState.passages.size, "quote")} · ${plural(uiState.folders.size, "collection")}", onBack = onBack) {
                    CircleIconButton(if (showList) Icons.Rounded.ViewCarousel else Icons.AutoMirrored.Rounded.ViewList, if (showList) "Show card ring" else "Show as list", { showList = !showList })
                    CircleIconButton(Icons.Rounded.Search, "Search quotes", { showSearch = !showSearch })
                    Box {
                        CircleIconButton(Icons.Rounded.Add, "New quote or collection", { showAddMenu = true }, filled = true)
                        DropdownMenu(expanded = showAddMenu, onDismissRequest = { showAddMenu = false }, shape = ZeusShapes.card, containerColor = c.card) {
                            DropdownMenuItem(leadingIcon = { Icon(Icons.Rounded.FormatQuote, null, tint = c.accentInk) }, text = { Text("Type a quote", style = type.label, color = c.ink) }, onClick = { showAddMenu = false; showNewPassageDialog = true })
                            DropdownMenuItem(leadingIcon = { Icon(Icons.Rounded.CreateNewFolder, null, tint = c.accentInk) }, text = { Text("New collection", style = type.label, color = c.ink) }, onClick = { showAddMenu = false; showNewFolderDialog = true })
                        }
                    }
                }
            }
            val selectedFolder = uiState.folders.firstOrNull { it.id == uiState.selectedFolderId }
            val collectionName = when (uiState.selectedFolderId) {
                null -> "All quotes"
                PassagesViewModel.UNSORTED_FOLDER_KEY -> "Unsorted"
                else -> selectedFolder?.name ?: "Collection"
            }
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = bottom),
                verticalArrangement = Arrangement.spacedBy(ZeusSpacing.md)
            ) {
                if (showSearch && !selecting) {
                    item(key = "search") {
                        ZeusTextField(uiState.searchQuery, onSearchQueryChange, placeholder = "Search quotes, notes, tags", leadingIcon = Icons.Rounded.Search, modifier = Modifier.fillMaxWidth().padding(horizontal = ZeusSpacing.gutter))
                    }
                }
                item(key = "collections") {
                    Column(verticalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)) {
                        Eyebrow("Collections", modifier = Modifier.padding(horizontal = ZeusSpacing.gutter))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = ZeusSpacing.gutter),
                            horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)
                        ) {
                            item(key = "all") { CollectionTile("All quotes", uiState.totalCount(), uiState.selectedFolderId == null) { onSelectFolder(null) } }
                            items(uiState.folders, key = { it.id }) { f ->
                                CollectionTile(f.name, uiState.countIn(f.id), uiState.selectedFolderId == f.id) { onSelectFolder(f.id) }
                            }
                            item(key = "unsorted") {
                                CollectionTile("Unsorted", uiState.countIn(null), uiState.selectedFolderId == PassagesViewModel.UNSORTED_FOLDER_KEY) { onSelectFolder(PassagesViewModel.UNSORTED_FOLDER_KEY) }
                            }
                            item(key = "new") { NewCollectionTile { showNewFolderDialog = true } }
                        }
                    }
                }
                item(key = "collection_actions") {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = ZeusSpacing.gutter),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)
                    ) {
                        PrimaryButton(
                            "Share “$collectionName”",
                            { onShareQuotes(uiState.passages.map { it.passage.id }, collectionName) },
                            modifier = Modifier.weight(1f),
                            icon = Icons.Rounded.Share,
                            leadingIcon = true,
                            enabled = uiState.passages.isNotEmpty()
                        )
                        if (selectedFolder != null) {
                            CircleIconButton(Icons.Rounded.DeleteOutline, "Delete collection ${selectedFolder.name}", { onDeleteFolder(selectedFolder.id) }, tint = c.rose)
                        }
                        CircleIconButton(Icons.AutoMirrored.Rounded.Sort, "Sort: ${uiState.sortMode.label}", {
                            onSortMode(PassageSortMode.entries[(uiState.sortMode.ordinal + 1) % PassageSortMode.entries.size])
                        })
                    }
                }
                if (uiState.passages.isEmpty()) {
                    item(key = "empty") {
                        EmptyState(
                            title = "No quotes here yet",
                            message = "While reading, tap any word and press ❝ to keep its sentence — or long-press to select a passage and tap Save quote.",
                            actionLabel = "Type a quote",
                            onAction = { showNewPassageDialog = true },
                            modifier = Modifier.padding(horizontal = ZeusSpacing.gutter)
                        )
                    }
                } else if (!showList && !selecting) {
                    item(key = "ring") {
                        QuoteRing(
                            quotes = uiState.passages.map { RingQuote(it.passage.id, it.passage.toQuoteShare(uiState.books)) },
                            onShare = { onShareQuotes(listOf(it.id), null) },
                            onOpen = { focused = it }
                        )
                    }
                    item(key = "ring_hint") {
                        Text(
                            "Swipe to spin · tap a card to bring it round · tap the front card to open it",
                            style = type.caption, color = c.muted,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = ZeusSpacing.gutter)
                        )
                    }
                } else {
                    itemsIndexed(uiState.passages, key = { _, it -> it.passage.id }) { i, item ->
                        val folderName = uiState.folders.firstOrNull { it.id == item.passage.folderId }?.name ?: "Unsorted"
                        QuoteItem(
                            item = item,
                            quote = item.passage.toQuoteShare(uiState.books),
                            folderName = folderName,
                            isSelected = item.passage.id in uiState.selectedIds,
                            onClick = { if (selecting) onToggleSelection(item.passage.id) else onOpenPassage(item.passage.id) },
                            onLongClick = { onToggleSelection(item.passage.id) },
                            onShare = { onShareQuotes(listOf(item.passage.id), null) },
                            onEditCard = { onCreateCard(item.passage.id) },
                            onDelete = { onSoftDelete(item.passage.id) },
                            modifier = Modifier.padding(horizontal = ZeusSpacing.gutter).staggerIn(i)
                        )
                    }
                }
            }
        }
        ZeusSnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter).padding(ZeusSpacing.gutter).padding(bottom = bottom))
        QuoteFocusOverlay(
            item = focused,
            onDismiss = { focused = null },
            onShare = { onShareQuotes(listOf(it.id), null) },
            onStyle = { focused = null; onCreateCard(it.id) }
        )
    }

    if (showNewFolderDialog) {
        var name by remember { mutableStateOf("") }
        ZeusDialog(onDismissRequest = { showNewFolderDialog = false }, title = "New collection", confirmLabel = "Create", confirmEnabled = name.isNotBlank(), onConfirm = { onCreateFolder(name.trim()); showNewFolderDialog = false }) {
            ZeusTextField(name, { name = it }, label = "Collection name", modifier = Modifier.fillMaxWidth())
        }
    }
    if (showMoveDialog) {
        ZeusDialog(onDismissRequest = { showMoveDialog = false }, title = "Move to collection", confirmLabel = "Done", onConfirm = { showMoveDialog = false }, dismissLabel = null) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm), verticalArrangement = Arrangement.spacedBy(ZeusSpacing.xs)) {
                ZeusChip("Unsorted", false, { onMoveSelected(null); showMoveDialog = false })
                uiState.folders.forEach { f -> ZeusChip(f.name, false, { onMoveSelected(f.id); showMoveDialog = false }) }
            }
        }
    }
    if (showNewPassageDialog) {
        ManualPassageDialog(uiState.books, { showNewPassageDialog = false }) { b, t, p, n -> onSaveManual(b, t, p, n); showNewPassageDialog = false }
    }
}

private fun plural(n: Int, word: String) = if (n == 1) "1 $word" else "$n ${word}s"

private fun PassagesUiState.totalCount(): Int? =
    if (folderCounts.isNotEmpty()) folderCounts.values.sum() else if (selectedFolderId == null && searchQuery.isBlank()) passages.size else null

private fun PassagesUiState.countIn(folderId: String?): Int? =
    if (folderCounts.isNotEmpty()) folderCounts[folderId] ?: 0
    else if (selectedFolderId == null && searchQuery.isBlank()) passages.count { it.passage.folderId == folderId } else null

@Composable
private fun CollectionTile(name: String, count: Int?, selected: Boolean, onClick: () -> Unit) {
    val c = ZeusTheme.colors
    val type = ZeusTheme.type
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Box(
        Modifier
            .size(ZeusSizes.collectionTileWidth, ZeusSizes.collectionTileHeight)
            .pressScale(source)
            .neonBorder(selected, ZeusShapes.card)
            .clip(ZeusShapes.card)
            .background(if (selected) rememberAccentBrush() else androidx.compose.ui.graphics.SolidColor(c.card))
            .clickable(source, indication = androidx.compose.material3.ripple(), role = androidx.compose.ui.semantics.Role.Tab, onClick = onClick)
            .padding(ZeusSpacing.md)
    ) {
        Icon(Icons.Rounded.FormatQuote, null, tint = if (selected) c.onAccent else c.accentInk, modifier = Modifier.size(ZeusSizes.iconMd))
        Column(Modifier.align(Alignment.BottomStart)) {
            Text(name, style = type.label, color = if (selected) c.onAccent else c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (count != null) Text(if (count == 1) "1 quote" else "$count quotes", style = type.caption, color = if (selected) c.onAccent.copy(alpha = 0.85f) else c.muted, maxLines = 1)
        }
    }
}

@Composable
private fun NewCollectionTile(onClick: () -> Unit) {
    val c = ZeusTheme.colors
    Column(
        Modifier
            .size(ZeusSizes.collectionTileHeight, ZeusSizes.collectionTileHeight)
            .clip(ZeusShapes.card)
            .background(c.tint)
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
            .padding(ZeusSpacing.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(ZeusSpacing.xs, Alignment.CenterVertically)
    ) {
        Icon(Icons.Rounded.Add, null, tint = c.accentInk, modifier = Modifier.size(ZeusSizes.iconMd))
        Text("New", style = ZeusTheme.type.label, color = c.accentInk, maxLines = 1)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QuoteItem(
    item: PassageWithTags,
    quote: QuoteShare,
    folderName: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onShare: () -> Unit,
    onEditCard: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = ZeusTheme.colors
    val type = ZeusTheme.type
    ZeusCard(modifier.fillMaxWidth(), selected = isSelected, padding = PaddingValues(ZeusSpacing.none)) {
        Box(Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick)) {
            QuoteCardPreview(quote, maxLines = 5)
        }
        Row(
            Modifier.fillMaxWidth().padding(start = ZeusSpacing.cardPadding, end = ZeusSpacing.xs, top = ZeusSpacing.xs, bottom = ZeusSpacing.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val meta = listOfNotNull(if (isSelected) "Selected" else folderName, item.passage.pageLabel?.takeIf { it.isNotBlank() }).joinToString(" · ")
            Text(meta, style = type.caption, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            CircleIconButton(Icons.Rounded.Share, "Share quote card", onShare, tint = c.accentInk)
            CircleIconButton(Icons.Rounded.Palette, "Change card style", onEditCard, tint = c.muted)
            CircleIconButton(Icons.Rounded.DeleteOutline, "Delete quote", onDelete, tint = c.muted)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ManualPassageDialog(books: List<LibraryBookSummary>, onDismiss: () -> Unit, onSave: (LibraryBookSummary, String, String?, String?) -> Unit) {
    var selectedBook by remember(books) { mutableStateOf(books.firstOrNull()) }
    var text by remember { mutableStateOf("") }
    var page by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    ZeusDialog(onDismissRequest = onDismiss, title = "New highlight", confirmLabel = "Save", confirmEnabled = selectedBook != null && text.isNotBlank(), onConfirm = { selectedBook?.let { onSave(it, text, page, note) } }) {
        if (books.isEmpty()) {
            Text("Import a book into your library first.", style = ZeusTheme.type.body, color = ZeusTheme.colors.muted)
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.xsPlus), verticalArrangement = Arrangement.spacedBy(ZeusSpacing.xs), maxLines = 3) {
                books.take(6).forEach { b -> ZeusChip(b.title, selectedBook?.editionId == b.editionId, { selectedBook = b }, outline = selectedBook?.editionId != b.editionId) }
            }
            ZeusTextField(text, { text = it }, label = "Passage text", singleLine = false, minLines = 3, modifier = Modifier.fillMaxWidth())
            ZeusTextField(page, { page = it }, label = "Page (optional)", modifier = Modifier.fillMaxWidth())
            ZeusTextField(note, { note = it }, label = "Note (optional)", modifier = Modifier.fillMaxWidth())
        }
    }
}
