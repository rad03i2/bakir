package com.bakir.makhzan.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.bakir.makhzan.core.logic.StockStatus

/**
 * ألوان نظام التصميم «مخزن». أدوار دلالية لا ألوان خام:
 * البيع = أخضر (دخل)، الشراء = نيلي (مصروف)، تحذير = كهرماني، خطأ/نفد = وردي أحمر.
 */
@Immutable
class MkColors(
    val dark: Boolean,
    // أسطح
    val bg: Color,
    val surface: Color,
    val surfaceAlt: Color,
    val outline: Color,
    val outlineSoft: Color,
    // نصوص
    val ink: Color,
    val inkSoft: Color,
    val inkFaint: Color,
    // العلامة
    val brand: Color,
    val brandSoft: Color,
    val onBrandSoft: Color,
    val heroStart: Color,
    val heroMid: Color,
    val heroEnd: Color,
    // دلالية
    val sale: Color,
    val saleSoft: Color,
    val purchase: Color,
    val purchaseSoft: Color,
    val neg: Color,
    val negSoft: Color,
    val warn: Color,
    val warnSoft: Color,
)

val LightMk = MkColors(
    dark = false,
    bg = Color(0xFFF4F6F9), surface = Color(0xFFFFFFFF), surfaceAlt = Color(0xFFF0F3F7),
    outline = Color(0xFFDDE3EB), outlineSoft = Color(0xFFE9EDF3),
    ink = Color(0xFF0E1B2C), inkSoft = Color(0xFF5A6B80), inkFaint = Color(0xFF8A99AB),
    brand = Color(0xFF0F766E), brandSoft = Color(0xFFDDF3EF), onBrandSoft = Color(0xFF064E48),
    heroStart = Color(0xFF0A5651), heroMid = Color(0xFF0F766E), heroEnd = Color(0xFF16988D),
    sale = Color(0xFF059669), saleSoft = Color(0xFFDCF7EB),
    purchase = Color(0xFF4F46E5), purchaseSoft = Color(0xFFE8E9FF),
    neg = Color(0xFFE11D48), negSoft = Color(0xFFFFE4EA),
    warn = Color(0xFFD97706), warnSoft = Color(0xFFFFF1D6),
)

val DarkMk = MkColors(
    dark = true,
    bg = Color(0xFF0A1018), surface = Color(0xFF111A27), surfaceAlt = Color(0xFF172233),
    outline = Color(0xFF263550), outlineSoft = Color(0xFF1C293C),
    ink = Color(0xFFEAF0F8), inkSoft = Color(0xFF9AABC0), inkFaint = Color(0xFF6F8099),
    brand = Color(0xFF2DD4BF), brandSoft = Color(0xFF12332F), onBrandSoft = Color(0xFFB8F3EA),
    heroStart = Color(0xFF0B3F3B), heroMid = Color(0xFF0F5F58), heroEnd = Color(0xFF138075),
    sale = Color(0xFF34D399), saleSoft = Color(0xFF0F2E25),
    purchase = Color(0xFF818CF8), purchaseSoft = Color(0xFF1B1F45),
    neg = Color(0xFFFB7185), negSoft = Color(0xFF3B1520),
    warn = Color(0xFFFBBF24), warnSoft = Color(0xFF3A2A0B),
)

val LocalMk = staticCompositionLocalOf { LightMk }

/** الوصول المختصر: `Mk.c.sale` داخل أي Composable. */
object Mk {
    val c: MkColors
        @Composable @ReadOnlyComposable get() = LocalMk.current
}

/** (لون الخط، لون الخلفية) لحالة المخزون. */
fun MkColors.status(s: StockStatus): Pair<Color, Color> = when (s) {
    StockStatus.Ok -> sale to saleSoft
    StockStatus.Low -> warn to warnSoft
    StockStatus.Out, StockStatus.Negative -> neg to negSoft
    StockStatus.None -> inkSoft to surfaceAlt
}

/** لون الإشارة: موجب أخضر، سالب أحمر، صفر عادي. */
fun MkColors.signed(sign: Int): Color = when {
    sign > 0 -> sale
    sign < 0 -> neg
    else -> ink
}
