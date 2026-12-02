package com.solerunner26.zeusreader.ui.mascot

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import com.solerunner26.zeusreader.mascot.MascotCatalog
import com.solerunner26.zeusreader.mascot.MascotSpecies
import com.solerunner26.zeusreader.mascot.MascotStage
import com.solerunner26.zeusreader.mascot.MascotStore
import com.solerunner26.zeusreader.mascot.WardrobeItem
import com.solerunner26.zeusreader.ui.components.Eyebrow
import com.solerunner26.zeusreader.ui.components.PrimaryButton
import com.solerunner26.zeusreader.ui.components.SecondaryButton
import com.solerunner26.zeusreader.ui.components.SectionCard
import com.solerunner26.zeusreader.ui.components.ZeusChip
import com.solerunner26.zeusreader.ui.components.ZeusLinearProgress
import com.solerunner26.zeusreader.ui.components.ZeusTextField
import com.solerunner26.zeusreader.ui.components.rememberNavClearance
import com.solerunner26.zeusreader.ui.theme.ZeusShapes
import com.solerunner26.zeusreader.ui.theme.ZeusSizes
import com.solerunner26.zeusreader.ui.theme.ZeusSpacing
import com.solerunner26.zeusreader.ui.theme.ZeusTheme

/**
 * Interactive mascot stage: horizontal drag rotates 0-360 degrees (with the
 * equipped socket items moving along), pinch zooms 0.8x-1.5x, double-tap
 * resets. This is the Compose fallback renderer for devices/models without
 * Vulkan .glb support; the socket/attachment data model is identical.
 */
@Composable
fun MascotStage(
    species: MascotSpecies,
    stage: MascotStage,
    equipped: List<WardrobeItem>,
    modifier: Modifier = Modifier
) {
    val c = ZeusTheme.colors
    var rotation by remember(species.id) { mutableFloatStateOf(0f) }
    var zoom by remember { mutableFloatStateOf(1f) }
    val baseScale = when (stage) {
        MascotStage.HATCHLING -> 1.6f
        MascotStage.FLEDGLING -> 2.0f
        MascotStage.MYTHIC -> 2.4f
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(ZeusSizes.stage)
            .clip(ZeusShapes.card)
            .background(c.tint)
            .pointerInput(species.id) {
                detectDragGestures { change, drag ->
                    change.consume()
                    rotation = (rotation + drag.x * 0.45f) % 360f
                }
            }
            .pointerInput(Unit) {
                detectTransformGestures { _, _, zoomChange, _ ->
                    zoom = (zoom * zoomChange).coerceIn(0.8f, 1.5f)
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { rotation = 0f; zoom = 1f })
            },
        contentAlignment = Alignment.Center
    ) {
        equipped.firstOrNull { it.category == "Auras" }?.let { aura ->
            Text(
                aura.emoji,
                style = ZeusTheme.type.display,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .scale(2f)
            )
        }
        Box(
            modifier = Modifier.graphicsLayer {
                rotationY = rotation
                scaleX = zoom * baseScale / 2f
                scaleY = zoom * baseScale / 2f
                cameraDistance = 14f * density
            },
            contentAlignment = Alignment.Center
        ) {
            Text(species.emoji, style = ZeusTheme.type.display, color = c.ink)
        }
        // Attachment sockets: head / eyes / neck / relic overlays ride along.
        equipped.firstOrNull { it.category == "Headwear" }?.let {
            Text(it.emoji, style = ZeusTheme.type.headline, modifier = Modifier.align(Alignment.TopCenter))
        }
        equipped.firstOrNull { it.category == "Eyewear" }?.let {
            Text(it.emoji, style = ZeusTheme.type.headline, modifier = Modifier.align(Alignment.Center))
        }
        equipped.firstOrNull { it.category == "Neck & Capes" }?.let {
            Text(
                it.emoji,
                style = ZeusTheme.type.headline,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = ZeusSpacing.huge)
            )
        }
        equipped.firstOrNull { it.category == "Relics" || it.category == "Signature" }?.let {
            Text(
                it.emoji,
                style = ZeusTheme.type.headline,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = ZeusSpacing.lg, bottom = ZeusSpacing.lg)
            )
        }
        Eyebrow(
            "Drag to spin 360° · pinch to zoom · double-tap to reset",
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(ZeusSpacing.sm)
        )
    }
}

@Composable
fun MascotOnboardingScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    val store = remember { MascotStore(context) }
    var selected by remember { mutableStateOf(MascotCatalog.species.first()) }
    var nickname by remember { mutableStateOf("") }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = ZeusSpacing.gutter, vertical = ZeusSpacing.xl),
        verticalArrangement = Arrangement.spacedBy(ZeusSpacing.md)
    ) {
        Eyebrow("Choose your Tome-Keeper")
        Text("Pick your reading companion", style = ZeusTheme.type.display, color = ZeusTheme.colors.ink)
        Text(
            "The more you read, the more Sparks you earn to dress and evolve your companion.",
            style = ZeusTheme.type.caption,
            color = ZeusTheme.colors.muted
        )
        MascotStage(species = selected, stage = MascotStage.HATCHLING, equipped = emptyList())
        Text(
            "${selected.name} · ${selected.title}",
            style = ZeusTheme.type.headline,
            color = ZeusTheme.colors.ink,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)
        ) {
            MascotCatalog.species.forEach { species ->
                ZeusChip(
                    label = "${species.emoji} ${species.name}",
                    selected = species.id == selected.id,
                    onClick = { selected = species },
                    outline = species.id != selected.id
                )
            }
        }
        ZeusTextField(
            value = nickname,
            onValueChange = { nickname = it },
            label = "Give your Tome-Keeper a nickname",
            placeholder = selected.name,
            modifier = Modifier.fillMaxWidth()
        )
        PrimaryButton(
            label = "Begin Reading Journey",
            onClick = {
                store.select(selected.id, nickname.ifBlank { selected.name })
                onDone()
            },
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TomeKeeperSanctuaryScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember { MascotStore(context) }
    var refresh by remember { mutableIntStateOf(0) }
    val species = MascotCatalog.speciesById(store.speciesId)
    val stage = store.stage()
    val totalMinutes = store.totalReadingMinutes()
    val balance = store.sparkBalance()
    var category by remember { mutableStateOf(MascotCatalog.categories.first()) }
    var preview by remember { mutableStateOf<WardrobeItem?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    val equipped = remember(refresh, preview) {
        val base = MascotCatalog.categories.mapNotNull { cat ->
            store.equippedItemId(cat)?.let { MascotCatalog.itemById(it) }
        }
        if (preview != null && base.none { it.category == preview!!.category }) base + preview!! else base
    }
    val nextAt = stage.nextAtMinutes
    val progress = if (nextAt == null) 1f else (totalMinutes.toFloat() / nextAt).coerceIn(0f, 1f)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = ZeusSpacing.gutter)
            .padding(top = ZeusSpacing.md, bottom = rememberNavClearance()),
        verticalArrangement = Arrangement.spacedBy(ZeusSpacing.md)
    ) {
        Eyebrow("Tome-Keeper Sanctuary")
        MascotStage(species = species, stage = stage, equipped = equipped)
        SectionCard {
            Text(store.displayName, style = ZeusTheme.type.headline, color = ZeusTheme.colors.ink)
            Eyebrow("${species.name} · ${stage.label}")
            ZeusLinearProgress(progress = progress)
            Eyebrow(
                if (nextAt == null) "Fully evolved — Mythic Ascendant!"
                else "${totalMinutes} of ${nextAt} reading minutes to the next stage"
            )
            Eyebrow("⚡ ${balance} Sparks · +10 per 10 min read · +25 per reading day")
            message?.let { Text(it, style = ZeusTheme.type.caption, color = ZeusTheme.colors.muted) }
            SecondaryButton(
                label = "Share my Tome-Keeper",
                icon = Icons.Rounded.Share,
                onClick = {
                    val text = "Meet ${store.displayName}, my ${species.name} (${stage.label}) in ZeusReader! " +
                        "I have earned ${balance} Sparks by reading ${totalMinutes} minutes. ${species.emoji}"
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, text)
                    }
                    context.startActivity(Intent.createChooser(intent, "Share your Tome-Keeper"))
                }
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm), verticalArrangement = Arrangement.spacedBy(ZeusSpacing.xs)) {
            MascotCatalog.categories.forEach { cat ->
                ZeusChip(cat, category == cat, { category = cat; preview = null }, outline = category != cat)
            }
        }
        val items = MascotCatalog.items.filter {
            it.category == category && (it.category != "Signature" || it.mascotId == species.id || it.mascotId == null)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm), verticalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)) {
            items.forEach { item ->
                val unlocked = store.isUnlocked(item)
                val isEquipped = store.equippedItemId(item.category) == item.id
                SectionCard(
                    modifier = Modifier.size(width = ZeusSizes.gridCoverMin, height = ZeusSizes.heroMinHeight),
                    selected = isEquipped || preview?.id == item.id,
                    onClick = { preview = item }
                ) {
                    Text(item.emoji, style = ZeusTheme.type.display)
                    Text(item.name, style = ZeusTheme.type.label, color = ZeusTheme.colors.ink)
                    Eyebrow(
                        when {
                            isEquipped -> "Equipped"
                            unlocked -> "Unlocked · tap Equip"
                            else -> "⚡ ${item.costSparks} Sparks"
                        }
                    )
                    when {
                        isEquipped -> SecondaryButton("Remove", onClick = { store.unequip(item.category); refresh++ })
                        unlocked -> SecondaryButton("Equip", onClick = { store.equip(item); preview = null; refresh++ })
                        else -> SecondaryButton(
                            "Unlock",
                            onClick = {
                                message = if (store.unlock(item)) {
                                    store.equip(item)
                                    "${item.name} unlocked and equipped!"
                                } else {
                                    "Not enough Sparks yet — read ${((item.costSparks - balance) + 9) / 10 * 10} more minutes to earn them."
                                }
                                refresh++
                            }
                        )
                    }
                }
            }
        }
        Eyebrow("Live Try-On: tap any item to preview it on your companion above before unlocking.")
        SecondaryButton(label = "Back to library", onClick = onBack)
    }
}
