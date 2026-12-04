package com.solerunner26.zeusreader.ui.online

import android.content.Intent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.runtime.mutableStateListOf
import com.solerunner26.zeusreader.sync.TransferJobDto
import com.solerunner26.zeusreader.ui.components.TextAction
import com.solerunner26.zeusreader.ui.components.ZeusChip
import androidx.compose.material3.Text
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.solerunner26.zeusreader.reader.prefs.AppUiConfig
import com.solerunner26.zeusreader.ui.components.CircleIconButton
import com.solerunner26.zeusreader.ui.components.SecondaryButton
import com.solerunner26.zeusreader.ui.components.SectionCard
import com.solerunner26.zeusreader.ui.components.Eyebrow
import com.solerunner26.zeusreader.ui.components.PrimaryButton
import com.solerunner26.zeusreader.ui.components.ZeusBottomSheet
import com.solerunner26.zeusreader.ui.components.ZeusDialog
import com.solerunner26.zeusreader.ui.components.ZeusLinearProgress
import com.solerunner26.zeusreader.ui.components.MenuRow
import com.solerunner26.zeusreader.ui.components.SectionHeader
import com.solerunner26.zeusreader.ui.components.ZeusTextField
import com.solerunner26.zeusreader.ui.components.ZeusTopBar
import com.solerunner26.zeusreader.ui.components.rememberNavBarClearance
import com.solerunner26.zeusreader.ui.theme.ZeusSizes
import com.solerunner26.zeusreader.ui.theme.ZeusSpacing
import com.solerunner26.zeusreader.ui.theme.ZeusTheme

/**
 * Online Books (SLUM connector UI). Layout only — all behaviour stays in [OnlineAcquisitionViewModel].
 *
 * Search → results grouped per book → "Download" asks for the format (EPUB / PDF / best available). The
 * asked-for format is used when the book has it, otherwise the best format ZeusReader can read. Once the
 * server has the file it downloads to the phone by itself. The page only shows what is in progress;
 * searches and finished/failed transfers live under History, which has a Clear button.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnlineAcquisitionScreen(
    viewModel: OnlineAcquisitionViewModel,
    onBack: () -> Unit,
    @Suppress("UNUSED_PARAMETER") uiConfig: AppUiConfig = AppUiConfig(),
    @Suppress("UNUSED_PARAMETER") darkTheme: Boolean = isSystemInDarkTheme(),
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val history = remember(context) { OnlineHistoryStore(context) }
    var historyVersion by remember { mutableStateOf(0) }
    var showPairingDialog by remember { mutableStateOf(false) }
    var showServerSettings by remember { mutableStateOf(false) }
    var showHistorySheet by remember { mutableStateOf(false) }
    var pairingJsonInput by remember { mutableStateOf("") }
    var tokenVisible by remember { mutableStateOf(false) }
    var formatFor by remember { mutableStateOf<BookGroup?>(null) }
    val autoDownloadKeys = remember { mutableStateListOf<String>() }
    var searchedThisVisit by remember { mutableStateOf(false) }

    val colors = ZeusTheme.colors
    val type = ZeusTheme.type
    val cleared = remember(historyVersion) { history.clearedJobIds() }
    val active = state.transfers.filter { isActiveTransfer(it) && it.job_id !in cleared }
    val finished = state.transfers.filter { !isActiveTransfer(it) && it.job_id !in cleared }
    val books = remember(state.searchResults) { groupBooks(state.searchResults) }
    var searchElapsedSec by remember { mutableIntStateOf(0) }
    LaunchedEffect(state.isSearching) {
        if (state.isSearching) {
            searchElapsedSec = 0
            while (true) {
                kotlinx.coroutines.delay(1_000L)
                searchElapsedSec += 1
            }
        }
    }
    val search = {
        if (!state.isSearching && state.query.isNotBlank()) {
            history.addQuery(state.query)
            historyVersion++
            searchedThisVisit = true
            viewModel.searchOnline()
        }
    }

    // Finished downloads go to History.
    LaunchedEffect(state.downloadHistory) {
        state.downloadHistory.forEach { history.addEntry(it, "In your Library") }
        if (state.downloadHistory.isNotEmpty()) historyVersion++
    }
    // Books you asked for download to the phone as soon as the server has them.
    LaunchedEffect(state.transfers, state.activeProgressPercent) {
        if (state.activeProgressPercent != null) return@LaunchedEffect
        state.transfers.firstOrNull { it.idempotency_key in autoDownloadKeys && it.state == "ReadyOnServer" }?.let { job ->
            autoDownloadKeys.remove(job.idempotency_key)
            viewModel.downloadToPhone(job)
        }
    }
    // While the server is still fetching, check back every few seconds.
    val waiting = active.any { it.state == "Queued" || it.state == "Downloading" }
    LaunchedEffect(waiting) {
        while (waiting) {
            kotlinx.coroutines.delay(POLL_MS)
            viewModel.checkServerAndLoad()
        }
    }

    Column(modifier = modifier.fillMaxSize().statusBarsPadding()) {
        ZeusTopBar(
            title = "Online books",
            subtitle = when (state.isConnected) {
                true -> "Connected to your relay"
                false -> "Relay offline — check server settings"
                null -> "Search open catalogues"
            },
            onBack = onBack
        ) {
            CircleIconButton(Icons.Rounded.History, "History", { showHistorySheet = true }, badge = finished.isNotEmpty())
            CircleIconButton(Icons.Rounded.Tune, "Server settings", { showServerSettings = !showServerSettings })
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("online_acquisition_screen"),
            contentPadding = PaddingValues(start = ZeusSpacing.gutter, end = ZeusSpacing.gutter, bottom = rememberNavBarClearance()),
            verticalArrangement = Arrangement.spacedBy(ZeusSpacing.md)
        ) {
            item(key = "search") {
                SectionCard(selected = true) {
                    ZeusTextField(
                        value = state.query,
                        onValueChange = viewModel::updateQuery,
                        placeholder = "Title by Author — e.g. Dune by Frank Herbert",
                        leadingIcon = Icons.Rounded.Search,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { search() }),
                        modifier = Modifier.fillMaxWidth()
                    )
                    var preferred by remember { mutableStateOf(history.preferredFormat) }
                    Eyebrow("Format I want")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm), verticalArrangement = Arrangement.spacedBy(ZeusSpacing.xs)) {
                        FormatChoice.entries.forEach { f ->
                            ZeusChip(f.label, preferred == f, { preferred = f; history.preferredFormat = f; historyVersion++ }, outline = preferred != f)
                        }
                    }
                    if (state.isSearching) {
                        NeonSearchingButton(elapsedSec = searchElapsedSec)
                    } else {
                        PrimaryButton(
                            label = "Search online",
                            icon = Icons.Rounded.Search,
                            leadingIcon = true,
                            onClick = search,
                            enabled = state.query.isNotBlank(),
                            height = ZeusSpacing.secondaryButtonHeight + ZeusSpacing.xs,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            if (showServerSettings || state.isConnected != true) {
                item(key = "server") {
                    SectionCard(title = "Server settings · saved permanently on this phone") {
                        ZeusTextField(
                            value = state.serverUrl,
                            onValueChange = { viewModel.updateServerConfig(it, state.pairingToken) },
                            label = "Server URL",
                            leadingIcon = Icons.Rounded.Link,
                            modifier = Modifier.fillMaxWidth()
                        )
                        ZeusTextField(
                            value = state.pairingToken,
                            onValueChange = { viewModel.updateServerConfig(state.serverUrl, it) },
                            label = "Pairing token",
                            visualTransformation = if (tokenVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            trailing = {
                                CircleIconButton(
                                    icon = if (tokenVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = if (tokenVisible) "Hide token" else "Show token",
                                    onClick = { tokenVisible = !tokenVisible },
                                    size = ZeusSizes.avatar - ZeusSpacing.xs
                                )
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (state.pairingToken.trim() == ServerConfigStore.PUBLIC_TOKEN) {
                            Text(
                                "Saved. Note: this is the old public token, so anyone could use your relay. " +
                                    "For privacy, set your own token on the relay and paste it here.",
                                style = ZeusTheme.type.caption,
                                color = ZeusTheme.colors.muted
                            )
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm),
                            verticalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)
                        ) {
                            SecondaryButton("Reconnect", viewModel::checkServerAndLoad, icon = Icons.Rounded.Refresh)
                            SecondaryButton("Sync now", viewModel::syncPassagesNow, icon = Icons.Rounded.Sync)
                            SecondaryButton("Paste QR JSON", { showPairingDialog = true }, icon = Icons.Rounded.QrCode2)
                            SecondaryButton("Backup data", viewModel::backupToServer, icon = Icons.Rounded.Backup)
                        }
                        state.slumStatus?.let { slum ->
                            Eyebrow(
                                text = "Catalogue: ${slum.providers.size} sources tracked" + if (slum.stale) " · cached" else "",
                                accent = true
                            )
                        }
                    }
                }
            }

            state.activeActionLabel?.let { label ->
                item(key = "active") {
                    SectionCard {
                        val pct = state.activeProgressPercent
                        Text(
                            text = if (pct != null) "$label · $pct% · ${state.activeElapsedSeconds}s" else "$label · ${state.activeElapsedSeconds}s",
                            style = type.label,
                            color = colors.accentInk
                        )
                        ZeusLinearProgress(progress = pct?.let { it / 100f })
                    }
                }
            }

            state.statusMessage?.takeIf { searchedThisVisit || state.activeActionLabel != null || state.isConnected == false }?.let { msg ->
                item(key = "status") {
                    Text(msg, style = type.caption, color = colors.muted, modifier = androidx.compose.ui.Modifier.semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite })
                }
            }

            if (active.isNotEmpty()) {
                item(key = "transfers_header") { SectionHeader(title = "In progress · ${active.size}") }
                itemsIndexed(active, key = { idx, job -> "${idx}_${job.job_id}" }) { _, job ->
                    SectionCard {
                        MenuRow(
                            title = job.title,
                            subtitle = "${transferLabel(job)} · ${job.format.uppercase()}",
                            icon = Icons.Rounded.Download
                        ) {
                            CircleIconButton(Icons.Rounded.Close, "Remove from this page", {
                                history.clearJobs(listOf(job.job_id))
                                historyVersion++
                            })
                        }
                        ZeusLinearProgress(progress = job.progress_percent / 100f)
                        Row(horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)) {
                            if (job.state == "NeedsBrowser" && !job.browser_url.isNullOrBlank()) {
                                SecondaryButton(
                                    label = "Continue in browser",
                                    icon = Icons.Rounded.OpenInBrowser,
                                    onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, job.browser_url.toUri())) }
                                )
                            }
                            if (job.state == "ReadyOnServer") {
                                val isDownloading = state.activeProgressPercent != null
                                PrimaryButton(
                                    label = if (isDownloading) "Downloading ${state.activeProgressPercent}%" else "Download to phone",
                                    icon = Icons.Rounded.Download,
                                    leadingIcon = true,
                                    onClick = { viewModel.downloadToPhone(job) },
                                    enabled = !isDownloading,
                                    height = ZeusSpacing.secondaryButtonHeight,
                                    shine = false,
                                    modifier = Modifier.weight(1f)
                                )
                            } else {
                                SecondaryButton("Cancel", { viewModel.cancelTransfer(job.job_id) }, icon = Icons.Rounded.Cancel, danger = true)
                            }
                        }
                    }
                }
            }

            if (books.isNotEmpty()) {
                item(key = "results_header") { SectionHeader(title = "Books found · ${books.size}") }
                itemsIndexed(books, key = { idx, book -> "${idx}_${book.key}" }) { _, book ->
                    val busy = state.queuingKey != null && book.editions.any { it.idempotency_key == state.queuingKey }
                    SectionCard {
                        MenuRow(
                            title = book.title,
                            subtitle = book.authors.joinToString().ifBlank { "Unknown author" },
                            icon = Icons.Rounded.MenuBook
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.xs), verticalArrangement = Arrangement.spacedBy(ZeusSpacing.xs)) {
                            book.formats.forEach { f ->
                                Eyebrow(text = if (isReadableFormat(f)) f.uppercase() else "${f.uppercase()} (can't open)", accent = isReadableFormat(f))
                            }
                        }
                        PrimaryButton(
                            label = if (busy) "Asking the server… ${state.activeElapsedSeconds}s" else {
                                val want = remember(historyVersion) { history.preferredFormat }
                                val pick = pickEdition(book.editions, want)
                                when {
                                    want == FormatChoice.MOBI && book.formats.contains("mobi") -> "Get MOBI link"
                                    pick != null && pick.exact && want != FormatChoice.ANY -> "Download ${want.label}"
                                    pick != null -> "Download (${want.label} not found)"
                                    else -> "Download"
                                }
                            },
                            icon = Icons.Rounded.Download,
                            leadingIcon = true,
                            onClick = {
                                // Your format when the book has it — no extra question; otherwise show the choices.
                                val want = history.preferredFormat
                                val pick = pickEdition(book.editions, want)
                                when {
                                    pick != null && pick.exact && isReadableFormat(pick.edition.format) -> {
                                        autoDownloadKeys.add(pick.edition.idempotency_key)
                                        viewModel.queueDownload(pick.edition)
                                    }
                                    want == FormatChoice.MOBI && book.editions.any { it.format.equals("mobi", true) } -> {
                                        val mobi = book.editions.first { it.format.equals("mobi", true) }
                                        context.startActivity(Intent(Intent.ACTION_VIEW, mobi.download_url.toUri()))
                                    }
                                    else -> formatFor = book
                                }
                            },
                            enabled = state.queuingKey == null && state.activeProgressPercent == null,
                            height = ZeusSpacing.secondaryButtonHeight,
                            shine = false,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            } else if (!state.isSearching && active.isEmpty()) {
                item(key = "recent") {
                    val recent = remember(historyVersion) { history.recentQueries() }
                    if (recent.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)) {
                            Eyebrow("Search again")
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm), verticalArrangement = Arrangement.spacedBy(ZeusSpacing.xs)) {
                                recent.take(6).forEach { q -> ZeusChip(q, false, { viewModel.updateQuery(q) }, outline = true) }
                            }
                        }
                    }
                }
            }
        }
    }

    formatFor?.let { book ->
        var choice by remember(book.key) { mutableStateOf(history.preferredFormat) }
        val pick = pickEdition(book.editions, choice)
        ZeusBottomSheet(onDismissRequest = { formatFor = null }, title = "Which format?", subtitle = book.title) {
            FormatChoice.entries.forEach { option ->
                val has = option.ext == null || book.formats.contains(option.ext)
                val fallback = pickEdition(book.editions, option)
                MenuRow(
                    title = option.label,
                    subtitle = when {
                        option.ext == null -> fallback?.let { "Gets ${it.edition.format.uppercase()}, the best one ZeusReader can open" } ?: "No readable format found"
                        has -> "Available"
                        fallback != null -> "Not found — ${fallback.edition.format.uppercase()} will be downloaded instead"
                        else -> "Not found"
                    },
                    icon = if (choice == option) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    onClick = { choice = option }
                )
            }
            val unreadable = book.editions.filterNot { isReadableFormat(it.format) }
            if (unreadable.isNotEmpty()) {
                SecondaryButton("Open ${unreadable.first().format.uppercase()} link in browser", {
                    context.startActivity(Intent(Intent.ACTION_VIEW, unreadable.first().download_url.toUri()))
                    formatFor = null
                }, icon = Icons.Rounded.OpenInBrowser, modifier = Modifier.fillMaxWidth())
            }
            PrimaryButton(
                label = pick?.let { "Download ${it.edition.format.uppercase()}" } ?: "Nothing ZeusReader can open",
                icon = Icons.Rounded.Download,
                leadingIcon = true,
                enabled = pick != null,
                onClick = {
                    val chosen = pick ?: return@PrimaryButton
                    history.preferredFormat = choice
                    autoDownloadKeys.add(chosen.edition.idempotency_key)
                    viewModel.queueDownload(chosen.edition)
                    formatFor = null
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    if (showHistorySheet) {
        val queries = remember(historyVersion) { history.recentQueries() }
        val entries = remember(historyVersion) { history.entries() }
        ZeusBottomSheet(
            onDismissRequest = { showHistorySheet = false },
            title = "History",
            subtitle = "Searches and finished downloads",
            headerAction = {
                TextAction("Clear", {
                    history.clearAll(finished.map { it.job_id } + state.downloadHistory.map { it.job_id })
                    historyVersion++
                })
            }
        ) {
            if (queries.isEmpty() && entries.isEmpty() && finished.isEmpty()) {
                Text("Nothing here yet. Books you download appear directly in your Library.", style = type.body, color = colors.muted)
            }
            if (queries.isNotEmpty()) {
                Eyebrow("Searches")
                queries.forEach { q ->
                    MenuRow(title = q, icon = Icons.Rounded.Search, chevron = true, onClick = {
                        viewModel.updateQuery(q)
                        showHistorySheet = false
                    })
                }
            }
            if (entries.isNotEmpty() || finished.isNotEmpty()) {
                Eyebrow("Downloads")
                entries.forEach { e -> MenuRow(title = e.title, subtitle = "${e.format.uppercase()} · ${e.state}", icon = Icons.Rounded.MenuBook) }
                finished.forEach { job ->
                    MenuRow(title = job.title, subtitle = "${job.format.uppercase()} · ${transferLabel(job)}", icon = Icons.Rounded.Download) {
                        if (job.state == "Failed" || job.state == "Cancelled") {
                            SecondaryButton("Retry", { viewModel.retryTransfer(job.job_id); showHistorySheet = false }, icon = Icons.Rounded.Refresh)
                        }
                    }
                }
            }
        }
    }

    if (showPairingDialog) {
        ZeusDialog(
            onDismissRequest = { showPairingDialog = false },
            title = "Paste pairing QR payload",
            confirmLabel = "Apply",
            onConfirm = {
                viewModel.applyPairingPayload(pairingJsonInput)
                showPairingDialog = false
            }
        ) {
            ZeusTextField(
                value = pairingJsonInput,
                onValueChange = { pairingJsonInput = it },
                label = "{\"url\":\"https://…\",\"token\":\"…\"}",
                singleLine = false,
                minLines = 3,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

private const val POLL_MS = 6_000L

private fun transferLabel(job: TransferJobDto): String = when (job.state) {
    "Queued" -> "Waiting on the server"
    "Downloading" -> "Server is fetching · ${job.progress_percent}%"
    "ReadyOnServer" -> "Ready to download"
    "NeedsBrowser" -> "Needs one step in the browser"
    "Failed" -> job.error_message?.let { "Failed · $it" } ?: "Failed"
    "Cancelled" -> "Cancelled"
    else -> job.state
}


/**
 * Unmissable "we are working on it" state for slow shadow-library servers:
 * a rotating neon ring around a spinner, live elapsed seconds, and a polite
 * live-region announcement so nobody wonders whether the page is stuck.
 */
@Composable
private fun NeonSearchingButton(elapsedSec: Int) {
    val c = ZeusTheme.colors
    val transition = rememberInfiniteTransition(label = "neon_search")
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 1400, easing = LinearEasing), RepeatMode.Restart),
        label = "neon_rotation"
    )
    val pulse by transition.animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 700, easing = LinearEasing), RepeatMode.Reverse),
        label = "neon_pulse"
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Canvas(
                modifier = Modifier
                    .size(ZeusSizes.avatarXl)
                    .rotate(rotation)
            ) {
                drawArc(
                    color = c.accent,
                    startAngle = 20f,
                    sweepAngle = 130f,
                    useCenter = false,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                        width = ZeusSpacing.xsPlus.toPx(),
                        cap = StrokeCap.Round
                    ),
                    alpha = pulse
                )
                drawArc(
                    color = c.glow,
                    startAngle = 200f,
                    sweepAngle = 110f,
                    useCenter = false,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                        width = ZeusSpacing.xsPlus.toPx(),
                        cap = StrokeCap.Round
                    ),
                    alpha = pulse
                )
            }
            CircularProgressIndicator(
                color = c.accent,
                trackColor = c.glow,
                modifier = Modifier.size(ZeusSizes.avatar)
            )
        }
        Text(
            "Searching the libraries… ${elapsedSec}s",
            style = ZeusTheme.type.headline,
            color = c.ink
        )
        Text(
            "Slow servers can take up to a minute. Please keep waiting — we will show your books here.",
            style = ZeusTheme.type.caption,
            color = c.muted
        )
        ZeusLinearProgress()
    }
}
