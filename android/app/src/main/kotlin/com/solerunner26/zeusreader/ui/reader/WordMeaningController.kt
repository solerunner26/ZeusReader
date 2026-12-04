package com.solerunner26.zeusreader.ui.reader

import com.solerunner26.zeusreader.dictionary.DictionaryLookupResult
import com.solerunner26.zeusreader.dictionary.OfflineDictionaryRepository
import com.solerunner26.zeusreader.ml.StudyTargetLanguage
import com.solerunner26.zeusreader.ml.TranslationService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Drives the tap-a-word bubble: instant offline meaning first, then the Hindi/Gujarati gloss (offline
 * dictionary, or the on-device model when its pack is on the phone) and, on request, the sentence.
 */
class WordMeaningController(
    private val scope: CoroutineScope,
    private val dictionary: OfflineDictionaryRepository,
    private val translation: TranslationService
) {
    private val _state = MutableStateFlow(WordMeaning(loading = false))
    val state: StateFlow<WordMeaning> = _state.asStateFlow()

    private var job: Job? = null
    private var sentenceJob: Job? = null
    private var word: String = ""
    private var sentence: String = ""

    fun show(word: String, sentence: String, language: StudyTargetLanguage) {
        this.word = word
        this.sentence = sentence
        job?.cancel()
        sentenceJob?.cancel()
        _state.value = WordMeaning(loading = true)
        job = scope.launch {
            val lookup = runCatching { dictionary.lookup(word, allowMlKitFallback = false) }.getOrNull()
            _state.update { it.copy(lookup = lookup, gloss = lookup?.let { r -> offlineGloss(r, language) }, loading = false) }
            if (_state.value.gloss.isNullOrBlank()) fillModelGloss(lookup, language)
        }
    }

    fun setLanguage(language: StudyTargetLanguage) {
        val lookup = _state.value.lookup
        _state.update { it.copy(gloss = lookup?.let { r -> offlineGloss(r, language) }) }
        job?.cancel()
        job = scope.launch { if (_state.value.gloss.isNullOrBlank()) fillModelGloss(lookup, language) }
        if (_state.value.sentenceTranslation != null) translateSentence(language)
    }

    fun translateSentence(language: StudyTargetLanguage) {
        if (sentence.isBlank()) return
        sentenceJob?.cancel()
        _state.update { it.copy(sentenceLoading = true, sentenceTranslation = null) }
        sentenceJob = scope.launch {
            val out = translation.translateFromEnglish(sentence, language)
            _state.update {
                it.copy(
                    sentenceLoading = false,
                    sentenceTranslation = out.getOrNull()?.takeIf { t -> t.isNotBlank() }
                        ?: ("⚠ " + (translation.lastFailureReason() ?: "Couldn't translate right now. Connect to the internet once so the ${language.displayName} pack can download."))
                )
            }
        }
    }

    fun markSaved() = _state.update { it.copy(saved = true) }

    private suspend fun fillModelGloss(lookup: DictionaryLookupResult?, language: StudyTargetLanguage) {
        // The on-device model downloads its pack once (Wi-Fi) and then works offline forever.
        val source = lookup?.matchedLemma?.takeIf { it.isNotBlank() } ?: word
        val gloss = translation.translateFromEnglish(source, language).getOrNull()
            ?.takeIf { it.isNotBlank() && !it.equals(source, ignoreCase = true) }
        if (gloss != null) _state.update { it.copy(gloss = gloss) }
    }

    companion object {
        fun offlineGloss(result: DictionaryLookupResult, language: StudyTargetLanguage): String? {
            val glosses = if (language == StudyTargetLanguage.HINDI) result.hindiGlosses else result.gujaratiGlosses
            return glosses.map { it.gloss.trim() }.filter { it.isNotBlank() }.distinct().take(3).joinToString(" · ").ifBlank { null }
        }
    }
}
