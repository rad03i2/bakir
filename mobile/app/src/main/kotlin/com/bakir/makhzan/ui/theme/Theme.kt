package com.bakir.makhzan.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalLayoutDirection

private fun scheme(c: MkColors) = if (c.dark) {
    darkColorScheme(
        primary = c.brand, onPrimary = androidx.compose.ui.graphics.Color(0xFF04201C), primaryContainer = c.brandSoft, onPrimaryContainer = c.onBrandSoft,
        secondary = c.warn, onSecondary = androidx.compose.ui.graphics.Color(0xFF1F1300), secondaryContainer = c.warnSoft, onSecondaryContainer = c.warn,
        background = c.bg, onBackground = c.ink, surface = c.surface, onSurface = c.ink, surfaceVariant = c.surfaceAlt, onSurfaceVariant = c.inkSoft,
        surfaceContainer = c.surface, surfaceContainerHigh = c.surfaceAlt, surfaceContainerHighest = c.surfaceAlt, surfaceContainerLow = c.surface, surfaceContainerLowest = c.bg,
        outline = c.outline, outlineVariant = c.outlineSoft, error = c.neg, errorContainer = c.negSoft, onErrorContainer = c.neg,
    )
} else {
    lightColorScheme(
        primary = c.brand, onPrimary = androidx.compose.ui.graphics.Color.White, primaryContainer = c.brandSoft, onPrimaryContainer = c.onBrandSoft,
        secondary = c.warn, onSecondary = androidx.compose.ui.graphics.Color.White, secondaryContainer = c.warnSoft, onSecondaryContainer = c.warn,
        background = c.bg, onBackground = c.ink, surface = c.surface, onSurface = c.ink, surfaceVariant = c.surfaceAlt, onSurfaceVariant = c.inkSoft,
        surfaceContainer = c.surface, surfaceContainerHigh = c.surface, surfaceContainerHighest = c.surfaceAlt, surfaceContainerLow = c.surface, surfaceContainerLowest = c.bg,
        outline = c.outline, outlineVariant = c.outlineSoft, error = c.neg, errorContainer = c.negSoft, onErrorContainer = c.neg,
    )
}

private val MkShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/** السمة الكاملة: ألوان فاتحة/داكنة، الخط، الأشكال. التطبيق عربي فقط فالاتجاه RTL دائماً. */
@Composable
fun MakhzanTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = if (dark) DarkMk else LightMk
    CompositionLocalProvider(
        LocalMk provides colors,
        LocalLayoutDirection provides LayoutDirection.Rtl,
    ) {
        MaterialTheme(colorScheme = scheme(colors), typography = MkTypography, shapes = MkShapes, content = content)
    }
}
