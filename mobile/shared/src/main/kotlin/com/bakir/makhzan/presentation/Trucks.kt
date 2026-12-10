package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.logic.Numbers
import com.bakir.makhzan.core.logic.TrailerLine
import com.bakir.makhzan.core.logic.TrailerReport
import com.bakir.makhzan.core.logic.TrailerReports
import com.bakir.makhzan.core.logic.TruckSummary
import com.bakir.makhzan.core.logic.TruckTotals
import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.Product
import com.bakir.makhzan.core.model.Transaction
import com.bakir.makhzan.core.model.Truck
import java.math.BigDecimal
import java.math.MathContext
import java.time.LocalDate

/**
 * سطر تريلة بقيم جاهزة للعرض: تواريخها (دخول وشراء وانتهاء الكمية وانتهاء التريلة) وحسابها المستقل.
 * الأرقام المالية تُخفى عمّن لا يملك finance.view. مطابق لنسخة C#.
 */
class TruckItem(val model: Truck, val summary: TruckSummary, val report: TrailerReport, val showFinance: Boolean) {
    val id: String get() = model.id

    /** العنوان: «تريلة T-1» أو «تريلة 2026-12-01» إن لم يُكتب رقم. */
    val title: String get() = if (model.truckNo.isNotEmpty()) "تريلة ${Display.ltr(model.truckNo)}" else "تريلة ${Display.ltr(Display.date(model.arrivedOn))}"
    val dateText: String get() = Display.ltr(Display.date(model.arrivedOn) + (model.arrivedTime?.takeIf { it.isNotEmpty() }?.let { " $it" } ?: ""))
    val plate: String get() = model.plate
    val driver: String get() = model.driverName
    val supplier: String get() = model.supplier
    val sub: String get() = listOf(model.supplier, model.driverName, model.plate).filter { it.isNotEmpty() }.joinToString(" · ")
    val itemsText: String
        get() = if (summary.itemCount == 0) "لا منتجات بعد" else "${Display.num(BigDecimal(summary.itemCount))} منتجات · ${Display.num(summary.totalQty)} وحدة"
    val isEmpty: Boolean get() = summary.itemCount == 0
    val totalText: String get() = if (showFinance) Display.num(summary.grandTotal) else ""

    // ---------------------------------------------------------------- الحالة والتواريخ
    /** جارية: لم يُحدَّد لها تاريخ انتهاء (لا إغلاق يدوي ولا نفدت كميتها). */
    val isOpen: Boolean get() = !report.isClosed
    val statusText: String get() = if (isOpen) "جارية" else "منتهية"

    /** buy (أزرق) للجارية، none (رمادي) للمنتهية: يحدد لون الشارة. */
    val statusKind: String get() = if (isOpen) "buy" else "none"

    /** «من 2026-10-22 إلى 2026-11-19 · 28 يوماً» أو «من 2026-11-19 · جارية منذ 16 يوماً». */
    val periodText: String
        get() = report.endDate?.let { "من ${Display.ltr(Display.date(report.entryDate))} إلى ${Display.ltr(Display.date(it))} · ${Display.days(report.days)}" }
            ?: "من ${Display.ltr(Display.date(report.entryDate))} · جارية منذ ${Display.days(report.days)}"

    val entryText: String get() = dateText
    val purchaseText: String get() = Display.ltr(Display.date(report.purchaseDate))
    val firstSaleText: String get() = report.firstSaleOn?.let { Display.ltr(Display.date(it)) } ?: "لم يبدأ البيع"
    val quantityEndText: String get() = report.quantityEndedOn?.let { Display.ltr(Display.date(it)) } ?: if (isEmpty) "—" else "لم تنتهِ"

    /** تاريخ انتهاء التريلة: المحدَّد يدوياً، وإلا يوم نفاد كميتها. */
    val endText: String
        get() = report.endDate?.let { Display.ltr(Display.date(it)) + if (report.closedOn != null) " (يدوي)" else "" } ?: "جارية"
    val daysText: String get() = Display.days(report.days)

    // ---------------------------------------------------------------- الحساب المستقل لكل تريلة
    private fun f(v: BigDecimal): String = if (showFinance) Display.num(v) else ""

    val purchasesText: String get() = f(report.totals.purchases)
    val rentText: String get() = f(report.totals.rent)
    val expensesText: String get() = f(report.totals.expenses)
    val costText: String get() = f(report.totals.cost)
    val salesText: String get() = f(report.totals.sales)

    /** الصافي = المبيعات − (الشراء + الإيجار + المصروفات): سالب حتى تُسترجع التكلفة (كعمود «الربح» في إكسل). */
    val netText: String get() = f(report.totals.balance)
    val netTag: String get() = if (showFinance) Display.signKind(report.totals.balance) else ""

    /** الربح الفعلي للمباع: المبيعات − تكلفة ما بيع − حصّته من الإيجار والمصروفات. */
    val profitText: String get() = f(report.totals.profit)
    val profitTag: String get() = if (showFinance) Display.signKind(report.totals.profit) else ""

    /** قيمة ما بقي من بضاعة التريلة بسعر الشراء. */
    val availableCostText: String get() = f(report.totals.availableCost)
}

/** سطر منتج في تقرير التريلة (يقابل صفاً في كتلة إكسل: المشترى والمباع بشرائح الأسعار والمتوفر والباليتات والربح). */
class TrailerLineRow(val model: TrailerLine, private val product: Product?, val showFinance: Boolean) {
    val productName: String get() = product?.name ?: "(منتج محذوف)"
    val color: String get() = product?.color ?: "#999999"
    val unit: String get() = product?.unit ?: ""

    val purchasedText: String get() = Display.num(model.purchasedQty)
    val avgBuyText: String
        get() = if (showFinance && model.purchasedQty.signum() > 0) Display.num(Numbers.r2(model.purchaseTotal.divide(model.purchasedQty, MathContext.DECIMAL128))) else ""
    val purchaseTotalText: String get() = if (showFinance) Display.num(model.purchaseTotal) else ""
    val soldText: String get() = Display.num(model.soldQty)

    /** شرائح أسعار البيع، كل شريحة «الكمية × السعر»: «194 × 875» و«1,106 × 850» (تُعرض بعنصر أرقام LTR). */
    val tierTexts: List<String>
        get() = if (showFinance) model.tiers.map { "${Display.num(it.qty)} × ${Display.num(it.price)}" } else emptyList()
    val tiersText: String get() = tierTexts.joinToString(" · ")

    val salesTotalText: String get() = if (showFinance) Display.num(model.salesTotal) else ""
    val availableText: String get() = Display.num(model.availableQty)
    val isSoldOut: Boolean get() = model.availableQty.signum() <= 0
    val palletsText: String get() = model.pallets?.let { Numbers.fixed2(it) } ?: ""
    val profitText: String get() = if (showFinance) Display.num(model.profit) else ""
    val profitTag: String get() = if (showFinance) Display.signKind(model.profit) else ""
    val netText: String get() = if (showFinance) Display.num(model.balance) else ""
    val netTag: String get() = if (showFinance) Display.signKind(model.balance) else ""
}

/** سطر منتج في تفاصيل التريلة (حركة شراء). */
class TruckItemRow(val model: Transaction, private val product: Product?, val showFinance: Boolean) {
    val productName: String get() = product?.name ?: "(منتج محذوف)"
    val color: String get() = product?.color ?: "#999999"
    val unit: String get() = product?.unit ?: ""
    val qtyText: String get() = Display.num(model.qty)
    val priceText: String get() = if (showFinance) Display.num(model.price) else ""
    val totalText: String get() = if (showFinance) Display.num(model.total) else ""
    val note: String get() = model.note
}

/** تفاصيل تريلة (التواريخ والحساب المستقل + أسطر المنتجات + منتجات الشراء). */
data class TruckDetailData(
    val item: TruckItem,
    val lines: List<TrailerLineRow>,
    val items: List<TruckItemRow>,
    val countText: String,
    val itemsTotalText: String,
    val extraText: String,
    val grandText: String,
    /** جارية (لم تنتهِ كميتها ولم تُغلق) فيمكن إنهاؤها يدوياً اليوم، ويملك المستخدم تعديل التريلات. */
    val canClose: Boolean,
    /** أُغلقت يدوياً فيمكن إعادة فتحها. */
    val canReopen: Boolean,
)

/** إحصاءات صفحة التريلات. */
data class TruckListStats(val countText: String, val openCountText: String, val totalProfitText: String, val totalProfitTag: String)

object TruckList {
    /**
     * التريلات الأحدث دخولاً أولاً. [today] لحساب مدة التريلات الجارية.
     * [computed] تقارير جاهزة لهذه البيانات (من [AppState.trailerReports]) كي لا يُعاد حسابها مع كل ضغطة بحث.
     */
    fun rows(db: Database, query: String, showFinance: Boolean, today: LocalDate, computed: List<TrailerReport>? = null): List<TruckItem> {
        val q = query.trim()
        val reports = (computed ?: TrailerReports.compute(db, today)).associateBy { it.truckId }
        return db.trucks.filter { !it.deleted }
            .filter { t ->
                q.isEmpty() || listOf(t.truckNo, t.plate, t.driverName, t.supplier, t.note, Display.date(t.arrivedOn)).joinToString(" ").contains(q, ignoreCase = true)
            }
            .sortedWith(compareByDescending<Truck> { it.arrivedOn }.thenByDescending { it.arrivedTime ?: "" }.thenByDescending { it.updatedAt })
            .map { TruckItem(it, TruckTotals.compute(db, it), reports.getValue(it.id), showFinance) }
    }

    fun stats(rows: List<TruckItem>, showFinance: Boolean): TruckListStats {
        val profit = rows.fold(BigDecimal.ZERO) { a, r -> a.add(r.report.totals.profit) }
        return TruckListStats(
            countText = Display.num(BigDecimal(rows.size)),
            openCountText = Display.num(BigDecimal(rows.count { it.isOpen })),
            totalProfitText = if (showFinance) Display.num(profit) else "",
            totalProfitTag = if (showFinance) Display.signKind(profit) else "",
        )
    }

    /** تريلة واحدة بحسابها المستقل (أو null إن لم توجد). */
    fun one(db: Database, truckId: String, showFinance: Boolean, today: LocalDate, computed: List<TrailerReport>? = null): TruckItem? {
        val t = db.trucks.firstOrNull { it.id == truckId && !it.deleted } ?: return null
        val r = (if (computed != null) computed.firstOrNull { it.truckId == truckId } else TrailerReports.forTruck(db, truckId, today)) ?: return null
        return TruckItem(t, TruckTotals.compute(db, t), r, showFinance)
    }

    fun items(db: Database, truck: Truck, showFinance: Boolean): List<TruckItemRow> {
        val products = db.products.associateBy { it.id }
        return TruckTotals.items(db, truck.id).sortedBy { it.updatedAt }.map { TruckItemRow(it, products[it.productId], showFinance) }
    }

    /** أسطر منتجات التريلة بترتيب المنتجات في قاعدة البيانات (كصفوف كتلة إكسل). */
    fun lines(db: Database, item: TruckItem): List<TrailerLineRow> {
        val products = db.products.associateBy { it.id }
        return item.report.lines.map { TrailerLineRow(it, products[it.productId], item.showFinance) }
    }

    fun detail(state: AppState, truckId: String): TruckDetailData? {
        val t = state.truck(truckId) ?: return null
        val finance = state.access.canSeeFinance
        val s = TruckTotals.compute(state.db, t)
        val item = one(state.db, truckId, finance, state.today, state.trailerReports) ?: return null
        return TruckDetailData(
            item = item,
            lines = lines(state.db, item),
            items = items(state.db, t, finance),
            countText = if (s.itemCount == 0) "لا منتجات" else "${Display.num(BigDecimal(s.itemCount))} منتجات · ${Display.num(s.totalQty)} وحدة",
            itemsTotalText = Display.num(s.itemsTotal),
            extraText = Display.num(s.extraCosts),
            grandText = Display.num(s.grandTotal),
            canClose = item.isOpen && state.access.canEditTrucks,
            canReopen = t.extra.closedOn != null && state.access.canEditTrucks,
        )
    }
}
