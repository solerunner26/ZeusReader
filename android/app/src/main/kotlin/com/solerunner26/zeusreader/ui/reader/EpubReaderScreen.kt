package com.solerunner26.zeusreader.ui.reader

import android.content.pm.ActivityInfo
import android.view.View
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.BorderColor
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.doOnAttach
import androidx.core.view.drawToBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentContainerView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.solerunner26.zeusreader.reader.epub.EpubSearchResultItem
import com.solerunner26.zeusreader.reader.epub.EpubTocItem
import com.solerunner26.zeusreader.ui.components.CircleIconButton
import com.solerunner26.zeusreader.ui.components.SecondaryButton
import com.solerunner26.zeusreader.ui.components.Eyebrow
import com.solerunner26.zeusreader.ui.components.ZeusBottomSheet
import com.solerunner26.zeusreader.ui.components.ZeusLinearProgress
import com.solerunner26.zeusreader.ui.components.MenuRow
import com.solerunner26.zeusreader.ui.components.ZeusTextField
import com.solerunner26.zeusreader.ui.dictionary.DictionaryBottomSheet
import com.solerunner26.zeusreader.ui.passages.SavePassageBottomSheet
import com.solerunner26.zeusreader.ui.theme.ZeusSizes
import com.solerunner26.zeusreader.ui.theme.ZeusSpacing
import com.solerunner26.zeusreader.ui.theme.ZeusTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.unit.dp
import com.solerunner26.zeusreader.ui.theme.ZeusType
import kotlin.math.roundToInt

@Composable
fun EpubReaderScreen(
    editionId: String,
    title: String,
    localPath: String,
    activity: FragmentActivity,
    viewModel: EpubReaderViewModel,
    volumeTurnEvents: Flow<Int>,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val highlights by viewModel.highlights.collectAsStateWithLifecycle()
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()
    val isSearching by viewModel.isSearching.collectAsStateWithLifecycle()
    val translatedModeEnabled by viewModel.translatedModeEnabled.collectAsStateWithLifecycle()
    val targetLanguage by viewModel.targetLanguage.collectAsStateWithLifecycle()
    val translatedDisplayMode by viewModel.translatedDisplayMode.collectAsStateWithLifecycle()
    val translationEnginePreference by viewModel.translationEnginePreference.collectAsStateWithLifecycle()
    val translatedPassage by viewModel.translatedPassage.collectAsStateWithLifecycle()
    val isTranslatingPassage by viewModel.isTranslatingPassage.collectAsStateWithLifecycle()
    val packReady by viewModel.packReady.collectAsStateWithLifecycle()
    val bookGlossary by viewModel.bookGlossary.collectAsStateWithLifecycle()
    val dictionaryResult by viewModel.dictionaryResult.collectAsStateWithLifecycle()
    val sentenceTranslation by viewModel.sentenceTranslation.collectAsStateWithLifecycle()
    val passageFolders by viewModel.passageFolders.collectAsStateWithLifecycle()
    val rawBookInfo by viewModel.bookInfo.collectAsStateWithLifecycle()
    val bookDetailsCtx = androidx.compose.ui.platform.LocalContext.current
    val bookInfo = remember(rawBookInfo) { rawBookInfo?.let { com.solerunner26.zeusreader.ui.library.BookDetailsStore.of(bookDetailsCtx).apply(it) } }
    val context = androidx.compose.ui.platform.LocalContext.current
    val cardHue = ZeusTheme.colors.pack.hue
    val scope = rememberCoroutineScope()

    var navigatorRef by remember { mutableStateOf<EpubNavigatorFragment?>(null) }
    var showTocSheet by remember { mutableStateOf(false) }
    var showSearchSheet by remember { mutableStateOf(false) }
    var showTypographySheet by remember { mutableStateOf(false) }
    var showHighlightsSheet by remember { mutableStateOf(false) }
    var showDictionarySheet by remember { mutableStateOf(false) }
    var showSavePassageSheet by remember { mutableStateOf(false) }
    var listenText by remember { mutableStateOf<String?>(null) }
    var selectionSnippet by remember { mutableStateOf("") }
    var zapWord by remember { mutableStateOf("") }
    var brightnessLevel by remember { mutableFloatStateOf(0.5f) }
    var focusRibbonEnabled by remember { mutableStateOf(false) }
    var ribbonBookmarked by remember { mutableStateOf(false) }
    var wordTap by remember { mutableStateOf<WordTap?>(null) }
    val wordMeaning by viewModel.wordMeaning.state.collectAsStateWithLifecycle()

    LaunchedEffect(editionId, localPath) {
        viewModel.openBook(editionId = editionId, title = title, localPath = localPath)
    }
    LaunchedEffect(settings.rotationLocked) {
        activity.requestedOrientation = if (settings.rotationLocked) {
            ActivityInfo.SCREEN_ORIENTATION_LOCKED
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
    DisposableEffect(Unit) {
        onDispose { activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
    // Page turns: paper fold over a snapshot of the page + left/right paper sound. Swipes are animated by
    // the engine itself, so they only get the sound.
    val feel = remember(context) { ReaderFeelPrefs(context) }
    val pageTurn = rememberPageTurnState()
    val turnSounds = rememberPageTurnSounds()
    val animationAllowed = pageTurnAnimationAllowed(true)
    var pageHost by remember { mutableStateOf<View?>(null) }
    var zeusMode by remember { mutableStateOf(!feel.epubPublisherLayout) }
    var textLayout by remember { mutableStateOf(feel.epubLayout) }
    val textTurns = remember { kotlinx.coroutines.flow.MutableSharedFlow<Boolean>(extraBufferCapacity = 4) }
    val textLayer = androidx.compose.ui.graphics.rememberGraphicsLayer()
    val textChapters by viewModel.textChapters.collectAsStateWithLifecycle()
    val textMarks by viewModel.textMarks.collectAsStateWithLifecycle()
    val textQuery by viewModel.textQuery.collectAsStateWithLifecycle()
    var lastOwnTurnAt by remember { mutableStateOf(0L) }
    val turn: (Boolean) -> Unit = { forward ->
        val nav = navigatorRef
        if (zeusMode) {
            wordTap = null
            textTurns.tryEmit(forward)
        } else if (nav != null) {
            scope.launch {
                wordTap = null
                val snap = if (animationAllowed && feel.pageTurnAnimation && !translatedModeEnabled && pageTurn.snapshot == null) {
                    pageHost?.takeIf { it.width > 0 && it.height > 0 }?.let { v -> runCatching { v.drawToBitmap().asImageBitmap() }.getOrNull() }
                } else {
                    null
                }
                lastOwnTurnAt = System.currentTimeMillis()
                val moved = if (forward) nav.goForward(animated = snap == null) else nav.goBackward(animated = snap == null)
                if (moved) {
                    if (feel.pageTurnSound) turnSounds.play(forward)
                    pageTurn.play(snap, forward)
                }
            }
        }
    }
    LaunchedEffect(navigatorRef) {
        val nav = navigatorRef ?: return@LaunchedEffect
        var last: Double? = null
        nav.currentLocator.collect { locator ->
            viewModel.onLocatorChanged(locator)
            val now = locator.locations.totalProgression
            val before = last
            last = now
            if (before != null && now != null && now != before && System.currentTimeMillis() - lastOwnTurnAt > SWIPE_SOUND_GAP_MS && feel.pageTurnSound) {
                turnSounds.play(now > before)
            }
        }
    }
    // Apply Readium preferences & preserve exact passage anchor on font/theme changes
    LaunchedEffect(navigatorRef, settings) {
        val nav = navigatorRef ?: return@LaunchedEffect
        val anchor = nav.currentLocator.value
        nav.submitPreferences(viewModel.toReadiumPreferences(settings))
        nav.go(anchor, animated = false)
    }
    // Kindle-style: tap a word → meaning bubble next to it; tap anywhere else → it goes away.
    DisposableEffect(navigatorRef) {
        val nav = navigatorRef
        val listener = object : InputListener {
            override fun onTap(event: TapEvent): Boolean {
                if (wordTap != null) {
                    wordTap = null
                    return true
                }
                if (nav == null || translatedModeEnabled) return false
                scope.launch {
                    val raw = runCatching { nav.evaluateJavascript(EpubWordPicker.script(event.point.x, event.point.y)) }.getOrNull()
                    EpubWordPicker.parse(raw)?.let { tap ->
                        wordTap = tap
                        viewModel.showWord(tap)
                    }
                }
                return true
            }
        }
        nav?.addInputListener(listener)
        onDispose { nav?.removeInputListener(listener) }
    }
    LaunchedEffect(navigatorRef, volumeTurnEvents) {
        volumeTurnEvents.collect { delta ->
            if (navigatorRef != null) turn(delta > 0)
        }
    }

    /** Reads the current Readium selection (or empty). */
    suspend fun currentSelectionText(): String =
        runCatching { navigatorRef?.currentSelection()?.locator?.text?.highlight.orEmpty() }.getOrDefault("").trim()

    val ready = uiState as? EpubReaderUiState.Ready
    val tools = listOf(
        ReaderTool("Contents", Icons.AutoMirrored.Rounded.FormatListBulleted, enabled = ready != null) { showTocSheet = true },
        ReaderTool("Translate", Icons.Rounded.Translate, enabled = ready != null, active = translatedModeEnabled) {
            viewModel.toggleTranslatedReadingMode(!translatedModeEnabled)
        },
        ReaderTool("Dictionary", Icons.AutoMirrored.Rounded.MenuBook, enabled = ready != null) {
            scope.launch {
                val sel = currentSelectionText()
                selectionSnippet = sel
                val words = sel.split(Regex("\\s+")).filter { it.isNotBlank() }
                zapWord = words.firstOrNull()?.trim { !it.isLetterOrDigit() && it != '-' }.orEmpty()
                if (zapWord.isNotBlank()) viewModel.lookupWord(zapWord, if (words.size > 1) sel else "")
                showDictionarySheet = true
            }
        },
        ReaderTool("Listen", Icons.AutoMirrored.Rounded.VolumeUp, enabled = ready != null) {
            scope.launch {
                listenText = currentSelectionText().ifBlank { viewModel.currentSectionPlainText() }
            }
        },
        ReaderTool("Save quote", Icons.Rounded.FormatQuote, enabled = ready != null) {
            scope.launch {
                selectionSnippet = currentSelectionText()
                showSavePassageSheet = true
            }
        },
        ReaderTool("Highlights", Icons.Rounded.BorderColor) {
            scope.launch {
                selectionSnippet = currentSelectionText()
                showHighlightsSheet = true
            }
        }
    )
    val fly = ready?.tocItems?.takeIf { it.size > 1 }?.let { toc ->
        val currentIdx = toc.indexOfLast { it.title == ready.currentChapterTitle }.coerceAtLeast(0)
        JumpModel(
            count = toc.size,
            current = currentIdx,
            unitLabel = "chapters",
            labelFor = { i -> toc.getOrNull(i)?.title.orEmpty() },
            onJump = { i -> toc.getOrNull(i)?.let { if (zeusMode) viewModel.jumpToHref(it.href) else navigatorRef?.go(it.link, animated = true) } }
        )
    }

    ReaderFrame(
        title = title,
        meta = ready?.currentChapterTitle.orEmpty(),
        paperColor = settings.theme.backgroundColor,
        onBack = onBack,
        progressFraction = ready?.currentProgressionPercent?.let { it / 100f },
        progressLabel = ready?.let { "${it.currentProgressionPercent}%" } ?: "Opening…",
        tools = tools,
        jump = fly,
        onPrevious = { turn(false) },
        onNext = { turn(true) },
        modifier = modifier,
        actions = {
            CircleIconButton(Icons.Rounded.TextFields, "Appearance", { showTypographySheet = true })
            CircleIconButton(Icons.Rounded.Search, "Search in book", { showSearchSheet = true }, enabled = ready?.capabilities?.search == true)
        }
    ) {
        when (val state = uiState) {
            EpubReaderUiState.Loading -> Box(Modifier.fillMaxSize().padding(ZeusSpacing.huge), contentAlignment = Alignment.Center) {
                ZeusLinearProgress()
            }

            is EpubReaderUiState.Error -> Box(Modifier.fillMaxSize().padding(ZeusSpacing.xxl), contentAlignment = Alignment.Center) {
                Text(state.message, style = ZeusTheme.type.body, color = settings.theme.textColor)
            }

            is EpubReaderUiState.Ready -> {
                val containerId = remember { View.generateViewId() }
                Box(Modifier.fillMaxSize().padding(vertical = ZeusSpacing.md)) {
                if (zeusMode) {
                    val lang = viewModel.detectedLanguage()
                    val baseSize = ZeusType.readingSize(settings.fontSizePercent) * (if (lang == "en") 1f else 1.15f)
                    val look = TextLook(
                        style = ZeusType.readingFor(lang, ZeusTheme.type.reading.copy(fontFamily = settings.fontChoice.toComposeFontFamily(), fontSize = baseSize, lineHeight = baseSize * settings.lineHeightMultiplier)),
                        ink = settings.theme.textColor,
                        paper = settings.theme.backgroundColor,
                        marginPx = with(androidx.compose.ui.platform.LocalDensity.current) { settings.horizontalMarginDp.dp.toPx() }
                    )
                    Box(
                        Modifier.fillMaxSize().drawWithContent {
                            textLayer.record { this@drawWithContent.drawContent() }
                            drawLayer(textLayer)
                        }
                    ) {
                        ZeusTextViewer(
                            chapterCount = viewModel.chapterCount(),
                            chapters = textChapters,
                            requestChapter = viewModel::requestChapter,
                            layout = textLayout,
                            start = remember(state.editionId) { viewModel.textStart() },
                            look = look,
                            fontScale = 1f,
                            onFontScale = { f -> viewModel.updateSettings { it.copy(fontSizePercent = (it.fontSizePercent * f).roundToInt().coerceIn(60, 260)) } },
                            marks = textMarks,
                            searchQuery = textQuery,
                            jumps = viewModel.textJumps,
                            onPosition = viewModel::onTextPosition,
                            onTurn = { forward, doTurn ->
                                scope.launch {
                                    val snap = if (textLayout == PdfLayout.PAGES && animationAllowed && feel.pageTurnAnimation && pageTurn.snapshot == null) {
                                        runCatching { textLayer.toImageBitmap() }.getOrNull()
                                    } else null
                                    if (doTurn()) {
                                        if (feel.pageTurnSound) turnSounds.play(forward)
                                        pageTurn.play(snap, forward)
                                    }
                                }
                            },
                            onWordTap = { tap -> wordTap = tap; viewModel.showWord(tap) },
                            onTapEmpty = { wordTap = null },
                            onSelectionAction = { action, chapter, paragraph, text, sentence, color, from, to ->
                                when (action) {
                                    SelectionAction.COPY -> {
                                        val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                        cm.setPrimaryClip(android.content.ClipData.newPlainText("ZeusReader", text))
                                    }
                                    SelectionAction.HIGHLIGHT -> viewModel.addTextMark(chapter, paragraph, from, to, text, color ?: MarkColor.YELLOW)
                                    SelectionAction.QUOTE -> { selectionSnippet = text; showSavePassageSheet = true }
                                    SelectionAction.TRANSLATE -> {
                                        selectionSnippet = sentence
                                        zapWord = text.split(Regex("\\s+")).firstOrNull { it.isNotBlank() }?.trim { !it.isLetterOrDigit() && it != '-' }.orEmpty()
                                        viewModel.lookupWord(zapWord, sentence)
                                        showDictionarySheet = true
                                    }
                                    SelectionAction.LISTEN -> listenText = text
                                }
                            },
                            turnRequests = textTurns
                        )
                        WordBubbleFor(wordTap, wordMeaning, targetLanguage, viewModel, onClose = { wordTap = null }, onMore = { tap ->
                            wordTap = null
                            zapWord = tap.word
                            selectionSnippet = tap.sentence
                            viewModel.lookupWord(tap.word, tap.sentence)
                            showDictionarySheet = true
                        }, onQuote = { tap ->
                            selectionSnippet = tap.sentence
                            wordTap = null
                            showSavePassageSheet = true
                        })
                    }
                    PageTurnOverlay(pageTurn)
                } else {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        FragmentContainerView(ctx).apply {
                            id = containerId
                            pageHost = this
                            doOnAttach {
                                val fm = activity.supportFragmentManager
                                val existing = fm.findFragmentById(containerId) as? EpubNavigatorFragment
                                if (existing == null) {
                                    val factory = EpubNavigatorFactory(
                                        publication = state.publication,
                                        configuration = EpubNavigatorFactory.Configuration()
                                    )
                                    fm.fragmentFactory = factory.createFragmentFactory(
                                        initialLocator = state.initialLocator,
                                        initialPreferences = viewModel.toReadiumPreferences(settings)
                                    )
                                    val fragment = fm.fragmentFactory.instantiate(
                                        ctx.classLoader,
                                        EpubNavigatorFragment::class.java.name
                                    ) as EpubNavigatorFragment
                                    fm.beginTransaction()
                                        .replace(containerId, fragment)
                                        .commitAllowingStateLoss()
                                    navigatorRef = fragment
                                } else {
                                    navigatorRef = existing
                                }
                            }
                        }
                    }
                )
                PageTurnOverlay(pageTurn)
                wordTap?.let { tap ->
                    WordBubble(
                        tap = tap,
                        meaning = wordMeaning,
                        language = targetLanguage,
                        onSelectLanguage = viewModel::setWordLanguage,
                        onTranslateSentence = { viewModel.wordMeaning.translateSentence(targetLanguage) },
                        onSave = { viewModel.saveTappedWord(tap) },
                        onMore = {
                            wordTap = null
                            zapWord = tap.word
                            selectionSnippet = tap.sentence
                            viewModel.lookupWord(tap.word, tap.sentence)
                            showDictionarySheet = true
                        },
                        onDismiss = { wordTap = null },
                        onSaveQuote = {
                            selectionSnippet = tap.sentence
                            wordTap = null
                            showSavePassageSheet = true
                        }
                    )
                }
                }
                }

                if (settings.edgeBrightnessSwipe) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .width(ZeusSizes.brightnessZoneWidth)
                            .fillMaxHeight()
                            .pointerInput(Unit) {
                                detectVerticalDragGestures { _, dragAmount ->
                                    brightnessLevel = (brightnessLevel - dragAmount / 1200f).coerceIn(0.08f, 1f)
                                    val lp = activity.window.attributes
                                    lp.screenBrightness = brightnessLevel
                                    activity.window.attributes = lp
                                }
                            }
                    )
                }

                if (!translatedModeEnabled) {
                    FocusRibbonOverlay(
                        enabled = focusRibbonEnabled,
                        bandFraction = 0.45f,
                        surfaceBackground = settings.theme.backgroundColor
                    )
                    if (highlights.isNotEmpty()) {
                        MarginMarkBar(onClick = { showHighlightsSheet = true }, modifier = Modifier.align(Alignment.CenterStart))
                    }
                    ForeEdgeProgress(
                        progressFraction = state.currentProgressionPercent / 100f,
                        onSeekFraction = { fraction ->
                            val items = state.tocItems
                            if (items.isNotEmpty()) {
                                val idx = (fraction * (items.size - 1)).toInt().coerceIn(0, items.lastIndex)
                                navigatorRef?.go(items[idx].link, animated = true)
                            }
                        },
                        modifier = Modifier.align(Alignment.CenterEnd)
                    )
                    RibbonBookmark(
                        isBookmarked = ribbonBookmarked,
                        chromeVisible = true,
                        onToggleBookmark = { ribbonBookmarked = !ribbonBookmarked },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(end = ZeusSpacing.huge)
                    )
                } else {
                    TranslatedReadingOverlay(
                        sectionLabel = state.currentChapterTitle.ifBlank { "Current chapter" },
                        passageResult = translatedPassage,
                        isTranslating = isTranslatingPassage,
                        ocrNotice = null,
                        targetLanguage = targetLanguage,
                        displayMode = translatedDisplayMode,
                        enginePreference = translationEnginePreference,
                        glossaryTerms = bookGlossary,
                        settings = settings,
                        onSelectTargetLanguage = viewModel::setTargetLanguage,
                        onSelectDisplayMode = viewModel::setTranslatedDisplayMode,
                        onSelectEnginePreference = viewModel::setTranslationEnginePreference,
                        onRetranslatePassage = viewModel::retranslateCurrentPassage,
                        onAddGlossaryTerm = viewModel::addGlossaryTerm,
                        onRemoveGlossaryTerm = viewModel::removeGlossaryTerm,
                        onExitTranslatedMode = { viewModel.toggleTranslatedReadingMode(false) },
                        packReady = packReady
                    )
                }
            }
        }
        WarmLightOverlay(settings.warmLightStrength)
    }

    if (showTocSheet && ready != null) {
        EpubTocBottomSheet(
            items = ready.tocItems,
            currentTitle = ready.currentChapterTitle,
            onDismiss = { showTocSheet = false },
            onSelect = { item ->
                if (zeusMode) viewModel.jumpToHref(item.href) else navigatorRef?.go(item.link, animated = true)
                showTocSheet = false
            }
        )
    }
    if (showSearchSheet && ready != null) {
        EpubSearchBottomSheet(
            results = searchResults,
            isSearching = isSearching,
            onSearch = viewModel::search,
            onDismiss = { showSearchSheet = false },
            onSelect = { match ->
                if (zeusMode) viewModel.jumpToSearchHit(match.locator, viewModel.lastSearchQuery) else navigatorRef?.go(match.locator, animated = true)
                showSearchSheet = false
            }
        )
    }
    if (showTypographySheet) {
        TypographyBottomSheet(
            settings = settings,
            isPdfMode = false,
            focusRibbon = focusRibbonEnabled,
            onToggleFocusRibbon = { focusRibbonEnabled = it },
            onSettingsChange = viewModel::updateSettings,
            onDismiss = {
                showTypographySheet = false
                zeusMode = !feel.epubPublisherLayout
                textLayout = feel.epubLayout
            },
            isEpub = true
        )
    }
    if (showHighlightsSheet) {
        HighlightsBottomSheet(
            bookTitle = title,
            highlights = highlights,
            defaultSnippet = selectionSnippet,
            onAddHighlight = viewModel::addHighlight,
            onDeleteHighlight = viewModel::deleteHighlight,
            onDismiss = { showHighlightsSheet = false }
        )
    }
    if (showDictionarySheet) {
        DictionaryBottomSheet(
            initialWord = zapWord,
            sentenceContext = selectionSnippet,
            lookupResult = dictionaryResult,
            sentenceTranslation = sentenceTranslation,
            selectedTargetLang = targetLanguage,
            onSelectTargetLang = { viewModel.setTargetLanguage(it); viewModel.translateSentence(selectionSnippet, it) },
            onLookupWord = { viewModel.lookupWord(it, selectionSnippet) },
            onSaveToVocab = { res, lang -> viewModel.saveLookupToVocabulary(res, lang, selectionSnippet) },
            onDismiss = { showDictionarySheet = false }
        )
    }
    listenText?.let { text ->
        ListenSheet(
            title = title,
            sectionLabel = ready?.currentChapterTitle?.ifBlank { "This chapter" } ?: "This chapter",
            text = text,
            onDismiss = { listenText = null }
        )
    }
    if (showSavePassageSheet) {
        val quote = selectionSnippet
        val info = bookInfo
        val quoteLang = if (translatedModeEnabled) targetLanguage.code else "en"
        SavePassageBottomSheet(
            quotePreview = quote.ifBlank { "Long-press to select a passage, or tap any word and press ❝ in its bubble to save that sentence." },
            folders = passageFolders,
            onCreateFolder = viewModel::createPassageFolder,
            onSave = { _, _, _ -> },
            onSaveText = { folderId, note, share, edited ->
                if (edited.isNotBlank()) {
                    viewModel.savePassage(text = edited, originalText = quote, language = quoteLang, folderId = folderId, note = note)
                    if (share) {
                        val q = com.solerunner26.zeusreader.ui.passages.QuoteShare(edited, info?.title ?: title, info?.authors.orEmpty(), quoteLang, info?.coverPath)
                        scope.launch { runCatching { com.solerunner26.zeusreader.ui.passages.shareQuoteCards(context, listOf(q), cardHue) } }
                    }
                }
                showSavePassageSheet = false
            },
            onDismiss = { showSavePassageSheet = false },
            bookTitle = info?.title ?: title,
            author = info?.authors.orEmpty(),
            language = quoteLang,
            canSave = quote.isNotBlank()
        )
    }
}

@Composable
private fun EpubTocBottomSheet(
    items: List<EpubTocItem>,
    currentTitle: String,
    onDismiss: () -> Unit,
    onSelect: (EpubTocItem) -> Unit
) {
    ZeusBottomSheet(onDismissRequest = onDismiss, title = "Contents", subtitle = "${items.size} chapters") {
        if (items.isEmpty()) {
            Text("No table of contents in this EPUB.", style = ZeusTheme.type.body, color = ZeusTheme.colors.muted)
        } else {
            items.forEachIndexed { index, item ->
                MenuRow(
                    title = item.title,
                    modifier = Modifier.padding(start = ZeusSpacing.md * item.depth.coerceAtMost(3)),
                    onClick = { onSelect(item) },
                    leading = { Eyebrow(text = "${index + 1}".padStart(2, '0'), accent = item.title == currentTitle) }
                )
            }
        }
    }
}

@Composable
private fun EpubSearchBottomSheet(
    results: List<EpubSearchResultItem>,
    isSearching: Boolean,
    onSearch: (String) -> Unit,
    onDismiss: () -> Unit,
    onSelect: (EpubSearchResultItem) -> Unit
) {
    var query by remember { mutableStateOf("") }
    ZeusBottomSheet(onDismissRequest = onDismiss, title = "Search in book") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)) {
            ZeusTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = "Search passage…",
                leadingIcon = Icons.Rounded.Search,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { if (query.isNotBlank()) onSearch(query) }),
                modifier = Modifier.weight(1f)
            )
            SecondaryButton(label = "Find", onClick = { onSearch(query) }, enabled = query.isNotBlank())
        }
        if (isSearching) ZeusLinearProgress()
        results.forEach { match ->
            MenuRow(title = match.chapterTitle, subtitle = match.snippet, onClick = { onSelect(match) }, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** A page change this long after our own turn came from a swipe, so it still deserves the sound. */
private const val SWIPE_SOUND_GAP_MS = 700L

/** The tap-a-word bubble wired to the EPUB view model. */
@Composable
private fun WordBubbleFor(
    tap: WordTap?,
    meaning: WordMeaning,
    language: com.solerunner26.zeusreader.ml.StudyTargetLanguage,
    viewModel: EpubReaderViewModel,
    onClose: () -> Unit,
    onMore: (WordTap) -> Unit,
    onQuote: (WordTap) -> Unit
) {
    tap ?: return
    WordBubble(
        tap = tap,
        meaning = meaning,
        language = language,
        onSelectLanguage = viewModel::setWordLanguage,
        onTranslateSentence = { viewModel.wordMeaning.translateSentence(language) },
        onSave = { viewModel.saveTappedWord(tap) },
        onMore = { onMore(tap) },
        onDismiss = onClose,
        onSaveQuote = { onQuote(tap) }
    )
}
