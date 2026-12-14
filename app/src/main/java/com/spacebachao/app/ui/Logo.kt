package com.spacebachao.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.spacebachao.app.ui.theme.LocalPalette
import com.spacebachao.app.ui.theme.Palette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Logo tile: the app's dark slate with a thin rim (like Teji's icon). */
private val LogoTile = Color(0xFF111824)
private val LogoRim = Color(0xFF26344F)

/**
 * The logo: two arrows (cyan → violet) pressing towards a white line, on a dark tile.
 * [squeeze] 0 = normal; 1 = arrows pressed into the line (the "compress" move in the opening animation).
 * [shine] -1 = none; 0..1 = a soft light sweeping across the tile.
 * [line] 0..1 = how much of the middle line is drawn (it grows out from the centre).
 * [arrows] 0..1 = the arrows sliding in from the top and bottom edges (1 = in place).
 * The launcher icon (res/drawable/ic_launcher_*.xml) and the store icon use the same shapes and colours.
 */
fun DrawScope.drawLogoMark(
    p: Palette,
    squeeze: Float = 0f,
    shine: Float = -1f,
    line: Float = 1f,
    arrows: Float = 1f,
) {
    val s = size.minDimension
    val corner = CornerRadius(s * 0.26f, s * 0.26f)
    drawRoundRect(color = LogoTile, size = Size(s, s), cornerRadius = corner)
    val rim = (s * 0.012f).coerceAtLeast(1f)
    drawRoundRect(
        color = LogoRim,
        topLeft = Offset(rim / 2, rim / 2),
        size = Size(s - rim, s - rim),
        cornerRadius = CornerRadius(s * 0.26f - rim / 2, s * 0.26f - rim / 2),
        style = Stroke(rim),
    )
    val clip = Path().apply { addRoundRect(RoundRect(0f, 0f, s, s, corner)) }
    clipPath(clip) {
        val w = s * 0.08f
        val cx = s / 2
        val d = s * 0.07f * squeeze
        // Middle line: grows from the centre, a little wider while pressed
        if (line > 0.02f) {
            val half = s * (0.23f + 0.04f * squeeze) * line.coerceIn(0f, 1f)
            drawLine(Color.White, Offset(cx - half, s * 0.5f), Offset(cx + half, s * 0.5f), w, StrokeCap.Round)
        }
        if (arrows > 0f) {
            val fade = arrows.coerceIn(0f, 1f)
            val away = (1f - arrows) * s * 0.5f
            val brush = Brush.verticalGradient(p.logo, startY = s * 0.17f, endY = s * 0.83f)
            fun seg(x1: Float, y1: Float, x2: Float, y2: Float, dy: Float) =
                drawLine(brush, Offset(x1, y1 + dy), Offset(x2, y2 + dy), w, StrokeCap.Round, alpha = fade)
            // Top arrow pointing down
            val t = d - away
            seg(cx, s * 0.17f, cx, s * 0.40f, t)
            seg(cx - s * 0.12f, s * 0.29f, cx, s * 0.41f, t)
            seg(cx + s * 0.12f, s * 0.29f, cx, s * 0.41f, t)
            // Bottom arrow pointing up
            val b = -d + away
            seg(cx, s * 0.83f, cx, s * 0.60f, b)
            seg(cx - s * 0.12f, s * 0.71f, cx, s * 0.59f, b)
            seg(cx + s * 0.12f, s * 0.71f, cx, s * 0.59f, b)
        }
        if (shine in 0f..1f) {
            val x = -s * 0.7f + shine * s * 2.2f
            drawRect(
                Brush.linearGradient(
                    0f to Color.Transparent,
                    0.5f to Color.White.copy(alpha = 0.16f),
                    1f to Color.Transparent,
                    start = Offset(x, 0f),
                    end = Offset(x + s * 0.45f, s * 0.45f),
                ),
                size = Size(s, s),
            )
        }
    }
}

/** The app logo (static). */
@Composable
fun AppLogo(size: Dp, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Canvas(modifier.size(size)) { drawLogoMark(p) }
}

/**
 * Opening animation (about 1.5 s), logo only: the dark tile pops in, the white line draws out from the
 * centre, the two arrows shoot in from the edges and press into it (the "compress" move) with a little
 * bounce, a ring ripples out and a light sweeps across, then the logo zooms softly into the app.
 */
@Composable
fun LogoSplash(onDone: () -> Unit) {
    val p = LocalPalette.current
    val pop = remember { Animatable(0f) }
    val line = remember { Animatable(0f) }
    val arrows = remember { Animatable(0f) }
    val squeeze = remember { Animatable(0f) }
    val ring = remember { Animatable(0f) }
    val shine = remember { Animatable(-1f) }
    val exit = remember { Animatable(0f) }
    val done by rememberUpdatedState(onDone)

    LaunchedEffect(Unit) {
        launch { pop.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 420f)) }
        delay(160)
        line.animateTo(1f, tween(200, easing = FastOutSlowInEasing))
        arrows.animateTo(1f, tween(240, easing = FastOutLinearInEasing))
        // Impact: the arrows press into the line, the ring and the light start together
        launch { ring.animateTo(1f, tween(650, easing = LinearOutSlowInEasing)) }
        launch {
            shine.snapTo(0f)
            shine.animateTo(1f, tween(520, easing = LinearEasing))
            shine.snapTo(-1f)
        }
        squeeze.animateTo(1f, tween(110, easing = FastOutSlowInEasing))
        squeeze.animateTo(0f, spring(dampingRatio = 0.4f, stiffness = 520f))
        delay(220)
        exit.animateTo(1f, tween(300, easing = FastOutSlowInEasing))
        done()
    }

    val logo = 108.dp
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = 1f - exit.value }
            .background(p.background)
            // Taps wait until the app is shown
            .pointerInput(Unit) { detectTapGestures { } },
        contentAlignment = Alignment.Center,
    ) {
        // Ring that ripples out from the tile at the moment of impact
        Canvas(Modifier.size(logo * 2.2f)) {
            val r = ring.value
            if (r > 0f && r < 1f) {
                val base = logo.toPx()
                val side = base * (1f + 0.9f * r)
                val tl = Offset((size.width - side) / 2, (size.height - side) / 2)
                drawRoundRect(
                    brush = Brush.linearGradient(p.logo, start = tl, end = Offset(tl.x + side, tl.y + side)),
                    topLeft = tl,
                    size = Size(side, side),
                    cornerRadius = CornerRadius(side * 0.26f, side * 0.26f),
                    style = Stroke(width = 3.dp.toPx() * (1f - r) + 0.5f),
                    alpha = (1f - r) * 0.8f,
                )
            }
        }
        Canvas(
            Modifier
                .size(logo)
                .graphicsLayer {
                    val sc = (0.55f + 0.45f * pop.value) * (1f + 0.22f * exit.value)
                    // A soft "squash" while the arrows press in
                    scaleX = sc * (1f + 0.04f * squeeze.value)
                    scaleY = sc * (1f - 0.06f * squeeze.value)
                    alpha = pop.value.coerceIn(0f, 1f)
                }
        ) { drawLogoMark(p, squeeze = squeeze.value, shine = shine.value, line = line.value, arrows = arrows.value) }
    }
}
