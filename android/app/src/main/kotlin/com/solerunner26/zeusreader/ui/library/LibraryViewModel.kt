package com.solerunner26.zeusreader.ui.library

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.solerunner26.zeusreader.data.LibraryRepository
import com.solerunner26.zeusreader.data.importer.BookCoverAndMetadataExtractor
import com.solerunner26.zeusreader.data.importer.ImportBatchReport
import com.solerunner26.zeusreader.data.importer.LibraryImporter
import com.solerunner26.zeusreader.data.importer.WatchedFolderManager
import com.solerunner26.zeusreader.data.local.LibraryBookSummary
import com.solerunner26.zeusreader.data.local.LibraryDao
import com.solerunner26.zeusreader.data.local.UnsupportedFileEntity
import com.solerunner26.zeusreader.data.local.WatchedFolderEntity
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class LibraryFormatFilter {
    ALL,
    EPUB,
    PDF,
    IMAGE_BOOK
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val libraryRepository: LibraryRepository,
    private val libraryImporter: LibraryImporter,
    private val watchedFolderManager: WatchedFolderManager,
    private val coverExtractor: BookCoverAndMetadataExtractor? = null,
    private val libraryDao: LibraryDao? = null,
    @param:dagger.hilt.android.qualifiers.ApplicationContext private val appContext: android.content.Context? = null
) : ViewModel() {

    /** Corrected titles/authors (from each book's own metadata or the reader's edits). */
    private val details = appContext?.let { BookDetailsStore.of(it) }
    private val detailsVersion = MutableStateFlow(0)

    /** Saves the reader's own title / author / genre for a book. */
    fun editDetails(book: LibraryBookSummary, title: String, authors: String, genre: String) {
        details?.put(book.editionId, BookDetailsStore.Details(title.trim().ifBlank { book.title }, authors.trim(), genre, manual = true))
        detailsVersion.value++
    }

    private val searchQuery = MutableStateFlow("")
    private val formatFilter = MutableStateFlow(LibraryFormatFilter.ALL)
    private val _selectedRackCategory = MutableStateFlow("All")
    val selectedRackCategory: StateFlow<String> = _selectedRackCategory.asStateFlow()
    private val _isImporting = MutableStateFlow(false)
    val isImporting: StateFlow<Boolean> = _isImporting.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages = _messages.asSharedFlow()

    val watchedFolders: StateFlow<List<WatchedFolderEntity>> =
        libraryRepository.observeWatchedFolders()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = emptyList()
            )

    val unsupportedFiles: StateFlow<List<UnsupportedFileEntity>> =
        libraryRepository.observeUnsupportedFiles()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = emptyList()
            )

    private val booksFlow = searchQuery.flatMapLatest { query ->
        if (query.isBlank()) {
            libraryRepository.observeLibrarySummaries()
        } else {
            libraryRepository.searchLibrarySummaries(query)
        }
    }

    val uiState: StateFlow<LibraryUiState> =
        combine(combine(booksFlow, detailsVersion) { b, _ -> details?.let { d -> b.map(d::apply) } ?: b }, searchQuery, formatFilter, _selectedRackCategory) { books, query, filter, rack ->
            val byFormat = when (filter) {
                LibraryFormatFilter.ALL -> books
                LibraryFormatFilter.EPUB -> books.filter { it.primaryFormat.equals("EPUB", ignoreCase = true) }
                LibraryFormatFilter.PDF -> books.filter { it.primaryFormat.equals("PDF", ignoreCase = true) }
                LibraryFormatFilter.IMAGE_BOOK -> books.filter { it.isImageBook }
            }
            val filtered = if (rack == "All") {
                byFormat
            } else {
                byFormat.filter { it.category.equals(rack, ignoreCase = true) }
            }
            if (books.isEmpty() && query.isBlank()) {
                LibraryUiState.Empty
            } else {
                LibraryUiState.Populated(
                    books = filtered,
                    searchQuery = query,
                    selectedFilter = filter
                )
            }
        }
            .catch { throwable ->
                emit(LibraryUiState.Error(throwable.message ?: "Failed to load library"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = LibraryUiState.Loading
            )

    fun onSearchQueryChange(query: String) {
        searchQuery.value = query
    }

    fun onFilterSelected(filter: LibraryFormatFilter) {
        formatFilter.value = filter
    }

    fun onRackCategorySelected(category: String) {
        _selectedRackCategory.value = category
    }

    private val coverRefreshInFlight = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Book info screen: per-book details log + live progress of the current pass. */
    val bookInfo: StateFlow<Map<String, BookInfoRecord>> =
        appContext?.let { BookInfoLog.of(it).records } ?: MutableStateFlow(emptyMap())
    val bookInfoProgress: StateFlow<BookInfoProgress> = BookInfoLog.progress

    fun refreshCoversAndMetadata(books: List<LibraryBookSummary>, force: Boolean = false) {
        // LaunchedEffect(books.size) can re-enter while a pass is still running;
        // never run two enrichment passes at once.
        if (!coverRefreshInFlight.compareAndSet(false, true)) return
        val extractor = coverExtractor ?: run { coverRefreshInFlight.set(false); return }
        val dao = libraryDao ?: run { coverRefreshInFlight.set(false); return }
        details?.let { store ->
            viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                var learned = false
                books.forEach { b -> if (store.get(b.editionId) == null) { runCatching { store.learnFromFile(b) }; learned = true } }
                if (learned) detailsVersion.value++
            }
        }
        viewModelScope.launch {
            try {
                // Books that already failed a network lookup are not retried on
                // every library emission; retry at most weekly per edition.
                val attempts = appContext?.getSharedPreferences("zeus_cover_attempts", 0)
                val nowMs = System.currentTimeMillis()
                val log = appContext?.let { BookInfoLog.of(it) }
                val todo = books.filter { force || it.coverPath.isNullOrBlank() || it.authors.isBlank() || it.category == "General" || log?.records?.value?.containsKey(it.editionId) != true }
                    .filter { book ->
                        val last = attempts?.getLong(book.editionId, 0L) ?: 0L
                        force || nowMs - last > 7L * 24 * 60 * 60 * 1000
                    }
                if (todo.isNotEmpty()) BookInfoLog.progress.value = BookInfoProgress(true, 0, todo.size, todo.first().title)
                todo.forEachIndexed { index, book ->
                    BookInfoLog.progress.value = BookInfoProgress(true, index, todo.size, book.title)
                    attempts?.edit()?.putLong(book.editionId, System.currentTimeMillis())?.apply()
                    val meta = extractor.extractAndEnrich(
                        editionId = book.editionId,
                        title = book.title,
                        existingAuthors = book.authors,
                        format = book.primaryFormat,
                        localPath = book.primaryLocalPath,
                        allowNetworkLookup = true
                    )
                    if (meta.coverPath != null && meta.coverPath != book.coverPath) {
                        dao.updateEditionCover(book.editionId, meta.coverPath)
                    }
                    // Write back the cleaned title + description/language so
                    // downloaded books stop looking like raw filenames.
                    val titleToWrite = meta.cleanedTitle.takeIf {
                        it.isNotBlank() && it != book.title
                    } ?: ""
                    dao.updateWorkEnrichment(
                        workId = book.workId,
                        title = titleToWrite,
                        authors = meta.authors,
                        description = meta.description,
                        language = meta.language,
                        category = meta.category
                    )
                    val previous = log?.records?.value?.get(book.editionId)
                    log?.put(
                        BookInfoRecord(
                            editionId = book.editionId,
                            coverSource = meta.coverSource.ifBlank { if (meta.coverPath != null || book.coverPath != null) previous?.coverSource?.ifBlank { "saved earlier" } ?: "saved earlier" else "" },
                            detailsSource = meta.detailsSource.ifBlank { previous?.detailsSource.orEmpty() },
                            hasAuthor = !meta.authors.isNullOrBlank() || book.authors.isNotBlank(),
                            genre = meta.category.takeIf { it != "General" } ?: book.category,
                            description = meta.description.ifBlank { previous?.description.orEmpty() },
                            year = meta.year.ifBlank { previous?.year.orEmpty() },
                            status = when {
                                meta.detailsSource.isNotBlank() -> "Found on ${meta.detailsSource}"
                                meta.offline -> "Offline — will try again when you're connected"
                                meta.coverSource.isNotBlank() -> "Cover taken from the book file"
                                else -> previous?.status?.takeIf { it.startsWith("Found") } ?: "Not found online — you can edit the details yourself"
                            },
                            checkedAtMs = System.currentTimeMillis()
                        )
                    )
                }
            } finally {
                BookInfoLog.progress.value = BookInfoProgress(false, BookInfoLog.progress.value.total, BookInfoLog.progress.value.total, "")
                coverRefreshInFlight.set(false)
            }
        }
    }

    fun importUris(uris: List<Uri>, origin: String = "picker") {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _isImporting.value = true
            try {
                val report = libraryImporter.importUris(uris, origin = origin)
                emitImportSummary(report)
            } finally {
                _isImporting.value = false
            }
        }
    }

    fun registerWatchedFolder(treeUri: Uri) {
        viewModelScope.launch {
            _isImporting.value = true
            try {
                watchedFolderManager.registerFolder(treeUri)
                val report = watchedFolderManager.scanAllFolders()
                emitImportSummary(report, prefix = "Watched folder synced: ")
            } finally {
                _isImporting.value = false
            }
        }
    }

    fun rescanWatchedFolders() {
        viewModelScope.launch {
            _isImporting.value = true
            try {
                val report = watchedFolderManager.scanAllFolders()
                emitImportSummary(report, prefix = "Folder scan complete: ")
            } finally {
                _isImporting.value = false
            }
        }
    }

    fun removeWatchedFolder(folderId: String) {
        viewModelScope.launch {
            watchedFolderManager.removeFolder(folderId)
            _messages.tryEmit("Watched folder removed.")
        }
    }

    fun clearUnsupportedFiles() {
        viewModelScope.launch {
            libraryRepository.clearUnsupportedFiles()
        }
    }

    private fun emitImportSummary(report: ImportBatchReport, prefix: String = "") {
        val parts = buildList {
            if (report.importedBooks.isNotEmpty()) {
                add("${report.importedBooks.size} added")
            }
            if (report.duplicates.isNotEmpty()) {
                add("${report.duplicates.size} duplicate skipped")
            }
            if (report.rejected.isNotEmpty()) {
                val firstReason = report.rejected.first().reason
                add("${report.rejected.size} rejected ($firstReason)")
            }
        }
        val msg = if (parts.isEmpty()) {
            "${prefix}No new supported files found."
        } else {
            "$prefix${parts.joinToString(" • ")}"
        }
        _messages.tryEmit(msg)
    }
}

sealed interface LibraryUiState {
    data object Loading : LibraryUiState
    data object Empty : LibraryUiState
    data class Populated(
        val books: List<LibraryBookSummary>,
        val searchQuery: String = "",
        val selectedFilter: LibraryFormatFilter = LibraryFormatFilter.ALL
    ) : LibraryUiState

    data class Error(val message: String) : LibraryUiState
}
