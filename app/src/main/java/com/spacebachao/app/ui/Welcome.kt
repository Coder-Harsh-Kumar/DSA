package com.spacebachao.app.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.spacebachao.app.ui.theme.LocalPalette
import kotlinx.coroutines.launch

/**
 * First launch: three short slides (what the app does, quality, privacy), then the photo & video permission.
 * After the slides were seen once, it opens straight on the permission page.
 * [deniedForever]: Android won't ask again, so the button opens the app's settings instead.
 */
@Composable
fun WelcomeScreen(
    seen: Boolean,
    deniedForever: Boolean,
    onSeen: () -> Unit,
    onGrant: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val p = LocalPalette.current
    val pages = 4
    val pager = rememberPagerState(initialPage = if (seen) pages - 1 else 0, pageCount = { pages })
    val scope = rememberCoroutineScope()
    val last = pager.currentPage == pages - 1
    LaunchedEffect(last) { if (last) onSeen() }

    Column(
        Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .padding(horizontal = 24.dp, vertical = 16.dp),
    ) {
        Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
            AppLogo(28.dp)
            Spacer(Modifier.width(10.dp))
            Wordmark(MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), Modifier.weight(1f))
            if (!last) {
                Text(
                    "Skip",
                    style = MaterialTheme.typography.titleSmall,
                    color = p.secondary,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { scope.launch { pager.animateScrollToPage(pages - 1) } }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
        HorizontalPager(state = pager, modifier = Modifier.weight(1f).fillMaxWidth()) { page ->
            when (page) {
                0 -> Slide(
                    art = { HeroArt() },
                    title = "Free up space.\nKeep every memory.",
                    body = "Storage Compressor shrinks your photos, videos and scanned PDFs right on your phone, " +
                        "so you get gigabytes back without deleting anything.",
                )
                1 -> Slide(
                    art = { BeforeAfterArt() },
                    title = "Same quality.\nMuch less space.",
                    body = "Photos are saved as HEIC and videos as H.265, the modern formats new phones use. " +
                        "Each photo's date and place stay the same as the original, so your gallery stays in order.",
                )
                2 -> Slide(
                    art = { PrivacyArt() },
                    title = "Private by design.",
                    body = "Everything is compressed on your phone. Your photos and videos are never uploaded. " +
                        "Originals wait in the Bin, so you can undo anything.",
                )
                else -> PermissionPage(deniedForever)
            }
        }
        Dots(pages, pager.currentPage)
        Spacer(Modifier.height(18.dp))
        when {
            !last -> GlossyButton(
                "Next",
                { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
                Modifier.fillMaxWidth(),
                icon = Icons.AutoMirrored.Filled.ArrowForward,
            )
            deniedForever -> GlossyButton("Open Settings", onOpenSettings, Modifier.fillMaxWidth(), icon = Icons.Outlined.Settings)
            else -> GlossyButton("Allow access to photos & videos", onGrant, Modifier.fillMaxWidth())
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun Slide(art: @Composable () -> Unit, title: String, body: String) {
    val p = LocalPalette.current
    // Centred on tall screens, scrolls on short ones
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val artHeight = if (maxHeight < 560.dp) 150.dp else 220.dp
    Column(
        Modifier
            .verticalScroll(rememberScrollState())
            .heightIn(min = maxHeight)
            .padding(top = 8.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.fillMaxWidth().height(artHeight), contentAlignment = Alignment.Center) { art() }
        Spacer(Modifier.height(28.dp))
        Text(title, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, color = p.label)
        Spacer(Modifier.height(12.dp))
        Text(body, style = MaterialTheme.typography.bodyLarge, color = p.secondary)
    }
    }
}

@Composable
private fun PermissionPage(deniedForever: Boolean) {
    val p = LocalPalette.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
    Column(
        Modifier
            .verticalScroll(rememberScrollState())
            .heightIn(min = maxHeight)
            .padding(top = 8.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        AppLogo(72.dp)
        Spacer(Modifier.height(24.dp))
        Text("Let's find what's\ntaking your space", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, color = p.label)
        Spacer(Modifier.height(12.dp))
        Text(
            "Storage Compressor needs to see your photos and videos to find the big ones and make them smaller.",
            style = MaterialTheme.typography.bodyLarge,
            color = p.secondary,
        )
        Spacer(Modifier.height(20.dp))
        GlassCard {
            Point(Icons.Outlined.PhoneAndroid, "Everything stays on your phone")
            Point(Icons.Outlined.CloudOff, "Nothing is uploaded, ever")
            Point(Icons.Outlined.Restore, "Originals are kept in the Bin so you can undo")
        }
        Spacer(Modifier.height(14.dp))
        Text(
            if (deniedForever) {
                "Access was turned off. In Settings, open Permissions › Photos and videos and choose Allow."
            } else {
                "Location access is only used so photo locations aren't lost."
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (deniedForever) p.orange else p.tertiary,
        )
    }
    }
}

@Composable
private fun Point(icon: ImageVector, text: String) {
    val p = LocalPalette.current
    Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(p.gradB.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, contentDescription = null, tint = p.accentLight, modifier = Modifier.size(17.dp)) }
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, color = p.label)
    }
}

@Composable
private fun Dots(count: Int, current: Int) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
        repeat(count) { i ->
            val w by animateDpAsState(if (i == current) 22.dp else 7.dp, label = "dot")
            Box(
                Modifier
                    .padding(horizontal = 3.dp)
                    .size(width = w, height = 7.dp)
                    .clip(CircleShape)
                    .background(if (i == current) p.gradB else p.track)
            )
        }
    }
}

// ---------- Slide pictures (drawn, no image files) ----------

/** The logo with a soft glow and three file "chips" around it. */
@Composable
private fun HeroArt() {
    val p = LocalPalette.current
    Box(contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(220.dp)) {
            drawCircle(Brush.radialGradient(listOf(p.gradB.copy(alpha = 0.35f), Color.Transparent)), radius = size.minDimension / 2)
        }
        AppLogo(112.dp)
        Chip("Photos", Modifier.align(Alignment.TopStart).padding(start = 8.dp, top = 22.dp))
        Chip("Videos", Modifier.align(Alignment.CenterEnd).padding(end = 0.dp))
        Chip("PDFs", Modifier.align(Alignment.BottomStart).padding(start = 22.dp, bottom = 16.dp))
    }
}

@Composable
private fun Chip(text: String, modifier: Modifier) {
    val p = LocalPalette.current
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = p.label,
        modifier = modifier
            .clip(CircleShape)
            .background(p.card2)
            .border(1.dp, p.border, CircleShape)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

/** A big photo tile and a smaller one with the same picture: the size goes down, the picture stays. */
@Composable
private fun BeforeAfterArt() {
    val p = LocalPalette.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth()) {
        PhotoTile(150, "4.8 MB", p.secondary)
        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, tint = p.accentLight, modifier = Modifier.padding(horizontal = 12.dp).size(28.dp))
        PhotoTile(112, "1.6 MB", p.green)
    }
}

@Composable
private fun PhotoTile(sizeDp: Int, label: String, labelColor: Color) {
    val p = LocalPalette.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(
            Modifier
                .size(sizeDp.dp)
                .clip(RoundedCornerShape(18.dp))
        ) {
            val w = size.width
            val h = size.height
            drawRect(Brush.verticalGradient(listOf(Color(0xFF3B7BD8), Color(0xFF7FC4F5)), endY = h * 0.7f))
            drawCircle(Color(0xFFFFE08A), radius = w * 0.09f, center = Offset(w * 0.72f, h * 0.26f))
            val back = Path().apply {
                moveTo(0f, h * 0.78f); lineTo(w * 0.30f, h * 0.46f); lineTo(w * 0.52f, h * 0.68f)
                lineTo(w * 0.70f, h * 0.52f); lineTo(w, h * 0.80f); lineTo(w, h); lineTo(0f, h); close()
            }
            drawPath(back, Color(0xFF2F6F5A))
            val front = Path().apply {
                moveTo(0f, h * 0.90f); lineTo(w * 0.45f, h * 0.72f); lineTo(w, h * 0.92f); lineTo(w, h); lineTo(0f, h); close()
            }
            drawPath(front, Color(0xFF3E8F6E))
        }
        Spacer(Modifier.height(10.dp))
        Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = labelColor)
    }
}

/** A phone with a lock: nothing leaves it. */
@Composable
private fun PrivacyArt() {
    val p = LocalPalette.current
    Box(contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(220.dp)) {
            drawCircle(Brush.radialGradient(listOf(p.gradA.copy(alpha = 0.25f), Color.Transparent)), radius = size.minDimension / 2)
            val pw = size.width * 0.42f
            val ph = size.height * 0.70f
            val left = (size.width - pw) / 2
            val top = (size.height - ph) / 2
            drawRoundRect(p.card2, topLeft = Offset(left, top), size = Size(pw, ph), cornerRadius = CornerRadius(26f, 26f))
            drawRoundRect(
                p.accentFill,
                topLeft = Offset(left, top),
                size = Size(pw, ph),
                cornerRadius = CornerRadius(26f, 26f),
                style = Stroke(width = 6f),
            )
            drawLine(p.border, Offset(size.width / 2 - 18f, top + 18f), Offset(size.width / 2 + 18f, top + 18f), 6f, StrokeCap.Round)
        }
        Box(
            Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(p.accentFill),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.Lock, contentDescription = null, tint = Color.White, modifier = Modifier.size(30.dp))
        }
    }
}
