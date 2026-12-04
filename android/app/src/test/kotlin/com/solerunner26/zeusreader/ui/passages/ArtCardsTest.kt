package com.solerunner26.zeusreader.ui.passages

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ArtCardsTest {
    @Test
    fun rendersEveryStyleInEnglishAndGujarati() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val en = QuoteShare("A reader lives a thousand lives before he dies. The man who never reads lives only one.", "A Dance with Dragons", "George R.R. Martin", "en")
        val gu = QuoteShare("સાંજે હું તેના રૂમ પર આવ્યો ત્યારે અમે તે બપોરના પ્રકરણ વિશે વાત કરી નહીં.", "2 States", "Chetan Bhagat", "gu")
        val dir = File("src/test/snapshots/sunset").apply { mkdirs() }
        val long = QuoteShare("It was the best of times, it was the worst of times, it was the age of wisdom, it was the age of foolishness, it was the epoch of belief, it was the epoch of incredulity, it was the season of Light, it was the season of Darkness, it was the spring of hope, it was the winter of despair.", "A Tale of Two Cities", "Charles Dickens", "en")
        ArtStyle.entries.forEach { style ->
            listOf("en" to en, "gu" to gu, "long" to long).forEach { (tag, q) ->
                val bmp = renderArtCard(ctx, q, style)
                assertEquals(1080, bmp.width)
                FileOutputStream(File(dir, "artcard_${style.name.lowercase()}_$tag.png")).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            }
            val story = renderArtCard(ctx, en, style, CardSize.STORY_9_16, accent = com.solerunner26.zeusreader.ui.theme.CardAccent.OCEAN)
            FileOutputStream(File(dir, "artcard_${style.name.lowercase()}_story.png")).use { story.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
