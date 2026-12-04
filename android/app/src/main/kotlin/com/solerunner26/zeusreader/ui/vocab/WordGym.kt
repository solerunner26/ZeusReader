package com.solerunner26.zeusreader.ui.vocab

import android.speech.tts.TextToSpeech
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Quiz
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ShortText
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.solerunner26.zeusreader.data.local.VocabWordEntity
import com.solerunner26.zeusreader.ui.components.CircleIconButton
import com.solerunner26.zeusreader.ui.components.Confetti
import com.solerunner26.zeusreader.ui.components.Eyebrow
import com.solerunner26.zeusreader.ui.components.PrimaryButton
import com.solerunner26.zeusreader.ui.components.ProgressBar
import com.solerunner26.zeusreader.ui.components.SecondaryButton
import com.solerunner26.zeusreader.ui.components.SectionCard
import com.solerunner26.zeusreader.ui.components.TextAction
import com.solerunner26.zeusreader.ui.components.ZeusCard
import com.solerunner26.zeusreader.ui.components.ZeusTextField
import com.solerunner26.zeusreader.ui.mascot.OwlMascot
import com.solerunner26.zeusreader.ui.theme.ZeusShapes
import com.solerunner26.zeusreader.ui.theme.ZeusSizes
import com.solerunner26.zeusreader.ui.theme.ZeusSpacing
import com.solerunner26.zeusreader.ui.theme.ZeusTheme
import com.solerunner26.zeusreader.ui.theme.zeusCard
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.random.Random

/** Short meaning for game tiles: first clause, max ~70 characters. */
internal fun shortMeaning(w: VocabWordEntity): String {
    val m = w.englishMeaning.ifBlank { w.translatedMeaning }.trim()
    val first = m.split(';').first().trim()
    return if (first.length <= 70) first else first.take(67).trimEnd() + "…"
}

/** Speaks a word aloud with the phone's own voice (works offline on most phones). */
@Composable
internal fun rememberSpeaker(): (String) -> Unit {
    val context = LocalContext.current
    val holder = remember { arrayOfNulls<TextToSpeech>(1) }
    DisposableEffect(Unit) {
        holder[0] = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) holder[0]?.language = Locale.US
        }
        onDispose { holder[0]?.shutdown() }
    }
    return { text -> holder[0]?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "zeus-word") }
}

private enum class Game { NONE, MATCH, QUIZ, BLANKS }

/**
 * "Play" tab: Bolt cheers you on, today's review count, and three games — Match pairs (tap a word
 * then its meaning), the A–D quiz and Fill the blank (sentences from your own books). Each game pays
 * a few Sparks for Bolt.
 */
@Composable
internal fun PlayHub(
    words: List<VocabWordEntity>,
    due: List<VocabWordEntity>,
    onReview: (VocabWordEntity, com.solerunner26.zeusreader.vocab.ReviewGrade) -> Unit,
    onReward: (Int) -> Int,
    onOpenFlashcards: () -> Unit,
    modifier: Modifier = Modifier
) {
    var game by rememberSaveable { mutableStateOf(Game.NONE) }
    androidx.activity.compose.BackHandler(enabled = game != Game.NONE) { game = Game.NONE }
    val c = ZeusTheme.colors
    val type = ZeusTheme.type
    when (game) {
        Game.MATCH -> MatchPairsGame(words, onReward, onExit = { game = Game.NONE }, modifier = modifier)
        Game.QUIZ -> Column(modifier) {
            TextAction("← All games", onClick = { game = Game.NONE }, modifier = Modifier.padding(horizontal = ZeusSpacing.gutter))
            QuizTab(words, due, onReview, Modifier.fillMaxSize())
        }
        Game.BLANKS -> FillBlankGame(words, onReward, onExit = { game = Game.NONE }, modifier = modifier)
        Game.NONE -> Column(
            modifier.verticalScroll(rememberScrollState()).padding(horizontal = ZeusSpacing.gutter),
            verticalArrangement = Arrangement.spacedBy(ZeusSpacing.md)
        ) {
            ZeusCard(Modifier.fillMaxWidth(), onClick = onOpenFlashcards) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.md)) {
                    OwlMascot(ZeusSizes.mascotMedium - ZeusSpacing.xl, float = false)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ZeusSpacing.xxs)) {
                        Eyebrow("Today's review")
                        Text(
                            if (due.isEmpty()) "All caught up!" else "${due.size} word${if (due.size == 1) "" else "s"} ready to review",
                            style = type.headline, color = c.ink
                        )
                        Text("Flashcards remember what you find hard and bring it back sooner.", style = type.caption, color = c.muted)
                    }
                }
            }
            val withMeaning = words.count { shortMeaning(it).isNotBlank() }
            val blanks = blankQuestions(words).size
            GameCard(Icons.Rounded.Extension, "Match pairs", "Tap a word, then its meaning. Beat the clock!", enabled = withMeaning >= 3, need = "Needs 3 words with meanings") { game = Game.MATCH }
            GameCard(Icons.Rounded.Quiz, "Meaning quiz", "Pick the right meaning from A–D.", enabled = withMeaning >= 4, need = "Needs 4 words with meanings") { game = Game.QUIZ }
            GameCard(Icons.Rounded.ShortText, "Fill the blank", "Your own book sentences with the word missing.", enabled = blanks >= 1, need = "Save words while reading to unlock") { game = Game.BLANKS }
            Text("Each correct answer earns Sparks for Bolt (up to 40 a day).", style = type.caption, color = c.muted)
        }
    }
}

@Composable
private fun GameCard(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String, enabled: Boolean, need: String, onClick: () -> Unit) {
    val c = ZeusTheme.colors
    ZeusCard(Modifier.fillMaxWidth(), onClick = if (enabled) onClick else null) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.md)) {
            Box(
                Modifier.size(ZeusSizes.iconBox).clip(ZeusShapes.iconBox).background(if (enabled) c.tint else c.line),
                contentAlignment = Alignment.Center
            ) { Icon(icon, null, tint = if (enabled) c.accentInk else c.muted, modifier = Modifier.size(ZeusSizes.iconMd)) }
            Column(Modifier.weight(1f)) {
                Text(title, style = ZeusTheme.type.label, color = c.ink)
                Text(if (enabled) subtitle else need, style = ZeusTheme.type.caption, color = c.muted)
            }
            if (enabled) Icon(Icons.Rounded.Bolt, null, tint = c.accentInk, modifier = Modifier.size(ZeusSizes.iconMd))
        }
    }
}

/* ---------------- Match pairs ---------------- */

@Composable
private fun MatchPairsGame(words: List<VocabWordEntity>, onReward: (Int) -> Int, onExit: () -> Unit, modifier: Modifier) {
    val c = ZeusTheme.colors
    val type = ZeusTheme.type
    var round by remember { mutableIntStateOf(0) }
    val pool = remember(round) { words.filter { shortMeaning(it).isNotBlank() }.shuffled(Random(round + 11)).take(5) }
    val meanings = remember(round) { pool.shuffled(Random(round + 29)) }
    val matched = remember(round) { mutableStateListOf<String>() }
    var pickedWord by remember(round) { mutableStateOf<String?>(null) }
    var wrongId by remember(round) { mutableStateOf<String?>(null) }
    var mistakes by remember(round) { mutableIntStateOf(0) }
    var seconds by remember(round) { mutableIntStateOf(0) }
    var earned by remember(round) { mutableStateOf<Int?>(null) }
    val done = matched.size == pool.size && pool.isNotEmpty()
    LaunchedEffect(round, done) {
        while (!done) { delay(1_000); seconds++ }
        if (done && earned == null) earned = onReward((pool.size * 2 - mistakes).coerceAtLeast(1))
    }
    LaunchedEffect(wrongId) { if (wrongId != null) { delay(450); wrongId = null } }
    Box(modifier.testTag("match_game")) {
        if (done && ZeusTheme.celebrations) Confetti(Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = ZeusSpacing.gutter), verticalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextAction("← All games", onClick = onExit)
                Text("  ⏱ ${seconds}s · ✗ $mistakes", style = type.label, color = c.muted, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
            }
            ProgressBar(if (pool.isEmpty()) 0f else matched.size.toFloat() / pool.size)
            if (done) {
                SectionCard {
                    Text(if (mistakes == 0) "Perfect match! 🎉" else "All matched!", style = type.title, color = c.ink)
                    Text("$seconds seconds · $mistakes mistake${if (mistakes == 1) "" else "s"}" + (earned?.let { if (it > 0) " · +$it Sparks for Bolt" else " · daily Sparks limit reached" } ?: ""), style = type.body, color = c.muted)
                    PrimaryButton("Play again", { round++ }, modifier = Modifier.fillMaxWidth())
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)) {
                Column(Modifier.weight(0.42f), verticalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)) {
                    pool.forEach { w ->
                        MatchTile(w.word, matched = w.id in matched, selected = pickedWord == w.id, wrong = false, strong = true) {
                            if (w.id !in matched) pickedWord = if (pickedWord == w.id) null else w.id
                        }
                    }
                }
                Column(Modifier.weight(0.58f), verticalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)) {
                    meanings.forEach { w ->
                        MatchTile(shortMeaning(w), matched = w.id in matched, selected = false, wrong = wrongId == w.id, strong = false) {
                            val p = pickedWord ?: return@MatchTile
                            if (w.id in matched) return@MatchTile
                            if (p == w.id) { matched.add(w.id); pickedWord = null } else { mistakes++; wrongId = w.id }
                        }
                    }
                }
            }
            if (!done) Text("Tap a word on the left, then its meaning on the right.", style = type.caption, color = c.muted)
        }
    }
}

@Composable
private fun MatchTile(text: String, matched: Boolean, selected: Boolean, wrong: Boolean, strong: Boolean, onClick: () -> Unit) {
    val c = ZeusTheme.colors
    val shake = remember { Animatable(0f) }
    LaunchedEffect(wrong) { if (wrong) for (x in listOf(10f, -8f, 6f, -3f, 0f)) shake.animateTo(x, tween(50)) }
    AnimatedVisibility(visible = !matched, exit = fadeOut() + scaleOut(targetScale = 0.85f)) {
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = ZeusSpacing.touchMin + ZeusSpacing.md)
                .graphicsLayer { translationX = shake.value * density }
                .zeusCard(ZeusShapes.option)
                .border(
                    if (selected || wrong) ZeusSpacing.neonBorderWidth else ZeusSpacing.borderWidth,
                    when { wrong -> c.rose; selected -> c.accent; else -> c.line },
                    ZeusShapes.option
                )
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { this.selected = selected }
                .padding(horizontal = ZeusSpacing.md, vertical = ZeusSpacing.sm),
            contentAlignment = Alignment.CenterStart
        ) {
            Text(text, style = if (strong) ZeusTheme.type.label else ZeusTheme.type.caption, color = c.ink, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

/* ---------------- Fill the blank ---------------- */

internal data class BlankQuestion(val word: VocabWordEntity, val sentence: String, val options: List<String>)

/** Sentences from the reader's books that contain the saved word, with 3 other saved words as choices. */
internal fun blankQuestions(words: List<VocabWordEntity>, seed: Int = 3): List<BlankQuestion> {
    if (words.size < 2) return emptyList()
    val rnd = Random(seed)
    return words.mapNotNull { w ->
        val re = Regex("\\b" + Regex.escape(w.word) + "\\b", RegexOption.IGNORE_CASE)
        if (w.sentenceContext.isBlank() || !re.containsMatchIn(w.sentenceContext)) return@mapNotNull null
        val others = words.filter { it.id != w.id }.map { it.word }.distinct().shuffled(rnd).take(3)
        BlankQuestion(w, re.replace(w.sentenceContext, "_____"), (others + w.word).shuffled(rnd))
    }.shuffled(rnd).take(8)
}

@Composable
private fun FillBlankGame(words: List<VocabWordEntity>, onReward: (Int) -> Int, onExit: () -> Unit, modifier: Modifier) {
    val c = ZeusTheme.colors
    val type = ZeusTheme.type
    var round by remember { mutableIntStateOf(0) }
    val qs = remember(round) { blankQuestions(words, seed = round + 3) }
    var index by remember(round) { mutableIntStateOf(0) }
    var picked by remember(round, index) { mutableStateOf<String?>(null) }
    var score by remember(round) { mutableIntStateOf(0) }
    var earned by remember(round) { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = ZeusSpacing.gutter), verticalArrangement = Arrangement.spacedBy(ZeusSpacing.md)) {
        TextAction("← All games", onClick = onExit)
        if (index >= qs.size) {
            LaunchedEffect(round) { if (earned == null) earned = onReward(score) }
            SectionCard {
                Text("$score / ${qs.size} right", style = type.title, color = c.ink)
                earned?.let { Text(if (it > 0) "+$it Sparks for Bolt" else "Daily Sparks limit reached — great practice anyway!", style = type.body, color = c.muted) }
                PrimaryButton("Play again", { round++ }, modifier = Modifier.fillMaxWidth())
            }
            return@Column
        }
        val q = qs[index]
        ProgressBar(index.toFloat() / qs.size)
        ZeusCard(Modifier.fillMaxWidth()) {
            Eyebrow(q.word.bookTitle.ifBlank { "From your reading" }, maxLines = 2)
            Text(q.sentence, style = type.quote, color = c.ink)
        }
        q.options.forEachIndexed { i, option ->
            val state = when {
                picked == null -> OptionState.Idle
                option.equals(q.word.word, ignoreCase = true) -> OptionState.Correct
                picked == option -> OptionState.Wrong
                else -> OptionState.Idle
            }
            OptionCard(letter = ('A' + i).toString(), text = option, selected = picked == option, state = state, enabled = picked == null, onClick = {
                picked = option
                if (option.equals(q.word.word, ignoreCase = true)) score++
                scope.launch { delay(900); index++ }
            })
        }
    }
}

/* ---------------- My words ---------------- */

/** Searchable list; each word opens to English, हिन्दी, ગુજરાતી, an example and a speak button. */
@Composable
internal fun MyWordsList(
    words: List<VocabWordEntity>,
    details: Map<String, WordDetails>,
    onDelete: (String) -> Unit,
    bottom: androidx.compose.ui.unit.Dp
) {
    val c = ZeusTheme.colors
    val type = ZeusTheme.type
    var query by rememberSaveable { mutableStateOf("") }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val speak = rememberSpeaker()
    val shown = words.filter { query.isBlank() || it.word.contains(query.trim(), ignoreCase = true) }
    LazyColumn(
        contentPadding = PaddingValues(start = ZeusSpacing.gutter, end = ZeusSpacing.gutter, bottom = bottom),
        verticalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)
    ) {
        item(key = "search") {
            ZeusTextField(query, { query = it }, placeholder = "Search your ${words.size} words", leadingIcon = Icons.Rounded.Search, modifier = Modifier.fillMaxWidth())
        }
        items(shown, key = { it.id }) { w ->
            val d = details[w.id]
            val expanded = open == w.id
            ZeusCard(Modifier.fillMaxWidth(), onClick = { open = if (expanded) null else w.id }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)) {
                    Column(Modifier.weight(1f)) {
                        Text(w.word, style = type.headline, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            d?.english?.firstOrNull() ?: shortMeaning(w).ifBlank { "Looking up the meaning…" },
                            style = type.caption, color = c.muted, maxLines = if (expanded) 4 else 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                    CircleIconButton(Icons.Rounded.VolumeUp, "Say ${w.word}", { speak(w.word) })
                }
                if (expanded) {
                    d?.english?.drop(1)?.forEach { Text(it, style = type.caption, color = c.ink) }
                    LangLine("हिन्दी", d?.hindi?.ifBlank { null } ?: w.translatedMeaning.takeIf { w.targetLang == "hi" })
                    LangLine("ગુજરાતી", d?.gujarati?.ifBlank { null } ?: w.translatedMeaning.takeIf { w.targetLang == "gu" })
                    d?.synonyms?.takeIf { it.isNotEmpty() }?.let { Text("Similar: " + it.joinToString(", "), style = type.caption, color = c.muted) }
                    val example = w.sentenceContext.ifBlank { d?.example.orEmpty() }
                    if (example.isNotBlank()) Text("“$example”", style = type.quote, color = c.muted, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    if (w.bookTitle.isNotBlank()) Text("From ${w.bookTitle}", style = type.caption, color = c.muted)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        SecondaryButton("Remove", { onDelete(w.id) }, icon = Icons.Rounded.DeleteOutline, danger = true)
                    }
                }
            }
        }
    }
}

@Composable
private fun LangLine(label: String, text: String?) {
    val c = ZeusTheme.colors
    Row(horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = ZeusTheme.type.eyebrow, color = c.muted)
        Text(
            text?.takeIf { it.isNotBlank() } ?: "—",
            style = ZeusTheme.type.bodyStrong,
            color = c.accentInk,
            modifier = Modifier.semantics { contentDescription = "$label: ${text.orEmpty()}" }
        )
    }
}
