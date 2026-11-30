package com.solerunner26.zeusreader.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.TextDecrease
import androidx.compose.material.icons.rounded.TextIncrease
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import com.solerunner26.zeusreader.reader.prefs.PdfFitMode
import com.solerunner26.zeusreader.reader.prefs.ReaderFontChoice
import com.solerunner26.zeusreader.reader.prefs.ReaderSettings
import com.solerunner26.zeusreader.reader.prefs.ReaderThemeMode
import com.solerunner26.zeusreader.ui.components.CircleIconButton
import com.solerunner26.zeusreader.ui.components.SectionCard
import com.solerunner26.zeusreader.ui.components.Eyebrow
import com.solerunner26.zeusreader.ui.components.ZeusBottomSheet
import com.solerunner26.zeusreader.ui.components.ZeusChip
import com.solerunner26.zeusreader.ui.components.ZeusDivider
import com.solerunner26.zeusreader.ui.components.ZeusSegmented
import com.solerunner26.zeusreader.ui.components.SliderRow
import com.solerunner26.zeusreader.ui.components.SwitchRow
import com.solerunner26.zeusreader.ui.theme.ReaderSurface
import com.solerunner26.zeusreader.ui.theme.ZeusShapes
import com.solerunner26.zeusreader.ui.theme.ZeusSizes
import com.solerunner26.zeusreader.ui.theme.ZeusSpacing
import com.solerunner26.zeusreader.ui.theme.ZeusTheme
import com.solerunner26.zeusreader.ui.theme.ZeusType
import kotlin.math.roundToInt

/** Appearance sheet: page colour, size, font, spacing, warm light, one-handed & PDF layout. */
@Composable
fun TypographyBottomSheet(
    settings: ReaderSettings,
    isPdfMode: Boolean,
    focusRibbon: Boolean = false,
    onToggleFocusRibbon: (Boolean) -> Unit = {},
    onSettingsChange: ((ReaderSettings) -> ReaderSettings) -> Unit,
    onDismiss: () -> Unit,
    isEpub: Boolean = false
) {
    ZeusBottomSheet(onDismissRequest = onDismiss, title = "Appearance", subtitle = "Page colour, font, size and comfort") {
        TypographyPanelContent(
            settings = settings,
            isPdfMode = isPdfMode,
            isEpub = isEpub,
            focusRibbon = focusRibbon,
            onToggleFocusRibbon = onToggleFocusRibbon,
            onSettingsChange = onSettingsChange
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TypographyPanelContent(
    settings: ReaderSettings,
    isPdfMode: Boolean,
    focusRibbon: Boolean = false,
    onToggleFocusRibbon: (Boolean) -> Unit = {},
    onSettingsChange: ((ReaderSettings) -> ReaderSettings) -> Unit,
    modifier: Modifier = Modifier,
    isEpub: Boolean = false
) {
    val colors = ZeusTheme.colors
    val type = ZeusTheme.type
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("typography_panel_root"),
        verticalArrangement = Arrangement.spacedBy(ZeusSpacing.md)
    ) {
        // Live preview on the chosen paper
        val previewSp = ZeusType.readingSize(settings.fontSizePercent)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(ZeusShapes.cardCompact)
                .background(settings.theme.backgroundColor)
                .border(ZeusSpacing.hairline, colors.line, ZeusShapes.cardCompact)
                .testTag("typography_live_preview")
        ) {
            Text(
                text = "Capillary action draws water upward through narrow soil pores — ${settings.fontSizePercent}%.",
                fontFamily = settings.fontChoice.toComposeFontFamily(),
                fontSize = previewSp,
                lineHeight = previewSp * settings.lineHeightMultiplier,
                color = settings.theme.textColor,
                modifier = Modifier.padding(ZeusSpacing.lg)
            )
            WarmLightOverlay(settings.warmLightStrength)
        }

        Eyebrow(text = "Paper", accent = true)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            ReaderThemeMode.entries.forEach { mode ->
                val selected = settings.theme == mode
                val label = ReaderSurface.fromLegacyThemeMode(mode).label
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(ZeusSpacing.xs)) {
                    Box(
                        modifier = Modifier
                            .size(ZeusSizes.swatch)
                            .clip(ZeusShapes.circle)
                            .background(mode.backgroundColor)
                            .border(if (selected) ZeusSpacing.selectedBorderWidth else ZeusSpacing.hairline, if (selected) colors.accentInk else colors.line, ZeusShapes.circle)
                            .clickable(role = Role.RadioButton) { onSettingsChange { it.copy(theme = mode) } }
                            .semantics {
                                this.selected = selected
                                contentDescription = "$label paper"
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (selected) {
                            Icon(Icons.Rounded.Check, contentDescription = null, tint = mode.textColor, modifier = Modifier.size(ZeusSizes.iconMd))
                        } else {
                            Text("Aa", style = type.label, color = mode.textColor)
                        }
                    }
                    Text(label, style = type.tiny, color = colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        Eyebrow(text = "Font", accent = true)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm), verticalArrangement = Arrangement.spacedBy(ZeusSpacing.xs)) {
            ReaderFontChoice.entries.forEach { font ->
                ZeusChip(
                    label = font.label,
                    selected = settings.fontChoice == font,
                    onClick = { onSettingsChange { it.copy(fontChoice = font) } },
                    labelStyle = type.label.copy(fontFamily = font.toComposeFontFamily())
                )
            }
        }

        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)) {
                CircleIconButton(Icons.Rounded.TextDecrease, "Smaller text", {
                    onSettingsChange { it.copy(fontSizePercent = (it.fontSizePercent - 10).coerceAtLeast(80)) }
                })
                SliderRow(
                    title = "Size",
                    valueLabel = "${settings.fontSizePercent}%",
                    value = settings.fontSizePercent.toFloat(),
                    onValueChange = { v -> onSettingsChange { it.copy(fontSizePercent = (v / 10f).roundToInt() * 10) } },
                    valueRange = 80f..220f,
                    modifier = Modifier.weight(1f)
                )
                CircleIconButton(Icons.Rounded.TextIncrease, "Bigger text", {
                    onSettingsChange { it.copy(fontSizePercent = (it.fontSizePercent + 10).coerceAtMost(220)) }
                })
            }
            SliderRow(
                title = "Line height",
                valueLabel = "${String.format(java.util.Locale.US, "%.2f", settings.lineHeightMultiplier)}×",
                value = settings.lineHeightMultiplier,
                onValueChange = { v -> onSettingsChange { it.copy(lineHeightMultiplier = v) } },
                valueRange = 1.1f..2.0f
            )
            SliderRow(
                title = "Warm light",
                valueLabel = "${(settings.warmLightStrength * 100).roundToInt()}%",
                value = settings.warmLightStrength,
                onValueChange = { v -> onSettingsChange { it.copy(warmLightStrength = v) } },
                valueRange = 0f..0.45f
            )
        }

        PageTurnSettings(isPdfMode, isEpub)

        SectionCard(title = "One-handed") {
            SwitchRow("Focus ribbon", focusRibbon, onToggleFocusRibbon, subtitle = "Three bright lines, the rest dimmed")
            ZeusDivider()
            SwitchRow("Lock rotation", settings.rotationLocked, { c -> onSettingsChange { it.copy(rotationLocked = c) } })
            ZeusDivider()
            SwitchRow("Volume keys turn pages", settings.volumeKeyPageTurn, { c -> onSettingsChange { it.copy(volumeKeyPageTurn = c) } })
            ZeusDivider()
            SwitchRow("Left-edge brightness swipe", settings.edgeBrightnessSwipe, { c -> onSettingsChange { it.copy(edgeBrightnessSwipe = c) } })
        }

        if (isPdfMode) {
            SectionCard(title = "PDF layout") {
                ZeusSegmented(
                    options = PdfFitMode.entries.map { it.label },
                    selectedIndex = PdfFitMode.entries.indexOf(settings.pdfFitMode),
                    onSelect = { idx -> onSettingsChange { it.copy(pdfFitMode = PdfFitMode.entries[idx]) } }
                )
                SwitchRow("Auto-crop white margins", settings.pdfAutoCropMargins, { c -> onSettingsChange { it.copy(pdfAutoCropMargins = c) } })
                ZeusDivider()
                SwitchRow("Keep zoom across pages", settings.pdfRetainZoomAcrossPages, { c -> onSettingsChange { it.copy(pdfRetainZoomAcrossPages = c) } })
                ZeusDivider()
                SwitchRow("Text reflow", settings.pdfReflowMode, { c -> onSettingsChange { it.copy(pdfReflowMode = c) } }, subtitle = "Re-flow the page into readable text")
            }
        }
    }
}

/** Page-turn feel: the paper fold animation and the left/right page sound. */
@Composable
private fun PageTurnSettings(isPdfMode: Boolean = false, isEpub: Boolean = false) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val feel = androidx.compose.runtime.remember(context) { ReaderFeelPrefs(context) }
    var animation by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(feel.pageTurnAnimation) }
    var sound by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(feel.pageTurnSound) }
    var layout by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(feel.pdfLayout) }
    if (isEpub) {
        var epubLayout by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(feel.epubLayout) }
        var publisher by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(feel.epubPublisherLayout) }
        SectionCard(title = "Book layout") {
            com.solerunner26.zeusreader.ui.components.ZeusSegmented(
                options = listOf("Pages", "Scroll"),
                selectedIndex = if (epubLayout == PdfLayout.PAGES) 0 else 1,
                onSelect = { i -> epubLayout = if (i == 0) PdfLayout.PAGES else PdfLayout.SCROLL; feel.epubLayout = epubLayout }
            )
            SwitchRow("Publisher's original layout", publisher, { publisher = it; feel.epubPublisherLayout = it },
                subtitle = "Off = Zeus reader (same as PDF: tap a word, highlights, page turns). On = the book's own styling and pictures.")
        }
    }
    if (isPdfMode) {
        SectionCard(title = "PDF layout") {
            com.solerunner26.zeusreader.ui.components.ZeusSegmented(
                options = PdfLayout.entries.map { it.label },
                selectedIndex = PdfLayout.entries.indexOf(layout),
                onSelect = { i -> layout = PdfLayout.entries[i]; feel.pdfLayout = layout }
            )
            androidx.compose.material3.Text(
                if (layout == PdfLayout.SCROLL) "Pages flow in one long scroll. Pinch or double-tap to zoom." else "One page at a time — swipe, tap the edges or use the arrows to turn.",
                style = com.solerunner26.zeusreader.ui.theme.ZeusTheme.type.caption,
                color = com.solerunner26.zeusreader.ui.theme.ZeusTheme.colors.muted
            )
        }
    }
    SectionCard(title = "Page turns") {
        SwitchRow("Page-turn animation", animation, { animation = it; feel.pageTurnAnimation = it }, subtitle = "The page folds over like paper (off on E-ink and with Reduce motion)")
        ZeusDivider()
        SwitchRow("Page-turn sound", sound, { sound = it; feel.pageTurnSound = it }, subtitle = "A soft paper sound, from the right for next and from the left for back")
    }
}
