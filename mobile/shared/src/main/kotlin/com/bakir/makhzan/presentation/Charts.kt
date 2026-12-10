package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.logic.InventoryReport
import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.TransactionType
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

/** أسماء الأيام والتواريخ بالعربية (أرقام لاتينية كما في بقية التطبيق). */
object ArabicDates {
    // java.time: الاثنين = 1 ... الأحد = 7
    private val full = listOf("الاثنين", "الثلاثاء", "الأربعاء", "الخميس", "الجمعة", "السبت", "الأحد")
    private val short = listOf("اثنين", "ثلاثاء", "أربعاء", "خميس", "جمعة", "سبت", "أحد")

    fun weekday(d: LocalDate): String = full[d.dayOfWeek.value - 1]
    fun weekdayShort(d: LocalDate): String = short[d.dayOfWeek.value - 1]

    /** «اليوم» / «أمس» / «الأحد · 2026-11-29». */
    fun dayLabel(d: LocalDate, today: LocalDate): String = when (d) {
        today -> "اليوم"
        today.minusDays(1) -> "أمس"
        else -> "${weekday(d)} · ${Display.ltr(d.toString())}"
    }

    /** «الأربعاء · 2026-12-02». */
    fun dateLine(today: LocalDate): String = "${weekday(today)} · ${Display.ltr(today.toString())}"
}

/** يوم واحد في رسم النشاط: مجموع المبيعات والمشتريات. */
data class DayBar(val date: LocalDate, val label: String, val sales: BigDecimal, val purchases: BigDecimal)

data class WeekActivity(val days: List<DayBar>, val salesTotal: BigDecimal, val purchasesTotal: BigDecimal) {
    /** أكبر قيمة في الرسم (لتحجيم الأعمدة). */
    val max: BigDecimal = days.flatMap { listOf(it.sales, it.purchases) }.maxOrNull() ?: BigDecimal.ZERO
    val hasActivity: Boolean get() = max.signum() > 0

    /** نسبة قيمة من أكبر عمود (0..1). */
    fun ratio(v: BigDecimal): Float =
        if (max.signum() == 0) 0f else v.divide(max, 6, RoundingMode.HALF_UP).toFloat()
}

object ActivityBuilder {
    /** نشاط آخر [days] يوماً تنتهي باليوم [today] (الأقدم أولاً). الحركات المحذوفة لا تُحسب. */
    fun week(db: Database, today: LocalDate, days: Int = 7): WeekActivity {
        val start = today.minusDays((days - 1).toLong())
        val sales = HashMap<LocalDate, BigDecimal>()
        val buys = HashMap<LocalDate, BigDecimal>()
        for (t in db.transactions) {
            if (t.deleted || t.date < start || t.date > today) continue
            val map = if (t.type == TransactionType.Sell) sales else buys
            map[t.date] = (map[t.date] ?: BigDecimal.ZERO) + t.total
        }
        val bars = (0 until days).map { i ->
            val d = start.plusDays(i.toLong())
            DayBar(d, ArabicDates.weekdayShort(d), sales[d] ?: BigDecimal.ZERO, buys[d] ?: BigDecimal.ZERO)
        }
        return WeekActivity(bars, bars.fold(BigDecimal.ZERO) { s, b -> s + b.sales }, bars.fold(BigDecimal.ZERO) { s, b -> s + b.purchases })
    }
}

/** شريحة في رسم توزيع قيمة المخزون. */
data class StockSlice(val name: String, val color: String, val value: BigDecimal, val fraction: Float)

object DistributionBuilder {
    private const val OTHERS_COLOR = "#94a3b8"

    /** أكبر [top] منتجات بقيمة المخزون، والباقي مجمّع في «أخرى». المجموع = 1. */
    fun slices(report: InventoryReport, top: Int = 5): List<StockSlice> {
        val rows = report.rows.filter { it.stockValue.signum() > 0 }.sortedByDescending { it.stockValue }
        val total = rows.fold(BigDecimal.ZERO) { s, r -> s + r.stockValue }
        if (total.signum() == 0) return emptyList()
        fun frac(v: BigDecimal) = v.divide(total, 6, RoundingMode.HALF_UP).toFloat()
        val head = rows.take(top).map { StockSlice(it.product.name, it.product.color, it.stockValue, frac(it.stockValue)) }
        val rest = rows.drop(top)
        if (rest.isEmpty()) return head
        val restValue = rest.fold(BigDecimal.ZERO) { s, r -> s + r.stockValue }
        return head + StockSlice("أخرى", OTHERS_COLOR, restValue, frac(restValue))
    }

    /** نسبة ما استُرجع من رأس المال: المبيعات ÷ الشراء (0 إن لم يوجد شراء). قد تتجاوز 1 عند الربح. */
    fun recovery(report: InventoryReport): Float {
        val bought = report.totals.boughtTotal
        if (bought.signum() <= 0) return 0f
        return report.totals.soldTotal.divide(bought, 6, RoundingMode.HALF_UP).toFloat()
    }
}
