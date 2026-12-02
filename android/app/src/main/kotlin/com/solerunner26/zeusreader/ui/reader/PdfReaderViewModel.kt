package com.solerunner26.zeusreader.ui.reader

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.solerunner26.zeusreader.data.LibraryRepository
import com.solerunner26.zeusreader.data.PassageRepository
import com.solerunner26.zeusreader.data.local.BookGlossaryEntity
import com.solerunner26.zeusreader.data.local.HighlightEntity
import com.solerunner26.zeusreader.data.local.PassageFolderEntity
import com.solerunner26.zeusreader.data.local.ReadingProgressEntity
import com.solerunner26.zeusreader.ui.theme.ActiveCoverHueHolder
import com.solerunner26.zeusreader.data.local.VocabWordEntity
import com.solerunner26.zeusreader.dictionary.DictionaryLookupResult
import com.solerunner26.zeusreader.dictionary.OfflineDictionaryRepository
import com.solerunner26.zeusreader.ml.StudyTargetLanguage
import com.solerunner26.zeusreader.ml.TranslationService
import com.solerunner26.zeusreader.reader.core.UnifiedLocator
import com.solerunner26.zeusreader.reader.pdf.MuPdfDocumentSession
import com.solerunner26.zeusreader.reader.pdf.NormalizedSearchQuad
import com.solerunner26.zeusreader.reader.pdf.PdfOutlineEntry
import com.solerunner26.zeusreader.reader.pdf.PdfSearchHit
import com.solerunner26.zeusreader.reader.prefs.ReaderPreferencesRepository
import com.solerunner26.zeusreader.reader.prefs.ReaderSettings
import com.solerunner26.zeusreader.translation.SentenceSegmenter
import com.solerunner26.zeusreader.translation.TranslatedDisplayMode
import com.solerunner26.zeusreader.translation.TranslatedPassageResult
import com.solerunner26.zeusreader.translation.TranslatedReadingEngine
import com.solerunner26.zeusreader.translation.TranslationEnginePreference
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

sealed interface PdfReaderUiState {
    data object Loading : PdfReaderUiState
    data class Ready(
        val editionId: String,
        val title: String,
        val currentPage: Int,
        val pageCount: Int,
        val bitmap: Bitmap?,
        val reflowedText: String?,
        val isRenderingPage: Boolean,
        val initialScale: Float = 1f,
        val initialScrollX: Float = 0f,
        val initialScrollY: Float = 0f,
        val outline: List<PdfOutlineEntry> = emptyList(),
        val pageError: String? = null
    ) : PdfReaderUiState

    data class Error(val message: String) : PdfReaderUiState
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PdfReaderViewModel @Inject constructor(
    @param:dagger.hilt.android.qualifiers.ApplicationContext private val appContext: android.content.Context,
    private val libraryRepository: LibraryRepository,
    private val preferencesRepository: ReaderPreferencesRepository,
    private val dictionaryRepository: OfflineDictionaryRepository,
    private val translationService: TranslationService,
    private val translatedReadingEngine: TranslatedReadingEngine,
    private val passageRepository: PassageRepository,
    private val activeCoverHueHolder: ActiveCoverHueHolder
) : ViewModel() {

    init {
        translatedReadingEngine.serverDelegate = RelayTranslationDelegate(appContext) { currentTitle }
    }

    private var session: MuPdfDocumentSession? = null
    private val editionIdFlow = MutableStateFlow<String?>(null)
    private var fileVersionSha256: String = ""
    private var currentTitle: String = ""
    private var totalPages: Int = 0
    private var targetRenderWidthPx: Int = 1080
    private var outlineEntries: List<PdfOutlineEntry> = emptyList()
    private var lastScale: Float = 1f
    private var lastScrollX: Float = 0f
    private var lastScrollY: Float = 0f
    private var activeSearchQuery: String = ""

    private val _searchQuads = MutableStateFlow<List<NormalizedSearchQuad>>(emptyList())
    val searchQuads: StateFlow<List<NormalizedSearchQuad>> = _searchQuads.asStateFlow()

    val settings: StateFlow<ReaderSettings> = preferencesRepository.settings
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = ReaderSettings()
        )

    val highlights: StateFlow<List<HighlightEntity>> = editionIdFlow
        .filterNotNull()
        .flatMapLatest { libraryRepository.observeHighlights(it) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    /** Title, author and cover of the open book (for quote cards). */
    val bookInfo: StateFlow<com.solerunner26.zeusreader.data.local.LibraryBookSummary?> = editionIdFlow
        .filterNotNull()
        .flatMapLatest { id -> libraryRepository.observeLibrarySummaries().map { list -> list.firstOrNull { it.editionId == id } } }
        .stateIn(scope = viewModelScope, started = SharingStarted.WhileSubscribed(5_000), initialValue = null)

    val passageFolders: StateFlow<List<PassageFolderEntity>> = passageRepository.activeFolders
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    fun createPassageFolder(name: String) {
        viewModelScope.launch {
            passageRepository.createFolder(name)
        }
    }

    fun savePassage(
        text: String,
        originalText: String,
        language: String,
        folderId: String?,
        note: String?
    ) {
        val editionId = editionIdFlow.value ?: return
        val ready = _uiState.value as? PdfReaderUiState.Ready
        val pageNum = (ready?.currentPage ?: 0) + 1
        viewModelScope.launch {
            passageRepository.savePassage(
                bookId = editionId,
                editionId = editionId,
                folderId = folderId,
                text = text,
                originalText = originalText,
                locatorJson = """{"page":${pageNum - 1}}""",
                pageLabel = "p. $pageNum",
                chapterTitle = currentTitle.ifBlank { null },
                language = language,
                note = note
            )
        }
    }

    private val _uiState = MutableStateFlow<PdfReaderUiState>(PdfReaderUiState.Loading)
    val uiState: StateFlow<PdfReaderUiState> = _uiState.asStateFlow()

    private val _searchHits = MutableStateFlow<List<PdfSearchHit>>(emptyList())
    val searchHits: StateFlow<List<PdfSearchHit>> = _searchHits.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    private val _dictionaryResult = MutableStateFlow<DictionaryLookupResult?>(null)
    val dictionaryResult: StateFlow<DictionaryLookupResult?> = _dictionaryResult.asStateFlow()

    private val _sentenceTranslation = MutableStateFlow<String?>(null)
    val sentenceTranslation: StateFlow<String?> = _sentenceTranslation.asStateFlow()

    private val _targetLanguage = MutableStateFlow(StudyTargetLanguage.HINDI)
    val targetLanguage: StateFlow<StudyTargetLanguage> = _targetLanguage.asStateFlow()

    val bookGlossary: StateFlow<List<BookGlossaryEntity>> = editionIdFlow
        .filterNotNull()
        .flatMapLatest { libraryRepository.observeBookGlossary(it) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    private val _translatedModeEnabled = MutableStateFlow(false)
    val translatedModeEnabled: StateFlow<Boolean> = _translatedModeEnabled.asStateFlow()

    private val _translatedDisplayMode = MutableStateFlow(TranslatedDisplayMode.TRANSLATION_ONLY)
    val translatedDisplayMode: StateFlow<TranslatedDisplayMode> = _translatedDisplayMode.asStateFlow()

    // Privacy default: book text stays on-device unless the user opts into the server engine.
    private val _translationEnginePreference = MutableStateFlow(TranslationEnginePreference.ON_DEVICE_MLKIT)
    val translationEnginePreference: StateFlow<TranslationEnginePreference> = _translationEnginePreference.asStateFlow()

    private val _translatedPassage = MutableStateFlow<TranslatedPassageResult?>(null)
    val translatedPassage: StateFlow<TranslatedPassageResult?> = _translatedPassage.asStateFlow()

    /** Whether the chosen language's on-device pack is on the phone (null = not checked yet). */
    private val _packReady = MutableStateFlow<Boolean?>(null)
    val packReady: StateFlow<Boolean?> = _packReady.asStateFlow()

    private val _isTranslatingPassage = MutableStateFlow(false)
    val isTranslatingPassage: StateFlow<Boolean> = _isTranslatingPassage.asStateFlow()

    private val _ocrNotice = MutableStateFlow<String?>(null)
    val ocrNotice: StateFlow<String?> = _ocrNotice.asStateFlow()

    fun setTargetLanguage(lang: StudyTargetLanguage, sentenceContext: String = "") {
        _targetLanguage.value = lang
        if (sentenceContext.isNotBlank()) {
            viewModelScope.launch {
                _sentenceTranslation.value = null
                _sentenceTranslation.value = sentenceOrReason(sentenceContext, lang)
            }
        }
        if (_translatedModeEnabled.value) {
            translateCurrentPdfPage(forceRetranslate = false)
        }
    }

    fun toggleTranslatedReadingMode(enabled: Boolean) {
        _translatedModeEnabled.value = enabled
        if (!enabled) {
            translateJob?.cancel()
            translateKey = null
            _isTranslatingPassage.value = false
        }
        if (enabled) {
            translateCurrentPdfPage(forceRetranslate = false)
        }
    }

    fun setTranslatedDisplayMode(mode: TranslatedDisplayMode) {
        _translatedDisplayMode.value = mode
    }

    fun setTranslationEnginePreference(pref: TranslationEnginePreference) {
        _translationEnginePreference.value = pref
        if (_translatedModeEnabled.value) {
            translateCurrentPdfPage(forceRetranslate = false)
        }
    }

    fun retranslateCurrentPassage() {
        translateCurrentPdfPage(forceRetranslate = true)
    }

    fun addGlossaryTerm(term: String) {
        val editionId = editionIdFlow.value ?: return
        viewModelScope.launch {
            libraryRepository.addGlossaryTerm(editionId, term)
            if (_translatedModeEnabled.value) {
                translateCurrentPdfPage(forceRetranslate = false)
            }
        }
    }

    fun removeGlossaryTerm(termId: String) {
        val editionId = editionIdFlow.value ?: return
        viewModelScope.launch {
            libraryRepository.deleteGlossaryTerm(editionId, termId)
            if (_translatedModeEnabled.value) {
                translateCurrentPdfPage(forceRetranslate = false)
            }
        }
    }

    // ---------------------------------------------------------------- Zeus PDF viewer support
    private val _pageSizes = MutableStateFlow<List<com.solerunner26.zeusreader.reader.pdf.PdfPageSize?>>(emptyList())
    /** Page sizes as they load (null = not measured yet; the viewer uses the first page's shape meanwhile). */
    val pageSizes: StateFlow<List<com.solerunner26.zeusreader.reader.pdf.PdfPageSize?>> = _pageSizes.asStateFlow()

    private val _pageJumps = kotlinx.coroutines.flow.MutableSharedFlow<Int>(extraBufferCapacity = 8)
    /** Pages the viewer should move to (outline, search, jump sheet, page buttons). */
    val pageJumps: kotlinx.coroutines.flow.SharedFlow<Int> = _pageJumps

    private val _activeQuery = MutableStateFlow("")
    val activeQuery: StateFlow<String> = _activeQuery.asStateFlow()

    private val textCache = object : LinkedHashMap<Int, com.solerunner26.zeusreader.reader.pdf.PdfPageText>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, com.solerunner26.zeusreader.reader.pdf.PdfPageText>?) = size > 16
    }

    private fun measurePages(active: MuPdfDocumentSession, count: Int) {
        _pageSizes.value = List(count) { null }
        viewModelScope.launch {
            val sizes = MutableList<com.solerunner26.zeusreader.reader.pdf.PdfPageSize?>(count) { null }
            for (i in 0 until count) {
                sizes[i] = active.pageSize(i)
                if (i < 3 || i % 25 == 0 || i == count - 1) _pageSizes.value = sizes.toList()
            }
        }
    }

    /** Whole page at [widthPx] (white background), for the viewer's own cache. */
    suspend fun renderPageImage(pageIndex: Int, widthPx: Int, heightPx: Int): Bitmap? =
        session?.renderRegion(pageIndex, widthPx, heightPx, 0f, 0f, 1f, 1f)

    /** Sharp zoom tile: part of a page (fractions) at [outW]×[outH]. */
    suspend fun renderPageRegion(pageIndex: Int, outW: Int, outH: Int, left: Float, top: Float, right: Float, bottom: Float): Bitmap? =
        session?.renderRegion(pageIndex, outW, outH, left, top, right, bottom)

    /** Letters of a page with positions (cached for the last 16 pages). */
    suspend fun pageText(pageIndex: Int): com.solerunner26.zeusreader.reader.pdf.PdfPageText {
        synchronized(textCache) { textCache[pageIndex] }?.let { return it }
        val text = session?.pageText(pageIndex) ?: return com.solerunner26.zeusreader.reader.pdf.PdfPageText(emptyList())
        synchronized(textCache) { textCache[pageIndex] = text }
        return text
    }

    /** Search marks for any page of the current search. */
    suspend fun searchMarksOn(pageIndex: Int): List<NormalizedSearchQuad> {
        val q = _activeQuery.value
        if (q.isBlank()) return emptyList()
        return session?.findNormalizedSearchQuads(pageIndex, q).orEmpty()
    }

    /** The viewer scrolled to [pageIndex]: remember it without re-rendering anything. */
    fun viewerPageChanged(pageIndex: Int, zoom: Float) {
        val ready = _uiState.value as? PdfReaderUiState.Ready ?: return
        if (pageIndex !in 0 until totalPages) return
        if (ready.currentPage != pageIndex) {
            _uiState.value = ready.copy(currentPage = pageIndex)
            if (_translatedModeEnabled.value) translateCurrentPdfPage(forceRetranslate = false)
        }
        updateViewport(pageIndex, zoom, 0f, 0f)
    }

    /** Highlights pinned to exact letters, by page. */
    val pageMarks: StateFlow<Map<Int, List<PdfMark>>> = highlights
        .map { list -> list.mapNotNull { PdfMarkCodec.decode(it.id, it.locatorJson) }.groupBy { it.page } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** Saves a highlight on exact letters of a page, in [color]. */
    fun addPageMark(pageIndex: Int, from: Int, to: Int, text: String, color: MarkColor) {
        val editionId = editionIdFlow.value ?: return
        val now = System.currentTimeMillis()
        viewModelScope.launch {
            libraryRepository.saveHighlight(
                HighlightEntity(
                    id = UUID.randomUUID().toString(),
                    editionId = editionId,
                    locatorJson = PdfMarkCodec.encode(pageIndex, minOf(from, to), maxOf(from, to), color),
                    selectedText = text,
                    note = "",
                    pageNumber = pageIndex + 1,
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now
                )
            )
        }
    }

    // ---------------------------------------------------------------- PDF "Book" mode (reflowed text)
    private val _bookPages = MutableStateFlow<Map<Int, TextChapter>>(emptyMap())
    val bookPages: StateFlow<Map<Int, TextChapter>> = _bookPages.asStateFlow()
    private val loadingBookPages = java.util.Collections.synchronizedSet(HashSet<Int>())

    /** Turns page [i]'s text blocks into clean paragraphs for the text view. */
    fun requestBookPage(i: Int) {
        if (i < 0 || i >= totalPages || _bookPages.value.containsKey(i) || !loadingBookPages.add(i)) return
        viewModelScope.launch {
            try {
                val text = pageText(i)
                val paragraphs = text.chars.indices.groupBy { text.chars[it].block }.values
                    .map { idx -> text.textBetween(idx.first(), idx.last()) }
                    .map { it.replace('\n', ' ').trim() }
                    .filter { it.isNotBlank() }
                _bookPages.value = _bookPages.value + (i to TextChapter(i, "Page ${i + 1}", paragraphs.ifEmpty { listOf("(This page has no text — switch to Pages or Scroll to see it.)") }))
            } finally {
                loadingBookPages.remove(i)
            }
        }
    }

    val bookMarks: StateFlow<List<TextMark>> by lazy {
        highlights.map { list -> list.mapNotNull { TextMarkCodec.decode(it.id, it.locatorJson) } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    }

    fun addBookMark(page: Int, paragraph: Int, from: Int, to: Int, text: String, color: MarkColor) {
        val editionId = editionIdFlow.value ?: return
        val now = System.currentTimeMillis()
        viewModelScope.launch {
            libraryRepository.saveHighlight(
                HighlightEntity(
                    id = UUID.randomUUID().toString(), editionId = editionId,
                    locatorJson = TextMarkCodec.encode(page, paragraph, from, to, color),
                    selectedText = text, note = "", pageNumber = page + 1,
                    createdAtEpochMs = now, updatedAtEpochMs = now
                )
            )
        }
    }

    /** Book language for typography, from the current page's text. */
    fun bookLanguage(): String {
        val sample = _bookPages.value.values.firstOrNull()?.paragraphs?.joinToString(" ").orEmpty()
        return when {
            sample.any { it in '\u0A80'..'\u0AFF' } -> "gu"
            sample.any { it in '\u0900'..'\u097F' } -> "hi"
            else -> "en"
        }
    }

    /** Tap-a-word bubble (Kindle-style) on the page picture. */
    val wordMeaning = WordMeaningController(viewModelScope, dictionaryRepository, translationService)

    /** Finds the word at a page fraction; shows its meaning and returns it (null on blank space). */
    suspend fun wordAt(pageIndex: Int, nx: Float, ny: Float): com.solerunner26.zeusreader.reader.pdf.PdfWordHit? {
        val hit = session?.wordAt(pageIndex, nx, ny) ?: return null
        wordMeaning.show(hit.word, hit.sentence, _targetLanguage.value)
        return hit
    }

    fun showWord(word: String, sentence: String) = wordMeaning.show(word, sentence, _targetLanguage.value)

    fun setWordLanguage(lang: StudyTargetLanguage) {
        _targetLanguage.value = lang
        wordMeaning.setLanguage(lang)
    }

    fun saveTappedWord(sentence: String) {
        val lookup = wordMeaning.state.value.lookup ?: return
        saveLookupToVocabulary(lookup, _targetLanguage.value, sentence)
        wordMeaning.markSaved()
    }

    fun lookupWord(word: String, sentenceContext: String = "") {
        _dictionaryResult.value = null
        _sentenceTranslation.value = null
        viewModelScope.launch {
            _dictionaryResult.value = quickLookup(word)
            if (sentenceContext.isNotBlank()) _sentenceTranslation.value = sentenceOrReason(sentenceContext, _targetLanguage.value)
        }
    }

    /** Translation of [text], or a plain reason why not — never null, so no spinner can wait forever. */
    private suspend fun sentenceOrReason(text: String, lang: StudyTargetLanguage): String =
        translationService.translateFromEnglish(text, lang).getOrNull()?.takeIf { it.isNotBlank() }
            ?: ("⚠ " + (translationService.lastFailureReason() ?: "Couldn't translate right now. Check the internet and try again."))

    /** Dictionary result at once (offline), then a Hindi/Gujarati gloss from the on-device pack if it is ready. */
    private suspend fun quickLookup(word: String): DictionaryLookupResult {
        val base = dictionaryRepository.lookup(word, allowMlKitFallback = false)
        val lang = _targetLanguage.value
        val has = if (lang == StudyTargetLanguage.HINDI) base.hindiGlosses.isNotEmpty() else base.gujaratiGlosses.isNotEmpty()
        if (has || !translationService.isLanguageReady(lang)) return base
        val gloss = translationService.translateFromEnglish(base.matchedLemma.ifBlank { word }, lang).getOrNull()?.takeIf { it.isNotBlank() } ?: return base
        val g = com.solerunner26.zeusreader.dictionary.BilingualGloss(lang, "", gloss, "", "On-device translation", isMlKitFallback = true)
        return if (lang == StudyTargetLanguage.HINDI) base.copy(hindiGlosses = listOf(g), usedMlKitFallback = true)
        else base.copy(gujaratiGlosses = listOf(g), usedMlKitFallback = true)
    }


    fun saveLookupToVocabulary(result: DictionaryLookupResult, lang: StudyTargetLanguage, sentenceContext: String) {
        val now = System.currentTimeMillis()
        val editionId = editionIdFlow.value
        val gloss = if (lang == StudyTargetLanguage.HINDI) {
            result.hindiGlosses.joinToString("; ") { it.gloss }
        } else {
            result.gujaratiGlosses.joinToString("; ") { it.gloss }
        }
        val enMeaning = result.englishSenses.firstOrNull()?.definition.orEmpty()
        viewModelScope.launch {
            libraryRepository.saveVocabularyWord(
                VocabWordEntity(
                    id = UUID.randomUUID().toString(),
                    word = result.queryWord,
                    lemma = result.matchedLemma,
                    targetLang = lang.code,
                    englishMeaning = enMeaning,
                    translatedMeaning = gloss,
                    bookTitle = currentTitle,
                    editionId = editionId,
                    sentenceContext = sentenceContext,
                    nextReviewEpochMs = now,
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now
                )
            )
        }
    }

    fun openDocument(
        editionId: String,
        title: String,
        localPath: String,
        viewportWidthPx: Int = 1080
    ) {
        if (editionIdFlow.value == editionId && session != null) return
        editionIdFlow.value = editionId
        currentTitle = title
        targetRenderWidthPx = viewportWidthPx.coerceAtLeast(720)

        session?.close()
        val newSession = MuPdfDocumentSession(localPath)
        session = newSession

        viewModelScope.launch {
            _uiState.value = PdfReaderUiState.Loading
            fileVersionSha256 = libraryRepository.getPrimaryFileSha256(editionId).orEmpty().ifBlank { editionId }
            val openResult = newSession.open()
            openResult.fold(
                onSuccess = { count ->
                    totalPages = count
                    if (count <= 0) {
                        _uiState.value = PdfReaderUiState.Error("Document contains no pages.")
                        return@fold
                    }
                    outlineEntries = newSession.loadOutline()
                    measurePages(newSession, count)
                    val saved = libraryRepository.getReadingProgress(editionId)
                    val pdfLoc = UnifiedLocator.decode(saved?.locatorJson) as? UnifiedLocator.PdfLocator
                    val initialPage = (pdfLoc?.pageIndex ?: saved?.pageIndex ?: 0).coerceIn(0, count - 1)
                    lastScale = pdfLoc?.viewportScale ?: saved?.viewportScale ?: 1f
                    lastScrollX = pdfLoc?.scrollX ?: saved?.scrollX ?: 0f
                    lastScrollY = pdfLoc?.scrollY ?: saved?.scrollY ?: 0f
                    loadPage(initialPage, lastScale, lastScrollX, lastScrollY)
                },
                onFailure = { throwable ->
                    _uiState.value = PdfReaderUiState.Error(
                        throwable.message ?: "Unable to open PDF document."
                    )
                }
            )
        }
    }

    fun updateSettings(transform: (ReaderSettings) -> ReaderSettings) {
        viewModelScope.launch {
            val prevCrop = settings.value.pdfAutoCropMargins
            val prevReflow = settings.value.pdfReflowMode
            preferencesRepository.update(transform)
            val ready = _uiState.value as? PdfReaderUiState.Ready ?: return@launch
            val updated = settings.value
            if (prevCrop != updated.pdfAutoCropMargins || prevReflow != updated.pdfReflowMode) {
                loadPage(ready.currentPage, lastScale, lastScrollX, lastScrollY)
            }
        }
    }

    fun reloadCurrentPageForSettings() {
        val ready = _uiState.value as? PdfReaderUiState.Ready ?: return
        loadPage(ready.currentPage, lastScale, lastScrollX, lastScrollY)
    }

    fun goToPage(pageIndex: Int) {
        if (totalPages <= 0) return
        val clamped = pageIndex.coerceIn(0, totalPages - 1)
        val retainZoom = settings.value.pdfRetainZoomAcrossPages
        if (!retainZoom) {
            lastScale = 1f
            lastScrollX = 0f
            lastScrollY = 0f
        }
        _pageJumps.tryEmit(clamped)
        loadPage(clamped, lastScale, lastScrollX, lastScrollY)
    }

    fun nextPage() {
        val state = _uiState.value as? PdfReaderUiState.Ready ?: return
        if (state.currentPage + 1 < state.pageCount) {
            goToPage(state.currentPage + 1)
        }
    }

    fun previousPage() {
        val state = _uiState.value as? PdfReaderUiState.Ready ?: return
        if (state.currentPage > 0) {
            goToPage(state.currentPage - 1)
        }
    }

    fun updateViewport(pageIndex: Int, scale: Float, scrollX: Float, scrollY: Float) {
        lastScale = scale
        lastScrollX = scrollX
        lastScrollY = scrollY
        val editionId = editionIdFlow.value ?: return
        val locator = UnifiedLocator.PdfLocator(
            pageIndex = pageIndex,
            viewportScale = scale,
            scrollX = scrollX,
            scrollY = scrollY
        )
        viewModelScope.launch {
            libraryRepository.saveReadingProgress(
                ReadingProgressEntity(
                    editionId = editionId,
                    pageIndex = pageIndex,
                    viewportScale = scale,
                    scrollX = scrollX,
                    scrollY = scrollY,
                    locatorJson = UnifiedLocator.encode(locator),
                    updatedAtEpochMs = System.currentTimeMillis()
                )
            )
        }
    }

    fun addHighlight(selectedText: String, note: String) {
        val editionId = editionIdFlow.value ?: return
        val currentPage = (_uiState.value as? PdfReaderUiState.Ready)?.currentPage ?: 0
        val now = System.currentTimeMillis()
        val loc = UnifiedLocator.PdfLocator(currentPage, lastScale, lastScrollX, lastScrollY)
        viewModelScope.launch {
            libraryRepository.saveHighlight(
                HighlightEntity(
                    id = UUID.randomUUID().toString(),
                    editionId = editionId,
                    locatorJson = UnifiedLocator.encode(loc),
                    selectedText = selectedText,
                    note = note,
                    pageNumber = currentPage + 1,
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now
                )
            )
        }
    }

    fun deleteHighlight(highlightId: String) {
        viewModelScope.launch {
            libraryRepository.deleteHighlight(highlightId)
        }
    }

    private var searchJob: kotlinx.coroutines.Job? = null

    fun search(query: String) {
        val active = session ?: return
        activeSearchQuery = query.trim()
        _activeQuery.value = activeSearchQuery
        searchJob?.cancel()
        if (activeSearchQuery.isBlank()) {
            _searchHits.value = emptyList()
            _searchQuads.value = emptyList()
            _isSearching.value = false
            return
        }
        searchJob = viewModelScope.launch {
            kotlinx.coroutines.delay(300)
            _isSearching.value = true
            try {
                _searchHits.value = active.searchText(activeSearchQuery)
                val current = (_uiState.value as? PdfReaderUiState.Ready)?.currentPage ?: 0
                _searchQuads.value = active.findNormalizedSearchQuads(current, activeSearchQuery)
            } finally {
                if (searchJob == coroutineContext[kotlinx.coroutines.Job]) _isSearching.value = false
            }
        }
    }

    fun clearSearchHighlights() {
        activeSearchQuery = ""
        _activeQuery.value = ""
        _searchQuads.value = emptyList()
    }

    fun refreshSearchQuadsForPage(pageIndex: Int) {
        val active = session ?: return
        val q = activeSearchQuery
        if (q.isBlank()) {
            _searchQuads.value = emptyList()
            return
        }
        viewModelScope.launch {
            _searchQuads.value = active.findNormalizedSearchQuads(pageIndex, q)
        }
    }

    private var loadPageJob: kotlinx.coroutines.Job? = null

    private fun loadPage(pageIndex: Int, scale: Float, scrollX: Float, scrollY: Float) {
        loadPageJob?.cancel()
        val activeSession = session ?: return
        val editionId = editionIdFlow.value ?: return
        val currentSettings = settings.value
        val previous = _uiState.value as? PdfReaderUiState.Ready
        _uiState.value = PdfReaderUiState.Ready(
            editionId = editionId,
            title = currentTitle,
            currentPage = pageIndex,
            pageCount = totalPages,
            bitmap = previous?.bitmap,
            reflowedText = previous?.reflowedText,
            isRenderingPage = true,
            initialScale = scale,
            initialScrollX = scrollX,
            initialScrollY = scrollY,
            outline = outlineEntries
        )

        loadPageJob = viewModelScope.launch {
            if (currentSettings.pdfReflowMode) {
                val textResult = activeSession.extractReflowedPageText(pageIndex)
                textResult.fold(
                    onSuccess = { extracted ->
                        _uiState.value = PdfReaderUiState.Ready(
                            editionId = editionId,
                            title = currentTitle,
                            currentPage = pageIndex,
                            pageCount = totalPages,
                            bitmap = previous?.bitmap,
                            reflowedText = com.solerunner26.zeusreader.text.IndicText.clean(extracted),
                            isRenderingPage = false,
                            initialScale = scale,
                            initialScrollX = scrollX,
                            initialScrollY = scrollY,
                            outline = outlineEntries
                        )
                        updateViewport(pageIndex, scale, scrollX, scrollY)
                        if (_translatedModeEnabled.value) {
                            translateCurrentPdfPage(forceRetranslate = false)
                        }
                    },
                    onFailure = { err ->
                        _uiState.value = PdfReaderUiState.Ready(
                            editionId = editionId,
                            title = currentTitle,
                            currentPage = pageIndex,
                            pageCount = totalPages,
                            bitmap = previous?.bitmap,
                            reflowedText = null,
                            isRenderingPage = false,
                            initialScale = scale,
                            initialScrollX = scrollX,
                            initialScrollY = scrollY,
                            outline = outlineEntries,
                            pageError = err.message ?: "Failed to extract reflow text"
                        )
                    }
                )
            } else {
                // The Zeus PDF viewer draws pages itself (tiles, text, marks); here we only move the bookmark.
                _uiState.value = PdfReaderUiState.Ready(
                    editionId = editionId,
                    title = currentTitle,
                    currentPage = pageIndex,
                    pageCount = totalPages,
                    bitmap = null,
                    reflowedText = null,
                    isRenderingPage = false,
                    initialScale = scale,
                    initialScrollX = scrollX,
                    initialScrollY = scrollY,
                    outline = outlineEntries
                )
                updateViewport(pageIndex, scale, scrollX, scrollY)
                if (_translatedModeEnabled.value) {
                    translateCurrentPdfPage(forceRetranslate = false)
                }
            }
        }
    }

    private var translateJob: kotlinx.coroutines.Job? = null
    private var translateKey: String? = null

    private fun translateCurrentPdfPage(forceRetranslate: Boolean) {
        val activeSession = session ?: return
        val editionId = editionIdFlow.value ?: return
        val pageIndex = (_uiState.value as? PdfReaderUiState.Ready)?.currentPage ?: 0
        val key = "$pageIndex|${_targetLanguage.value}|${_translationEnginePreference.value}"
        if (!forceRetranslate && key == translateKey && (translateJob?.isActive == true || _translatedPassage.value?.complete == true)) return
        translateJob?.cancel()
        translateKey = key
        _translatedPassage.value = null
        translateJob = viewModelScope.launch {
            val me = coroutineContext[kotlinx.coroutines.Job]
            _isTranslatingPassage.value = true
            _ocrNotice.value = null
            try {
                _packReady.value = translationService.isLanguageReady(_targetLanguage.value)
                var pageText = extractCleanPdfPageText(activeSession, pageIndex)
                if (pageText.isBlank()) {
                    val bmp = activeSession.renderPage(pageIndex, targetWidthPx = 1280, autoCropMargins = false).getOrNull()
                    if (bmp != null) {
                        val ocrRaw = translationService.recognizeLatinText(bmp).getOrNull().orEmpty()
                        pageText = SentenceSegmenter.stripHeadersAndFooters(ocrRaw)
                        if (pageText.isNotBlank()) {
                            _ocrNotice.value = "Scanned page detected: extracted text via offline ML Kit OCR."
                        }
                    }
                }
                if (pageText.isBlank()) {
                    _translatedPassage.value = null
                    return@launch
                }
                val result = translatedReadingEngine.translatePassage(
                    editionId = editionId,
                    fileVersionSha256 = fileVersionSha256.ifBlank { editionId },
                    chapterOrSectionId = "pdf_page_$pageIndex",
                    passageText = pageText,
                    targetLang = _targetLanguage.value,
                    enginePreference = _translationEnginePreference.value,
                    forceRetranslate = forceRetranslate,
                    onProgress = { partial -> _translatedPassage.value = partial }
                )
                _translatedPassage.value = result

                // Pre-translate next 2-3 pages asynchronously
                val upcoming = (1..3).mapNotNull { offset ->
                    val nextPage = pageIndex + offset
                    if (nextPage < totalPages) {
                        val text = extractCleanPdfPageText(activeSession, nextPage)
                        if (text.isNotBlank()) "pdf_page_$nextPage" to text else null
                    } else null
                }
                if (upcoming.isNotEmpty()) {
                    translatedReadingEngine.pretranslateUpcomingPages(
                        scope = viewModelScope,
                        editionId = editionId,
                        fileVersionSha256 = fileVersionSha256.ifBlank { editionId },
                        upcomingSections = upcoming,
                        targetLang = _targetLanguage.value,
                        enginePreference = _translationEnginePreference.value
                    )
                }
            } finally {
                if (translateJob == null || translateJob == me) _isTranslatingPassage.value = false
            }
        }
    }

    private suspend fun extractCleanPdfPageText(activeSession: MuPdfDocumentSession, pageIndex: Int): String {
        val raw = activeSession.extractReflowedPageText(pageIndex).getOrNull().orEmpty()
        if (raw.isBlank() || raw.startsWith("No selectable text detected")) {
            return ""
        }
        return com.solerunner26.zeusreader.text.IndicText.clean(SentenceSegmenter.stripHeadersAndFooters(raw))
    }

    override fun onCleared() {
        session?.close()
        session = null
        super.onCleared()
    }
}
