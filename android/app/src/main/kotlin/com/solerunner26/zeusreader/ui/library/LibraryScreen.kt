package com.solerunner26.zeusreader.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.ViewModule
import androidx.compose.ui.draw.clip
import com.solerunner26.zeusreader.ui.components.SectionHeader

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.solerunner26.zeusreader.R
import com.solerunner26.zeusreader.data.importer.BookCoverAndMetadataExtractor
import com.solerunner26.zeusreader.data.local.LibraryBookSummary
import com.solerunner26.zeusreader.data.local.UnsupportedFileEntity
import com.solerunner26.zeusreader.data.local.WatchedFolderEntity
import com.solerunner26.zeusreader.ui.components.BookCover
import com.solerunner26.zeusreader.ui.components.CircleIconButton
import com.solerunner26.zeusreader.ui.components.EmptyState
import com.solerunner26.zeusreader.ui.components.Eyebrow
import com.solerunner26.zeusreader.ui.components.MenuRow
import com.solerunner26.zeusreader.ui.components.PrimaryButton
import com.solerunner26.zeusreader.ui.components.ProgressBar
import com.solerunner26.zeusreader.ui.components.ScreenTitle
import com.solerunner26.zeusreader.ui.components.SecondaryButton
import com.solerunner26.zeusreader.ui.components.TextAction
import com.solerunner26.zeusreader.ui.components.Tone
import com.solerunner26.zeusreader.ui.components.ZeusBottomSheet
import com.solerunner26.zeusreader.ui.components.ZeusCard
import com.solerunner26.zeusreader.ui.components.ZeusChip
import com.solerunner26.zeusreader.ui.components.ZeusChipRow
import com.solerunner26.zeusreader.ui.components.ZeusLinearProgress
import com.solerunner26.zeusreader.ui.components.ZeusSnackbarHost
import com.solerunner26.zeusreader.ui.components.ZeusTextField
import com.solerunner26.zeusreader.ui.components.rememberNavClearance
import com.solerunner26.zeusreader.ui.components.staggerIn
import com.solerunner26.zeusreader.ui.home.knownProgress
import com.solerunner26.zeusreader.ui.home.progressLabel
import com.solerunner26.zeusreader.ui.theme.ZeusReaderTheme
import com.solerunner26.zeusreader.ui.theme.ZeusShapes
import com.solerunner26.zeusreader.ui.theme.ZeusSizes
import com.solerunner26.zeusreader.ui.theme.ZeusSpacing
import com.solerunner26.zeusreader.ui.theme.ZeusTheme

/** UI-side reading-progress filter applied on top of the ViewModel's format filter. */
enum class ProgressFilter(val label: String) { ALL("All"), READING("Reading"), NEW("Not started"), }

/** UI-side sort order. */
enum class LibrarySort(val label: String) { GENRE("Genre"), RECENT("Recent"), TITLE("Title"), AUTHOR("Author") }

/** Genre shelf of a book ("General" is shown as "Other"). */
internal fun LibraryBookSummary.genre(): String = category.ifBlank { "General" }.let { if (it.equals("General", ignoreCase = true)) "Other" else it }

/** Genres present in [books], in shelf order, with how many books each has. */
internal fun genresOf(books: List<LibraryBookSummary>): List<Pair<String, Int>> {
    val order = BookCoverAndMetadataExtractor.RACK_CATEGORIES
    return books.groupingBy { it.genre() }.eachCount().toList().sortedWith(
        compareBy<Pair<String, Int>>({ if (it.first == "Other") Int.MAX_VALUE else order.indexOf(it.first).let { i -> if (i < 0) order.size else i } }, { it.first })
    )
}

@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    onOpenBook: (LibraryBookSummary) -> Unit,
    onOpenVocabulary: () -> Unit = {},
    onOpenPrepareOffline: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenOnline: () -> Unit = {},
    onOpenBookInfo: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val selectedRack by viewModel.selectedRackCategory.collectAsStateWithLifecycle()
    val isImporting by viewModel.isImporting.collectAsStateWithLifecycle()
    val watchedFolders by viewModel.watchedFolders.collectAsStateWithLifecycle()
    val unsupportedFiles by viewModel.unsupportedFiles.collectAsStateWithLifecycle()

    LaunchedEffect((uiState as? LibraryUiState.Populated)?.books?.size) {
        val books = (uiState as? LibraryUiState.Populated)?.books.orEmpty()
        if (books.isNotEmpty()) {
            viewModel.refreshCoversAndMetadata(books)
        }
    }
    val snackbarHostState = remember { SnackbarHostState() }
    var showWatchedFoldersSheet by remember { mutableStateOf(false) }
    var showUnsupportedSheet by remember { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            viewModel.importUris(uris, origin = "picker")
        }
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri: Uri? ->
        if (treeUri != null) {
            viewModel.registerWatchedFolder(treeUri)
        }
    }

    LibraryScreenContent(
        uiState = uiState,
        selectedRackCategory = selectedRack,
        isImporting = isImporting,
        unsupportedCount = unsupportedFiles.size,
        snackbarHostState = snackbarHostState,
        onImportClick = {
            documentPickerLauncher.launch(
                arrayOf("*/*")
            )
        },
        onOpenWatchedFolders = { showWatchedFoldersSheet = true },
        onOpenUnsupportedFiles = { showUnsupportedSheet = true },
        onOpenVocabulary = onOpenVocabulary,
        onOpenPrepareOffline = onOpenPrepareOffline,
        onOpenSettings = onOpenSettings,
        onOpenOnline = onOpenOnline,
        onOpenBookInfo = onOpenBookInfo,
        onSearchQueryChange = viewModel::onSearchQueryChange,
        onFilterSelected = viewModel::onFilterSelected,
        onRackSelected = viewModel::onRackCategorySelected,
        onOpenBook = onOpenBook,
        modifier = modifier,
        onEditDetails = viewModel::editDetails
    )

    if (showWatchedFoldersSheet) {
        WatchedFoldersBottomSheet(
            folders = watchedFolders,
            onDismiss = { showWatchedFoldersSheet = false },
            onAddFolder = { folderPickerLauncher.launch(null) },
            onRescanAll = viewModel::rescanWatchedFolders,
            onRemoveFolder = viewModel::removeWatchedFolder
        )
    }

    if (showUnsupportedSheet) {
        UnsupportedFilesBottomSheet(
            files = unsupportedFiles,
            onClear = viewModel::clearUnsupportedFiles,
            onDismiss = { showUnsupportedSheet = false }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LibraryScreenContent(
    uiState: LibraryUiState,
    selectedRackCategory: String = "All",
    isImporting: Boolean,
    unsupportedCount: Int = 0,
    snackbarHostState: SnackbarHostState,
    onImportClick: () -> Unit,
    onOpenWatchedFolders: () -> Unit,
    onOpenUnsupportedFiles: () -> Unit = {},
    onOpenVocabulary: () -> Unit = {},
    onOpenPrepareOffline: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenOnline: () -> Unit = {},
    onOpenBookInfo: () -> Unit = {},
    onSearchQueryChange: (String) -> Unit,
    onFilterSelected: (LibraryFormatFilter) -> Unit,
    onRackSelected: (String) -> Unit = {},
    onOpenBook: (LibraryBookSummary) -> Unit,
    modifier: Modifier = Modifier,
    onEditDetails: ((LibraryBookSummary, String, String, String) -> Unit)? = null
) {
    val c = ZeusTheme.colors
    val type = ZeusTheme.type
    val navClearance = rememberNavClearance()
    var editing by remember { mutableStateOf<LibraryBookSummary?>(null) }
    var progressFilter by rememberSaveable { mutableStateOf(ProgressFilter.ALL) }
    var sort by rememberSaveable { mutableStateOf(LibrarySort.GENRE) }
    var genre by rememberSaveable { mutableStateOf("All") }
    var compact by rememberSaveable { mutableStateOf(true) }
    var showFilters by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    val populated = uiState as? LibraryUiState.Populated
    val total = populated?.books?.size ?: 0
    val inProgress = populated?.books?.count { (it.lastPageIndex ?: 0) > 0 } ?: 0

    Box(modifier.fillMaxSize().statusBarsPadding().testTag("library_screen_root")) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = ZeusSpacing.gutter, end = ZeusSpacing.gutter, top = ZeusSpacing.md, bottom = ZeusSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)
            ) {
                ScreenTitle("Library", subtitle = "$total books · $inProgress in progress", modifier = Modifier.weight(1f))
                if (unsupportedCount > 0) CircleIconButton(Icons.Rounded.WarningAmber, "Unsupported files ($unsupportedCount)", onOpenUnsupportedFiles, tint = c.rose)
                CircleIconButton(if (compact) Icons.Rounded.ViewModule else Icons.Rounded.GridView, if (compact) "Bigger tiles" else "Smaller tiles", { compact = !compact }, enabled = populated != null)
                CircleIconButton(Icons.Rounded.Tune, "Filter books", { showFilters = true }, enabled = populated != null)
                Box {
                    CircleIconButton(Icons.Rounded.MoreVert, "More library options", { menuOpen = true })
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, shape = ZeusShapes.card, containerColor = c.card) {
                        LibraryMenuItem(Icons.Rounded.FolderCopy, stringResource(R.string.library_watched_folders)) { menuOpen = false; onOpenWatchedFolders() }
                        LibraryMenuItem(Icons.Rounded.Public, "Find books online") { menuOpen = false; onOpenOnline() }
                        LibraryMenuItem(Icons.Rounded.Refresh, "Book info (covers & details)") { menuOpen = false; onOpenBookInfo() }
                        LibraryMenuItem(Icons.Rounded.Translate, "Offline language packs") { menuOpen = false; onOpenPrepareOffline() }
                        LibraryMenuItem(Icons.Rounded.Settings, "Settings") { menuOpen = false; onOpenSettings() }
                    }
                }
                CircleIconButton(Icons.Rounded.Add, stringResource(R.string.library_import_cta), onImportClick, filled = true)
            }
            if (isImporting) ZeusLinearProgress(modifier = Modifier.padding(horizontal = ZeusSpacing.gutter, vertical = ZeusSpacing.xs))

            when (uiState) {
                LibraryUiState.Loading -> Box(Modifier.fillMaxSize().padding(ZeusSpacing.huge), contentAlignment = Alignment.Center) { ZeusLinearProgress() }
                LibraryUiState.Empty -> Box(Modifier.fillMaxSize().padding(horizontal = ZeusSpacing.gutter).padding(bottom = navClearance), contentAlignment = Alignment.Center) {
                    EmptyState(
                        title = stringResource(R.string.library_empty_title),
                        message = stringResource(R.string.library_empty_subtitle),
                        actionLabel = stringResource(R.string.library_import_cta),
                        actionIcon = Icons.Rounded.FileOpen,
                        onAction = onImportClick,
                        secondaryLabel = stringResource(R.string.library_watched_folders),
                        onSecondary = onOpenWatchedFolders
                    )
                }
                is LibraryUiState.Populated -> {
                    val books = remember(uiState.books, progressFilter, sort, genre) {
                        uiState.books
                            .filter { genre == "All" || it.genre() == genre }
                            .filter {
                                when (progressFilter) {
                                    ProgressFilter.ALL -> true
                                    ProgressFilter.READING -> (it.lastPageIndex ?: 0) > 0
                                    ProgressFilter.NEW -> (it.lastPageIndex ?: 0) <= 0
                                }
                            }
                            .let { list ->
                                when (sort) {
                                    LibrarySort.GENRE -> list.sortedWith(compareBy<LibraryBookSummary> { b -> genresOf(uiState.books).indexOfFirst { it.first == b.genre() } }.thenByDescending { it.updatedAtEpochMs })
                                    LibrarySort.RECENT -> list.sortedByDescending { it.updatedAtEpochMs }
                                    LibrarySort.TITLE -> list.sortedBy { it.title.lowercase() }
                                    LibrarySort.AUTHOR -> list.sortedBy { it.authors.lowercase() }
                                }
                            }
                    }
                    LibraryGrid(
                        state = uiState,
                        books = books,
                        progressFilter = progressFilter,
                        onProgressFilter = { progressFilter = it },
                        onSearchQueryChange = onSearchQueryChange,
                        onFilterSelected = onFilterSelected,
                        onOpenBook = onOpenBook,
                        onLongPressBook = if (onEditDetails != null) ({ editing = it }) else null,
                        bottomPadding = navClearance,
                        genres = genresOf(uiState.books),
                        genre = genre,
                        onGenre = { genre = it },
                        groupByGenre = sort == LibrarySort.GENRE && genre == "All",
                        compact = compact
                    )
                }
                is LibraryUiState.Error -> Box(Modifier.fillMaxSize().padding(ZeusSpacing.xxl), contentAlignment = Alignment.Center) {
                    Text(uiState.message, style = type.body, color = c.rose, textAlign = TextAlign.Center)
                }
            }
        }
        ZeusSnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter).padding(horizontal = ZeusSpacing.gutter).padding(bottom = navClearance))
    }

    editing?.let { book ->
        EditBookDetailsSheet(book, { editing = null }) { t, a, g -> onEditDetails?.invoke(book, t, a, g) }
    }

    if (showFilters && populated != null) {
        ZeusBottomSheet(
            onDismissRequest = { showFilters = false },
            title = "Filter books",
            headerAction = {
                TextAction("Reset", {
                    progressFilter = ProgressFilter.ALL
                    sort = LibrarySort.GENRE
                    genre = "All"
                    onFilterSelected(LibraryFormatFilter.ALL)
                    onRackSelected("All")
                })
            }
        ) {
            Eyebrow("Format", accent = false)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm), verticalArrangement = Arrangement.spacedBy(ZeusSpacing.xs)) {
                FormatChips(populated.selectedFilter, onFilterSelected)
            }
            Eyebrow("Progress", accent = false)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm), verticalArrangement = Arrangement.spacedBy(ZeusSpacing.xs)) {
                ProgressFilter.entries.forEach { ZeusChip(it.label, progressFilter == it, { progressFilter = it }, outline = progressFilter != it) }
            }
            Eyebrow("Genre", accent = false)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm), verticalArrangement = Arrangement.spacedBy(ZeusSpacing.xs)) {
                ZeusChip("All", genre == "All", { genre = "All"; onRackSelected("All") }, outline = genre != "All")
                genresOf(populated.books).forEach { (g, n) ->
                    ZeusChip("$g · $n", genre == g, { genre = g; onRackSelected("All") }, outline = genre != g)
                }
            }
            Eyebrow("Sort by", accent = false)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm), verticalArrangement = Arrangement.spacedBy(ZeusSpacing.xs)) {
                LibrarySort.entries.forEach { ZeusChip(it.label, sort == it, { sort = it }, outline = sort != it) }
            }
            PrimaryButton("Show books", { showFilters = false }, modifier = Modifier.fillMaxWidth())
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditBookDetailsSheet(book: LibraryBookSummary, onDismiss: () -> Unit, onSave: (String, String, String) -> Unit) {
    var title by remember(book.editionId) { mutableStateOf(book.title) }
    var authors by remember(book.editionId) { mutableStateOf(book.authors) }
    var genre by remember(book.editionId) { mutableStateOf(book.category.ifBlank { "General" }) }
    ZeusBottomSheet(onDismissRequest = onDismiss, title = "Edit details", subtitle = "Used on the shelf, quote cards and search") {
        ZeusTextField(title, { title = it }, label = "Title", modifier = Modifier.fillMaxWidth())
        ZeusTextField(authors, { authors = it }, label = "Author", modifier = Modifier.fillMaxWidth())
        Eyebrow("Genre", accent = false)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm), verticalArrangement = Arrangement.spacedBy(ZeusSpacing.xs)) {
            (BookCoverAndMetadataExtractor.RACK_CATEGORIES.filter { it != "All" } + "General").distinct().forEach { g ->
                ZeusChip(if (g == "General") "Other" else g, genre == g, { genre = g }, outline = genre != g)
            }
        }
        PrimaryButton("Save", { onSave(title, authors, genre); onDismiss() }, enabled = title.isNotBlank(), modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun FormatChips(selected: LibraryFormatFilter, onFilterSelected: (LibraryFormatFilter) -> Unit) {
    ZeusChip(stringResource(R.string.library_filter_all), selected == LibraryFormatFilter.ALL, { onFilterSelected(LibraryFormatFilter.ALL) }, outline = selected != LibraryFormatFilter.ALL)
    ZeusChip(stringResource(R.string.library_filter_epub), selected == LibraryFormatFilter.EPUB, { onFilterSelected(LibraryFormatFilter.EPUB) }, outline = selected != LibraryFormatFilter.EPUB)
    ZeusChip(stringResource(R.string.library_filter_pdf), selected == LibraryFormatFilter.PDF, { onFilterSelected(LibraryFormatFilter.PDF) }, outline = selected != LibraryFormatFilter.PDF)
    ZeusChip(stringResource(R.string.library_filter_images), selected == LibraryFormatFilter.IMAGE_BOOK, { onFilterSelected(LibraryFormatFilter.IMAGE_BOOK) }, outline = selected != LibraryFormatFilter.IMAGE_BOOK)
}

@Composable
private fun LibraryMenuItem(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    val c = ZeusTheme.colors
    DropdownMenuItem(
        leadingIcon = { Icon(icon, null, tint = c.accentInk) },
        text = { Text(label, style = ZeusTheme.type.label, color = c.ink) },
        onClick = onClick,
        modifier = Modifier.padding(horizontal = ZeusSpacing.xs)
    )
}

@Composable
private fun LibraryGrid(
    state: LibraryUiState.Populated,
    books: List<LibraryBookSummary>,
    progressFilter: ProgressFilter,
    onProgressFilter: (ProgressFilter) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onFilterSelected: (LibraryFormatFilter) -> Unit,
    onOpenBook: (LibraryBookSummary) -> Unit,
    onLongPressBook: ((LibraryBookSummary) -> Unit)? = null,
    bottomPadding: Dp,
    genres: List<Pair<String, Int>> = emptyList(),
    genre: String = "All",
    onGenre: (String) -> Unit = {},
    groupByGenre: Boolean = false,
    compact: Boolean = false
) {
    val c = ZeusTheme.colors
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = if (compact) ZeusSizes.gridCoverCompact else ZeusSizes.gridCoverMin),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = ZeusSpacing.gutter, end = ZeusSpacing.gutter, top = ZeusSpacing.xs, bottom = bottomPadding),
        horizontalArrangement = Arrangement.spacedBy(if (compact) ZeusSpacing.sm else ZeusSpacing.md),
        verticalArrangement = Arrangement.spacedBy(if (compact) ZeusSpacing.sm else ZeusSpacing.md)
    ) {
        item(key = "search", span = { GridItemSpan(maxLineSpan) }) {
            ZeusTextField(
                value = state.searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = stringResource(R.string.library_search_hint),
                leadingIcon = Icons.Rounded.Search,
                trailing = if (state.searchQuery.isNotEmpty()) {
                    { CircleIconButton(Icons.Rounded.Close, "Clear search", { onSearchQueryChange("") }, size = ZeusSizes.avatar - ZeusSpacing.xs) }
                } else {
                    null
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
        item(key = "chips", span = { GridItemSpan(maxLineSpan) }) {
            ZeusChipRow(contentPadding = ZeusSpacing.none) {
                val f = state.selectedFilter
                ZeusChip("All", progressFilter == ProgressFilter.ALL && f == LibraryFormatFilter.ALL, {
                    onProgressFilter(ProgressFilter.ALL)
                    onFilterSelected(LibraryFormatFilter.ALL)
                })
                ZeusChip(ProgressFilter.READING.label, progressFilter == ProgressFilter.READING, { onProgressFilter(if (progressFilter == ProgressFilter.READING) ProgressFilter.ALL else ProgressFilter.READING) })
                ZeusChip(ProgressFilter.NEW.label, progressFilter == ProgressFilter.NEW, { onProgressFilter(if (progressFilter == ProgressFilter.NEW) ProgressFilter.ALL else ProgressFilter.NEW) })
                listOf(LibraryFormatFilter.EPUB to R.string.library_filter_epub, LibraryFormatFilter.PDF to R.string.library_filter_pdf, LibraryFormatFilter.IMAGE_BOOK to R.string.library_filter_images).forEach { (ff, res) ->
                    ZeusChip(stringResource(res), f == ff, { onFilterSelected(if (f == ff) LibraryFormatFilter.ALL else ff) })
                }
            }
        }
        if (genres.size > 1) {
            item(key = "genres", span = { GridItemSpan(maxLineSpan) }) {
                ZeusChipRow(contentPadding = ZeusSpacing.none) {
                    ZeusChip("All genres", genre == "All", { onGenre("All") }, outline = genre != "All", icon = Icons.Rounded.Category)
                    genres.forEach { (g, n) -> ZeusChip("$g · $n", genre == g, { onGenre(if (genre == g) "All" else g) }, outline = genre != g) }
                }
            }
        }
        if (books.isEmpty()) {
            item(key = "none", span = { GridItemSpan(maxLineSpan) }) {
                Text("No books match these filters.", style = ZeusTheme.type.body, color = c.muted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = ZeusSpacing.huge))
            }
        } else {
            val tile: @Composable (Int, LibraryBookSummary) -> Unit = { i, book ->
                if (compact) {
                    LibraryBookTile(book = book, onClick = { onOpenBook(book) }, onLongClick = onLongPressBook?.let { f -> { f(book) } }, modifier = Modifier.staggerIn(i))
                } else {
                    LibraryBookCard(book = book, onClick = { onOpenBook(book) }, modifier = Modifier.staggerIn(i))
                }
            }
            if (groupByGenre && genres.size > 1) {
                var index = 0
                books.groupBy { it.genre() }.forEach { (g, list) ->
                    item(key = "genre_$g", span = { GridItemSpan(maxLineSpan) }) {
                        SectionHeader(title = "$g · ${list.size}", modifier = Modifier.padding(top = ZeusSpacing.xs))
                    }
                    list.forEach { book ->
                        val i = index++
                        item(key = book.editionId) { tile(i, book) }
                    }
                }
            } else {
                itemsIndexed(books, key = { _, b -> b.editionId }) { i, book -> tile(i, book) }
            }
        }
    }
}

@Composable
private fun LibraryBookCard(book: LibraryBookSummary, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = ZeusTheme.colors
    val type = ZeusTheme.type
    ZeusCard(modifier = modifier.fillMaxWidth(), onClick = onClick, padding = PaddingValues(ZeusSpacing.smPlus)) {
        BookCover(
            title = book.title,
            authors = book.authors,
            format = if (book.isImageBook) "IMG" else book.primaryFormat,
            coverPath = book.coverPath,
            compact = true,
            modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f)
        )
        Text(book.title, style = type.label, color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (book.authors.isNotBlank()) Text(book.authors, style = type.caption, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.CenterVertically) {
            val badge = if (book.isImageBook) "${book.imagePageCount.coerceAtLeast(1)}p IMG" else book.primaryFormat.ifBlank { "Book" }
            Eyebrow(badge, modifier = Modifier.weight(1f))
            Text(book.progressLabel(), style = type.tiny, color = c.muted, maxLines = 1)
        }
        book.knownProgress()?.let { ProgressBar(it, height = ZeusSizes.progressThin) }
    }
}

/** Small tile: mostly cover, one-line title and a thin progress line — fits 3+ covers per row. */
@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun LibraryBookTile(book: LibraryBookSummary, onClick: () -> Unit, modifier: Modifier = Modifier, onLongClick: (() -> Unit)? = null) {
    val c = ZeusTheme.colors
    val type = ZeusTheme.type
    Column(
        modifier
            .fillMaxWidth()
            .clip(ZeusShapes.tile)
            .combinedClickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = "Open ${book.title}", onLongClickLabel = "Edit details", onLongClick = onLongClick, onClick = onClick)
            .padding(ZeusSpacing.xxs),
        verticalArrangement = Arrangement.spacedBy(ZeusSpacing.xxs)
    ) {
        BookCover(
            title = book.title,
            authors = book.authors,
            format = if (book.isImageBook) "IMG" else book.primaryFormat,
            coverPath = book.coverPath,
            compact = true,
            modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f)
        )
        book.knownProgress()?.let { ProgressBar(it, height = ZeusSizes.progressThin) }
        Text(book.title, style = type.caption.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun WatchedFoldersBottomSheet(
    folders: List<WatchedFolderEntity>,
    onDismiss: () -> Unit,
    onAddFolder: () -> Unit,
    onRescanAll: () -> Unit,
    onRemoveFolder: (String) -> Unit
) {
    ZeusBottomSheet(onDismissRequest = onDismiss, title = stringResource(R.string.watched_folders_title), subtitle = "New books in these folders are imported automatically.") {
        Row(horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.md)) {
            PrimaryButton(stringResource(R.string.watched_folders_add), onAddFolder, icon = Icons.Rounded.Add, leadingIcon = true, height = ZeusSpacing.secondaryButtonHeight, modifier = Modifier.weight(1f))
            SecondaryButton(stringResource(R.string.watched_folders_rescan), onRescanAll, icon = Icons.Rounded.Refresh, enabled = folders.isNotEmpty(), modifier = Modifier.weight(1f))
        }
        if (folders.isEmpty()) {
            Text(stringResource(R.string.watched_folders_empty), style = ZeusTheme.type.body, color = ZeusTheme.colors.muted)
        } else {
            folders.forEach { folder ->
                MenuRow(folder.displayName, subtitle = if (folder.lastScannedEpochMs != null) "Synced" else "Pending first scan", icon = Icons.Rounded.Folder) {
                    CircleIconButton(Icons.Rounded.DeleteOutline, "Remove watched folder", { onRemoveFolder(folder.id) })
                }
            }
        }
    }
}

@Composable
private fun UnsupportedFilesBottomSheet(files: List<UnsupportedFileEntity>, onClear: () -> Unit, onDismiss: () -> Unit) {
    ZeusBottomSheet(
        onDismissRequest = onDismiss,
        title = "Unsupported files",
        headerAction = if (files.isNotEmpty()) { { TextAction("Clear", onClear) } } else null
    ) {
        if (files.isEmpty()) {
            Text("No rejected or unsupported files.", style = ZeusTheme.type.body, color = ZeusTheme.colors.muted)
        } else {
            files.forEach { MenuRow(it.displayName, subtitle = it.reason, icon = Icons.Rounded.WarningAmber, tone = Tone.Rose) }
        }
    }
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
private fun EmptyLibraryPreview() {
    ZeusReaderTheme {
        LibraryScreenContent(
            uiState = LibraryUiState.Empty,
            isImporting = false,
            snackbarHostState = SnackbarHostState(),
            onImportClick = {},
            onOpenWatchedFolders = {},
            onSearchQueryChange = {},
            onFilterSelected = {},
            onOpenBook = {}
        )
    }
}
