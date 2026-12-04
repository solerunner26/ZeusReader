package com.solerunner26.zeusreader.ui.vocab

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.solerunner26.zeusreader.data.LibraryRepository
import com.solerunner26.zeusreader.data.local.VocabWordEntity
import com.solerunner26.zeusreader.ml.OfflinePackStatus
import com.solerunner26.zeusreader.ml.StudyTargetLanguage
import com.solerunner26.zeusreader.ml.TranslationService
import com.solerunner26.zeusreader.vocab.ReviewGrade
import com.solerunner26.zeusreader.vocab.SpacedRepetitionScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class VocabularyViewModel @Inject constructor(
    private val libraryRepository: LibraryRepository,
    private val translationService: TranslationService,
    private val dictionary: com.solerunner26.zeusreader.dictionary.OfflineDictionaryRepository,
    @param:dagger.hilt.android.qualifiers.ApplicationContext private val appContext: android.content.Context
) : ViewModel() {

    /** English + हिन्दी + ગુજરાતી for every saved word (filled lazily, offline first). */
    private val _details = MutableStateFlow<Map<String, WordDetails>>(emptyMap())
    val details: StateFlow<Map<String, WordDetails>> = _details.asStateFlow()
    private var backfilled = false

    val words: StateFlow<List<VocabWordEntity>> = libraryRepository.observeVocabularyWords()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    private val _packStatus = MutableStateFlow(OfflinePackStatus())
    val packStatus: StateFlow<OfflinePackStatus> = _packStatus.asStateFlow()

    private val _downloadingLang = MutableStateFlow<StudyTargetLanguage?>(null)
    val downloadingLang: StateFlow<StudyTargetLanguage?> = _downloadingLang.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    init {
        refreshPackStatus()
        viewModelScope.launch {
            words.collect { list ->
                if (list.isNotEmpty() && !backfilled) {
                    backfilled = true
                    backfillMeanings(list)
                }
                list.filter { it.id !in _details.value }.forEach { loadDetails(it) }
            }
        }
    }

    /** Words saved before the big dictionary arrived often had no meaning: fill them in once. */
    private suspend fun backfillMeanings(list: List<VocabWordEntity>) {
        list.filter { it.englishMeaning.isBlank() || it.translatedMeaning.isBlank() }.forEach { w ->
            val r = runCatching { dictionary.lookup(w.word) }.getOrNull() ?: return@forEach
            val en = r.englishSenses.firstOrNull()?.definition.orEmpty()
            val tr = (if (w.targetLang == "gu") r.gujaratiGlosses else r.hindiGlosses).firstOrNull()?.gloss.orEmpty()
            if ((w.englishMeaning.isBlank() && en.isNotBlank()) || (w.translatedMeaning.isBlank() && tr.isNotBlank())) {
                libraryRepository.saveVocabularyWord(
                    w.copy(
                        englishMeaning = w.englishMeaning.ifBlank { en },
                        translatedMeaning = w.translatedMeaning.ifBlank { tr },
                        updatedAtEpochMs = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    private fun loadDetails(w: VocabWordEntity) {
        viewModelScope.launch {
            val r = runCatching { dictionary.lookup(w.word) }.getOrNull() ?: return@launch
            val d = WordDetails(
                english = r.englishSenses.take(3).map { (if (it.pos.isNotBlank()) "(${it.pos}) " else "") + it.definition },
                hindi = r.hindiGlosses.map { it.gloss }.distinct().take(3).joinToString(" · ").ifBlank { if (w.targetLang == "hi") w.translatedMeaning else "" },
                gujarati = r.gujaratiGlosses.map { it.gloss }.distinct().take(3).joinToString(" · ").ifBlank { if (w.targetLang == "gu") w.translatedMeaning else "" },
                synonyms = r.synonyms.take(5),
                example = r.englishSenses.firstOrNull { it.example.isNotBlank() }?.example.orEmpty()
            )
            _details.value = _details.value + (w.id to d)
        }
    }

    /** Ten interesting words so a new reader can play right away. */
    fun addStarterWords() {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            STARTER_WORDS.forEach { word ->
                val r = runCatching { dictionary.lookup(word) }.getOrNull()
                libraryRepository.saveVocabularyWord(
                    VocabWordEntity(
                        id = "starter-$word",
                        word = word,
                        lemma = word,
                        targetLang = "hi",
                        englishMeaning = r?.englishSenses?.firstOrNull()?.definition.orEmpty(),
                        translatedMeaning = r?.hindiGlosses?.firstOrNull()?.gloss.orEmpty(),
                        bookTitle = "Starter words",
                        sentenceContext = r?.englishSenses?.firstOrNull { it.example.isNotBlank() }?.example.orEmpty(),
                        nextReviewEpochMs = now,
                        createdAtEpochMs = now,
                        updatedAtEpochMs = now
                    )
                )
            }
        }
    }

    /** Games pay a few Sparks to Bolt (capped per day so it can't be farmed). */
    fun rewardGame(correct: Int): Int =
        com.solerunner26.zeusreader.mascot.MascotStore(appContext).addGameSparks(correct * 2)

    fun refreshPackStatus() {
        viewModelScope.launch {
            _packStatus.value = translationService.getOfflinePackStatus()
        }
    }

    private val _elapsedSeconds = MutableStateFlow(0)
    /** Seconds since the current pack download started (ML Kit gives no percentage). */
    val elapsedSeconds: StateFlow<Int> = _elapsedSeconds.asStateFlow()

    /** Downloads a pack, then proves it works with a real test translation. */
    fun downloadPack(target: StudyTargetLanguage) {
        if (_downloadingLang.value != null) return
        viewModelScope.launch {
            _downloadingLang.value = target
            _statusMessage.value = null
            _elapsedSeconds.value = 0
            val ticker = launch {
                while (true) {
                    kotlinx.coroutines.delay(1_000)
                    _elapsedSeconds.value += 1
                }
            }
            try {
                val result = translationService.downloadLanguagePack(target)
                _statusMessage.value = if (result.isSuccess) {
                    val test = translationService.translateFromEnglish(TEST_SENTENCE, target).getOrNull()
                    if (!test.isNullOrBlank()) "✓ ${target.displayName} works offline: “$TEST_SENTENCE” → “$test”"
                    else "Pack downloaded, but the test translation failed: ${translationService.lastFailureReason() ?: "try again"}"
                } else {
                    "✗ ${translationService.lastFailureReason() ?: result.exceptionOrNull()?.message ?: "Download failed. Check the internet and try again."}"
                }
                refreshPackStatus()
            } finally {
                ticker.cancel()
                _downloadingLang.value = null
            }
        }
    }

    /** Runs a test translation for a pack that says it is ready. */
    fun testPack(target: StudyTargetLanguage) {
        viewModelScope.launch {
            _statusMessage.value = "Testing ${target.displayName}…"
            val out = translationService.translateFromEnglish(TEST_SENTENCE, target).getOrNull()
            _statusMessage.value = if (!out.isNullOrBlank()) "✓ “$TEST_SENTENCE” → “$out”" else "✗ ${translationService.lastFailureReason() ?: "Test failed"}"
        }
    }

    private companion object {
        const val TEST_SENTENCE = "Reading opens new worlds."
        val STARTER_WORDS = listOf("serendipity", "eloquent", "resilient", "ephemeral", "meticulous", "candid", "diligent", "nostalgia", "benevolent", "ambiguous")
    }

    fun reviewWord(word: VocabWordEntity, grade: ReviewGrade) {
        viewModelScope.launch {
            val updated = SpacedRepetitionScheduler.scheduleNext(word, grade)
            libraryRepository.saveVocabularyWord(updated)
        }
    }

    fun deleteWord(wordId: String) {
        viewModelScope.launch {
            libraryRepository.deleteVocabularyWord(wordId)
        }
    }
}

/** Everything the Words screens show about one word. */
data class WordDetails(
    val english: List<String> = emptyList(),
    val hindi: String = "",
    val gujarati: String = "",
    val synonyms: List<String> = emptyList(),
    val example: String = ""
)
