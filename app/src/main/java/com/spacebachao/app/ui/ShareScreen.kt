package com.spacebachao.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spacebachao.app.ShareState
import com.spacebachao.app.ShareViewModel
import com.spacebachao.app.SharedOut
import com.spacebachao.app.ads.Ads
import com.spacebachao.app.data.Kind
import com.spacebachao.app.data.MediaFile
import com.spacebachao.app.data.Tier
import com.spacebachao.app.readableSize
import com.spacebachao.app.ui.theme.LocalPalette

/** "Compress & share" screen (opened from Android's share sheet). */
@Composable
fun ShareScreen(vm: ShareViewModel, onClose: () -> Unit, onOpenPro: () -> Unit) {
    val s by vm.state.collectAsStateWithLifecycle()
    val p = LocalPalette.current
    val context = LocalContext.current

    // Free plan: ads (consent first where the law needs it)
    LaunchedEffect(s.loading, s.tier) {
        if (!s.loading && s.tier == Tier.FREE) context.findActivity()?.let { Ads.start(it) }
    }
    // Open the share sheet once, as soon as the files are ready
    var autoShared by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(s.done) {
        if (s.done && !autoShared && s.outputs.isNotEmpty()) {
            autoShared = true
            vm.shareIntent(context)?.let { runCatching { context.startActivity(it) } }
        }
    }
    val view = LocalView.current
    DisposableEffect(s.running) {
        view.keepScreenOn = s.running
        onDispose { view.keepScreenOn = false }
    }
    // Back doesn't leave half-way; "Stop" does
    BackHandler(enabled = s.running) { }

    AppBackground {
        Column(Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppLogo(36.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Compress & share", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = p.label)
                        Text("Small copies for WhatsApp, email and more", style = MaterialTheme.typography.bodySmall, color = p.secondary)
                    }
                    if (!s.running) GlassIconButton(Icons.Filled.Close, "Close", onClose)
                }
                Spacer(Modifier.height(18.dp))
                when {
                    s.loading -> Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = p.accent)
                    }
                    s.done -> DoneView(
                        s,
                        onShare = { vm.shareIntent(context)?.let { runCatching { context.startActivity(it) } } },
                        onClose = onClose,
                    )
                    s.running -> RunningView(s, vm::cancel)
                    s.items.isEmpty() -> GlassCard {
                        Text("Nothing to compress here", style = MaterialTheme.typography.titleMedium, color = p.label)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            s.error ?: "Storage Compressor can make photos, videos and PDFs smaller. Other files can be shared as they are.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = p.secondary,
                        )
                        Spacer(Modifier.height(14.dp))
                        GlassButton("Close", onClose, Modifier.fillMaxWidth())
                    }
                    else -> SetupView(s, vm, onOpenPro)
                }
            }
            if (s.tier == Tier.FREE && s.online && !s.loading) {
                AdBanner()
            } else {
                Spacer(Modifier.navigationBarsPadding())
            }
        }
        if (s.netPrompt) {
            NetPromptDialog(
                online = s.online,
                onContinue = vm::continueAfterNetPrompt,
                onGetPro = onOpenPro,
                onDismiss = vm::dismissNetPrompt,
            )
        }
    }
}

@Composable
private fun SetupView(s: ShareState, vm: ShareViewModel, onOpenPro: () -> Unit) {
    val p = LocalPalette.current
    GlassCard {
        Caps("${s.items.size} ${if (s.items.size == 1) "file" else "files"} · ${s.totalSize.readableSize()}")
        Spacer(Modifier.height(8.dp))
        s.items.take(6).forEach { FileLine(it) }
        if (s.items.size > 6) {
            Text("+ ${s.items.size - 6} more", style = MaterialTheme.typography.bodySmall, color = p.secondary)
        }
        if (s.passThrough.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(
                "${s.passThrough.size} other ${if (s.passThrough.size == 1) "file goes" else "files go"} along unchanged",
                style = MaterialTheme.typography.bodySmall,
                color = p.tertiary,
            )
        }
    }
    Spacer(Modifier.height(14.dp))
    GlassCard {
        QualitySlider(
            s.effectiveQuality,
            vm::setQuality,
            showDescription = true,
            locked = s.tier == Tier.FREE,
            onLockedTap = onOpenPro,
            customLevel = s.quality.level,
            onSmart = vm::setSmart,
        )
        Spacer(Modifier.height(12.dp))
        EstimateRow(s.estimate, s.estimating, s.totalSize)
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Remove location", style = MaterialTheme.typography.titleSmall, color = p.label)
                Text("Recommended when sending to other people", style = MaterialTheme.typography.bodySmall, color = p.secondary)
            }
            Switch(
                checked = s.stripLocation,
                onCheckedChange = vm::setStripLocation,
                colors = SwitchDefaults.colors(checkedTrackColor = p.gradB, checkedThumbColor = Color.White),
            )
        }
    }
    Spacer(Modifier.height(16.dp))
    val left = s.left
    if (left != null && s.totalSize > left) {
        GlassCard(strong = true) {
            Text("Free plan: ${left.readableSize()} left", style = MaterialTheme.typography.titleMedium, color = p.label)
            Spacer(Modifier.height(4.dp))
            Text(
                "These files are ${s.totalSize.readableSize()}. Pro has no limit, no ads, and works offline.",
                style = MaterialTheme.typography.bodyMedium,
                color = p.secondary,
            )
            Spacer(Modifier.height(12.dp))
            GlossyButton("See Pro", onOpenPro, Modifier.fillMaxWidth(), colors = listOf(p.gold, p.goldDeep), textColor = p.onGold)
            if (s.items.any { it.size <= left }) {
                Spacer(Modifier.height(10.dp))
                GlassButton("Compress the files that fit", { vm.start(onlyWhatFits = true) }, Modifier.fillMaxWidth())
            }
        }
    } else {
        GlossyButton("Compress & share", { vm.start() }, Modifier.fillMaxWidth(), icon = Icons.Filled.Share)
    }
    Spacer(Modifier.height(10.dp))
    Text(
        "Your originals are not changed. Everything happens on your phone.",
        style = MaterialTheme.typography.bodySmall,
        color = p.tertiary,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun FileLine(f: MediaFile) {
    val p = LocalPalette.current
    Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            when (f.kind) {
                Kind.IMAGE -> Icons.Outlined.Image
                Kind.VIDEO -> Icons.Outlined.Movie
                Kind.PDF -> Icons.Outlined.PictureAsPdf
            },
            contentDescription = null,
            tint = p.accentLight,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(f.name, style = MaterialTheme.typography.bodyMedium, color = p.label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Text(f.size.readableSize(), style = MaterialTheme.typography.bodySmall, color = p.secondary)
    }
}

@Composable
private fun RunningView(s: ShareState, onStop: () -> Unit) {
    val p = LocalPalette.current
    val total = s.items.size
    GlassCard(strong = true) {
        Text(
            "Compressing ${(s.index + 1).coerceAtMost(total)} of $total",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = p.label,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            s.items.getOrNull(s.index)?.name.orEmpty(),
            style = MaterialTheme.typography.bodyMedium,
            color = p.secondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(16.dp))
        if (s.progress >= 0f) {
            LinearProgressIndicator(
                progress = { s.progress },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                color = p.gradB,
                trackColor = p.track,
            )
        } else {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                color = p.gradB,
                trackColor = p.track,
            )
        }
        Spacer(Modifier.height(16.dp))
        GlassButton("Stop", onStop, Modifier.fillMaxWidth(), textColor = p.red)
    }
}

@Composable
private fun DoneView(s: ShareState, onShare: () -> Unit, onClose: () -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(76.dp)
                .clip(CircleShape)
                .background(p.accentFill),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(40.dp))
        }
        Spacer(Modifier.height(14.dp))
        if (s.savedBytes > 0L) {
            GradientText("${s.savedBytes.readableSize()} smaller", MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold))
        }
        Text(
            "${s.outputs.size} ${if (s.outputs.size == 1) "file is" else "files are"} ready to share",
            style = MaterialTheme.typography.titleMedium,
            color = p.secondary,
        )
    }
    Spacer(Modifier.height(16.dp))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        s.outputs.forEach { OutLine(it) }
    }
    Spacer(Modifier.height(16.dp))
    if (s.outputs.isNotEmpty()) {
        GlossyButton("Share", onShare, Modifier.fillMaxWidth(), icon = Icons.Filled.Share)
        Spacer(Modifier.height(10.dp))
    }
    GlassButton("Done", onClose, Modifier.fillMaxWidth())
}

@Composable
private fun OutLine(o: SharedOut) {
    val p = LocalPalette.current
    GlassCard(padding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
        Text(o.name, style = MaterialTheme.typography.bodyLarge, color = p.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val pct = if (o.before > 0) ((o.before - o.after) * 100 / o.before) else 0
        Text(
            o.note ?: "${o.before.readableSize()} → ${o.after.readableSize()}  (−$pct%)",
            style = MaterialTheme.typography.bodySmall,
            color = if (o.note == null) p.green else p.secondary,
        )
    }
}
