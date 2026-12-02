package com.bakir.makhzan.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

private val Teal = Color(0xFF0F766E)

private val LightScheme = lightColorScheme(
    primary = Teal,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE6F4F2),
    onPrimaryContainer = Color(0xFF0B3B36),
    secondary = Color(0xFFF59E0B),
    onSecondary = Color(0xFF1F1300),
    secondaryContainer = Color(0xFFFEF3D7),
    onSecondaryContainer = Color(0xFF5B3A00),
    background = Color(0xFFF1F5F6),
    onBackground = Color(0xFF10222B),
    surface = Color.White,
    onSurface = Color(0xFF10222B),
    surfaceVariant = Color(0xFFF8FAFB),
    onSurfaceVariant = Color(0xFF4B6068),
    outline = Color(0xFFDBE4E7),
    outlineVariant = Color(0xFFE6EDEF),
    error = Color(0xFFB91C1C),
    errorContainer = Color(0xFFFDE8E8),
    onErrorContainer = Color(0xFF7F1D1D),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFF2DD4BF),
    onPrimary = Color(0xFF04201C),
    primaryContainer = Color(0xFF12312F),
    onPrimaryContainer = Color(0xFFBFF3EA),
    secondary = Color(0xFFFBBF24),
    onSecondary = Color(0xFF1F1300),
    secondaryContainer = Color(0xFF3A2C0C),
    onSecondaryContainer = Color(0xFFFDE7A8),
    background = Color(0xFF0C1519),
    onBackground = Color(0xFFE6EEF0),
    surface = Color(0xFF142229),
    onSurface = Color(0xFFE6EEF0),
    surfaceVariant = Color(0xFF101C22),
    onSurfaceVariant = Color(0xFF93A8B0),
    outline = Color(0xFF25363E),
    outlineVariant = Color(0xFF1D2D34),
    error = Color(0xFFF87171),
    errorContainer = Color(0xFF3A1717),
    onErrorContainer = Color(0xFFFECACA),
)

/** ألوان دلالية إضافية (موجب/سالب/تحذير/صف المجاميع). */
@Immutable
class SemanticColors(
    val pos: Color,
    val posBg: Color,
    val neg: Color,
    val negBg: Color,
    val warn: Color,
    val warnBg: Color,
    val totalsBg: Color,
    val totalsInk: Color,
)

private val LightSemantic = SemanticColors(
    Color(0xFF15803D), Color(0xFFE3F6E9), Color(0xFFB91C1C), Color(0xFFFDE8E8),
    Color(0xFFB45309), Color(0xFFFEF3D7), Color(0xFF111C20), Color(0xFFFFE066),
)
private val DarkSemantic = SemanticColors(
    Color(0xFF4ADE80), Color(0xFF12301F), Color(0xFFF87171), Color(0xFF3A1717),
    Color(0xFFFBBF24), Color(0xFF3A2C0C), Color(0xFF0A1215), Color(0xFFFFE066),
)

val LocalSemantic = staticCompositionLocalOf { LightSemantic }

val MaterialTheme.semantic: SemanticColors
    @Composable get() = LocalSemantic.current

@Composable
fun MakhzanTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSemantic provides if (dark) DarkSemantic else LightSemantic) {
        MaterialTheme(colorScheme = if (dark) DarkScheme else LightScheme, content = content)
    }
}
