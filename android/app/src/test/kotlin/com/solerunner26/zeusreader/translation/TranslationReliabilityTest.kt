package com.solerunner26.zeusreader.translation

import android.graphics.Bitmap
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.solerunner26.zeusreader.data.local.ZeusReaderDatabase
import com.solerunner26.zeusreader.ml.MlKitTranslationService
import com.solerunner26.zeusreader.ml.OfflinePackStatus
import com.solerunner26.zeusreader.ml.StudyTargetLanguage
import com.solerunner26.zeusreader.ml.TranslationService
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Translation must never spin forever: hanging engines time out, broken ones stop early, text streams in. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class TranslationReliabilityTest {
    private lateinit var db: ZeusReaderDatabase

    @Before
    fun setup() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), ZeusReaderDatabase::class.java).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun hangingEngineTimesOutAndStopsAfterThreeSentences() = runTest {
        var calls = 0
        val out = MlKitTranslationService.translateWithBreaker(List(50) { "Sentence $it." }, timeoutMs = 15_000, maxConsecutiveFailures = 3) {
            calls++
            awaitCancellation()
        }
        assertEquals(50, out.size)
        assertTrue(out.all { it == null })
        assertEquals(3, calls)
        assertTrue("gave up within a minute of (virtual) time, took ${currentTime}ms", currentTime <= 60_000)
    }

    @Test
    fun oneBadSentenceDoesNotStopTheRest() = runTest {
        val out = MlKitTranslationService.translateWithBreaker(listOf("a", "b", "c", "d"), 1_000, 3) { t ->
            if (t == "b") error("bad") else "HI[$t]"
        }
        assertEquals(listOf("HI[a]", null, "HI[c]", "HI[d]"), out)
    }

    private class FakeService(val translate: suspend (String) -> String?) : TranslationService {
        override suspend fun getOfflinePackStatus() = OfflinePackStatus()
        override suspend fun downloadLanguagePack(target: StudyTargetLanguage) = Result.success(Unit)
        override suspend fun translateFromEnglish(text: String, target: StudyTargetLanguage): Result<String> =
            translate(text)?.let { Result.success(it) } ?: Result.failure(IllegalStateException("offline"))
        override suspend fun recognizeLatinText(bitmap: Bitmap) = Result.success("")
        override suspend fun detectLanguageCode(text: String): String? = "en"
        override suspend fun translateManyFromEnglish(texts: List<String>, target: StudyTargetLanguage) = texts.map { translate(it) }
        override fun lastFailureReason(): String = "No internet to download the Hindi pack."
    }

    @Test
    fun textStreamsInBatchesStartingAtTheReadingPosition() = runTest {
        val engine = TranslatedReadingEngine(db.libraryDao(), FakeService { "HI[$it]" })
        val text = (1..40).joinToString(" ") { "Line number $it is here." }
        val updates = mutableListOf<TranslatedPassageResult>()
        val result = engine.translatePassage("e", "sha", "c1", text, StudyTargetLanguage.HINDI, TranslationEnginePreference.ON_DEVICE_MLKIT,
            startFraction = 0.5f, onProgress = { updates += it })
        assertTrue("expected several streamed updates, got ${updates.size}", updates.size >= 3)
        val first = updates.first()
        assertEquals(40, first.totalSentences)
        assertTrue("first batch should start at the reading position", first.pairs.first().sentenceIndex >= 20)
        assertTrue(result.complete)
        assertEquals(0, result.failedCount)
        assertTrue(result.pairs.all { it.translatedText.startsWith("HI[") })
    }

    @Test
    fun failureCarriesAPlainReason() = runTest {
        val engine = TranslatedReadingEngine(db.libraryDao(), FakeService { null })
        val result = engine.translatePassage("e", "sha", "c2", "Books are friends. They wait for you.", StudyTargetLanguage.HINDI, TranslationEnginePreference.ON_DEVICE_MLKIT)
        assertEquals(2, result.failedCount)
        assertEquals("No internet to download the Hindi pack.", result.failureReason)
        assertTrue(result.complete)
        assertNull(null)
    }
}
