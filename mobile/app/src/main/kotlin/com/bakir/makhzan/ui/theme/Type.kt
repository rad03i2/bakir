package com.bakir.makhzan.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.bakir.makhzan.R

/** IBM Plex Sans Arabic (OFL): عربي ولاتيني بخط واحد، وأرقامه متناسقة العرض فتصطف في الجداول. */
val PlexArabic = FontFamily(
    Font(R.font.ibm_plex_sans_arabic_regular, FontWeight.Normal),
    Font(R.font.ibm_plex_sans_arabic_medium, FontWeight.Medium),
    Font(R.font.ibm_plex_sans_arabic_semibold, FontWeight.SemiBold),
    Font(R.font.ibm_plex_sans_arabic_bold, FontWeight.Bold),
)

private fun style(size: Int, weight: FontWeight, line: Int) =
    TextStyle(fontFamily = PlexArabic, fontSize = size.sp, fontWeight = weight, lineHeight = line.sp, letterSpacing = 0.sp)

/** سلّم الخطوط: ارتفاع السطر سخيّ لأن العربية تحتاج مساحة رأسية. */
val MkTypography = Typography(
    displayLarge = style(40, FontWeight.Bold, 52),
    displayMedium = style(34, FontWeight.Bold, 44),
    displaySmall = style(30, FontWeight.Bold, 40),
    headlineLarge = style(28, FontWeight.Bold, 38),
    headlineMedium = style(24, FontWeight.Bold, 34),
    headlineSmall = style(21, FontWeight.SemiBold, 30),
    titleLarge = style(19, FontWeight.SemiBold, 28),
    titleMedium = style(16, FontWeight.SemiBold, 24),
    titleSmall = style(14, FontWeight.SemiBold, 22),
    bodyLarge = style(16, FontWeight.Normal, 25),
    bodyMedium = style(14, FontWeight.Normal, 22),
    bodySmall = style(12, FontWeight.Normal, 18),
    labelLarge = style(14, FontWeight.Medium, 20),
    labelMedium = style(12, FontWeight.Medium, 17),
    labelSmall = style(11, FontWeight.Medium, 16),
)
