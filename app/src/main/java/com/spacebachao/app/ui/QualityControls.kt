package com.spacebachao.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.spacebachao.app.data.Quality
import com.spacebachao.app.engine.Estimate
import com.spacebachao.app.readableSize
import com.spacebachao.app.ui.theme.LocalPalette
import kotlin.math.roundToInt

/**
 * Quality for the selected files.
 * - Smart (default, the only choice on Free): every file gets the smallest size that still looks the same.
 * - Custom (Pro): a level from 10% to 95% for all selected files; [onPerFile] opens a sheet to give single
 *   files their own level.
 * [quality] is what will be used (Smart or a level); [customLevel] is where the slider sits in Custom.
 */
@Composable
fun QualitySlider(
    quality: Quality,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    locked: Boolean = false,
    onLockedTap: () -> Unit = {},
    showDescription: Boolean = false,
    onPerFile: (() -> Unit)? = null,
    perFileCount: Int = 0,
    customLevel: Int = if (quality.isSmart) Quality.BALANCED.level else quality.level,
    onSmart: ((Boolean) -> Unit)? = null,
) {
    val p = LocalPalette.current
    val smart = locked || quality.isSmart
    var value by remember { mutableFloatStateOf(customLevel.toFloat()) }
    LaunchedEffect(customLevel) { value = customLevel.toFloat() }
    val shown = Quality.of(value.roundToInt())
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Quality", style = MaterialTheme.typography.titleSmall, color = p.label)
            if (onPerFile != null && !locked) {
                Spacer(Modifier.width(8.dp))
                Row(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .border(1.dp, if (perFileCount > 0) p.gradB else p.border, RoundedCornerShape(10.dp))
                        .clickable(onClick = onPerFile)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Tune, contentDescription = null, tint = p.accent, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (perFileCount > 0) "Per file · $perFileCount" else "Per file",
                        style = MaterialTheme.typography.labelMedium,
                        color = p.accent,
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            if (locked) {
                // Free: Smart is on; choosing the level yourself is Pro
                ModeChip("Smart", selected = true, onClick = onLockedTap)
                Spacer(Modifier.width(6.dp))
                Row(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(p.gold.copy(alpha = 0.14f))
                        .clickable(onClick = onLockedTap)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Lock, contentDescription = null, tint = p.gold, modifier = Modifier.size(12.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Custom · Pro", style = MaterialTheme.typography.labelMedium, color = p.gold, fontWeight = FontWeight.Bold)
                }
            } else {
                ModeChip("Smart", selected = smart, onClick = { onSmart?.invoke(true) })
                Spacer(Modifier.width(6.dp))
                ModeChip(
                    if (smart) "Custom" else "${shown.level}%",
                    selected = !smart,
                    onClick = { if (smart) onChange(shown.level) },
                )
            }
        }
        if (smart) {
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(p.card2)
                    .border(1.dp, p.border, RoundedCornerShape(12.dp))
                    .then(if (locked) Modifier.clickable(onClick = onLockedTap) else Modifier)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = p.accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    "Every photo and video gets the smallest size at which it still looks exactly the same.",
                    style = MaterialTheme.typography.bodySmall,
                    color = p.secondary,
                    modifier = Modifier.weight(1f),
                )
            }
            if (locked && showDescription) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "With Pro you can also choose the quality yourself, even per file.",
                    style = MaterialTheme.typography.bodySmall,
                    color = p.tertiary,
                )
            }
        } else {
            Slider(
                value = value,
                onValueChange = {
                    value = it
                    onChange(it.roundToInt())
                },
                valueRange = Quality.MIN.toFloat()..Quality.MAX.toFloat(),
                steps = (Quality.MAX - Quality.MIN) / Quality.STEP - 1,
                colors = SliderDefaults.colors(
                    thumbColor = p.gradB,
                    activeTrackColor = p.gradB,
                    inactiveTrackColor = p.track,
                    activeTickColor = Color.Transparent,
                    inactiveTickColor = Color.Transparent,
                ),
                modifier = Modifier.height(36.dp),
            )
            Row {
                Text("Smaller file", style = MaterialTheme.typography.labelSmall, color = p.tertiary, modifier = Modifier.weight(1f))
                Text(shown.label, style = MaterialTheme.typography.labelSmall, color = p.accentLight)
                Spacer(Modifier.weight(1f))
                Text("Better quality", style = MaterialTheme.typography.labelSmall, color = p.tertiary)
            }
            if (showDescription) {
                Spacer(Modifier.height(6.dp))
                Text(shown.description, style = MaterialTheme.typography.bodySmall, color = p.secondary)
            }
        }
    }
}

/** Small pill: Smart / Custom. */
@Composable
private fun ModeChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = if (selected) p.background else p.secondary,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .widthIn(min = 56.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) p.label else p.card2)
            .border(1.dp, if (selected) p.label else p.border, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    )
}

/** Before → after sizes for the selection (MB or KB, whichever reads better). Layout never jumps. */
@Composable
fun EstimateRow(estimate: Estimate?, working: Boolean, fallbackBefore: Long, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(p.card)
            .border(1.dp, p.border, shape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Caps("Now")
            Text(
                (estimate?.before ?: fallbackBefore).readableSize(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = p.label,
                maxLines = 1,
            )
        }
        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, tint = p.secondary, modifier = Modifier.size(18.dp))
        Column(
            Modifier
                .weight(1f)
                .padding(start = 12.dp)
        ) {
            Caps(if (working) "After · updating" else "After")
            if (estimate == null) {
                Text("…", style = MaterialTheme.typography.titleMedium, color = p.secondary)
            } else {
                GradientText("~" + estimate.after.readableSize(), MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
            }
        }
        Column(Modifier.widthIn(min = 72.dp), horizontalAlignment = Alignment.End) {
            Text(
                if (estimate != null && estimate.saved > 0) "−${estimate.percent}%" else if (estimate != null) "0%" else " ",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
                color = p.green,
                maxLines = 1,
            )
            Text(
                if (estimate != null && estimate.saved > 0) "saves ${estimate.saved.readableSize()}" else if (estimate != null) "no saving" else " ",
                style = MaterialTheme.typography.labelSmall,
                color = p.secondary,
                maxLines = 1,
            )
        }
    }
}
