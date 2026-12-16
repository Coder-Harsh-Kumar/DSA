package com.spacebachao.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.spacebachao.app.AppViewModel
import com.spacebachao.app.UiState
import com.spacebachao.app.data.Kind
import com.spacebachao.app.data.MediaFile
import com.spacebachao.app.data.Quality
import com.spacebachao.app.readableSize
import com.spacebachao.app.ui.theme.LocalPalette
import kotlin.math.roundToInt

/**
 * "Per file": every selected photo, video or PDF with its own quality slider. A file you don't touch follows
 * the main slider. "Apply to all" gives every selected file that level.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PerFileQualitySheet(state: UiState, vm: AppViewModel, onDismiss: () -> Unit) {
    val p = LocalPalette.current
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = p.card2) {
        Column(
            Modifier
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
        ) {
            Text("Quality for each file", style = MaterialTheme.typography.headlineSmall, color = p.label)
            Spacer(Modifier.height(4.dp))
            val main = state.effectiveQuality
            val mainText = if (main.isSmart) "Smart" else "${main.level}%"
            Text(
                "Files you don't change use the main setting ($mainText).",
                style = MaterialTheme.typography.bodySmall,
                color = p.secondary,
            )
            if (state.fileQuality.isNotEmpty()) {
                Text(
                    "Reset all to $mainText",
                    style = MaterialTheme.typography.titleSmall,
                    color = p.accent,
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .clip(CircleShape)
                        .clickable { vm.applyQualityToAll(main.level) }
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                )
            }
            Spacer(Modifier.height(8.dp))
            LazyColumn(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp),
                contentPadding = PaddingValues(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(state.selectedFiles, key = { it.key }) { f ->
                    FileRow(
                        file = f,
                        level = state.fileQuality[f.key] ?: state.effectiveQuality.level,
                        sliderStart = state.quality.level,
                        own = f.key in state.fileQuality,
                        onChange = { vm.setFileQuality(f.key, it) },
                        onReset = { vm.setFileQuality(f.key, null) },
                        onApplyAll = { vm.applyQualityToAll(it) },
                    )
                }
            }
        }
    }
}

@Composable
private fun FileRow(
    file: MediaFile,
    /** The file's level; 0 = Smart. */
    level: Int,
    /** Where the slider starts when the file is on Smart. */
    sliderStart: Int,
    own: Boolean,
    onChange: (Int) -> Unit,
    onReset: () -> Unit,
    onApplyAll: (Int) -> Unit,
) {
    val p = LocalPalette.current
    val smart = level == Quality.SMART_LEVEL
    var value by remember { mutableFloatStateOf((if (smart) sliderStart else level).toFloat()) }
    LaunchedEffect(level) { if (!smart) value = level.toFloat() }
    val shown = if (smart) Quality.SMART else Quality.of(value.roundToInt())
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(p.card)
            .border(1.dp, if (own) p.gradB else p.border, RoundedCornerShape(18.dp))
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(p.track),
                contentAlignment = Alignment.Center,
            ) {
                Icon(kindIcon(file.kind), contentDescription = null, tint = p.accent, modifier = Modifier.size(20.dp))
                if (file.kind != Kind.PDF) Thumbnail(file.uri, Modifier.size(48.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(file.name, style = MaterialTheme.typography.bodyMedium, color = p.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${file.size.readableSize()} · " + if (own) "own level" else "same as all",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (own) p.accentLight else p.secondary,
                )
            }
            Text(
                if (shown.isSmart) "Smart" else "${shown.level}%",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = p.label,
            )
        }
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
            modifier = Modifier.height(34.dp),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(shown.label, style = MaterialTheme.typography.labelMedium, color = p.secondary, modifier = Modifier.weight(1f))
            if (!shown.isSmart) {
                Text(
                    "Smart",
                    style = MaterialTheme.typography.labelLarge,
                    color = p.secondary,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { onChange(Quality.SMART_LEVEL) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
            if (own) {
                Text(
                    "Reset",
                    style = MaterialTheme.typography.labelLarge,
                    color = p.secondary,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onReset)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
            Text(
                "Apply to all",
                style = MaterialTheme.typography.labelLarge,
                color = p.accent,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable { onApplyAll(shown.level) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
}
