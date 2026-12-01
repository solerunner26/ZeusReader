package com.solerunner26.zeusreader.ui.reader

import android.speech.tts.TextToSpeech
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.solerunner26.zeusreader.data.local.BookGlossaryEntity
import com.solerunner26.zeusreader.ml.StudyTargetLanguage
import com.solerunner26.zeusreader.reader.prefs.ReaderSettings
import com.solerunner26.zeusreader.translation.TranslatedDisplayMode
import com.solerunner26.zeusreader.translation.TranslatedPassageResult
import com.solerunner26.zeusreader.translation.TranslationEnginePreference
import com.solerunner26.zeusreader.ui.components.CircleIconButton
import com.solerunner26.zeusreader.ui.components.SecondaryButton
import com.solerunner26.zeusreader.ui.components.Eyebrow
import com.solerunner26.zeusreader.ui.components.ZeusBottomSheet
import com.solerunner26.zeusreader.ui.components.ZeusLinearProgress
import com.solerunner26.zeusreader.ui.components.MenuRow
import com.solerunner26.zeusreader.ui.components.ZeusTextField
import com.solerunner26.zeusreader.ui.theme.ZeusShapes
import com.solerunner26.zeusreader.ui.theme.ZeusSizes
import com.solerunner26.zeusreader.ui.theme.ZeusSpacing
import com.solerunner26.zeusreader.ui.theme.ZeusTheme
import com.solerunner26.zeusreader.ui.theme.ZeusType
import java.util.Locale
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.ui.text.style.TextOverflow
import com.solerunner26.zeusreader.ui.components.PrimaryButton
import com.solerunner26.zeusreader.ui.components.SwitchRow
import com.solerunner26.zeusreader.ui.components.ZeusSegmented

/**
 * Translate view (redesigned for one-tap use): pick हिन्दी or ગુજરાતી, read the chapter in that language,
 * tap any sentence to see the English. The first time a language is used its pack downloads once,
 * with a clear message. Fine-tuning (split view, engine, protected words, re-translate) sits under "Options".
 */
@Composable
fun TranslatedReadingOverlay(
    sectionLabel: String,
    passageResult: TranslatedPassageResult?,
    isTranslating: Boolean,
    ocrNotice: String?,
    targetLanguage: StudyTargetLanguage,
    displayMode: TranslatedDisplayMode,
    enginePreference: TranslationEnginePreference,
    glossaryTerms: List<BookGlossaryEntity>,
    settings: ReaderSettings,
    onSelectTargetLanguage: (StudyTargetLanguage) -> Unit,
    onSelectDisplayMode: (TranslatedDisplayMode) -> Unit,
    onSelectEnginePreference: (TranslationEnginePreference) -> Unit,
    onRetranslatePassage: () -> Unit,
    onAddGlossaryTerm: (String) -> Unit,
    onRemoveGlossaryTerm: (String) -> Unit,
    onExitTranslatedMode: () -> Unit,
    modifier: Modifier = Modifier,
    packReady: Boolean? = null
) {
    val context = LocalContext.current
    val colors = ZeusTheme.colors
    val type = ZeusTheme.type
    val ink = settings.theme.textColor
    val paper = settings.theme.backgroundColor
    var showGlossarySheet by remember { mutableStateOf(false) }
    var showOptions by remember { mutableStateOf(false) }
    val revealedEnglish = remember(passageResult?.passageHash) { mutableStateMapOf<Int, Boolean>() }

    var ttsReady by remember { mutableStateOf(false) }
    val tts = remember(context) {
        var instance: TextToSpeech? = null
        instance = TextToSpeech(context) { status -> if (status == TextToSpeech.SUCCESS) ttsReady = true }
        instance
    }
    DisposableEffect(tts) {
        onDispose {
            runCatching {
                tts.stop()
                tts.shutdown()
            }
        }
    }

    val readingFamily = settings.fontChoice.toComposeFontFamily()
    val indicStyle = ZeusType.readingFor(targetLanguage.code, type.reading.copy(fontSize = ZeusType.readingSize(settings.fontSizePercent), color = ink))
    val baseSp = ZeusType.readingSize(settings.fontSizePercent)
    val isWide = LocalWindowInfo.current.containerSize.width >= 1500
    val showEnglish = displayMode != TranslatedDisplayMode.TRANSLATION_ONLY
    val langName = if (targetLanguage == StudyTargetLanguage.HINDI) "Hindi" else "Gujarati"

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(paper)
            .testTag("translate_lens")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = ZeusSpacing.md, end = ZeusSpacing.xs, top = ZeusSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.xs)
        ) {
            ZeusSegmented(
                options = listOf("हिन्दी", "ગુજરાતી"),
                selectedIndex = if (targetLanguage == StudyTargetLanguage.HINDI) 0 else 1,
                onSelect = { onSelectTargetLanguage(if (it == 0) StudyTargetLanguage.HINDI else StudyTargetLanguage.GUJARATI) },
                modifier = Modifier.weight(1f).testTag("translate_language_switch")
            )
            PaperIconButton(Icons.Rounded.Tune, "Translation options", ink, { showOptions = true }, Modifier.testTag("translate_options_button"))
            PaperIconButton(Icons.Rounded.Close, "Back to the original", ink, onExitTranslatedMode, Modifier.testTag("exit_translated_mode_button"))
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = ZeusSpacing.md),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(sectionLabel, style = type.caption, color = ink.copy(alpha = com.solerunner26.zeusreader.ui.theme.ReaderInk.SECONDARY), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            PaperPill(if (showEnglish) "English shown" else "Show English", showEnglish, ink, paper, {
                onSelectDisplayMode(if (showEnglish) TranslatedDisplayMode.TRANSLATION_ONLY else TranslatedDisplayMode.INTERLINEAR)
            }, Modifier.testTag("toggle_english_button"))
        }

        val pairs = passageResult?.pairs.orEmpty()
        val failed = passageResult?.failedCount ?: 0
        when {
            isTranslating && pairs.isEmpty() -> StatusCard(
                title = if (packReady == false) "Getting $langName ready…" else "Translating into $langName…",
                body = if (packReady == false) "One-time download of the $langName pack (about 30 MB). After this, translation works offline." else "This chapter will appear in a moment.",
                ink = ink,
                loading = true
            )
            !isTranslating && failed > 0 && failed == pairs.count { !sentenceLooksFixed(it.sourceEnglish) } -> StatusCard(
                title = "Couldn't translate into $langName",
                body = (passageResult?.failureReason ?: "The $langName pack isn't on this phone yet.") +
                    " The pack downloads once (about 30 MB) and then works offline.",
                ink = ink,
                actionLabel = "Try again",
                onAction = onRetranslatePassage
            )
            pairs.isEmpty() -> StatusCard(
                title = "Nothing to translate here",
                body = "This part has no sentences (only pictures, diagrams or formulas). Turn the page to continue.",
                ink = ink
            )
            else -> {
                val total = passageResult?.totalSentences ?: pairs.size
                if (isTranslating) {
                    Column(Modifier.padding(horizontal = ZeusSpacing.lg, vertical = ZeusSpacing.xs), verticalArrangement = Arrangement.spacedBy(ZeusSpacing.xxs)) {
                        ZeusLinearProgress(progress = if (total > 0) pairs.size.toFloat() / total else null)
                        Text("Translating into $langName… ${pairs.size} of $total sentences", modifier = Modifier.semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite }, style = type.tiny, color = ink.copy(alpha = com.solerunner26.zeusreader.ui.theme.ReaderInk.SECONDARY))
                    }
                }
                if (!isTranslating && failed > 0) {
                    Notice("$failed sentences stayed in English. ${passageResult?.failureReason.orEmpty()} Tap Try again in Options.".replace("  ", " "), ink)
                }
                if (!ocrNotice.isNullOrBlank()) Notice(ocrNotice, ink)
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = settings.horizontalMarginDp.dp, vertical = ZeusSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)
                ) {
                    items(pairs, key = { "${passageResult?.passageHash}_${it.sentenceIndex}" }) { pair ->
                        val revealed = revealedEnglish[pair.sentenceIndex] == true
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(ZeusShapes.tile)
                                .background(if (revealed) colors.accent.copy(alpha = 0.10f) else Color.Transparent)
                                .clickable(role = Role.Button) { revealedEnglish[pair.sentenceIndex] = !revealed }
                                .padding(horizontal = ZeusSpacing.sm, vertical = ZeusSpacing.xs),
                            verticalArrangement = Arrangement.spacedBy(ZeusSpacing.xxs)
                        ) {
                            if (displayMode == TranslatedDisplayMode.SIDE_BY_SIDE && isWide) {
                                Row(horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.lg)) {
                                    Text(pair.sourceEnglish, fontFamily = readingFamily, fontSize = baseSp, lineHeight = baseSp * settings.lineHeightMultiplier, color = ink, modifier = Modifier.weight(1f))
                                    Text(pair.translatedText, style = indicStyle, modifier = Modifier.weight(1f))
                                }
                            } else {
                                if (pair.keptUntranslated) {
                                    Text(pair.sourceEnglish, fontFamily = readingFamily, fontSize = baseSp, lineHeight = baseSp * settings.lineHeightMultiplier, color = ink)
                                } else {
                                    Text(pair.translatedText, style = indicStyle)
                                    if (showEnglish || revealed) {
                                        Text(pair.sourceEnglish, fontFamily = readingFamily, fontSize = baseSp * 0.85f, lineHeight = baseSp * settings.lineHeightMultiplier * 0.9f, color = ink.copy(alpha = com.solerunner26.zeusreader.ui.theme.ReaderInk.SECONDARY))
                                    }
                                }
                            }
                            if (revealed && !pair.keptUntranslated) {
                                Row(horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.xs)) {
                                    PaperPill("Listen", false, ink, paper, {
                                        if (ttsReady) {
                                            tts.language = Locale.forLanguageTag(targetLanguage.code)
                                            tts.speak(pair.translatedText, TextToSpeech.QUEUE_FLUSH, null, "tr_${pair.sentenceIndex}")
                                        }
                                    })
                                }
                            }
                        }
                    }
                    item { Text("Tip: tap a sentence to see the English and listen to it.", style = type.tiny, color = ink.copy(alpha = com.solerunner26.zeusreader.ui.theme.ReaderInk.SECONDARY)) }
                }
            }
        }
    }

    if (showOptions) {
        ZeusBottomSheet(onDismissRequest = { showOptions = false }, title = "Translation options", subtitle = sectionLabel) {
            SwitchRow("Show English under each line", showEnglish, {
                onSelectDisplayMode(if (it) TranslatedDisplayMode.INTERLINEAR else TranslatedDisplayMode.TRANSLATION_ONLY)
            }, icon = Icons.Rounded.Translate)
            if (isWide) {
                SwitchRow("Side by side (wide screens)", displayMode == TranslatedDisplayMode.SIDE_BY_SIDE, {
                    onSelectDisplayMode(if (it) TranslatedDisplayMode.SIDE_BY_SIDE else TranslatedDisplayMode.INTERLINEAR)
                })
            }
            SwitchRow(
                "AI translation that keeps the meaning",
                enginePreference == TranslationEnginePreference.PREFER_PRIVATE_SERVER,
                { onSelectEnginePreference(if (it) TranslationEnginePreference.PREFER_PRIVATE_SERVER else TranslationEnginePreference.ON_DEVICE_MLKIT) },
                subtitle = "Translates whole passages with context through your ZeusReader server. Falls back to on-device translation when offline.",
                icon = Icons.Rounded.Cloud
            )
            MenuRow("Try again", icon = Icons.Rounded.Refresh, subtitle = "Translate this chapter again", onClick = { showOptions = false; onRetranslatePassage() })
            MenuRow("Words to keep in English", icon = Icons.Rounded.Book, subtitle = "${glossaryTerms.size} names or terms", onClick = { showOptions = false; showGlossarySheet = true })
        }
    }

    if (showGlossarySheet) {
        var newTerm by remember { mutableStateOf("") }
        ZeusBottomSheet(
            onDismissRequest = { showGlossarySheet = false },
            title = "Don't translate",
            subtitle = "Protected terms stay in English. Changes refresh cached translations."
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)) {
                ZeusTextField(value = newTerm, onValueChange = { newTerm = it }, placeholder = "e.g. Euler, xylem", modifier = Modifier.weight(1f))
                SecondaryButton(label = "Add", icon = Icons.Rounded.Add, enabled = newTerm.isNotBlank(), onClick = {
                    onAddGlossaryTerm(newTerm)
                    newTerm = ""
                })
            }
            if (glossaryTerms.isEmpty()) {
                Text("No protected terms for this book yet.", style = type.body, color = colors.muted)
            } else {
                glossaryTerms.forEach { entry ->
                    MenuRow(title = entry.term) {
                        CircleIconButton(Icons.Rounded.Delete, "Remove ${entry.term}", { onRemoveGlossaryTerm(entry.id) })
                    }
                }
            }
            Eyebrow(text = "${glossaryTerms.size} protected terms")
        }
    }
}

@Composable
private fun PaperIconButton(icon: ImageVector, description: String, ink: Color, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(ZeusSpacing.touchMin)
            .clip(ZeusShapes.circle)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(ZeusSizes.iconMd))
    }
}

/** Sentences the engine never sends for translation (formulas, code…) — see SentenceSegmenter. */
private fun sentenceLooksFixed(sentence: String): Boolean =
    com.solerunner26.zeusreader.translation.SentenceSegmenter.looksNonTranslatable(sentence)

@Composable
private fun StatusCard(title: String, body: String, ink: Color, loading: Boolean = false, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    Box(Modifier.fillMaxSize().padding(ZeusSpacing.xl), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(ZeusSpacing.md)) {
            Icon(Icons.Rounded.Translate, null, tint = ZeusTheme.colors.accent, modifier = Modifier.size(ZeusSizes.iconXl))
            Text(title, style = ZeusTheme.type.headline, color = ink, textAlign = TextAlign.Center, modifier = Modifier.semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite })
            Text(body, style = ZeusTheme.type.body, color = ink.copy(alpha = 0.75f), textAlign = TextAlign.Center)
            if (loading) ZeusLinearProgress()
            if (actionLabel != null && onAction != null) PrimaryButton(actionLabel, onAction, icon = Icons.Rounded.Refresh, leadingIcon = true)
        }
    }
}

@Composable
private fun Notice(text: String, ink: Color) {
    Text(
        text = text,
        style = ZeusTheme.type.caption,
        color = ink,
        modifier = Modifier
            .padding(horizontal = ZeusSpacing.lg, vertical = ZeusSpacing.xs)
            .fillMaxWidth()
            .clip(ZeusShapes.tile)
            .background(ZeusTheme.colors.accent.copy(alpha = 0.14f))
            .padding(ZeusSpacing.sm)
    )
}
