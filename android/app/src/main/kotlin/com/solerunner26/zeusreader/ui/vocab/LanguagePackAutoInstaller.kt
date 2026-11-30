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
 * Gets the dictionary and the हिन्दी / ગુજરાતી packs onto the phone without the reader having to remember:
 * on every app start it unpacks the offline dictionary and quietly downloads any missing language pack.
 * Runs once per process, in the background; failures are retried on the next start.
 */
object LanguagePackAutoInstaller {
    private val started = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun ensure(translation: TranslationService, dictionary: OfflineDictionaryRepository) {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            runCatching { dictionary.lookup("book", allowMlKitFallback = false) }
            for (lang in StudyTargetLanguage.entries) {
                if (!runCatching { translation.isLanguageReady(lang) }.getOrDefault(false)) {
                    translation.downloadLanguagePack(lang)
                }
            }
        }
    }
}
