package com.spacebachao.app.ui.theme

import com.spacebachao.app.R

import androidx.compose.ui.text.font.FontFamily

import androidx.compose.ui.text.font.Font

import androidx.compose.ui.text.TextStyle

import androidx.compose.ui.graphics.SolidColor

import androidx.compose.ui.graphics.Brush

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Brand palette taken from the Storage Compressor logo: deep navy, cyan → violet gradient, soft glows. */
@Immutable
data class Palette(
    val background: Color,
    val glowTeal: Color,
    val glowPurple: Color,
    val card: Color,
    val card2: Color,
    val border: Color,
    val label: Color,
    val secondary: Color,
    val tertiary: Color,
    val separator: Color,
    val track: Color,
    val thumb: Color,
    val onThumb: Color,
    val button: Color,
    val onButton: Color,
    val accent: Color,
    val accentLight: Color,
    val gradA: Color,
    val gradB: Color,
    val gradC: Color,
    val logoA: Color,
    val logoB: Color,
    val logoC: Color,
    val gold: Color,
    val goldDeep: Color,
    val onGold: Color,
    val green: Color,
    val greenLight: Color,
    val red: Color,
    val orange: Color,
) {
    /** Cyan → indigo → violet, like the logo and the "Download" button. */
    val brand: List<Color> get() = listOf(gradA, gradB, gradC)
    val logo: List<Color> get() = listOf(logoA, logoB, logoC)

    /** Solid accent for buttons, selection marks and icon circles (flat, like Teji). */
    val accentFill: Brush get() = SolidColor(button)
}

/**
 * Flat dark slate (like Teji): solid panels with a thin line border, no glows, no glass.
 * Accent: the logo's indigo-violet (solid on buttons; the cyan → violet gradient only on the logo, the name
 * and big numbers).
 */
val Brand = Palette(
    background = Color(0xFF0A0F17),
    glowTeal = Color(0xFF0A0F17),
    glowPurple = Color(0xFF0A0F17),
    card = Color(0xFF111824),
    card2 = Color(0xFF172131),
    border = Color(0xFF22304A),
    label = Color(0xFFE8EDF5),
    secondary = Color(0xFF8B98AD),
    tertiary = Color(0xFF5E6A80),
    separator = Color(0xFF22304A),
    track = Color(0xFF1C2738),
    thumb = Color(0xFFE8EDF5),
    onThumb = Color.White,
    button = Color(0xFF6366F1),
    onButton = Color.White,
    accent = Color(0xFF8B93FF),
    accentLight = Color(0xFFB4BAFF),
    gradA = Color(0xFF27CCEF),
    gradB = Color(0xFF6A7DF4),
    gradC = Color(0xFFA256F6),
    logoA = Color(0xFF5FD3F8),
    logoB = Color(0xFF7B86F5),
    logoC = Color(0xFFA25CF6),
    gold = Color(0xFFF3D28B),
    goldDeep = Color(0xFFD9A84E),
    onGold = Color(0xFF1C1405),
    green = Color(0xFF1FC48D),
    greenLight = Color(0xFF5EDBB0),
    red = Color(0xFFF0525B),
    orange = Color(0xFFF5B544),
)

val LocalPalette = staticCompositionLocalOf { Brand }

/** Teji's fonts: Figtree for text, Bricolage Grotesque for big headings (both OFL, licences in assets/licenses). */
private val Figtree = FontFamily(
    Font(R.font.figtree_regular, FontWeight.Normal),
    Font(R.font.figtree_medium, FontWeight.Medium),
    Font(R.font.figtree_semibold, FontWeight.SemiBold),
    Font(R.font.figtree_bold, FontWeight.Bold),
    Font(R.font.figtree_extrabold, FontWeight.ExtraBold),
    Font(R.font.figtree_extrabold, FontWeight.Black),
)

private val Bricolage = FontFamily(
    Font(R.font.bricolage_semibold, FontWeight.SemiBold),
    Font(R.font.bricolage_semibold, FontWeight.Medium),
    Font(R.font.bricolage_semibold, FontWeight.Normal),
    Font(R.font.bricolage_bold, FontWeight.Bold),
    Font(R.font.bricolage_extrabold, FontWeight.ExtraBold),
    Font(R.font.bricolage_extrabold, FontWeight.Black),
)

private val AppTypography = Typography().let { t ->
    fun TextStyle.body() = copy(fontFamily = Figtree)
    fun TextStyle.display() = copy(fontFamily = Bricolage)
    t.copy(
        displayLarge = t.displayLarge.display().copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-1.5).sp),
        displayMedium = t.displayMedium.display().copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-1.2).sp),
        displaySmall = t.displaySmall.display().copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.8).sp),
        headlineLarge = t.headlineLarge.display().copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.6).sp),
        headlineMedium = t.headlineMedium.display().copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        headlineSmall = t.headlineSmall.display().copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
        titleLarge = t.titleLarge.body().copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp),
        titleMedium = t.titleMedium.body().copy(fontWeight = FontWeight.Bold),
        titleSmall = t.titleSmall.body().copy(fontWeight = FontWeight.Bold),
        bodyLarge = t.bodyLarge.body(),
        bodyMedium = t.bodyMedium.body(),
        bodySmall = t.bodySmall.body(),
        labelLarge = t.labelLarge.body().copy(fontWeight = FontWeight.Bold),
        labelMedium = t.labelMedium.body().copy(fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp),
        labelSmall = t.labelSmall.body().copy(fontWeight = FontWeight.SemiBold),
    )
}

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(30.dp),
)

@Composable
fun SpaceBachaoTheme(content: @Composable () -> Unit) {
    val p = Brand
    val scheme = darkColorScheme(
        primary = p.button,
        onPrimary = p.onButton,
        secondary = p.accent,
        background = p.background,
        onBackground = p.label,
        surface = p.background,
        onSurface = p.label,
        surfaceVariant = p.card,
        onSurfaceVariant = p.secondary,
        surfaceContainer = p.card,
        surfaceContainerHigh = p.card2,
        surfaceContainerHighest = p.card2,
        outline = p.border,
        error = p.red,
    )
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(colorScheme = scheme, typography = AppTypography, shapes = AppShapes, content = content)
    }
}
