package com.solerunner26.zeusreader.ml

import android.content.Context
import android.graphics.Bitmap
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

enum class StudyTargetLanguage(val code: String, val displayName: String, val mlKitCode: String) {
    HINDI("hi", "Hindi (हिन्दी)", TranslateLanguage.HINDI),
    GUJARATI("gu", "Gujarati (ગુજરાતી)", TranslateLanguage.GUJARATI);

    companion object {
        fun fromCode(code: String): StudyTargetLanguage =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: HINDI
    }
}

data class OfflinePackStatus(
    val englishDictionaryReady: Boolean = true,
    val hindiPackDownloaded: Boolean = false,
    val gujaratiPackDownloaded: Boolean = false
) {
    val isPreparedPhone: Boolean
        get() = englishDictionaryReady && hindiPackDownloaded && gujaratiPackDownloaded
}

interface TranslationService {
    suspend fun getOfflinePackStatus(): OfflinePackStatus
    suspend fun downloadLanguagePack(target: StudyTargetLanguage): Result<Unit>
    suspend fun translateFromEnglish(text: String, target: StudyTargetLanguage): Result<String>
    suspend fun recognizeLatinText(bitmap: Bitmap): Result<String>
    suspend fun detectLanguageCode(text: String): String?

    /** True when the on-device model for [target] is already on the phone (no download needed). */
    suspend fun isLanguageReady(target: StudyTargetLanguage): Boolean = true

    /** Translates many sentences with one warm translator; failed items are null. */
    suspend fun translateManyFromEnglish(texts: List<String>, target: StudyTargetLanguage): List<String?> =
        texts.map { translateFromEnglish(it, target).getOrNull() }

    /** Plain-language reason for the last failure (shown to the reader), or null. */
    fun lastFailureReason(): String? = null
}

@Singleton
class MlKitTranslationService @Inject constructor(
    @param:ApplicationContext private val context: Context
) : TranslationService {

    private val modelManager: RemoteModelManager by lazy { RemoteModelManager.getInstance() }

    override suspend fun getOfflinePackStatus(): OfflinePackStatus = withContext(Dispatchers.IO) {
        val hiModel = TranslateRemoteModel.Builder(TranslateLanguage.HINDI).build()
        val guModel = TranslateRemoteModel.Builder(TranslateLanguage.GUJARATI).build()
        val hiReady = runCatching { isModelDownloaded(hiModel) }.getOrDefault(false)
        val guReady = runCatching { isModelDownloaded(guModel) }.getOrDefault(false)
        OfflinePackStatus(
            englishDictionaryReady = true,
            hindiPackDownloaded = hiReady,
            gujaratiPackDownloaded = guReady
        )
    }

    /**
     * One warm translator per language, reused for every sentence (creating a client and checking the
     * model for each sentence made a chapter take minutes). Models are fetched once, guarded by a mutex.
     */
    private val translators = java.util.concurrent.ConcurrentHashMap<StudyTargetLanguage, Translator>()
    private val readyLanguages = java.util.concurrent.ConcurrentHashMap.newKeySet<StudyTargetLanguage>()
    private val downloadLocks = StudyTargetLanguage.entries.associateWith { Mutex() }

    private fun translatorFor(target: StudyTargetLanguage): Translator =
        translators.getOrPut(target) {
            Translation.getClient(
                TranslatorOptions.Builder()
                    .setSourceLanguage(TranslateLanguage.ENGLISH)
                    .setTargetLanguage(target.mlKitCode)
                    .build()
            )
        }

    @Volatile
    private var lastFailure: String? = null

    override fun lastFailureReason(): String? = lastFailure

    private fun describe(t: Throwable, target: StudyTargetLanguage): String = when {
        t is kotlinx.coroutines.TimeoutCancellationException -> "The ${target.displayName} pack is taking too long to download. Check the internet and try again."
        t.message?.contains("initialized", ignoreCase = true) == true -> "Translation engine didn't start. Close and reopen the book."
        t.message?.contains("network", ignoreCase = true) == true || t is java.io.IOException ->
            "No internet to download the ${target.displayName} pack (one time, about 30 MB)."
        else -> "Translation failed: ${t.message ?: t.javaClass.simpleName}"
    }

    private suspend fun ensureModel(target: StudyTargetLanguage) {
        if (target in readyLanguages) return
        downloadLocks.getValue(target).withLock {
            if (target in readyLanguages) return
            val model = TranslateRemoteModel.Builder(target.mlKitCode).build()
            if (!runCatching { withTimeout(STATUS_TIMEOUT_MS) { isModelDownloaded(model) } }.getOrDefault(false)) {
                withTimeout(MODEL_DOWNLOAD_TIMEOUT_MS) {
                    suspendCancellableCoroutine<Unit> { cont ->
                        translatorFor(target).downloadModelIfNeeded(DownloadConditions.Builder().requireWifi().build())
                            .addOnSuccessListener { if (cont.isActive) cont.resume(Unit) }
                            .addOnFailureListener { exc -> if (cont.isActive) cont.resumeWithException(exc) }
                    }
                }
            }
            readyLanguages.add(target)
        }
    }

    override suspend fun isLanguageReady(target: StudyTargetLanguage): Boolean {
        if (target in readyLanguages) return true
        val ready = withContext(Dispatchers.IO) {
            runCatching { withTimeout(STATUS_TIMEOUT_MS) { isModelDownloaded(TranslateRemoteModel.Builder(target.mlKitCode).build()) } }.getOrDefault(false)
        }
        if (ready) readyLanguages.add(target)
        return ready
    }

    override suspend fun downloadLanguagePack(target: StudyTargetLanguage): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching { ensureModel(target) }
                .onSuccess { lastFailure = null }
                .onFailure { lastFailure = describe(it, target) }
        }

    override suspend fun translateFromEnglish(
        text: String,
        target: StudyTargetLanguage
    ): Result<String> = withContext(Dispatchers.IO) {
        if (text.isBlank()) return@withContext Result.success("")
        runCatching {
            ensureModel(target)
            translateWarm(text, target)
        }.onSuccess { lastFailure = null }.onFailure { lastFailure = describe(it, target) }
    }

    override suspend fun translateManyFromEnglish(texts: List<String>, target: StudyTargetLanguage): List<String?> =
        withContext(Dispatchers.IO) {
            val ready = runCatching { ensureModel(target) }
            ready.exceptionOrNull()?.let {
                lastFailure = describe(it, target)
                return@withContext texts.map { null }
            }
            translateWithBreaker(texts, SENTENCE_TIMEOUT_MS, MAX_CONSECUTIVE_FAILURES,
                onError = { lastFailure = describe(it, target) },
                onSuccess = { lastFailure = null }
            ) { t -> translateRaw(t, target) }
        }

    private suspend fun translateWarm(text: String, target: StudyTargetLanguage): String =
        withTimeout(SENTENCE_TIMEOUT_MS) { translateRaw(text, target) }

    private suspend fun translateRaw(text: String, target: StudyTargetLanguage): String =
        suspendCancellableCoroutine { cont ->
            translatorFor(target).translate(text)
                .addOnSuccessListener { out -> if (cont.isActive) cont.resume(out) }
                .addOnFailureListener { exc -> if (cont.isActive) cont.resumeWithException(exc) }
        }

    override suspend fun recognizeLatinText(bitmap: Bitmap): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                try {
                    val image = InputImage.fromBitmap(bitmap, 0)
                    suspendCancellableCoroutine { cont ->
                        recognizer.process(image)
                            .addOnSuccessListener { visionText ->
                                if (cont.isActive) cont.resume(visionText.text)
                            }
                            .addOnFailureListener { exc ->
                                if (cont.isActive) cont.resumeWithException(exc)
                            }
                    }
                } finally {
                    recognizer.close()
                }
            }
        }

    override suspend fun detectLanguageCode(text: String): String? = withContext(Dispatchers.IO) {
        if (text.isBlank()) return@withContext null
        runCatching {
            val identifier = LanguageIdentification.getClient()
            try {
                suspendCancellableCoroutine<String?> { cont ->
                    identifier.identifyLanguage(text)
                        .addOnSuccessListener { code ->
                            if (cont.isActive) cont.resume(code.takeIf { it != "und" })
                        }
                        .addOnFailureListener {
                            if (cont.isActive) cont.resume(null)
                        }
                }
            } finally {
                identifier.close()
            }
        }.getOrNull()
    }

    private suspend fun isModelDownloaded(model: TranslateRemoteModel): Boolean =
        suspendCancellableCoroutine { cont ->
            modelManager.isModelDownloaded(model)
                .addOnSuccessListener { downloaded ->
                    if (cont.isActive) cont.resume(downloaded)
                }
                .addOnFailureListener {
                    if (cont.isActive) cont.resume(false)
                }
        }

    companion object {
        /**
         * Translates [texts] one by one with a per-sentence [timeoutMs]; after [maxConsecutiveFailures] failures
         * in a row the rest are skipped (null) so the reader never waits on a broken engine.
         */
        suspend fun translateWithBreaker(
            texts: List<String>,
            timeoutMs: Long,
            maxConsecutiveFailures: Int,
            onError: (Throwable) -> Unit = {},
            onSuccess: () -> Unit = {},
            translate: suspend (String) -> String
        ): List<String?> {
            var consecutive = 0
            return texts.map { t ->
                when {
                    t.isBlank() -> ""
                    consecutive >= maxConsecutiveFailures -> null
                    else -> runCatching { withTimeout(timeoutMs) { translate(t) } }
                        .onSuccess { consecutive = 0; onSuccess() }
                        .onFailure { consecutive++; onError(it) }
                        .getOrNull()
                }
            }
        }

        const val MODEL_DOWNLOAD_TIMEOUT_MS = 180_000L
        const val STATUS_TIMEOUT_MS = 10_000L
        const val SENTENCE_TIMEOUT_MS = 15_000L
        const val MAX_CONSECUTIVE_FAILURES = 3
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class MlModule {
    @Binds
    @Singleton
    abstract fun bindTranslationService(impl: MlKitTranslationService): TranslationService
}
