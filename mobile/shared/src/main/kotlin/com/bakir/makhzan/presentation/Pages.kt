package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.logic.StockStatus
import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.TransactionType
import com.bakir.makhzan.core.logic.DatabaseMerger
import com.bakir.makhzan.core.logic.MergeResult
import com.bakir.makhzan.core.storage.MakhzanJson
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.math.BigDecimal

data class Kpi(val label: String, val value: String, val hint: String, val accent: String, val sign: Int)
data class AlertItem(val name: String, val color: String, val availableText: String, val status: StockStatus) {
    val statusText: String get() = Display.statusText(status)
}
data class BarItem(val name: String, val color: String, val valueText: String, val ratio: Float)

data class DashboardData(
    val hasProducts: Boolean,
    val kpis: List<Kpi>,
    val alerts: List<AlertItem>,
    val bars: List<BarItem>,
    val recent: List<TransactionItem>,
    /** توزيع قيمة المخزون (أكبر 5 + أخرى). */
    val slices: List<StockSlice> = emptyList(),
    /** نشاط آخر 7 أيام. */
    val week: WeekActivity? = null,
    /** نسبة ما استُرجع من رأس المال (المبيعات ÷ الشراء). */
    val recovery: Float = 0f,
) {
    val recoveryPercent: Int get() = (recovery * 100).toInt()
}

object DashboardBuilder {
    fun build(state: AppState, today: java.time.LocalDate = java.time.LocalDate.now()): DashboardData {
        val report = state.report
        if (report.rows.isEmpty()) return DashboardData(false, emptyList(), emptyList(), emptyList(), emptyList())
        val t = report.totals
        val attention = t.lowCount + t.outCount
        val kpis = listOf(
            Kpi("إجمالي الشراء", Display.num(t.boughtTotal), "رأس المال المصروف", "#0ea5e9", 0),
            Kpi("إجمالي المبيعات", Display.num(t.soldTotal), "المقبوض من البيع", "#f59e0b", 0),
            Kpi("الرصيد", Display.num(t.balance), "المبيعات − الشراء", if (t.balance.signum() >= 0) "#16a34a" else "#dc2626", Display.sign(t.balance)),
            Kpi("الربح الفعلي", Display.num(t.profit), "على ما بِعتَه فقط", if (t.profit.signum() >= 0) "#16a34a" else "#dc2626", Display.sign(t.profit)),
            Kpi("قيمة المخزون", Display.num(t.stockValue), "المتوفر بسعر الشراء", "#8b5cf6", 0),
            Kpi("الأصناف", Display.num(BigDecimal(t.productCount)), if (attention > 0) "$attention تحتاج انتباه" else "كلها بحالة جيدة", "#64748b", 0),
        )
        val alerts = report.rows.filter { it.status == StockStatus.Low || it.status == StockStatus.Out || it.status == StockStatus.Negative }.map {
            AlertItem(it.product.name, it.product.color, "المتوفر: ${Display.num(it.available)} ${it.product.unit}", it.status)
        }
        val top = report.rows.filter { it.stockValue.signum() > 0 }.sortedByDescending { it.stockValue }.take(7)
        val max = top.firstOrNull()?.stockValue ?: BigDecimal.ONE
        val bars = top.map {
            BarItem(it.product.name, it.product.color, Display.num(it.stockValue), maxOf(0.02f, it.stockValue.divide(max, 6, java.math.RoundingMode.HALF_UP).toFloat()))
        }
        val products = state.db.products.associateBy { it.id }
        val recent = state.db.transactions.filter { !it.deleted }
            .sortedWith(compareByDescending<com.bakir.makhzan.core.model.Transaction> { it.date }.thenByDescending { it.updatedAt })
            .take(6).map { TransactionItem.of(it, products) }
        return DashboardData(
            true, kpis, alerts, bars, recent,
            slices = DistributionBuilder.slices(report),
            week = ActivityBuilder.week(state.db, today),
            recovery = DistributionBuilder.recovery(report),
        )
    }
}

/** مرشح حالة المخزون في صفحة المخزن. «نفد» يشمل الحالة الخاطئة (كمية سالبة). */
enum class StockFilter { All, Available, Low, Out }

data class StockCounts(val all: Int, val available: Int, val low: Int, val out: Int)

object InventoryList {
    fun matches(status: StockStatus, f: StockFilter): Boolean = when (f) {
        StockFilter.All -> true
        StockFilter.Available -> status == StockStatus.Ok
        StockFilter.Low -> status == StockStatus.Low
        StockFilter.Out -> status == StockStatus.Out || status == StockStatus.Negative
    }

    fun rows(state: AppState, query: String, filter: StockFilter = StockFilter.All): List<InventoryItem> {
        val q = query.trim()
        return state.report.rows
            .filter { matches(it.status, filter) && (q.isEmpty() || it.product.name.contains(q, ignoreCase = true)) }
            .map(::InventoryItem)
    }

    fun counts(state: AppState): StockCounts {
        val rows = state.report.rows
        return StockCounts(
            all = rows.size,
            available = rows.count { matches(it.status, StockFilter.Available) },
            low = rows.count { matches(it.status, StockFilter.Low) },
            out = rows.count { matches(it.status, StockFilter.Out) },
        )
    }
}

enum class TypeFilter { All, Buy, Sell }

data class TransactionFilter(val type: TypeFilter = TypeFilter.All, val productId: String? = null, val query: String = "")

data class TransactionListData(val items: List<TransactionItem>, val summary: String)

/** حركات يوم واحد: [net] = مبيعات اليوم − مشترياته. */
data class TransactionGroup(val date: java.time.LocalDate, val label: String, val items: List<TransactionItem>, val net: BigDecimal)

object TransactionList {
    fun build(state: AppState, f: TransactionFilter): TransactionListData {
        val products = state.db.products.associateBy { it.id }
        val q = f.query.trim()
        val items = state.db.transactions.asSequence()
            .filter { !it.deleted }
            .filter { f.type == TypeFilter.All || (f.type == TypeFilter.Buy) == (it.type == TransactionType.Buy) }
            .filter { f.productId == null || it.productId == f.productId }
            .map { TransactionItem.of(it, products) }
            .filter { q.isEmpty() || "${it.productName} ${it.model.party} ${it.model.note} ${it.model.date}".contains(q, ignoreCase = true) }
            .sortedWith(compareByDescending<TransactionItem> { it.model.date }.thenByDescending { it.model.updatedAt })
            .toList()
        val sum = items.fold(BigDecimal.ZERO) { s, i -> s + i.model.total }
        return TransactionListData(items, "${Display.num(BigDecimal(items.size))} حركة · الإجمالي: ${Display.num(sum)} ${state.currency}")
    }
}

/** الحركات المرشّحة مجمّعة حسب اليوم (الأحدث أولاً). */
fun TransactionList.groups(state: AppState, f: TransactionFilter, today: java.time.LocalDate): List<TransactionGroup> =
    build(state, f).items.groupBy { it.model.date }.toSortedMap(compareByDescending { it }).map { (date, items) ->
        val net = items.fold(BigDecimal.ZERO) { s, i -> if (i.isBuy) s - i.model.total else s + i.model.total }
        TransactionGroup(date, ArabicDates.dayLabel(date, today), items, net)
    }

/** نتيجة قراءة ملف نسخة احتياطية لدمجه. */
sealed interface ImportParse {
    data class Valid(val remote: Database) : ImportParse
    data class Invalid(val message: String) : ImportParse
}

object BackupImport {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(text: String): ImportParse {
        val clean = text.removePrefix("﻿")
        val root = try {
            json.parseToJsonElement(clean)
        } catch (_: SerializationException) {
            return ImportParse.Invalid("الملف ليس نسخة احتياطية صالحة")
        } catch (_: IllegalArgumentException) {
            return ImportParse.Invalid("الملف ليس نسخة احتياطية صالحة")
        }
        if (root !is JsonObject || root["products"] !is JsonArray || root["transactions"] !is JsonArray) {
            return ImportParse.Invalid("الملف ليس نسخة احتياطية من هذا البرنامج")
        }
        return try {
            ImportParse.Valid(MakhzanJson.deserialize(clean))
        } catch (_: SerializationException) {
            ImportParse.Invalid("الملف ليس نسخة احتياطية صالحة")
        }
    }

    fun merge(local: Database, remote: Database): MergeResult = DatabaseMerger.merge(local, remote)

    fun confirmText(r: MergeResult) = "سيُضاف ${r.added} سجل جديد ويُحدَّث ${r.updated} سجل (الأحدث يفوز). متابعة؟"
}

/** آخر تعديل محلياً بصيغة yyyy-MM-dd HH:mm أو "-". */
fun lastChangeText(db: Database, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): String {
    val m = maxOf(db.settings.updatedAt, db.products.maxOfOrNull { it.updatedAt } ?: 0, db.transactions.maxOfOrNull { it.updatedAt } ?: 0)
    if (m == 0L) return "-"
    return java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.time.Instant.ofEpochMilli(m).atZone(zone))
}
