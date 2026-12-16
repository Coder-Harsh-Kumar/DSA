package com.spacebachao.app.ui

import android.net.Uri

import android.content.Intent

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontWeight
import com.spacebachao.app.AppViewModel
import com.spacebachao.app.BuildConfig
import com.spacebachao.app.UiState
import com.spacebachao.app.data.PRO_MONTH_LIMIT_BYTES
import com.spacebachao.app.billing.ProBilling
import com.spacebachao.app.data.Tier
import com.spacebachao.app.wholeGb
import com.spacebachao.app.ui.theme.LocalPalette

@Composable
fun SettingsScreen(state: UiState, vm: AppViewModel, onBack: () -> Unit) {
    val p = LocalPalette.current
    val insets = WindowInsets.systemBars.asPaddingValues()
    var couponOpen by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = insets.calculateTopPadding() + 4.dp,
                    bottom = insets.calculateBottomPadding() + 24.dp,
                )
            ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        LargeTitle("Settings", onBack = onBack)

        // Pro banner
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(p.card2)
                .border(1.dp, p.goldDeep, RoundedCornerShape(24.dp))
                .clickable { vm.openPro() }
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.WorkspacePremium, contentDescription = null, tint = p.gold, modifier = Modifier.size(34.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    when (state.tier) {
                        Tier.FREE -> "See plans"
                        else -> "Storage Compressor ${state.tier.label}"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = p.gold,
                )
                Text(
                    when {
                        state.tampered -> "Paid plans work only in the original app from Google Play"
                        state.devBuild -> "Developer build · previewing ${state.tier.label}"
                        state.tier != Tier.FREE -> "No limits, no ads. Thank you for supporting!"
                        else -> "Pro: no ads, no ${com.spacebachao.app.data.FREE_LIMIT_BYTES.wholeGb()} limit, works offline"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = p.secondary,
                )
            }
        }

        SectionLabel("PHOTO FORMAT")
        Group {
            CheckRow(
                title = "HEIC · up to 50% smaller",
                subtitle = if (state.heicSupported) {
                    "Same resolution and quality. Photos in WhatsApp and other app folders stay JPEG."
                } else {
                    "This phone can't create HEIC, so JPEG is used."
                },
                checked = state.heic && state.heicSupported,
                locked = false,
                lockLabel = null,
                onClick = { if (state.heicSupported) vm.setHeic(true) },
            )
            Hairline(Modifier.padding(start = 16.dp))
            CheckRow(
                title = "JPEG · opens everywhere",
                subtitle = "Works on every phone, PC and website",
                checked = !(state.heic && state.heicSupported),
                locked = false,
                lockLabel = null,
                onClick = { vm.setHeic(false) },
            )
        }

        SectionLabel("QUALITY")
        Group {
            Column(Modifier.padding(16.dp)) {
                QualitySlider(
                    state.effectiveQuality,
                    onChange = { vm.setQuality(it) },
                    showDescription = true,
                    locked = !state.isPro,
                    onLockedTap = { vm.openQualityPro() },
                    customLevel = state.quality.level,
                    onSmart = { vm.setSmart(it) },
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    if (state.isPro) "Used for every selected file. On the Compress panel, Per file lets a photo or video have its own level."
                    else "Choosing the quality yourself is part of Pro.",
                    style = MaterialTheme.typography.bodySmall,
                    color = p.tertiary,
                )
            }
        }

        SectionLabel("KEEP ORIGINALS IN THE BIN FOR")
        Group {
            listOf(7, 15, 30, 0).forEachIndexed { i, d ->
                if (i > 0) Hairline(Modifier.padding(start = 16.dp))
                CheckRow(
                    title = if (d == 0) "Off" else "$d days",
                    subtitle = if (d == 0) "Space is freed instantly, but originals can't be restored" else null,
                    checked = state.effectiveBinDays == d,
                    locked = d > state.tier.maxBinDays,
                    lockLabel = Tier.entries.firstOrNull { it.maxBinDays >= d }?.label,
                    onClick = { vm.setBinDays(d) },
                )
            }
        }

        if (state.mediaAccessSupported) {
            SectionLabel("REPLACING FILES")
            Group {
                CheckRow(
                    title = "Replace without popups",
                    subtitle = if (state.mediaAccess) "On. Android won't ask before each batch."
                    else "Off. Android asks before each batch. Tap to turn on Media management.",
                    checked = state.mediaAccess,
                    locked = false,
                    lockLabel = null,
                    onClick = { vm.openMediaAccessSettings() },
                )
            }
        }

        SectionLabel("HELP")
        Group {
            CheckRow(
                title = "Quick guide",
                subtitle = "A short tour of the buttons on the home screen",
                checked = false,
                locked = false,
                lockLabel = null,
                onClick = { vm.openGuide() },
            )
            val context = LocalContext.current
            CheckRow(
                title = "Rate Storage Compressor",
                subtitle = "A quick rating on Google Play helps a lot",
                checked = false,
                locked = false,
                lockLabel = null,
                onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(playLink(context)))) } },
            )
            CheckRow(
                title = "Tell a friend",
                subtitle = "Share the app with someone whose phone is full",
                checked = false,
                locked = false,
                lockLabel = null,
                onClick = { ShareSavings.shareApp(context) },
            )
            var privacyOpen by remember { mutableStateOf(false) }
            if (privacyOpen) PrivacyPolicyDialog(onDismiss = { privacyOpen = false })
            CheckRow(
                title = "Privacy policy",
                subtitle = "What the app uses and why, in plain words",
                checked = false,
                locked = false,
                lockLabel = null,
                onClick = { privacyOpen = true },
            )
        }

        SectionLabel("SECURITY")
        Group {
            Column(Modifier.padding(16.dp)) {
                SecureLine(color = p.label)
                Spacer(Modifier.height(8.dp))
                Text(
                    "• Your files are never uploaded: everything is compressed on your phone. " +
                        "The internet is only used for ads on the free plan.\n" +
                        "• Paid plans are checked against Google Play and a key stored in your phone's secure chip.\n" +
                        "• Compression runs on your phone's own chip.\n" +
                        "• Each file's date, place and camera details stay the same as the original.\n" +
                        "• Motion and portrait photos are skipped so their effects never break.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = p.secondary,
                )
                if (!state.hasLocation) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Location permission is off: photo/video locations may be lost after compression.",
                        style = MaterialTheme.typography.bodySmall,
                        color = p.red,
                    )
                }
            }
        }

        if (state.paidTier == Tier.PRO) {
            val context = LocalContext.current
            Text(
                "Manage or cancel Pro",
                style = MaterialTheme.typography.titleSmall,
                color = p.accent,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { openUrl(context, ProBilling.manageUrl(context.packageName)) }
                    .padding(10.dp),
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            Text(
                "Restore purchases",
                style = MaterialTheme.typography.titleSmall,
                color = p.accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { vm.restorePurchase() }
                    .padding(10.dp),
            )
            Text(
                "Have a coupon code?",
                style = MaterialTheme.typography.titleSmall,
                color = p.accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { couponOpen = true }
                    .padding(10.dp),
            )
        }
        Text(
            "Storage Compressor ${BuildConfig.VERSION_NAME}",
            style = MaterialTheme.typography.bodySmall,
            color = p.tertiary,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
    }
    if (couponOpen) CouponDialog(vm) { couponOpen = false }
}

@Composable
private fun SectionLabel(text: String) {
    val p = LocalPalette.current
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = p.secondary,
        modifier = Modifier.padding(start = 16.dp, top = 8.dp),
    )
}

@Composable
private fun Group(content: @Composable () -> Unit) {
    val p = LocalPalette.current
    Column(
        Modifier
            .fillMaxWidth()
            .glass(p, RoundedCornerShape(22.dp))
    ) { content() }
}

@Composable
private fun CheckRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    locked: Boolean,
    lockLabel: String?,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = if (locked) p.secondary else p.label)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = p.secondary)
            }
        }
        when {
            locked -> Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Lock, contentDescription = null, tint = p.goldDeep, modifier = Modifier.size(16.dp))
                if (lockLabel != null) {
                    Spacer(Modifier.width(4.dp))
                    Text(lockLabel, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = p.gold)
                }
            }
            checked -> Icon(Icons.Filled.Check, contentDescription = "Selected", tint = p.accent, modifier = Modifier.size(22.dp))
            else -> Spacer(Modifier.size(22.dp))
        }
    }
}
