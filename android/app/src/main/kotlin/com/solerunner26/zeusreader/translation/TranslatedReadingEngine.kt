package com.solerunner26.zeusreader.translation

import com.solerunner26.zeusreader.data.local.LibraryDao
import com.solerunner26.zeusreader.data.local.TranslationCacheEntity
import com.solerunner26.zeusreader.ml.StudyTargetLanguage
import com.solerunner26.zeusreader.ml.TranslationService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

enum class TranslatedDisplayMode(val label: String) {
    INTERLINEAR("Interlinear"),
    TRANSLATION_ONLY("Translation only"),
    SIDE_BY_SIDE("Side-by-side")
}

enum class TranslationEnginePreference(val label: String, val engineIdVersion: String) {
    // v2: older caches could hold English text saved after a failed translation; ignore them.
    ON_DEVICE_MLKIT("On-device (ML Kit)", "mlkit_v2"),
    PREFER_PRIVATE_SERVER("Prefer private server", "server_ai_v1")
}

data class AlignedSentencePair(
    val sentenceIndex: Int,
    val sourceEnglish: String,
    val translatedText: String,
    val keptUntranslated: Boolean = false
)

data class TranslatedPassageResult(
    val passageHash: String,
    val glossaryRevision: Int,
    val engineIdVersion: String,
    val fromCache: Boolean,
    val pairs: List<AlignedSentencePair>,
    /** Sentences that could not be translated this time (model missing, offline…); never cached. */
    val failedCount: Int = 0,
    /** All sentences in the passage; [pairs] can hold fewer while translation is still streaming in. */
    val totalSentences: Int = pairs.size,
    /** Why sentences failed, in plain words (from the translation service). */
    val failureReason: String? = null
) {
    val complete: Boolean get() = pairs.size >= totalSentences
}

interface ServerTranslationDelegate {
    suspend fun translateBatch(sentences: List<String>, target: StudyTargetLanguage): Result<List<String>>
}

@Singleton
class TranslatedReadingEngine @Inject constructor(
    private val libraryDao: LibraryDao,
    private val mlKitTranslationService: TranslationService
) {

    @Volatile
    var serverDelegate: ServerTranslationDelegate? = null

    /**
     * Translates [passageText] sentence-by-sentence, honoring the exact cache key from GEMINI.md §3.2:
     * `(fileVersionSha256, chapterOrSectionId, sourcePassageHash, sentenceIndex, targetLang, engineIdVersion, glossaryRevision)`.
     * Never auto-swaps visible text unless [forceRetranslate] is explicitly requested.
     */
    suspend fun translatePassage(
        editionId: String,
        fileVersionSha256: String,
        chapterOrSectionId: String,
        passageText: String,
        targetLang: StudyTargetLanguage,
        enginePreference: TranslationEnginePreference,
        forceRetranslate: Boolean = false,
        startFraction: Float = 0f,
        onProgress: (suspend (TranslatedPassageResult) -> Unit)? = null
    ): TranslatedPassageResult {
        val passageHash = SentenceSegmenter.sha256(passageText.trim())
        val glossaryEntries = libraryDao.getBookGlossary(editionId)
        val glossaryRevision = glossaryEntries.maxOfOrNull { it.glossaryRevision } ?: 0
        val glossaryTerms = glossaryEntries.map { it.term }.filter { it.isNotBlank() }

        val effectiveEngineId = resolveEffectiveEngineId(enginePreference)

        if (!forceRetranslate) {
            val cached = libraryDao.getCachedPassageTranslations(
                fileSha256 = fileVersionSha256,
                sectionId = chapterOrSectionId,
                passageHash = passageHash,
                targetLang = targetLang.code,
                engineVersion = effectiveEngineId,
                glossaryRevision = glossaryRevision
            )
            if (cached.isNotEmpty()) {
                return TranslatedPassageResult(
                    passageHash = passageHash,
                    glossaryRevision = glossaryRevision,
                    engineIdVersion = effectiveEngineId,
                    fromCache = true,
                    pairs = cached.map {
                        AlignedSentencePair(
                            sentenceIndex = it.sentenceIndex,
                            sourceEnglish = it.sourceSentence,
                            translatedText = it.translatedSentence,
                            keptUntranslated = it.sourceSentence == it.translatedSentence
                        )
                    }
                )
            }
        }

        val sentences = SentenceSegmenter.segmentSentences(passageText)
        val now = System.currentTimeMillis()
        val translatableIdx = sentences.indices.filterNot { SentenceSegmenter.looksNonTranslatable(sentences[it]) }
        // Reading position first, then the rest — and stream each small batch so text appears at once.
        val startAt = (startFraction.coerceIn(0f, 1f) * sentences.size).toInt()
        val ordered = translatableIdx.filter { it >= startAt } + translatableIdx.filter { it < startAt }
        val translatedByIdx = HashMap<Int, String?>()
        val enginesUsed = mutableSetOf<String>()
        val done = sentences.indices.filter { it !in translatableIdx }.toMutableSet()
        for (batch in ordered.chunked(STREAM_BATCH)) {
            val (out, usedServer) = translateSentences(batch.map { sentences[it] }, glossaryTerms, targetLang, enginePreference)
            enginesUsed += if (usedServer) {
                TranslationEnginePreference.PREFER_PRIVATE_SERVER.engineIdVersion
            } else {
                TranslationEnginePreference.ON_DEVICE_MLKIT.engineIdVersion
            }
            batch.forEachIndexed { k, idx -> translatedByIdx[idx] = out.getOrNull(k) }
            done += batch
            if (onProgress != null && done.size < sentences.size) {
                onProgress(
                    TranslatedPassageResult(
                        passageHash = passageHash,
                        glossaryRevision = glossaryRevision,
                        engineIdVersion = effectiveEngineId,
                        fromCache = false,
                        pairs = done.sorted().map { idx ->
                            val tr = if (idx in translatedByIdx) translatedByIdx[idx] ?: sentences[idx] else sentences[idx]
                            AlignedSentencePair(idx, sentences[idx], tr, tr == sentences[idx])
                        },
                        failedCount = translatedByIdx.count { it.value == null },
                        totalSentences = sentences.size,
                        failureReason = mlKitTranslationService.lastFailureReason()
                    )
                )
            }
        }

        var failed = 0
        val pairs = sentences.mapIndexed { idx, sentence ->
            val translated = if (idx in translatedByIdx) translatedByIdx[idx] ?: sentence.also { failed++ } else sentence
            AlignedSentencePair(
                sentenceIndex = idx,
                sourceEnglish = sentence,
                translatedText = translated,
                keptUntranslated = translated == sentence
            )
        }
        // Cache under the engine that actually produced the text. Previously a
        // server failure that fell back to ML Kit was still cached as
        // "server_ai_v1", poisoning the server cache with on-device output.
        // Mixed-engine passages are not cached at all.
        val actualEngineId = enginesUsed.singleOrNull()
        // Only a fully translated passage is cached: a partial cache would keep failed sentences in English forever.
        if (failed == 0 && pairs.isNotEmpty() && actualEngineId != null) {
            libraryDao.upsertTranslationCacheEntries(
                pairs.map {
                    TranslationCacheEntity(
                        fileVersionSha256 = fileVersionSha256,
                        chapterOrSectionId = chapterOrSectionId,
                        sourcePassageHash = passageHash,
                        sentenceIndex = it.sentenceIndex,
                        targetLang = targetLang.code,
                        engineIdVersion = actualEngineId,
                        glossaryRevision = glossaryRevision,
                        sourceSentence = it.sourceEnglish,
                        translatedSentence = it.translatedText,
                        createdAtEpochMs = now
                    )
                }
            )
        }

        return TranslatedPassageResult(
            passageHash = passageHash,
            glossaryRevision = glossaryRevision,
            engineIdVersion = effectiveEngineId,
            fromCache = false,
            pairs = pairs,
            failedCount = failed,
            totalSentences = sentences.size,
            failureReason = if (failed > 0) mlKitTranslationService.lastFailureReason() else null
        )
    }

    /** Pre-translates upcoming 2–3 pages asynchronously so page turns feel instantaneous. */
    fun pretranslateUpcomingPages(
        scope: CoroutineScope,
        editionId: String,
        fileVersionSha256: String,
        upcomingSections: List<Pair<String, String>>,
        targetLang: StudyTargetLanguage,
        enginePreference: TranslationEnginePreference
    ) {
        scope.launch(Dispatchers.IO) {
            upcomingSections.take(3).forEach { (sectionId, text) ->
                if (text.isNotBlank()) {
                    runCatching {
                        translatePassage(
                            editionId = editionId,
                            fileVersionSha256 = fileVersionSha256,
                            chapterOrSectionId = sectionId,
                            passageText = text,
                            targetLang = targetLang,
                            enginePreference = enginePreference,
                            forceRetranslate = false
                        )
                    }
                }
            }
        }
    }

    private suspend fun resolveEffectiveEngineId(pref: TranslationEnginePreference): String {
        return when (pref) {
            TranslationEnginePreference.ON_DEVICE_MLKIT -> pref.engineIdVersion
            TranslationEnginePreference.PREFER_PRIVATE_SERVER -> {
                if (serverDelegate != null) pref.engineIdVersion else TranslationEnginePreference.ON_DEVICE_MLKIT.engineIdVersion
            }
        }
    }

    /**
     * Translates [sentences] in one batch (server first when preferred, then the
     * warm on-device model). Returns the translations (null = failed) plus
     * whether the server engine produced them, so callers can cache honestly.
     */
    private suspend fun translateSentences(
        sentences: List<String>,
        glossaryTerms: List<String>,
        targetLang: StudyTargetLanguage,
        enginePreference: TranslationEnginePreference
    ): Pair<List<String?>, Boolean> {
        if (sentences.isEmpty()) return emptyList<String?>() to false
        val masked = sentences.map { protectGlossaryTerms(it, glossaryTerms) }
        val maskedText = masked.map { it.first }
        val server = if (enginePreference == TranslationEnginePreference.PREFER_PRIVATE_SERVER) {
            serverDelegate?.translateBatch(maskedText, targetLang)?.getOrNull()?.takeIf { it.size == maskedText.size }
        } else {
            null
        }
        val usedServer = server != null
        val raw: List<String?> = server ?: mlKitTranslationService.translateManyFromEnglish(maskedText, targetLang)
        val restored = raw.mapIndexed { i, out ->
            out?.takeIf { it.isNotBlank() }?.let { restoreGlossaryTerms(it, masked[i].second) }
        }
        // If masking tokens survive restoration, the output is not trustworthy.
        return restored.map { out -> out?.takeUnless { Regex("ZXG\\d+").containsMatchIn(it) } } to usedServer
    }

    companion object {
        /** Sentences per streamed batch. */
        const val STREAM_BATCH = 8

        fun protectGlossaryTerms(
            sentence: String,
            glossaryTerms: List<String>
        ): Pair<String, List<Pair<String, String>>> {
            if (glossaryTerms.isEmpty()) return sentence to emptyList()
            var masked = sentence
            val tokens = mutableListOf<Pair<String, String>>()
            glossaryTerms
                .sortedByDescending { it.length }
                .forEachIndexed { idx, term ->
                    val token = "ZXG$idx"
                    val rx = Regex("\\b${Regex.escape(term)}\\b", RegexOption.IGNORE_CASE)
                    if (rx.containsMatchIn(masked)) {
                        masked = rx.replace(masked, token)
                        tokens.add(token to term)
                    }
                }
            return masked to tokens
        }

        fun restoreGlossaryTerms(
            translated: String,
            tokens: List<Pair<String, String>>
        ): String {
            var restored = translated
            for ((token, original) in tokens) {
                restored = restored.replace(token, original, ignoreCase = true)
            }
            return restored
        }
    }
}
