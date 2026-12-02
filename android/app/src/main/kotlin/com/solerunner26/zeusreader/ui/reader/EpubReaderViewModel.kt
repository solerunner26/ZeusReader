package com.solerunner26.zeusreader.ui.reader

import android.content.Context
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.solerunner26.zeusreader.data.LibraryRepository
import com.solerunner26.zeusreader.data.PassageRepository
import com.solerunner26.zeusreader.data.local.BookGlossaryEntity
import com.solerunner26.zeusreader.data.local.HighlightEntity
import com.solerunner26.zeusreader.data.local.PassageFolderEntity
import com.solerunner26.zeusreader.data.local.ReadingProgressEntity
import com.solerunner26.zeusreader.ui.theme.ActiveCoverHueHolder
import com.solerunner26.zeusreader.ml.StudyTargetLanguage
import com.solerunner26.zeusreader.ml.TranslationService
import com.solerunner26.zeusreader.dictionary.DictionaryLookupResult
import com.solerunner26.zeusreader.dictionary.OfflineDictionaryRepository
import com.solerunner26.zeusreader.data.local.VocabWordEntity
import com.solerunner26.zeusreader.reader.core.ReaderCapabilities
import com.solerunner26.zeusreader.reader.core.UnifiedLocator
import com.solerunner26.zeusreader.reader.epub.EpubSearchResultItem
import com.solerunner26.zeusreader.reader.epub.EpubTocItem
import com.solerunner26.zeusreader.reader.epub.ReadiumEpubSession
import com.solerunner26.zeusreader.reader.prefs.ReaderPreferencesRepository
import com.solerunner26.zeusreader.reader.prefs.ReaderSettings
import com.solerunner26.zeusreader.reader.prefs.ReaderThemeMode
import com.solerunner26.zeusreader.translation.TranslatedDisplayMode
import com.solerunner26.zeusreader.translation.TranslatedPassageResult
import com.solerunner26.zeusreader.translation.TranslatedReadingEngine
import com.solerunner26.zeusreader.translation.TranslationEnginePreference
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.preferences.Color as ReadiumColor
import org.readium.r2.navigator.preferences.FontFamily as ReadiumFontFamily
import org.readium.r2.navigator.preferences.Theme as ReadiumTheme
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import java.util.UUID
import javax.inject.Inject

sealed interface EpubReaderUiState {
    data object Loading : EpubReaderUiState
    data class Ready(
        val editionId: String,
        val title: String,
        val publication: Publication,
        val initialLocator: Locator?,
        val tocItems: List<EpubTocItem>,
        val capabilities: ReaderCapabilities,
        val currentProgressionPercent: Int,
        val currentChapterTitle: String
    ) : EpubReaderUiState

    data class Error(val message: String) : EpubReaderUiState
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class EpubReaderViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val libraryRepository: LibraryRepository,
    private val preferencesRepository: ReaderPreferencesRepository,
    private val translatedReadingEngine: TranslatedReadingEngine,
    private val passageRepository: PassageRepository,
    private val activeCoverHueHolder: ActiveCoverHueHolder,
    private val dictionaryRepository: OfflineDictionaryRepository,
    private val translationService: TranslationService
) : ViewModel() {

    private var currentBookTitle: String = ""

    init {
        // Context-aware AI translation through the reader's relay (falls back to on-device automatically).
        translatedReadingEngine.serverDelegate = RelayTranslationDelegate(context) { currentBookTitle }
    }

    private val _dictionaryResult = MutableStateFlow<DictionaryLookupResult?>(null)
    val dictionaryResult: StateFlow<DictionaryLookupResult?> = _dictionaryResult.asStateFlow()

    private val _sentenceTranslation = MutableStateFlow<String?>(null)
    val sentenceTranslation: StateFlow<String?> = _sentenceTranslation.asStateFlow()

    /** Zap: offline word lookup (+ optional sentence translation) for EPUB selections. */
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


    fun translateSentence(sentence: String, lang: StudyTargetLanguage) {
        _targetLanguage.value = lang
        if (sentence.isBlank()) return
        _sentenceTranslation.value = null
        viewModelScope.launch {
            _sentenceTranslation.value = sentenceOrReason(sentence, lang)
        }
    }

    fun saveLookupToVocabulary(result: DictionaryLookupResult, lang: StudyTargetLanguage, sentenceContext: String) {
        val now = System.currentTimeMillis()
        val gloss = if (lang == StudyTargetLanguage.HINDI) {
            result.hindiGlosses.joinToString("; ") { it.gloss }
        } else {
            result.gujaratiGlosses.joinToString("; ") { it.gloss }
        }
        viewModelScope.launch {
            libraryRepository.saveVocabularyWord(
                VocabWordEntity(
                    id = UUID.randomUUID().toString(),
                    word = result.queryWord,
                    lemma = result.matchedLemma,
                    targetLang = lang.code,
                    englishMeaning = result.englishSenses.firstOrNull()?.definition.orEmpty(),
                    translatedMeaning = gloss,
                    bookTitle = currentBookTitle,
                    editionId = editionIdFlow.value,
                    sentenceContext = sentenceContext,
                    nextReviewEpochMs = now,
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now
                )
            )
        }
    }

    // ---------------------------------------------------------------- Zeus text view (same reader as PDF)
    private val _textChapters = MutableStateFlow<Map<Int, TextChapter>>(emptyMap())
    val textChapters: StateFlow<Map<Int, TextChapter>> = _textChapters.asStateFlow()
    private val loadingChapters = java.util.Collections.synchronizedSet(HashSet<Int>())
    private val _textJumps = kotlinx.coroutines.flow.MutableSharedFlow<TextPos>(extraBufferCapacity = 8)
    val textJumps: kotlinx.coroutines.flow.SharedFlow<TextPos> = _textJumps
    private val _textQuery = MutableStateFlow("")
    val textQuery: StateFlow<String> = _textQuery.asStateFlow()

    /** Number of chapters (the book's reading order). */
    fun chapterCount(): Int = session?.publication?.readingOrder?.size ?: 0

    private fun chapterHref(i: Int): String? = session?.publication?.readingOrder?.getOrNull(i)?.href?.toString()

    private fun chapterIndexOf(href: String?): Int {
        val clean = href?.substringBefore('#') ?: return 0
        return session?.publication?.readingOrder?.indexOfFirst { it.href.toString().substringBefore('#') == clean }?.coerceAtLeast(0) ?: 0
    }

    /** Loads a chapter's paragraphs (cleaned) once. */
    fun requestChapter(i: Int) {
        val active = session ?: return
        if (i < 0 || i >= chapterCount() || _textChapters.value.containsKey(i) || !loadingChapters.add(i)) return
        viewModelScope.launch {
            try {
                val href = chapterHref(i)
                val paragraphs = toParagraphs(active.extractSectionPlainText(href))
                val title = (_uiState.value as? EpubReaderUiState.Ready)?.tocItems
                    ?.firstOrNull { it.href.substringBefore('#') == href?.substringBefore('#') }?.title ?: "Chapter ${i + 1}"
                _textChapters.value = _textChapters.value + (i to TextChapter(i, title, paragraphs.ifEmpty { listOf(" ") }))
            } finally {
                // Allow retry after a failed/interrupted load.
                loadingChapters.remove(i)
            }
        }
    }

    /** Where to open the text view: last Zeus position, else the saved engine position. */
    fun textStart(): TextPos {
        val saved = context.getSharedPreferences("zeus_text_pos", Context.MODE_PRIVATE).getString(editionIdFlow.value, null)
        saved?.split(':')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 2 }?.let { return TextPos(it[0], it[1]) }
        return TextPos(chapterIndexOf(latestLocator?.href?.toString()), 0)
    }

    /** The text view moved: remember it, update progress / chapter title, keep translation & listen in sync. */
    fun onTextPosition(pos: TextPos) {
        val id = editionIdFlow.value ?: return
        context.getSharedPreferences("zeus_text_pos", Context.MODE_PRIVATE).edit().putString(id, "${pos.chapter}:${pos.paragraph}").apply()
        val pub = session?.publication ?: return
        val link = pub.readingOrder.getOrNull(pos.chapter) ?: return
        val size = _textChapters.value[pos.chapter]?.paragraphs?.size?.coerceAtLeast(1) ?: 1
        val progression = pos.paragraph.toDouble() / size
        val total = (pos.chapter + progression) / pub.readingOrder.size.coerceAtLeast(1)
        val base = pub.locatorFromLink(link) ?: return
        onLocatorChanged(base.copyWithLocations(progression = progression, totalProgression = total).copy(title = _textChapters.value[pos.chapter]?.title ?: base.title))
    }

    fun jumpToHref(href: String) { _textJumps.tryEmit(TextPos(chapterIndexOf(href), 0)) }

    fun jumpToSearchHit(locator: Locator, query: String) {
        _textQuery.value = query
        val c = chapterIndexOf(locator.href.toString())
        requestChapter(c)
        viewModelScope.launch {
            // Wait for the target chapter instead of reading a usually-empty
            // map synchronously and always landing on paragraph 0.
            val chapters = _textChapters.first { map: Map<Int, TextChapter> -> c in map }
            val chapter = chapters.getValue(c)
            val para = chapter.paragraphs.indexOfFirst { it.contains(query, ignoreCase = true) }.coerceAtLeast(0)
            _textJumps.tryEmit(TextPos(c, para))
        }
    }

    fun clearTextQuery() { _textQuery.value = "" }

    /** Highlights on exact letters of the text view (stored in HighlightEntity.locatorJson, no schema change). */
    val textMarks: StateFlow<List<TextMark>> by lazy {
        highlights
            .map { list -> list.mapNotNull { TextMarkCodec.decode(it.id, it.locatorJson) } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    }

    fun addTextMark(chapter: Int, paragraph: Int, from: Int, to: Int, text: String, color: MarkColor) {
        val editionId = editionIdFlow.value ?: return
        val now = System.currentTimeMillis()
        viewModelScope.launch {
            libraryRepository.saveHighlight(
                HighlightEntity(
                    id = UUID.randomUUID().toString(),
                    editionId = editionId,
                    locatorJson = TextMarkCodec.encode(chapter, paragraph, from, to, color),
                    selectedText = text,
                    note = "",
                    chapterTitle = _textChapters.value[chapter]?.title.orEmpty(),
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now
                )
            )
        }
    }

    /** Book language for typography ("hi", "gu" or "en"), from the first loaded chapter. */
    fun detectedLanguage(): String {
        val sample = _textChapters.value.values.firstOrNull()?.paragraphs?.take(5)?.joinToString(" ").orEmpty()
        return when {
            sample.any { it in '\u0A80'..'\u0AFF' } -> "gu"
            sample.any { it in '\u0900'..'\u097F' } -> "hi"
            else -> "en"
        }
    }

    /** Tap-a-word bubble (Kindle-style). */
    val wordMeaning = WordMeaningController(viewModelScope, dictionaryRepository, translationService)

    fun showWord(tap: WordTap) = wordMeaning.show(tap.word, tap.sentence, _targetLanguage.value)

    fun setWordLanguage(lang: StudyTargetLanguage) {
        _targetLanguage.value = lang
        wordMeaning.setLanguage(lang)
    }

    fun saveTappedWord(tap: WordTap) {
        val lookup = wordMeaning.state.value.lookup ?: return
        saveLookupToVocabulary(lookup, _targetLanguage.value, tap.sentence)
        wordMeaning.markSaved()
    }

    /** Listen: plain text of the section currently on screen. */
    suspend fun currentSectionPlainText(): String =
        runCatching { session?.extractSectionPlainText(latestLocator?.href?.toString()).orEmpty() }.getOrDefault("")

    private var session: ReadiumEpubSession? = null
    private val editionIdFlow = MutableStateFlow<String?>(null)
    private var fileVersionSha256: String = ""
    private var latestLocator: Locator? = null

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

    private val _uiState = MutableStateFlow<EpubReaderUiState>(EpubReaderUiState.Loading)
    val uiState: StateFlow<EpubReaderUiState> = _uiState.asStateFlow()

    private val _searchResults = MutableStateFlow<List<EpubSearchResultItem>>(emptyList())
    val searchResults: StateFlow<List<EpubSearchResultItem>> = _searchResults.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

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

    private val _targetLanguage = MutableStateFlow(StudyTargetLanguage.HINDI)
    val targetLanguage: StateFlow<StudyTargetLanguage> = _targetLanguage.asStateFlow()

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

    fun openBook(editionId: String, title: String, localPath: String) {
        if (editionIdFlow.value == editionId && session?.publication != null) return
        editionIdFlow.value = editionId
        currentBookTitle = title
        session?.close()
        val newSession = ReadiumEpubSession(context)
        session = newSession

        viewModelScope.launch {
            _uiState.value = EpubReaderUiState.Loading
            fileVersionSha256 = libraryRepository.getPrimaryFileSha256(editionId).orEmpty().ifBlank { editionId }
            val openResult = newSession.open(localPath)
            openResult.fold(
                onSuccess = { pub ->
                    val saved = libraryRepository.getReadingProgress(editionId)
                    val unified = UnifiedLocator.decode(saved?.locatorJson) as? UnifiedLocator.EpubLocator
                    val restoredLocator = unified?.readiumLocatorJson?.let { raw ->
                        runCatching { Locator.fromJSON(JSONObject(raw)) }.getOrNull()
                    }
                    latestLocator = restoredLocator
                    val pct = ((restoredLocator?.locations?.totalProgression ?: 0.0) * 100.0).toInt()
                    _uiState.value = EpubReaderUiState.Ready(
                        editionId = editionId,
                        title = title,
                        publication = pub,
                        initialLocator = restoredLocator,
                        tocItems = newSession.flattenedToc(),
                        capabilities = newSession.capabilities,
                        currentProgressionPercent = pct,
                        currentChapterTitle = restoredLocator?.title.orEmpty()
                    )
                },
                onFailure = { throwable ->
                    _uiState.value = EpubReaderUiState.Error(
                        throwable.message ?: "Unable to open EPUB"
                    )
                }
            )
        }
    }

    fun updateSettings(transform: (ReaderSettings) -> ReaderSettings) {
        viewModelScope.launch {
            preferencesRepository.update(transform)
        }
    }

    fun toReadiumPreferences(settings: ReaderSettings): EpubPreferences {
        val readiumTheme = when (settings.theme) {
            ReaderThemeMode.DAY, ReaderThemeMode.E_INK -> ReadiumTheme.LIGHT
            ReaderThemeMode.SEPIA -> ReadiumTheme.SEPIA
            ReaderThemeMode.NIGHT, ReaderThemeMode.PURE_BLACK_OLED -> ReadiumTheme.DARK
        }
        return EpubPreferences(
            backgroundColor = ReadiumColor(settings.theme.backgroundColor.toArgb()),
            textColor = ReadiumColor(settings.theme.textColor.toArgb()),
            fontFamily = ReadiumFontFamily(settings.fontChoice.cssName),
            fontSize = settings.fontSizePercent / 100.0,
            lineHeight = settings.lineHeightMultiplier.toDouble(),
            pageMargins = settings.horizontalMarginDp / 20.0,
            publisherStyles = false,
            theme = readiumTheme
        )
    }

    fun onLocatorChanged(locator: Locator) {
        val editionId = editionIdFlow.value ?: return
        latestLocator = locator
        val totalProg = locator.locations.totalProgression
        val unified = UnifiedLocator.EpubLocator(
            readiumLocatorJson = locator.toJSON().toString(),
            href = locator.href.toString(),
            title = locator.title,
            progression = locator.locations.progression ?: 0.0,
            totalProgression = totalProg
        )
        val current = _uiState.value as? EpubReaderUiState.Ready
        if (current != null) {
            _uiState.value = current.copy(
                currentProgressionPercent = ((totalProg ?: 0.0) * 100.0).toInt(),
                currentChapterTitle = locator.title.orEmpty()
            )
        }
        viewModelScope.launch {
            libraryRepository.saveReadingProgress(
                ReadingProgressEntity(
                    editionId = editionId,
                    pageIndex = ((totalProg ?: 0.0) * 1000.0).toInt(),
                    locatorJson = UnifiedLocator.encode(unified),
                    updatedAtEpochMs = System.currentTimeMillis()
                )
            )
        }
        if (_translatedModeEnabled.value) {
            translateCurrentChapter(forceRetranslate = false)
        }
    }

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
        val loc = latestLocator
        val ready = _uiState.value as? EpubReaderUiState.Ready
        viewModelScope.launch {
            passageRepository.savePassage(
                bookId = editionId,
                editionId = editionId,
                folderId = folderId,
                text = text,
                originalText = originalText,
                locatorJson = loc?.toJSON()?.toString().orEmpty(),
                pageLabel = loc?.locations?.progression?.let { "${(it * 100).toInt()}%" },
                chapterTitle = loc?.title ?: ready?.title,
                language = language,
                note = note
            )
        }
    }

    fun addHighlight(selectedText: String, note: String) {
        val editionId = editionIdFlow.value ?: return
        val now = System.currentTimeMillis()
        val loc = latestLocator
        viewModelScope.launch {
            libraryRepository.saveHighlight(
                HighlightEntity(
                    id = UUID.randomUUID().toString(),
                    editionId = editionId,
                    locatorJson = loc?.toJSON()?.toString().orEmpty(),
                    selectedText = selectedText,
                    note = note,
                    chapterTitle = loc?.title.orEmpty(),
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

    /** Last search, so the text view can mark it. */
    var lastSearchQuery: String = ""
        private set

    private var searchJob: kotlinx.coroutines.Job? = null

    fun search(query: String) {
        val active = session ?: return
        lastSearchQuery = query.trim()
        searchJob?.cancel()
        if (lastSearchQuery.isBlank()) {
            _searchResults.value = emptyList()
            _isSearching.value = false
            return
        }
        searchJob = viewModelScope.launch {
            kotlinx.coroutines.delay(300)
            _isSearching.value = true
            try {
                _searchResults.value = active.search(lastSearchQuery)
            } finally {
                if (searchJob == coroutineContext[kotlinx.coroutines.Job]) _isSearching.value = false
            }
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
            translateCurrentChapter(forceRetranslate = false)
        }
    }

    fun setTargetLanguage(lang: StudyTargetLanguage) {
        _targetLanguage.value = lang
        if (_translatedModeEnabled.value) {
            translateCurrentChapter(forceRetranslate = false)
        }
    }

    fun setTranslatedDisplayMode(mode: TranslatedDisplayMode) {
        _translatedDisplayMode.value = mode
    }

    fun setTranslationEnginePreference(pref: TranslationEnginePreference) {
        _translationEnginePreference.value = pref
        if (_translatedModeEnabled.value) {
            translateCurrentChapter(forceRetranslate = false)
        }
    }

    fun retranslateCurrentPassage() {
        translateCurrentChapter(forceRetranslate = true)
    }

    fun addGlossaryTerm(term: String) {
        val editionId = editionIdFlow.value ?: return
        viewModelScope.launch {
            libraryRepository.addGlossaryTerm(editionId, term)
            if (_translatedModeEnabled.value) {
                translateCurrentChapter(forceRetranslate = false)
            }
        }
    }

    fun removeGlossaryTerm(termId: String) {
        val editionId = editionIdFlow.value ?: return
        viewModelScope.launch {
            libraryRepository.deleteGlossaryTerm(editionId, termId)
            if (_translatedModeEnabled.value) {
                translateCurrentChapter(forceRetranslate = false)
            }
        }
    }

    private var translateJob: kotlinx.coroutines.Job? = null
    private var translateKey: String? = null
    private var lastShownKey: String? = null

    private fun translateCurrentChapter(forceRetranslate: Boolean) {
        val active = session ?: return
        val editionId = editionIdFlow.value ?: return
        val href = latestLocator?.href?.toString()
        val sectionId = href ?: "epub_section_0"
        val key = "$sectionId|${_targetLanguage.value}|${_translationEnginePreference.value}"
        // One translation at a time: page moves inside the same chapter must not start it again.
        if (!forceRetranslate && key == translateKey && (translateJob?.isActive == true || _translatedPassage.value?.complete == true)) return
        translateJob?.cancel()
        translateKey = key
        if (forceRetranslate || key != lastShownKey) _translatedPassage.value = null
        lastShownKey = key
        val startFraction = latestLocator?.locations?.progression?.toFloat() ?: 0f
        translateJob = viewModelScope.launch {
            val me = coroutineContext[kotlinx.coroutines.Job]
            _isTranslatingPassage.value = true
            try {
                _packReady.value = translationService.isLanguageReady(_targetLanguage.value)
                val sectionText = active.extractSectionPlainText(href)
                if (sectionText.isBlank()) {
                    _translatedPassage.value = null
                    return@launch
                }
                val result = translatedReadingEngine.translatePassage(
                    editionId = editionId,
                    fileVersionSha256 = fileVersionSha256.ifBlank { editionId },
                    chapterOrSectionId = sectionId,
                    passageText = sectionText,
                    targetLang = _targetLanguage.value,
                    enginePreference = _translationEnginePreference.value,
                    forceRetranslate = forceRetranslate,
                    startFraction = startFraction,
                    onProgress = { partial -> _translatedPassage.value = partial }
                )
                _translatedPassage.value = result

                val upcoming = active.extractUpcomingSectionPlainTexts(href, count = 3)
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

    override fun onCleared() {
        session?.close()
        session = null
        super.onCleared()
    }
}
