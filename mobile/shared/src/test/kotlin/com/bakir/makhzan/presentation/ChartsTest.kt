package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.testing.SampleData
import com.bakir.makhzan.core.logic.StockStatus
import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.Product
import com.bakir.makhzan.core.model.Transaction
import com.bakir.makhzan.core.model.TransactionType
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private val TODAY = LocalDate.of(2026, 12, 2) // الأربعاء
private fun d(v: Int) = BigDecimal(v)

private fun tx(id: String, type: TransactionType, pid: String, qty: Int, price: Int, date: LocalDate, deleted: Boolean = false) =
    Transaction(id = id, type = type, productId = pid, qty = d(qty), price = d(price), date = date, updatedAt = 1, deleted = deleted)

private fun demoState(): AppState = AppState.of(SampleData.addTo(Database.empty("t"), 1, TODAY))

class ArabicDatesTest {
    @Test
    fun `weekday names and labels`() {
        assertEquals("الأربعاء", ArabicDates.weekday(TODAY))
        assertEquals("أربعاء", ArabicDates.weekdayShort(TODAY))
        assertEquals("الأربعاء · ${Display.ltr("2026-12-02")}", ArabicDates.dateLine(TODAY))
        assertEquals("اليوم", ArabicDates.dayLabel(TODAY, TODAY))
        assertEquals("أمس", ArabicDates.dayLabel(TODAY.minusDays(1), TODAY))
        assertEquals("الأحد · ${Display.ltr("2026-11-29")}", ArabicDates.dayLabel(LocalDate.of(2026, 11, 29), TODAY))
    }

    @Test
    fun `initial skips spaces and symbols`() {
        assertEquals("ب", Display.initial("بطل 500ml"))
        assertEquals("5", Display.initial("  500ml"))
        assertEquals("؟", Display.initial("  - "))
    }
}

class ActivityTest {
    @Test
    fun `week sums sales and purchases per day inside the window only`() {
        val db = Database(
            products = listOf(Product(id = "a", name = "A")),
            transactions = listOf(
                tx("1", TransactionType.Sell, "a", 10, 100, TODAY),                    // 1000 مبيعات اليوم
                tx("2", TransactionType.Sell, "a", 5, 100, TODAY),                     // +500
                tx("3", TransactionType.Buy, "a", 20, 50, TODAY.minusDays(2)),         // 1000 شراء
                tx("4", TransactionType.Sell, "a", 1, 100, TODAY.minusDays(6)),        // أقدم يوم في النافذة
                tx("5", TransactionType.Sell, "a", 99, 100, TODAY.minusDays(7)),       // خارج النافذة
                tx("6", TransactionType.Sell, "a", 99, 100, TODAY.plusDays(1)),        // مستقبل: خارج
                tx("7", TransactionType.Sell, "a", 99, 100, TODAY, deleted = true),    // محذوفة
            ),
        )
        val w = ActivityBuilder.week(db, TODAY)
        assertEquals(7, w.days.size)
        assertEquals(TODAY.minusDays(6), w.days.first().date)
        assertEquals(TODAY, w.days.last().date)
        assertEquals(0, d(1500).compareTo(w.days.last().sales))
        assertEquals(0, d(1000).compareTo(w.days[4].purchases))
        assertEquals(0, d(100).compareTo(w.days.first().sales))
        assertEquals(0, d(1600).compareTo(w.salesTotal))
        assertEquals(0, d(1000).compareTo(w.purchasesTotal))
        assertTrue(w.hasActivity)
        assertEquals(1f, w.ratio(d(1500)))
        assertEquals(0f, ActivityBuilder.week(Database.empty("x"), TODAY).ratio(d(5)))
        assertFalse(ActivityBuilder.week(Database.empty("x"), TODAY).hasActivity)
    }

    @Test
    fun `demo data fills the chart`() {
        val w = ActivityBuilder.week(demoState().db, TODAY)
        assertTrue(w.hasActivity)
        assertTrue(w.salesTotal.signum() > 0)
    }
}

class DistributionTest {
    @Test
    fun `slices are top five plus others and sum to one`() {
        val slices = DistributionBuilder.slices(demoState().report)
        assertEquals("بطل 420ml", slices.first().name)
        assertEquals(6, slices.size)
        assertEquals("أخرى", slices.last().name)
        assertEquals(1.0, slices.sumOf { it.fraction.toDouble() }, 0.001)
        // مرتّبة تنازلياً (عدا «أخرى»)
        assertEquals(slices.dropLast(1).sortedByDescending { it.value }, slices.dropLast(1))
    }

    @Test
    fun `recovery ratio and empty cases`() {
        val r = demoState().report
        assertEquals(0.4321f, DistributionBuilder.recovery(r), 0.001f) // 2,229,925 ÷ 5,160,720
        assertEquals(43, DashboardBuilder.build(demoState(), TODAY).recoveryPercent)
        assertTrue(DistributionBuilder.slices(AppState.of(Database.empty("t")).report).isEmpty())
        assertEquals(0f, DistributionBuilder.recovery(AppState.of(Database.empty("t")).report))
    }

    @Test
    fun `dashboard carries chart data`() {
        val data = DashboardBuilder.build(demoState(), TODAY)
        assertEquals(6, data.slices.size)
        assertTrue(data.week!!.hasActivity)
    }
}

class InventoryFilterTest {
    @Test
    fun `counts and filters by status`() {
        val s = demoState()
        val c = InventoryList.counts(s)
        assertEquals(10, c.all)
        assertEquals(6, c.available)
        assertEquals(0, c.low)
        assertEquals(2, c.out)
        assertEquals(setOf("كولا", "كاسة الضيف"), InventoryList.rows(s, "", StockFilter.Out).map { it.name }.toSet())
        assertEquals(6, InventoryList.rows(s, "", StockFilter.Available).size)
        assertEquals(1, InventoryList.rows(s, "420", StockFilter.Available).size)
        assertEquals(10, InventoryList.rows(s, "", StockFilter.All).size)
    }

    @Test
    fun `low stock appears under low and fill ratio is clamped`() {
        val p = Product(id = "a", name = "قليل", minStock = d(10))
        val db = Database(
            products = listOf(p),
            transactions = listOf(tx("1", TransactionType.Buy, "a", 100, 5, TODAY), tx("2", TransactionType.Sell, "a", 95, 9, TODAY)),
        )
        val s = AppState.of(db)
        assertEquals(StockStatus.Low, s.report.rows[0].status)
        assertEquals(1, InventoryList.counts(s).low)
        assertEquals(0.05f, InventoryList.rows(s, "")[0].fill, 0.001f)
        assertEquals(0f, InventoryList.rows(AppState.of(Database(products = listOf(p))), "")[0].fill)
    }
}

class GroupingTest {
    @Test
    fun `groups by day newest first with labels and net`() {
        val db = Database(
            products = listOf(Product(id = "a", name = "A")),
            transactions = listOf(
                tx("1", TransactionType.Buy, "a", 10, 100, TODAY.minusDays(1)),
                tx("2", TransactionType.Sell, "a", 4, 100, TODAY),
                tx("3", TransactionType.Sell, "a", 2, 100, TODAY),
                tx("4", TransactionType.Sell, "a", 1, 100, LocalDate.of(2026, 11, 29)),
            ),
        )
        val g = TransactionList.groups(AppState.of(db), TransactionFilter(), TODAY)
        assertEquals(listOf("اليوم", "أمس", "الأحد · ${Display.ltr("2026-11-29")}"), g.map { it.label })
        assertEquals(listOf(2, 1, 1), g.map { it.items.size })
        assertEquals(0, d(600).compareTo(g[0].net))
        assertEquals(0, d(-1000).compareTo(g[1].net)) // يوم شراء فقط
        // الفلتر يؤثر على المجموعات
        assertEquals(1, TransactionList.groups(AppState.of(db), TransactionFilter(type = TypeFilter.Buy), TODAY).size)
    }
}
