package com.solerunner26.zeusreader.ui.vocab

import com.solerunner26.zeusreader.dictionary.OfflineDictionaryRepository
import com.solerunner26.zeusreader.ml.StudyTargetLanguage
import com.solerunner26.zeusreader.ml.TranslationService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Prepares offline language support without surprising the reader with large
 * downloads: the bundled dictionary is unpacked in the background, while ML Kit
 * language packs (~tens of MB each) download only after the user explicitly
 * opts in in Settings. Pack downloads themselves require Wi-Fi.
 */
object LanguagePackAutoInstaller {
    private val dictionaryStarted = AtomicBoolean(false)
    private val downloadsStarted = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Backwards-compatible entry point; downloads require explicit opt-in. */
    fun ensure(
        translation: TranslationService,
        dictionary: OfflineDictionaryRepository,
        allowDownloads: Boolean = false
    ) {
        ensureDictionary(dictionary)
        if (allowDownloads) ensureDownloads(translation)
    }

    fun ensureDictionary(dictionary: OfflineDictionaryRepository) {
        if (!dictionaryStarted.compareAndSet(false, true)) return
        scope.launch {
            runCatching { dictionary.lookup("book", allowMlKitFallback = false) }
        }
    }

    fun ensureDownloads(translation: TranslationService) {
        if (!downloadsStarted.compareAndSet(false, true)) return
        scope.launch {
            for (lang in StudyTargetLanguage.entries) {
                if (!runCatching { translation.isLanguageReady(lang) }.getOrDefault(false)) {
                    translation.downloadLanguagePack(lang)
                }
            }
        }
    }
}
