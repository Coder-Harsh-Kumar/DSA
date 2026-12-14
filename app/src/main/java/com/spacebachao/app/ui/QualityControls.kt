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
 * "How much quality to keep": 10% to 95% in steps of 5, for all selected files. [onPerFile] shows a
 * "Per file" button that opens a sheet to give single files their own level.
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
) {
    val p = LocalPalette.current
    var value by remember { mutableFloatStateOf(quality.level.toFloat()) }
    LaunchedEffect(quality.level) { value = quality.level.toFloat() }
    val shown = Quality.of(value.roundToInt())
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Quality", style = MaterialTheme.typography.titleSmall, color = p.label)
            if (onPerFile != null) {
                Spacer(Modifier.width(8.dp))
                Row(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .border(1.dp, if (perFileCount > 0) p.gradB else p.border, RoundedCornerShape(10.dp))
                        .clickable(onClick = if (locked) onLockedTap else onPerFile)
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
            Text("${shown.level}%", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = p.label)
            Spacer(Modifier.width(8.dp))
            if (locked) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(p.gold.copy(alpha = 0.14f))
                        .clickable(onClick = onLockedTap)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Lock, contentDescription = null, tint = p.gold, modifier = Modifier.size(12.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Pro", style = MaterialTheme.typography.labelMedium, color = p.gold, fontWeight = FontWeight.Bold)
                }
            } else {
                Text(
                    shown.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = p.accentLight,
                    modifier = Modifier
                        .widthIn(min = 76.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(p.gradB.copy(alpha = 0.16f))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    textAlign = TextAlign.Center,
                )
            }
        }
        Box {
            Slider(
                value = value,
                onValueChange = {
                    value = it
                    onChange(it.roundToInt())
                },
                enabled = !locked,
                valueRange = Quality.MIN.toFloat()..Quality.MAX.toFloat(),
                steps = (Quality.MAX - Quality.MIN) / Quality.STEP - 1,
                colors = SliderDefaults.colors(
                    thumbColor = p.gradB,
                    activeTrackColor = p.gradB,
                    inactiveTrackColor = p.track,
                    activeTickColor = Color.Transparent,
                    inactiveTickColor = Color.Transparent,
                    disabledThumbColor = p.tertiary,
                    disabledActiveTrackColor = p.tertiary,
                    disabledInactiveTrackColor = p.track,
                    disabledActiveTickColor = Color.Transparent,
                    disabledInactiveTickColor = Color.Transparent,
                ),
                modifier = Modifier.height(36.dp),
            )
            // A locked slider still reacts to a tap: it explains how to unlock it
            if (locked) {
                Box(
                    Modifier
                        .matchParentSize()
                        .clickable(onClick = onLockedTap)
                )
            }
        }
        Row {
            Text("Smaller file", style = MaterialTheme.typography.labelSmall, color = p.tertiary, modifier = Modifier.weight(1f))
            Text("Better quality", style = MaterialTheme.typography.labelSmall, color = p.tertiary)
        }
        if (showDescription || locked) {
            Spacer(Modifier.height(6.dp))
            Text(
                if (locked) "Free uses Balanced (75%), which looks the same as the original. Pro lets you choose any level."
                else shown.description,
                style = MaterialTheme.typography.bodySmall,
                color = p.secondary,
            )
        }
    }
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
