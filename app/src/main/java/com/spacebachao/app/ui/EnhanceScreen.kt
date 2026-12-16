package com.spacebachao.app.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Compare
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.content.FileProvider
import com.spacebachao.app.EnhanceUi
import com.spacebachao.app.EnhanceViewModel
import com.spacebachao.app.engine.Enhancer
import com.spacebachao.app.readableSize
import com.spacebachao.app.ui.theme.LocalPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/** Home's card that opens Enhance ("AI Enhance" when the AI model is inside the app). */
@Composable
fun EnhanceCard(onClick: () -> Unit, ai: Boolean, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(p.card)
            .border(1.dp, p.border, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Brush.linearGradient(p.logo)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(if (ai) "AI Enhance" else "Enhance", style = MaterialTheme.typography.titleMedium, color = p.label)
            Text(
                "Turn any photo into 4K HDR",
                style = MaterialTheme.typography.bodySmall,
                color = p.secondary,
            )
        }
        Text(
            "Try it",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = p.onButton,
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(p.accentFill)
                .padding(horizontal = 12.dp, vertical = 7.dp),
        )
    }
}

private fun previewOf(context: Context, ref: String, maxSide: Int): ImageBitmap? = runCatching {
    val source = if (ref.startsWith("content://") || ref.startsWith("file://")) {
        ImageDecoder.createSource(context.contentResolver, Uri.parse(ref))
    } else {
        ImageDecoder.createSource(File(ref))
    }
    val bmp: Bitmap = ImageDecoder.decodeBitmap(source) { d, info, _ ->
        val s = maxSide.toFloat() / max(info.size.width, info.size.height)
        if (s < 1f) d.setTargetSize((info.size.width * s).roundToInt().coerceAtLeast(1), (info.size.height * s).roundToInt().coerceAtLeast(1))
    }
    bmp.asImageBitmap()
}.getOrNull()

/** AI Enhance: progress while the photo is worked on, then the result to compare, save or share. */
@Composable
fun EnhanceScreen(ui: EnhanceUi, vm: EnhanceViewModel, onPickAnother: () -> Unit, onSaved: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    var compareOpen by remember { mutableStateOf(false) }
    Dialog(
        onDismissRequest = { if (ui.stage == null) vm.close() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        // HDR screens: show the result's highlights brighter (Ultra HDR), like the phone's own gallery does
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        val hdr = ui.output?.hdr == true
        DisposableEffect(window, hdr) {
            if (hdr && window != null && Build.VERSION.SDK_INT >= 34) {
                window.colorMode = ActivityInfo.COLOR_MODE_HDR
            }
            onDispose {
                if (window != null && Build.VERSION.SDK_INT >= 34) window.colorMode = ActivityInfo.COLOR_MODE_DEFAULT
            }
        }
        Column(
            Modifier
                .fillMaxSize()
                .background(p.background)
                .systemBarsPadding()
                .padding(horizontal = 16.dp),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(Brush.linearGradient(p.logo)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    if (vm.aiAvailable) "AI Enhance" else "Enhance",
                    style = MaterialTheme.typography.headlineMedium,
                    color = p.label,
                    modifier = Modifier.weight(1f),
                )
                GlassIconButton(Icons.Filled.Close, "Close", { vm.close() })
            }
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                val output = ui.output
                when {
                    ui.error != null && output == null -> ErrorPart(ui.error, onPickAnother)
                    output == null -> WorkingPart(ui)
                    else -> DonePart(
                        ui = ui,
                        output = output,
                        onCompare = { compareOpen = true },
                        onSave = {
                            vm.save()
                            onSaved()
                        },
                        onShare = { shareFile(context, output.file) },
                        onPickAnother = onPickAnother,
                    )
                }
            }
        }
        val output = ui.output
        if (compareOpen && output != null && ui.source != null) {
            CompareDialog(
                CompareItem(
                    name = output.name,
                    beforeRef = ui.source.toString(),
                    afterRef = output.file.absolutePath,
                    beforeSize = 0L,
                    afterSize = output.file.length(),
                    subtitle = "${output.srcWidth} × ${output.srcHeight} → ${output.width} × ${output.height}" +
                        if (output.hdr) " · 4K HDR" else " · 4K",
                    beforeLabel = "Original",
                    afterLabel = "Enhanced",
                ),
                onDismiss = { compareOpen = false },
            )
        }
    }
}

@Composable
private fun WorkingPart(ui: EnhanceUi) {
    val p = LocalPalette.current
    val context = LocalContext.current
    var thumb by remember(ui.source) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(ui.source) {
        val src = ui.source ?: return@LaunchedEffect
        thumb = withContext(Dispatchers.IO) { previewOf(context, src.toString(), 1024) }
    }
    val shimmer = rememberInfiniteTransition(label = "shimmer")
    val sweep by shimmer.animateFloat(
        initialValue = -0.4f,
        targetValue = 1.4f,
        animationSpec = infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart),
        label = "sweep",
    )
    Spacer(Modifier.height(8.dp))
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 220.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(p.card)
            .border(1.dp, p.border, RoundedCornerShape(20.dp)),
        contentAlignment = Alignment.Center,
    ) {
        val t = thumb
        if (t != null) {
            Image(
                t,
                contentDescription = "Your photo",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(t.width.toFloat() / t.height.coerceAtLeast(1)),
            )
        }
        // A soft light moving across while the AI works
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer { alpha = 0.9f }
                .background(
                    Brush.linearGradient(
                        0f to Color.Transparent,
                        (sweep - 0.15f).coerceIn(0f, 1f) to Color.Transparent,
                        sweep.coerceIn(0f, 1f) to Color.White.copy(alpha = 0.18f),
                        (sweep + 0.15f).coerceIn(0f, 1f) to Color.Transparent,
                        1f to Color.Transparent,
                    )
                )
        )
    }
    Spacer(Modifier.height(20.dp))
    val stageText = when (ui.stage) {
        Enhancer.Stage.READING, null -> "Reading the photo"
        Enhancer.Stage.UPSCALING -> "Upscaling to 4K with AI · ${(ui.progress * 100).roundToInt()}%"
        Enhancer.Stage.HDR -> "Adding HDR colour and light"
        Enhancer.Stage.SAVING -> "Finishing"
    }
    Text(stageText, style = MaterialTheme.typography.titleMedium, color = p.label)
    Spacer(Modifier.height(10.dp))
    val overall = when (ui.stage) {
        Enhancer.Stage.READING, null -> 0.03f
        Enhancer.Stage.UPSCALING -> 0.05f + 0.80f * ui.progress
        Enhancer.Stage.HDR -> 0.88f
        Enhancer.Stage.SAVING -> 0.96f
    }
    CapsuleBar(overall)
    Spacer(Modifier.height(16.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.Lock, contentDescription = null, tint = p.green, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            "Runs on your phone. Your photo is never uploaded.",
            style = MaterialTheme.typography.bodySmall,
            color = p.secondary,
        )
    }
    Spacer(Modifier.height(6.dp))
    Text(
        "Big jobs can take up to a minute on older phones. Keep the app open.",
        style = MaterialTheme.typography.bodySmall,
        color = p.tertiary,
    )
}

@Composable
private fun DonePart(
    ui: EnhanceUi,
    output: Enhancer.Output,
    onCompare: () -> Unit,
    onSave: () -> Unit,
    onShare: () -> Unit,
    onPickAnother: () -> Unit,
) {
    val p = LocalPalette.current
    val context = LocalContext.current
    var preview by remember(output.file) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(output.file) {
        preview = withContext(Dispatchers.IO) { previewOf(context, output.file.absolutePath, 2048) }
    }
    Spacer(Modifier.height(8.dp))
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(p.card)
            .border(1.dp, p.border, RoundedCornerShape(20.dp))
            .clickable(onClick = onCompare),
        contentAlignment = Alignment.Center,
    ) {
        val img = preview
        if (img != null) {
            Image(
                img,
                contentDescription = "Enhanced photo",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(img.width.toFloat() / img.height.coerceAtLeast(1)),
            )
        } else {
            Spacer(Modifier.height(240.dp))
        }
    }
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip("${output.width} × ${output.height}")
        if (max(output.width, output.height) >= 3800) Chip("4K", strong = true)
        Chip(if (output.hdr) "HDR" else "HDR look", strong = output.hdr)
        if (output.ai) {
            val factor = max(output.width, output.height).toFloat() / max(output.srcWidth, output.srcHeight).coerceAtLeast(1)
            Chip("AI " + String.format(Locale.US, "%.1f", factor) + "×")
        }
    }
    Spacer(Modifier.height(6.dp))
    Text(
        if (output.hdr) "On HDR screens the bright parts glow, like photos from new phone cameras. " +
            "Size ${output.file.length().readableSize()}."
        else "Size ${output.file.length().readableSize()}.",
        style = MaterialTheme.typography.bodySmall,
        color = p.secondary,
    )
    Spacer(Modifier.height(18.dp))
    GlassButton("Compare with the original", onCompare, Modifier.fillMaxWidth())
    Spacer(Modifier.height(10.dp))
    when {
        ui.savedUri != null -> {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(p.green.copy(alpha = 0.12f))
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = p.green, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    "Saved to your gallery (Pictures › Storage Compressor). The original wasn't changed.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = p.label,
                )
            }
            Spacer(Modifier.height(10.dp))
            GlossyButton("Share", onShare, Modifier.fillMaxWidth(), icon = Icons.Outlined.Share)
        }
        ui.saving -> GlossyButton("Saving…", {}, Modifier.fillMaxWidth())
        else -> GlossyButton("Save to gallery", onSave, Modifier.fillMaxWidth())
    }
    if (ui.error != null) {
        Spacer(Modifier.height(8.dp))
        Text(ui.error, style = MaterialTheme.typography.bodySmall, color = p.red)
    }
    Spacer(Modifier.height(6.dp))
    Text(
        "Enhance another photo",
        style = MaterialTheme.typography.titleSmall,
        color = p.accent,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .clickable(onClick = onPickAnother)
            .padding(12.dp),
    )
    Spacer(Modifier.height(20.dp))
}

@Composable
private fun ErrorPart(message: String, onPickAnother: () -> Unit) {
    val p = LocalPalette.current
    Spacer(Modifier.height(40.dp))
    Text(message, style = MaterialTheme.typography.titleMedium, color = p.label, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(20.dp))
    GlossyButton("Pick another photo", onPickAnother, Modifier.fillMaxWidth())
}

@Composable
private fun Chip(text: String, strong: Boolean = false) {
    val p = LocalPalette.current
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = if (strong) p.background else p.label,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (strong) p.label else p.card2)
            .border(1.dp, if (strong) p.label else p.border, RoundedCornerShape(8.dp))
            .padding(horizontal = 9.dp, vertical = 4.dp),
    )
}

private fun shareFile(context: Context, file: File) {
    runCatching {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("image/jpeg")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(null, uri)
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
