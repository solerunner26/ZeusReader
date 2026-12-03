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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Schedule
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.solerunner26.zeusreader.mascot.MascotCatalog
import com.solerunner26.zeusreader.mascot.MascotSpecies
import com.solerunner26.zeusreader.mascot.MascotStage
import com.solerunner26.zeusreader.mascot.MascotStore
import com.solerunner26.zeusreader.mascot.WardrobeItem
import com.solerunner26.zeusreader.ui.components.CircleIconButton
import com.solerunner26.zeusreader.ui.components.Eyebrow
import com.solerunner26.zeusreader.ui.components.GradientCard
import com.solerunner26.zeusreader.ui.components.MetricCard
import com.solerunner26.zeusreader.ui.components.PrimaryButton
import com.solerunner26.zeusreader.ui.components.ProgressBar
import com.solerunner26.zeusreader.ui.components.SecondaryButton
import com.solerunner26.zeusreader.ui.components.SectionCard
import com.solerunner26.zeusreader.ui.components.SectionHeader
import com.solerunner26.zeusreader.ui.components.ZeusChip
import com.solerunner26.zeusreader.ui.components.ZeusTextField
import com.solerunner26.zeusreader.ui.components.floating
import com.solerunner26.zeusreader.ui.components.rememberNavClearance
import com.solerunner26.zeusreader.ui.theme.ZeusShapes
import com.solerunner26.zeusreader.ui.theme.ZeusSizes
import com.solerunner26.zeusreader.ui.theme.ZeusSpacing
import com.solerunner26.zeusreader.ui.theme.ZeusTheme

/**
 * The Tome-Keeper stage: a gradient sanctuary scene where the companion is
 * BIG — floating over its pedestal, wearing its socket accessories.
 * Drag spins 0–360°, pinch zooms 0.8–1.5×, double-tap resets.
 */
@Composable
fun MascotStage(
    species: MascotSpecies,
    stage: MascotStage,
    equipped: List<WardrobeItem>,
    modifier: Modifier = Modifier,
    showHint: Boolean = true
) {
    val c = ZeusTheme.colors
    var rotation by remember(species.id) { mutableFloatStateOf(0f) }
    var zoom by remember { mutableFloatStateOf(1f) }
    val stageScale = when (stage) {
        MascotStage.HATCHLING -> 1f
        MascotStage.FLEDGLING -> 1.12f
        MascotStage.MYTHIC -> 1.26f
    }
    GradientCard(
        modifier = modifier
            .fillMaxWidth()
            .height(ZeusSizes.stage + ZeusSpacing.huge),
        padding = PaddingValues(ZeusSpacing.none)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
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
                }
        ) {
            // Pedestal the companion floats over (its Aura item sits here).
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = ZeusSpacing.xxl)
                    .width(ZeusSizes.mascotLarge + ZeusSizes.mascotLarge)
                    .height(ZeusSpacing.xl)
                    .clip(ZeusShapes.pill)
                    .background(c.onAccent.copy(alpha = 0.25f))
            )
            equipped.firstOrNull { it.category == "Auras" }?.let { aura ->
                Text(
                    aura.emoji,
                    style = ZeusTheme.type.title,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = ZeusSpacing.xxxl)
                )
            }
            // The companion + its worn sockets, spinning together.
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(ZeusSizes.mascotLarge + ZeusSizes.mascotMedium)
                    .graphicsLayer {
                        rotationY = rotation
                        scaleX = zoom * stageScale
                        scaleY = zoom * stageScale
                        cameraDistance = 14f * density
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    species.emoji,
                    style = ZeusTheme.type.mascot,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.floating()
                )
                equipped.firstOrNull { it.category == "Headwear" }?.let {
                    SocketChip(it.emoji, Modifier.align(Alignment.TopCenter))
                }
                equipped.firstOrNull { it.category == "Eyewear" }?.let {
                    SocketChip(it.emoji, Modifier.align(Alignment.Center))
                }
                equipped.firstOrNull { it.category == "Neck & Capes" }?.let {
                    SocketChip(
                        it.emoji,
                        Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = ZeusSpacing.sm)
                    )
                }
                equipped.firstOrNull { it.category == "Relics" }?.let {
                    SocketChip(it.emoji, Modifier.align(Alignment.BottomEnd))
                }
                equipped.firstOrNull { it.category == "Signature" }?.let {
                    SocketChip(it.emoji, Modifier.align(Alignment.BottomStart))
                }
            }
            if (showHint) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = ZeusSpacing.sm)
                        .clip(ZeusShapes.pill)
                        .background(c.onAccent.copy(alpha = 0.18f))
                        .padding(horizontal = ZeusSpacing.md, vertical = ZeusSpacing.xxs)
                ) {
                    Text(
                        "Drag to spin · pinch to zoom · double-tap to reset",
                        style = ZeusTheme.type.caption,
                        color = c.onAccent
                    )
                }
            }
        }
    }
}

/** A worn item shown as a charm on the companion. */
@Composable
private fun SocketChip(emoji: String, modifier: Modifier = Modifier) {
    val c = ZeusTheme.colors
    Box(
        modifier = modifier
            .size(ZeusSizes.iconBox)
            .shadow(ZeusSizes.shadowLift, ZeusShapes.circle)
            .clip(ZeusShapes.circle)
            .background(c.card),
        contentAlignment = Alignment.Center
    ) {
        Text(emoji, style = ZeusTheme.type.headline)
    }
}

@Composable
fun MascotOnboardingScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    val store = remember { MascotStore(context) }
    var index by remember { mutableIntStateOf(0) }
    var nickname by remember { mutableStateOf("") }
    val selected = MascotCatalog.species[index]
    val c = ZeusTheme.colors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = ZeusSpacing.gutter, vertical = ZeusSpacing.xl),
        verticalArrangement = Arrangement.spacedBy(ZeusSpacing.md)
    ) {
        Eyebrow("Choose your Tome-Keeper")
        Text("A companion for every page", style = ZeusTheme.type.display, color = c.ink)
        Text(
            "The more you read, the more Sparks you earn — dress your companion, watch it evolve, and never read alone again.",
            style = ZeusTheme.type.body,
            color = c.muted
        )
        MascotStage(species = selected, stage = MascotStage.HATCHLING, equipped = emptyList())
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircleIconButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Previous companion",
                onClick = { index = (index - 1 + MascotCatalog.species.size) % MascotCatalog.species.size }
            )
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(selected.name, style = ZeusTheme.type.title, color = c.ink, textAlign = TextAlign.Center)
                Text(selected.title, style = ZeusTheme.type.caption, color = c.muted, textAlign = TextAlign.Center)
            }
            CircleIconButton(
                icon = Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = "Next companion",
                onClick = { index = (index + 1) % MascotCatalog.species.size }
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center
        ) {
            MascotCatalog.species.forEachIndexed { i, _ ->
                Box(
                    modifier = Modifier
                        .padding(horizontal = ZeusSpacing.xxs)
                        .size(if (i == index) ZeusSizes.iconSm else ZeusSizes.iconXs)
                        .clip(ZeusShapes.circle)
                        .background(if (i == index) c.accent else c.line)
                )
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)) {
            itemsIndexed(MascotCatalog.species) { i, species ->
                SectionCard(
                    modifier = Modifier.width(ZeusSizes.gridCoverCompact + ZeusSpacing.lg),
                    selected = i == index,
                    onClick = { index = i }
                ) {
                    Text(
                        species.emoji,
                        style = ZeusTheme.type.display,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        species.name,
                        style = ZeusTheme.type.label,
                        color = c.ink,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
        SectionCard(title = "Make it yours") {
            ZeusTextField(
                value = nickname,
                onValueChange = { nickname = it },
                label = "Nickname (optional)",
                placeholder = selected.name,
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                "You can switch companions and rename them anytime from the Me tab.",
                style = ZeusTheme.type.caption,
                color = c.muted
            )
        }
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
    val c = ZeusTheme.colors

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
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Eyebrow("Tome-Keeper Sanctuary")
                Text(store.displayName, style = ZeusTheme.type.title, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${species.name} · ${stage.label}", style = ZeusTheme.type.caption, color = c.muted)
            }
            CircleIconButton(
                icon = Icons.Rounded.Share,
                contentDescription = "Share my Tome-Keeper",
                onClick = {
                    val text = "Meet ${store.displayName}, my ${species.name} (${stage.label}) in ZeusReader! " +
                        "I have earned $balance Sparks by reading $totalMinutes minutes. ${species.emoji}"
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, text)
                    }
                    context.startActivity(Intent.createChooser(intent, "Share your Tome-Keeper"))
                }
            )
        }
        MascotStage(species = species, stage = stage, equipped = equipped)
        Row(horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)) {
            MetricCard(
                value = "$balance",
                label = "Sparks balance",
                icon = Icons.Rounded.AutoAwesome,
                modifier = Modifier.weight(1f)
            )
            MetricCard(
                value = "$totalMinutes",
                label = "Minutes read",
                icon = Icons.Rounded.Schedule,
                modifier = Modifier.weight(1f)
            )
            MetricCard(
                value = "${stage.ordinal + 1}",
                label = stage.label,
                icon = Icons.Rounded.AutoAwesome,
                modifier = Modifier.weight(1f)
            )
        }
        SectionCard(title = "Evolution") {
            ProgressBar(progress = progress)
            Text(
                if (nextAt == null) "Fully evolved — Mythic Ascendant! Nothing shines brighter."
                else "$totalMinutes of $nextAt reading minutes to become ${if (stage == MascotStage.HATCHLING) "Fledgling" else "Mythic Ascendant"}.",
                style = ZeusTheme.type.body,
                color = c.ink
            )
            Text(
                "Earn +10 Sparks per 10 minutes of real reading and +25 for every reading day.",
                style = ZeusTheme.type.caption,
                color = c.muted
            )
            message?.let {
                Text(it, style = ZeusTheme.type.label, color = c.accentInk)
            }
        }
        SectionHeader("Wardrobe")
        Text(
            "Tap any item to try it on your companion first. Unlock the ones you love with Sparks.",
            style = ZeusTheme.type.caption,
            color = c.muted
        )
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)
        ) {
            MascotCatalog.categories.forEach { cat ->
                ZeusChip(cat, category == cat, { category = cat; preview = null }, outline = category != cat)
            }
        }
        val items = MascotCatalog.items.filter {
            it.category == category && (it.category != "Signature" || it.mascotId == species.id || it.mascotId == null)
        }
        items.chunked(2).forEach { rowItems ->
            Row(horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)) {
                rowItems.forEach { item ->
                    val unlocked = store.isUnlocked(item)
                    val isEquipped = store.equippedItemId(item.category) == item.id
                    SectionCard(
                        modifier = Modifier.weight(1f),
                        selected = isEquipped || preview?.id == item.id,
                        onClick = { preview = item }
                    ) {
                        Text(item.emoji, style = ZeusTheme.type.display)
                        Text(
                            item.name,
                            style = ZeusTheme.type.label,
                            color = c.ink,
                            minLines = 2,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            when {
                                isEquipped -> "On your companion"
                                unlocked -> "Unlocked"
                                else -> "⚡ ${item.costSparks} Sparks"
                            },
                            style = ZeusTheme.type.caption,
                            color = if (isEquipped) c.accentInk else c.muted
                        )
                        when {
                            isEquipped -> SecondaryButton(
                                "Remove",
                                onClick = { store.unequip(item.category); preview = null; refresh++ },
                                modifier = Modifier.fillMaxWidth()
                            )
                            unlocked -> SecondaryButton(
                                "Equip",
                                onClick = { store.equip(item); preview = null; refresh++ },
                                modifier = Modifier.fillMaxWidth()
                            )
                            else -> SecondaryButton(
                                "Unlock",
                                onClick = {
                                    message = if (store.unlock(item)) {
                                        store.equip(item)
                                        "${item.name} unlocked and equipped!"
                                    } else {
                                        "Not enough Sparks yet — read ${((item.costSparks - balance) + 9) / 10 * 10} more minutes to earn them."
                                    }
                                    preview = null
                                    refresh++
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
                if (rowItems.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        SecondaryButton(label = "Back", onClick = onBack, modifier = Modifier.fillMaxWidth())
    }
}
