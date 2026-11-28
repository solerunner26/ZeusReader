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
    private val translationService: TranslationService
) : ViewModel() {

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
    }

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
