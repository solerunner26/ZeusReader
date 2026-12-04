package com.solerunner26.zeusreader.ui.sunset

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.solerunner26.zeusreader.data.local.VocabWordEntity
import com.solerunner26.zeusreader.mascot.OwlLook
import com.solerunner26.zeusreader.ui.account.PinLockScreen
import com.solerunner26.zeusreader.ui.account.RegisterScreen
import com.solerunner26.zeusreader.ui.mascot.MascotStageCard
import com.solerunner26.zeusreader.ui.mascot.OwlBookText
import com.solerunner26.zeusreader.ui.mascot.OwlMascot
import com.solerunner26.zeusreader.ui.preview.PreviewTheme
import com.solerunner26.zeusreader.ui.theme.ZeusMode
import com.solerunner26.zeusreader.ui.theme.ZeusPack
import com.solerunner26.zeusreader.ui.theme.ZeusTheme
import com.solerunner26.zeusreader.ui.vocab.VocabularyContent
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.RobolectricTestRunner

/** Whole screens added in v0.15 (owl, PIN, Words games) captured for a visual check. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-xxhdpi")
class UiTourScreenshotTest {
    @get:Rule
    val rule = createComposeRule()

    private fun shot(name: String, content: @Composable () -> Unit) {
        rule.mainClock.autoAdvance = false
        rule.setContent { PreviewTheme(ZeusPack.SUNSET, ZeusMode.DAY) { Box(Modifier.fillMaxSize().background(ZeusTheme.colors.canvas)) { content() } } }
        // Owl frames decode on a background thread; give them time, then settle.
        repeat(12) {
            Thread.sleep(150)
            rule.mainClock.advanceTimeBy(100)
        }
        rule.onRoot().captureRoboImage("src/test/snapshots/sunset/tour_$name.png")
    }

    private val reading = OwlLook(palette = "classic", layers = listOf("relic_book"), aura = "aura_marble")

    @Test
    fun owlWithTodaysBook() = shot("owl_book") {
        OwlMascot(300.dp, look = reading, showAura = true, float = false, bookText = OwlBookText(65, 13, 20))
    }

    @Test
    fun mascotStage() = shot("mascot_stage") {
        Column(Modifier.padding(16.dp)) { MascotStageCard(look = reading) }
    }

    @Test
    fun pinLock() = shot("pin_lock") { PinLockScreen(onUnlocked = {}) }

    @Test
    fun register() = shot("register") { RegisterScreen(onRegistered = {}) }

    @Test
    fun bookInfo() = shot("book_info") {
        val books = listOf(
            com.solerunner26.zeusreader.ui.preview.PreviewFixtures.book(1, "Dune", "Frank Herbert", progress = 120).copy(category = "Fiction"),
            com.solerunner26.zeusreader.ui.preview.PreviewFixtures.book(2, "Sapiens", "", format = "PDF")
        )
        com.solerunner26.zeusreader.ui.library.BookInfoContent(
            books = books,
            records = mapOf(
                books[0].editionId to com.solerunner26.zeusreader.ui.library.BookInfoRecord(books[0].editionId, "Open Library", "Open Library", true, "Fiction", "Set on the desert planet Arrakis…", "1965", "Found on Open Library", 1L)
            ),
            progress = com.solerunner26.zeusreader.ui.library.BookInfoProgress(true, 1, 2, "Sapiens"),
            onRefresh = {}, onBack = {}
        )
    }

    private fun word(i: Int, w: String, en: String, tr: String, ctx: String) = VocabWordEntity(
        id = "v$i", word = w, lemma = w, targetLang = "hi", englishMeaning = en, translatedMeaning = tr,
        bookTitle = "The Great Gatsby", sentenceContext = ctx, nextReviewEpochMs = 0L, createdAtEpochMs = 0L, updatedAtEpochMs = 0L
    )

    @Test
    fun wordsPlay() = shot("words_play") {
        VocabularyContent(
            words = listOf(
                word(1, "disdained", "regarded with scorn or contempt", "तिरस्कार", "She disdained the noisy parties."),
                word(2, "ephemeral", "lasting a very short time", "क्षणिक", "Their joy was ephemeral."),
                word(3, "eloquent", "fluent and persuasive in speaking", "वाक्पटु", "An eloquent speech moved them."),
                word(4, "candid", "openly straightforward and direct", "स्पष्ट", "He gave a candid answer.")
            ),
            onReview = { _, _ -> }, onDelete = {}, nowEpochMs = 1L
        )
    }
}
