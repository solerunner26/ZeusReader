package com.solerunner26.zeusreader.ui.mascot

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.solerunner26.zeusreader.mascot.MascotCatalog
import com.solerunner26.zeusreader.mascot.MascotStage
import com.solerunner26.zeusreader.mascot.MascotStore
import com.solerunner26.zeusreader.mascot.OwlLook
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
import com.solerunner26.zeusreader.ui.components.rememberNavClearance
import com.solerunner26.zeusreader.ui.theme.ZeusShapes
import com.solerunner26.zeusreader.ui.theme.ZeusSizes
import com.solerunner26.zeusreader.ui.theme.ZeusSpacing
import com.solerunner26.zeusreader.ui.theme.ZeusTheme

/** Gradient stage holding the big interactive 3D owl. */
@Composable
fun MascotStageCard(look: OwlLook, modifier: Modifier = Modifier, hint: String = "Drag to turn Bolt around · double-tap to face you") {
    val c = ZeusTheme.colors
    GradientCard(
        modifier = modifier.fillMaxWidth().height(ZeusSizes.stage + ZeusSpacing.huge),
        padding = PaddingValues(ZeusSpacing.none)
    ) {
        OwlStage(look = look, modifier = Modifier.fillMaxSize().padding(top = ZeusSpacing.sm, bottom = ZeusSpacing.xl))
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = ZeusSpacing.sm)
                .clip(ZeusShapes.pill)
                .background(c.onAccent.copy(alpha = 0.18f))
                .padding(horizontal = ZeusSpacing.md, vertical = ZeusSpacing.xxs)
        ) {
            Text(hint, style = ZeusTheme.type.caption, color = c.onAccent, textAlign = TextAlign.Center)
        }
    }
}

/** First run: meet Bolt, give it a name, pick a feather colour. */
@Composable
fun MascotOnboardingScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    val store = remember { MascotStore(context) }
    var nickname by remember { mutableStateOf(store.nickname) }
    var plumage by remember { mutableStateOf(MascotCatalog.itemById("plume_classic")!!) }
    val c = ZeusTheme.colors
    val freePlumage = MascotCatalog.items.filter { it.category == MascotCatalog.PLUMAGE && store.isUnlocked(it) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = ZeusSpacing.gutter, vertical = ZeusSpacing.xl),
        verticalArrangement = Arrangement.spacedBy(ZeusSpacing.md)
    ) {
        Eyebrow("Meet your reading owl")
        Text("Hi, I'm ${nickname.ifBlank { MascotCatalog.NAME }}!", style = ZeusTheme.type.display, color = c.ink)
        Text(
            "I read along with you, keep your streak warm and grow wiser with every page. " +
                "Read to earn Sparks and dress me up — hats, glasses, capes and more.",
            style = ZeusTheme.type.body,
            color = c.muted
        )
        MascotStageCard(look = store.look(preview = plumage))
        if (freePlumage.size > 1) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)) {
                freePlumage.forEach { p -> ZeusChip(p.name, plumage.id == p.id, { plumage = p }, outline = plumage.id != p.id) }
            }
        }
        SectionCard(title = "Name your owl") {
            ZeusTextField(
                value = nickname,
                onValueChange = { nickname = it.take(24) },
                label = "Name (optional)",
                placeholder = MascotCatalog.NAME,
                modifier = Modifier.fillMaxWidth()
            )
            Text("You can rename and dress your owl anytime from the middle button.", style = ZeusTheme.type.caption, color = c.muted)
        }
        PrimaryButton(
            label = "Start reading together",
            onClick = {
                store.equip(plumage)
                store.rename(nickname)
                OwlFrames.lookVersion.intValue++
                onDone()
            },
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/** Bolt's home: big 3D owl, Sparks, evolution and the wardrobe (try on, unlock, wear). */
@Composable
fun TomeKeeperSanctuaryScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember { MascotStore(context) }
    var refresh by remember { mutableIntStateOf(0) }
    val stage = store.stage()
    val totalMinutes = store.totalReadingMinutes()
    val balance = remember(refresh) { store.sparkBalance() }
    var category by remember { mutableStateOf(MascotCatalog.categories.first()) }
    var preview by remember { mutableStateOf<WardrobeItem?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf(false) }
    var nickname by remember { mutableStateOf(store.nickname) }
    val c = ZeusTheme.colors
    val look = remember(refresh, preview) { store.look(preview) }
    val nextAt = stage.nextAtMinutes
    val progress = if (nextAt == null) 1f else (totalMinutes.toFloat() / nextAt).coerceIn(0f, 1f)

    fun changed() {
        refresh++
        OwlFrames.lookVersion.intValue++
    }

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
                Eyebrow("Your reading owl")
                Text(store.displayName, style = ZeusTheme.type.title, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${stage.label} · ${MascotCatalog.TITLE}", style = ZeusTheme.type.caption, color = c.muted)
            }
            CircleIconButton(
                icon = Icons.Rounded.Share,
                contentDescription = "Share my owl",
                onClick = {
                    val text = "Meet ${store.displayName}, my ${stage.label} reading owl in ZeusReader! " +
                        "I've read $totalMinutes minutes and earned $balance Sparks."
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, text)
                    }
                    context.startActivity(Intent.createChooser(intent, "Share your owl"))
                }
            )
        }
        MascotStageCard(look = look)
        preview?.let { p ->
            val unlocked = store.isUnlocked(p)
            SectionCard {
                Text("Trying on: ${p.name}", style = ZeusTheme.type.label, color = c.ink)
                Text(p.blurb, style = ZeusTheme.type.caption, color = c.muted)
                Row(horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)) {
                    PrimaryButton(
                        label = if (unlocked) "Wear it" else "Unlock · ${p.costSparks} Sparks",
                        onClick = {
                            message = if (unlocked || store.unlock(p)) {
                                store.equip(p)
                                preview = null
                                changed()
                                "${p.name} is on!"
                            } else {
                                "Not enough Sparks yet — about ${((p.costSparks - balance) + 9) / 10 * 10} more reading minutes."
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                    SecondaryButton("Cancel", { preview = null }, modifier = Modifier.weight(1f))
                }
            }
        }
        message?.let { Text(it, style = ZeusTheme.type.label, color = c.accentInk) }
        Row(horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)) {
            MetricCard(value = "$balance", label = "Sparks", icon = Icons.Rounded.AutoAwesome, modifier = Modifier.weight(1f))
            MetricCard(value = "$totalMinutes", label = "Minutes read", icon = Icons.Rounded.Schedule, modifier = Modifier.weight(1f))
        }
        SectionCard(title = "Growing wiser") {
            ProgressBar(progress = progress)
            Text(
                if (nextAt == null) "${store.displayName} is a Sage of Olympus — fully grown!"
                else "$totalMinutes of $nextAt reading minutes to become ${if (stage == MascotStage.HATCHLING) "a Scholar" else "a Sage of Olympus"}.",
                style = ZeusTheme.type.body,
                color = c.ink
            )
            Text("+10 Sparks for every 10 minutes you read, +25 for each reading day.", style = ZeusTheme.type.caption, color = c.muted)
        }
        SectionHeader("Wardrobe")
        Text("Tap an item to try it on the 3D owl, then wear or unlock it.", style = ZeusTheme.type.caption, color = c.muted)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)) {
            MascotCatalog.categories.forEach { cat ->
                ZeusChip(cat, category == cat, { category = cat; preview = null }, outline = category != cat)
            }
        }
        MascotCatalog.items.filter { it.category == category }.chunked(2).forEach { rowItems ->
            Row(horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)) {
                rowItems.forEach { item ->
                    WardrobeTile(
                        item = item,
                        store = store,
                        refresh = refresh,
                        previewing = preview?.id == item.id,
                        onTry = { preview = item; message = null },
                        onRemove = { store.unequip(item.category); preview = null; changed() },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (rowItems.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        SectionCard(title = "Name") {
            if (renaming) {
                ZeusTextField(value = nickname, onValueChange = { nickname = it.take(24) }, placeholder = MascotCatalog.NAME, modifier = Modifier.fillMaxWidth())
                PrimaryButton("Save name", { store.rename(nickname); renaming = false; changed() }, modifier = Modifier.fillMaxWidth())
            } else {
                SecondaryButton("Rename ${store.displayName}", { renaming = true }, modifier = Modifier.fillMaxWidth())
            }
        }
        SecondaryButton(label = "Back", onClick = onBack, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun WardrobeTile(
    item: WardrobeItem,
    store: MascotStore,
    refresh: Int,
    previewing: Boolean,
    onTry: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = ZeusTheme.colors
    val unlocked = remember(refresh) { store.isUnlocked(item) }
    val worn = remember(refresh) { store.equippedItemId(item.category) == item.id }
    // Each tile shows Bolt actually wearing just this item.
    val thumb = remember(item.id) {
        when {
            item.palette != null -> OwlLook(palette = item.palette)
            item.category == MascotCatalog.AURA -> OwlLook(aura = item.id)
            else -> OwlLook(layers = listOf(item.id))
        }
    }
    SectionCard(
        modifier = modifier.semantics { stateDescription = if (worn) "Wearing" else if (unlocked) "Unlocked" else "Locked" },
        selected = worn || previewing,
        onClick = onTry
    ) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            OwlMascot(
                size = ZeusSizes.mascotMedium,
                look = thumb,
                float = false,
                showAura = item.category == MascotCatalog.AURA,
                crop = item.category == MascotCatalog.EYES
            )
        }
        Text(item.name, style = ZeusTheme.type.label, color = c.ink, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            when {
                worn -> "Wearing"
                unlocked -> "Unlocked · tap to try"
                else -> "⚡ ${item.costSparks} Sparks"
            },
            style = ZeusTheme.type.caption,
            color = if (worn) c.accentInk else c.muted
        )
        if (worn && item.category != MascotCatalog.PLUMAGE) {
            SecondaryButton("Take off", onRemove, modifier = Modifier.fillMaxWidth())
        }
    }
}
