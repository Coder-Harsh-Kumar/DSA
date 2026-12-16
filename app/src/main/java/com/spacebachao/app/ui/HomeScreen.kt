package com.spacebachao.app.ui

import com.spacebachao.app.ads.Ads
import androidx.compose.runtime.collectAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.animation.animateContentSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.activity.compose.BackHandler
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.spacebachao.app.AppViewModel
import com.spacebachao.app.data.Tier
import com.spacebachao.app.wholeGb
import com.spacebachao.app.UiState
import com.spacebachao.app.data.Kind
import com.spacebachao.app.data.MediaFile
import com.spacebachao.app.data.Mode
import com.spacebachao.app.formatDuration
import com.spacebachao.app.readableSize
import com.spacebachao.app.ui.theme.LocalPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.abs


/** Grid item under a touch point (works with content padding). */
private fun LazyGridState.keyAt(pos: Offset): Any? {
    val info = layoutInfo
    val y = pos.y.toInt() + info.viewportStartOffset
    val row = info.visibleItemsInfo.filter { y >= it.offset.y && y < it.offset.y + it.size.height }
    if (row.isEmpty()) return null
    return row.minByOrNull { abs(it.offset.x + it.size.width / 2 - pos.x.toInt()) }?.key
}

@Composable
fun HomeScreen(
    state: UiState,
    vm: AppViewModel,
    onPickPdf: () -> Unit,
    onOpenBin: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDuplicates: () -> Unit,
    onEnhance: () -> Unit = {},
    enhanceAi: Boolean = false,
) {
    val p = LocalPalette.current
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val hasSelection = state.selected.isNotEmpty()
    val list = state.listFor(state.tab)
    // Free plan: banner at the bottom while nothing is selected (the Compress panel uses that space)
    val adsReady by Ads.ready.collectAsState()
    val allSelected = list.isNotEmpty() && list.all { it.key in state.selected }

    // ----- Drag to select (long-press, then slide like a gallery app) -----
    val gridState = rememberLazyGridState()
    val haptics = LocalHapticFeedback.current
    val currentList by rememberUpdatedState(list)
    val currentSelected by rememberUpdatedState(state.selected)
    var dragStart by remember { mutableIntStateOf(-1) }
    var dragBase by remember { mutableStateOf(emptySet<String>()) }
    var dragAdds by remember { mutableStateOf(true) }
    var lastPointer by remember { mutableStateOf<Offset?>(null) }
    var autoScroll by remember { mutableFloatStateOf(0f) }
    var confirmFreeUp by remember { mutableStateOf(false) }
    // Compress panel: full (slider, sizes, mode) or a small pill at the side while picking files
    var panelOpen by rememberSaveable { mutableStateOf(false) }
    var perFileOpen by remember { mutableStateOf(false) }

    // ----- Quick guide (tour of the buttons) -----
    val tourTargets = remember { TourTargets() }
    var tourOn by remember { mutableStateOf(false) }
    val showBanner = state.tier == Tier.FREE && adsReady && state.online && !hasSelection && !tourOn
    var tourSelected by remember { mutableStateOf(false) }
    LaunchedEffect(state.showGuide) {
        if (state.showGuide) {
            gridState.scrollToItem(0)
            delay(500)
            tourOn = true
        } else {
            tourOn = false
        }
    }
    BackHandler(enabled = tourOn) {
        if (tourSelected) vm.setSelected(emptySet())
        tourSelected = false
        vm.closeGuide()
    }
    // Back: first it makes the panel small; pressing back again leaves the app as usual
    BackHandler(enabled = hasSelection && panelOpen && !tourOn) { panelOpen = false }
    // While files are being picked, the panel stays small at the side
    LaunchedEffect(state.selected) {
        if (state.selected.isNotEmpty() && !tourOn) panelOpen = false
    }

    fun indexAt(pos: Offset): Int? {
        val key = gridState.keyAt(pos) as? String ?: return null
        val idx = currentList.indexOfFirst { it.key == key }
        return if (idx >= 0) idx else null
    }

    fun selectRangeTo(idx: Int) {
        val l = currentList
        if (dragStart !in l.indices || idx !in l.indices) return
        val range = if (idx >= dragStart) dragStart..idx else idx..dragStart
        val keys = range.map { l[it].key }.toSet()
        vm.setSelected(if (dragAdds) dragBase + keys else dragBase - keys)
    }

    LaunchedEffect(autoScroll) {
        if (autoScroll != 0f) {
            while (isActive) {
                gridState.scrollBy(autoScroll)
                lastPointer?.let { pos -> indexAt(pos)?.let { selectRangeTo(it) } }
                delay(16)
            }
        }
    }

    CompositionLocalProvider(LocalTourTargets provides tourTargets) {
    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Adaptive(104.dp),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = top + 4.dp,
                bottom = bottom + when {
                    hasSelection && panelOpen -> 440.dp
                    hasSelection -> 96.dp
                    showBanner -> 96.dp
                    else -> 28.dp
                },
            ),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { pos ->
                            val idx = indexAt(pos)
                            if (idx != null) {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                dragStart = idx
                                dragBase = currentSelected
                                dragAdds = currentList[idx].key !in currentSelected
                                lastPointer = pos
                                selectRangeTo(idx)
                            }
                        },
                        onDrag = { change, _ ->
                            if (dragStart >= 0) {
                                change.consume()
                                lastPointer = change.position
                                indexAt(change.position)?.let { selectRangeTo(it) }
                                val edge = 96.dp.toPx()
                                val y = change.position.y
                                autoScroll = when {
                                    y < edge -> -((edge - y) / edge) * 28f
                                    y > size.height - edge -> ((y - (size.height - edge)) / edge) * 28f
                                    else -> 0f
                                }
                            }
                        },
                        onDragEnd = {
                            dragStart = -1
                            autoScroll = 0f
                        },
                        onDragCancel = {
                            dragStart = -1
                            autoScroll = 0f
                        },
                    )
                },
        ) {
            item(key = "h_title", span = { GridItemSpan(maxLineSpan) }) {
                LargeTitle("Storage Compressor", brand = true) {
                    Box(Modifier.tourTarget("plan")) { ProPill(state.tier, onClick = { vm.openPro() }) }
                    Box(Modifier.tourTarget("bin")) {
                        GlassIconButton(
                            Icons.Outlined.Delete,
                            "Bin",
                            onOpenBin,
                            badge = if (state.binEntries.isNotEmpty()) "${state.binEntries.size}" else null,
                        )
                    }
                    Box(Modifier.tourTarget("settings")) { GlassIconButton(Icons.Outlined.Settings, "Settings", onOpenSettings) }
                }
            }
            item(key = "h_hero", span = { GridItemSpan(maxLineSpan) }) {
                SavingsHero(
                    state,
                    onBiggest = { vm.selectBiggestWins() },
                    modifier = Modifier
                        .padding(bottom = 12.dp)
                        .tourTarget("hero"),
                )
            }
            item(key = "h_storage", span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    Box(Modifier.tourTarget("ring")) {
                        StorageCard(state, onFreeUpBin = { confirmFreeUp = true })
                    }
                    Spacer(Modifier.height(12.dp))
                    EnhanceCard(onClick = onEnhance, ai = enhanceAi, modifier = Modifier.tourTarget("enhance"))
                }
            }
            item(key = "h_controls", span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    Spacer(Modifier.height(16.dp))
                    val kinds = listOf(Kind.IMAGE, Kind.VIDEO, Kind.PDF)
                    IOSSegmented(
                        options = kinds.map { it.plural },
                        selected = kinds.indexOf(state.tab),
                        onSelect = { vm.setTab(kinds[it]) },
                        modifier = Modifier.tourTarget("tabs"),
                    )
                    Spacer(Modifier.height(12.dp))
                    Box(Modifier.tourTarget("progress")) { ProgressCard(state) }
                    if (state.tier.limitBytes != null) {
                        Spacer(Modifier.height(10.dp))
                        Box(Modifier.tourTarget("planUsage")) {
                            PlanUsageCard(state, vm, onUpgrade = { vm.openPro(highlight = Tier.PRO) })
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }

            item(key = "h_picks", span = { GridItemSpan(maxLineSpan) }) {
                SmartPicksRow(
                    state,
                    onPick = { vm.selectPick(it.title, it.files, it.tab) },
                    onDuplicates = onOpenDuplicates,
                    modifier = Modifier
                        .padding(top = 6.dp, bottom = 10.dp)
                        .tourTarget("picks"),
                )
            }

            when {
                state.tab == Kind.PDF -> {
                    item(key = "h_pdf", span = { GridItemSpan(maxLineSpan) }) { PdfIntro(onPickPdf) }
                    items(state.pdfs, key = { it.key }, span = { GridItemSpan(maxLineSpan) }) { pdf ->
                        PdfRow(
                            pdf,
                            selected = pdf.key in state.selected,
                            onToggle = { vm.toggle(pdf) },
                            onRemove = { vm.removePdf(pdf) },
                        )
                    }
                }
                state.loading && list.isEmpty() -> item(key = "h_loading", span = { GridItemSpan(maxLineSpan) }) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(48.dp),
                        contentAlignment = Alignment.Center,
                    ) { CircularProgressIndicator(color = p.accent) }
                }
                list.isEmpty() -> item(key = "h_empty", span = { GridItemSpan(maxLineSpan) }) {
                    GlassCard(Modifier.padding(top = 6.dp)) {
                        Text(
                            if (state.tab == Kind.IMAGE) "No large photos left" else "No large videos left",
                            style = MaterialTheme.typography.titleMedium,
                            color = p.label,
                        )
                        Text(
                            "Everything big has been compressed already.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = p.secondary,
                        )
                    }
                }
                else -> {
                    item(key = "h_listhead", span = { GridItemSpan(maxLineSpan) }) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .padding(top = 6.dp, bottom = 6.dp)
                                .tourTarget("select"),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "${list.size} ${state.tab.plural.lowercase()} · ${list.sumOf { it.size }.readableSize()}",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = p.label,
                                )
                                Text(
                                    "Biggest first · hold and slide to select many",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = p.secondary,
                                )
                            }
                            Text(
                                if (allSelected) "Deselect" else "Select all",
                                style = MaterialTheme.typography.titleMedium,
                                color = p.accent,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { if (allSelected) vm.clearTab() else vm.selectAllInTab() }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                    }
                    items(list, key = { it.key }) { file ->
                        MediaTile(file, selected = file.key in state.selected, onClick = { vm.toggle(file) })
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = hasSelection && panelOpen,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            ActionPanel(state, vm, onMinimize = { panelOpen = false }, onPerFile = { perFileOpen = true })
        }
        AnimatedVisibility(
            visible = hasSelection && !panelOpen,
            enter = slideInHorizontally { it } + fadeIn(),
            exit = slideOutHorizontally { it } + fadeOut(),
            modifier = Modifier.align(Alignment.BottomEnd),
        ) {
            MiniPanel(state, onOpen = { panelOpen = true })
        }
        if (showBanner) {
            AdBanner(Modifier.align(Alignment.BottomCenter))
        }
        if (perFileOpen && hasSelection && state.isPro) {
            PerFileQualitySheet(state, vm, onDismiss = { perFileOpen = false })
        }

        if (tourOn) {
            val steps = remember(state.tier, state.tab, list.isEmpty()) { tourSteps(state, hasFiles = list.isNotEmpty()) }
            TourOverlay(
                steps = steps,
                targets = tourTargets,
                onStep = { step ->
                    when (step.id) {
                        // Grid items: 0 title, 1 savings card, 2 storage, 3 tabs + progress, 4 smart picks, then files
                        "plan", "bin", "settings", "hero" -> gridState.animateScrollToItem(0)
                        "ring", "enhance" -> gridState.animateScrollToItem(1)
                        "tabs", "progress", "planUsage" -> gridState.animateScrollToItem(2)
                        "picks" -> gridState.animateScrollToItem(3)
                        "select" -> gridState.animateScrollToItem(4)
                        else -> {
                            // The Compress panel only shows with a file selected: pick the biggest one for the tour
                            if (state.selected.isEmpty() && list.isNotEmpty()) {
                                vm.setSelected(setOf(list.first().key))
                                tourSelected = true
                            }
                            panelOpen = true
                        }
                    }
                },
                onFinish = {
                    if (tourSelected) vm.setSelected(emptySet())
                    tourSelected = false
                    tourOn = false
                    panelOpen = false
                    vm.closeGuide()
                },
            )
        }
    }
    }

    if (confirmFreeUp) {
        ConfirmDialog(
            title = "Free up ${state.binSize.readableSize()}?",
            text = "The ${state.binEntries.size} originals in the Bin will be deleted forever. " +
                "Your compressed files stay in your gallery.",
            confirmLabel = "Free up",
            onConfirm = { vm.emptyBin() },
            onDismiss = { confirmFreeUp = false },
        )
    }
}

@Composable
private fun ProPill(tier: Tier, onClick: () -> Unit) {
    val p = LocalPalette.current
    // Narrow phones: just the badge, so the name next to the logo has room
    val compact = LocalConfiguration.current.screenWidthDp < 380
    Row(
        Modifier
            .height(42.dp)
            .clip(CircleShape)
            .background(p.card)
            .border(1.dp, p.goldDeep, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = if (compact) 11.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Filled.WorkspacePremium,
            contentDescription = if (compact) "Plans" else null,
            tint = p.gold,
            modifier = Modifier.size(18.dp),
        )
        if (compact) return@Row
        Spacer(Modifier.width(5.dp))
        Text(
            when (tier) {
                Tier.FREE -> "Get Pro"
                Tier.PRO, Tier.PRO_PLUS -> "PRO"
            },
            color = p.gold,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** How full the phone is: used / free, split into photos, videos and everything else. */
@Composable
private fun ProgressCard(state: UiState) {
    val p = LocalPalette.current
    val tab = state.tab
    val done = state.doneCount[tab] ?: 0
    val left = state.listFor(tab).size
    val fraction = if (done + left > 0) done.toFloat() / (done + left) else 0f
    GlassCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Check, contentDescription = null, tint = p.green, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                "$done compressed",
                style = MaterialTheme.typography.titleMedium,
                color = p.label,
                modifier = Modifier.weight(1f),
            )
            Text("$left left", style = MaterialTheme.typography.titleMedium, color = p.secondary)
        }
        Spacer(Modifier.height(12.dp))
        CapsuleBar(fraction, colors = listOf(p.green, p.greenLight))
    }
}

@Composable
private fun PlanUsageCard(state: UiState, vm: AppViewModel, onUpgrade: () -> Unit) {
    val p = LocalPalette.current
    val limit = state.limitFor(state.tier) ?: return
    val fraction = state.quotaUsed.toFloat() / limit
    GlassCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${state.tier.label} plan", style = MaterialTheme.typography.titleMedium, color = p.label)
                Text(
                    "${state.quotaUsed.readableSize()} of ${limit.readableSize()} used" +
                        if (state.tier == Tier.PRO) " this month" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = p.secondary,
                )
            }
            Text(
                "Get Pro",
                style = MaterialTheme.typography.titleMedium,
                color = p.gold,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(onClick = onUpgrade)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        CapsuleBar(fraction, colors = if (fraction > 0.85f) listOf(p.orange, p.red) else null)
        // Running low: a short ad gives more free space
        if ((state.quotaLeft ?: Long.MAX_VALUE) < 3_000_000_000L && state.canEarnBonus) {
            Spacer(Modifier.height(12.dp))
            EarnSpaceButton(state, vm)
        }
    }
}

@Composable
private fun MediaTile(file: MediaFile, selected: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    val scale by animateFloatAsState(if (selected) 0.88f else 1f, label = "tile")
    val shape = RoundedCornerShape(if (selected) 18.dp else 10.dp)
    Box(
        Modifier
            .aspectRatio(1f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .clickable(onClick = onClick)
    ) {
        Thumbnail(file.uri, Modifier.fillMaxSize())
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f))))
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Text(
                file.size.readableSize(),
                color = Color.White,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
            )
        }
        if (file.kind == Kind.VIDEO && file.durationMs > 0) {
            Text(
                formatDuration(file.durationMs),
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            )
        }
        if (selected) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.25f))
            )
        }
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding(6.dp)
                .size(24.dp)
                .clip(CircleShape)
                .background(
                    if (selected) p.accentFill
                    else Brush.linearGradient(listOf(Color.Black.copy(alpha = 0.3f), Color.Black.copy(alpha = 0.3f)))
                )
                .border(1.5.dp, Color.White, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
            }
        }
    }
}

@Composable
private fun PdfIntro(onPickPdf: () -> Unit) {
    val p = LocalPalette.current
    GlassCard {
        Text("Best for scanned PDFs", style = MaterialTheme.typography.titleMedium, color = p.label)
        Spacer(Modifier.height(6.dp))
        Text(
            "Pages are saved as clean images, so text can't be selected afterwards. " +
                "If the saving is small, the original is kept. Password-protected PDFs are skipped.",
            style = MaterialTheme.typography.bodyMedium,
            color = p.secondary,
        )
        Spacer(Modifier.height(14.dp))
        GlassButton("+  Choose PDFs", onPickPdf)
    }
}

@Composable
private fun PdfRow(pdf: MediaFile, selected: Boolean, onToggle: () -> Unit, onRemove: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .glass(p, RoundedCornerShape(18.dp))
            .clickable(onClick = onToggle)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(if (selected) p.accentFill else Brush.linearGradient(listOf(p.track, p.track))),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
            }
        }
        Spacer(Modifier.width(12.dp))
        Icon(kindIcon(Kind.PDF), contentDescription = null, tint = p.red)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                pdf.name,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyLarge,
                color = p.label,
            )
            Text(pdf.size.readableSize(), style = MaterialTheme.typography.bodySmall, color = p.secondary)
        }
        Icon(
            Icons.Filled.Close,
            contentDescription = "Remove",
            tint = p.secondary,
            modifier = Modifier
                .clip(CircleShape)
                .clickable(onClick = onRemove)
                .padding(6.dp),
        )
    }
}

@Composable
private fun ActionPanel(state: UiState, vm: AppViewModel, onMinimize: () -> Unit, onPerFile: () -> Unit) {
    val p = LocalPalette.current
    Column(
        Modifier
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .fillMaxWidth()
            .glass(p, RoundedCornerShape(28.dp), strong = true)
            // Swipe down to make it small
            .pointerInput(Unit) { detectVerticalDragGestures { _, dy -> if (dy > 10f) onMinimize() } }
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp)) {
            Text(
                "${state.selected.size} selected",
                style = MaterialTheme.typography.titleMedium,
                color = p.label,
                modifier = Modifier.weight(1f),
            )
            Text(
                "Clear",
                style = MaterialTheme.typography.labelLarge,
                color = p.secondary,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable { vm.setSelected(emptySet()) }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
            Icon(
                Icons.Filled.KeyboardArrowDown,
                contentDescription = "Make small",
                tint = p.secondary,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(onClick = onMinimize)
                    .padding(6.dp)
                    .size(22.dp),
            )
        }
        QualitySlider(
            state.effectiveQuality,
            onChange = { vm.setQuality(it) },
            modifier = Modifier.tourTarget("quality"),
            locked = !state.isPro,
            onLockedTap = { vm.openQualityPro() },
            onPerFile = onPerFile,
            perFileCount = state.fileQuality.size,
            customLevel = state.quality.level,
            onSmart = { vm.setSmart(it) },
        )
        Spacer(Modifier.height(8.dp))
        EstimateRow(state.estimate, state.estimating, state.selectedSize, Modifier.tourTarget("estimate"))
        Spacer(Modifier.height(12.dp))
        IOSSegmented(
            options = listOf("Replace", "Keep both"),
            selected = if (state.mode == Mode.REPLACE) 0 else 1,
            onSelect = { vm.setMode(if (it == 0) Mode.REPLACE else Mode.KEEP_BOTH) },
            modifier = Modifier.tourTarget("mode"),
        )
        val days = state.effectiveBinDays
        val heicPhotos = state.heic && state.heicSupported &&
            state.selectedFiles.any { it.kind == Kind.IMAGE }
        Text(
            when {
                state.mode == Mode.KEEP_BOTH -> "Original stays untouched. A smaller copy is saved in the StorageCompressor folder."
                days > 0 -> "The smaller file takes the original's place. The original waits in the Bin for $days days."
                else -> "The smaller file takes the original's place. Bin is off, so it can't be restored."
            } + if (heicPhotos && state.mode == Mode.REPLACE) {
                " Photos become HEIC; you'll confirm once to remove the old JPEGs."
            } else {
                ""
            },
            style = MaterialTheme.typography.bodySmall,
            color = p.secondary,
            modifier = Modifier.padding(vertical = 10.dp),
        )
        GlossyButton(
            "Compress · ${state.selectedSize.readableSize()}",
            onClick = { vm.startCompress() },
            modifier = Modifier
                .fillMaxWidth()
                .tourTarget("compress"),
            icon = Icons.Filled.Compress,
        )
    }
}

/** The panel made small: a pill at the bottom right while picking files. Tap it for the full panel. */
@Composable
private fun MiniPanel(state: UiState, onOpen: () -> Unit) {
    val p = LocalPalette.current
    val est = state.estimate
    Row(
        Modifier
            .navigationBarsPadding()
            .padding(end = 16.dp, bottom = 16.dp)
            .shadow(16.dp, RoundedCornerShape(30.dp), clip = false, ambientColor = p.gradC, spotColor = p.gradC)
            .clip(RoundedCornerShape(30.dp))
            .background(p.accentFill)
            .clickable(onClick = onOpen)
            .padding(start = 8.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.22f)),
            contentAlignment = Alignment.Center,
        ) {
            Text("${state.selected.size}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = Color.White)
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text("Compress", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = Color.White)
            Text(
                if (est != null && est.saved > 0) "saves ~${est.saved.readableSize()}" else state.selectedSize.readableSize(),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.85f),
            )
        }
        Spacer(Modifier.width(6.dp))
        Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Open", tint = Color.White, modifier = Modifier.size(22.dp))
    }
}

/** The quick guide's stops on the home screen, in order (only the ones that exist right now). */
private fun tourSteps(state: UiState, hasFiles: Boolean): List<TourStep> = buildList {
    add(TourStep("plan", "Your plan", "Shows the plan you're on. Tap it to compare Free and Pro."))
    add(TourStep("bin", "Bin", "Originals of replaced files wait here. Preview a photo or play a video, restore it, or free up the space."))
    add(TourStep("settings", "Settings", "How long the Bin keeps originals, HEIC photos, your coupon code, and this guide again."))
    if (state.potential.bytes >= HERO_MIN_BYTES) {
        add(
            TourStep(
                "hero",
                "Space you can free up",
                "About how much your photos and videos can give back. Select the biggest wins picks the files that free the most.",
            )
        )
    }
    add(
        TourStep(
            "ring",
            "Your phone's storage",
            "Used and free space. Swipe the card left to see a circle of what fills your phone, and tap a row for details. Free up empties the Bin.",
        )
    )
    add(
        TourStep(
            "enhance",
            "Enhance",
            "Pick any photo and get a sharp 4K HDR version of it, made right on your phone. The original stays as it is.",
        )
    )
    add(TourStep("tabs", "Photos, Videos, PDFs", "Choose what to compress. On PDFs, tap Add PDFs and pick your files."))
    add(TourStep("progress", "Progress", "How many files are already compressed and how many are left."))
    add(
        TourStep(
            "picks",
            "Smart picks",
            "One tap selects big videos, screenshots, WhatsApp media or old photos. Duplicates finds exact copies you can remove.",
        )
    )
    if (state.tier.limitBytes != null) {
        add(TourStep("planUsage", "Space left on your plan", "How much you can still compress on your plan. Tap the button for more."))
    }
    if (hasFiles && state.tab != Kind.PDF) {
        add(
            TourStep(
                "select",
                "Pick files",
                "Biggest files come first. Tap a file to select it, hold and slide over files to select many, or tap Select all.",
            )
        )
    }
    if (hasFiles) {
        add(
            TourStep(
                "quality",
                "Quality",
                if (state.isPro) "Smart gives every file the smallest size that still looks the same. Tap Custom to choose the level yourself, or Per file to give one photo or video its own level."
                else "Smart quality gives every photo and video the smallest size that still looks exactly the same. With Pro you can also choose the quality yourself, even per file.",
            )
        )
        add(TourStep("estimate", "Size now and after", "How big the selected files are now, and about how big they'll be. Nothing changes until you tap Compress."))
        add(
            TourStep(
                "mode",
                "Replace or Keep both",
                "Replace frees space: the smaller file takes the original's place and the original waits in the Bin. Keep both saves a smaller copy.",
            )
        )
        add(TourStep("compress", "Compress", "Starts compressing. When it's done you'll see how much space you saved."))
    }
}
