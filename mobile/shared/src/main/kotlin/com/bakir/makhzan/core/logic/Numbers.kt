package com.bakir.makhzan.core.logic

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

/** أدوات الأرقام: التقريب والتنسيق والقراءة (تقبل الأرقام العربية). */
object Numbers {
    private val HUNDRED = BigDecimal(100)
    private val HALF = BigDecimal("0.5")
    private val LEADING_NUMBER = Regex("""^[+-]?(\d+(\.\d*)?|\.\d+)""")

    /** دقة القسمة (34 رقماً) كما في decimal الخاص بـ C#. */
    val MC: MathContext = MathContext.DECIMAL128

    /** تقريب لخانتين عشريتين (نصف يُقرَّب للأعلى، مطابقاً للمنطق المرجعي). */
    fun r2(value: BigDecimal): BigDecimal =
        value.multiply(HUNDRED).add(HALF).setScale(0, RoundingMode.FLOOR).divide(HUNDRED)

    /** تنسيق للعرض: فواصل آلاف وأرقام لاتينية كما في ملف الإكسل (1,234,567). */
    fun format(value: BigDecimal, maxFraction: Int = 2): String {
        val frac = maxFraction.coerceIn(0, 2)
        val pattern = if (frac == 0) "#,##0" else "#,##0." + "#".repeat(frac)
        val df = DecimalFormat(pattern, DecimalFormatSymbols(Locale.US)).apply { roundingMode = RoundingMode.HALF_UP }
        return df.format(r2(value))
    }

    /** عدد بخانتين ثابتتين (للباليتات: 0.50). */
    fun fixed2(value: BigDecimal): String = r2(value).setScale(2, RoundingMode.HALF_UP).toPlainString()

    /** نص عادي بلا فواصل وبلا أصفار زائدة (لملفات CSV). */
    fun plain(value: BigDecimal): String =
        if (value.signum() == 0) "0" else value.stripTrailingZeros().toPlainString()

    /**
     * يحوّل نصاً إلى رقم: يقبل الأرقام العربية (٠-٩) والفارسية (۰-۹) وفاصل الآلاف (، ٬ ,)
     * والفاصلة العشرية العربية (٫). النص غير الرقمي يعطي 0.
     */
    fun parse(text: String?): BigDecimal {
        if (text.isNullOrBlank()) return BigDecimal.ZERO
        val sb = StringBuilder(text.length)
        for (c in text) {
            when {
                c in '٠'..'٩' -> sb.append('0' + (c - '٠'))
                c in '۰'..'۹' -> sb.append('0' + (c - '۰'))
                c == '٫' -> sb.append('.')
                c == '٬' || c == ',' || c == '،' -> Unit
                c.isWhitespace() -> Unit
                else -> sb.append(c)
            }
        }
        val m = LEADING_NUMBER.find(sb) ?: return BigDecimal.ZERO
        return m.value.toBigDecimalOrNull() ?: BigDecimal.ZERO
    }
}
