package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.logic.TruckSummary
import com.bakir.makhzan.core.logic.TruckTotals
import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.Product
import com.bakir.makhzan.core.model.Transaction
import com.bakir.makhzan.core.model.Truck
import java.math.BigDecimal

/** سطر شاحنة بقيم جاهزة للعرض. الأسعار تُخفى عمّن لا يملك finance.view. */
class TruckItem(val model: Truck, val summary: TruckSummary, val showFinance: Boolean) {
    val id: String get() = model.id

    /** العنوان: «شاحنة T-1» أو «شاحنة 2026-12-01» إن لم يُكتب رقم. */
    val title: String get() = if (model.truckNo.isNotEmpty()) "شاحنة ${Display.ltr(model.truckNo)}" else "شاحنة ${Display.ltr(Display.date(model.arrivedOn))}"
    val dateText: String get() = Display.ltr(Display.date(model.arrivedOn) + (model.arrivedTime?.takeIf { it.isNotEmpty() }?.let { " $it" } ?: ""))
    val plate: String get() = model.plate
    val driver: String get() = model.driverName
    val supplier: String get() = model.supplier
    val sub: String get() = listOf(model.supplier, model.driverName, model.plate).filter { it.isNotEmpty() }.joinToString(" · ")
    val itemsText: String
        get() = if (summary.itemCount == 0) "لا بنود بعد" else "${Display.num(BigDecimal(summary.itemCount))} بند · ${Display.num(summary.totalQty)} وحدة"
    val isEmpty: Boolean get() = summary.itemCount == 0
    val totalText: String get() = if (showFinance) Display.num(summary.grandTotal) else ""
}

/** سطر بند في تفاصيل الشاحنة (حركة شراء). */
class TruckItemRow(val model: Transaction, private val product: Product?, val showFinance: Boolean) {
    val productName: String get() = product?.name ?: "(صنف محذوف)"
    val color: String get() = product?.color ?: "#999999"
    val unit: String get() = product?.unit ?: ""
    val qtyText: String get() = Display.num(model.qty)
    val priceText: String get() = if (showFinance) Display.num(model.price) else ""
    val totalText: String get() = if (showFinance) Display.num(model.total) else ""
    val note: String get() = model.note
}

/** تفاصيل شاحنة (الملخص + البنود). */
data class TruckDetailData(
    val item: TruckItem,
    val items: List<TruckItemRow>,
    val countText: String,
    val itemsTotalText: String,
    val extraText: String,
    val grandText: String,
)

object TruckList {
    fun rows(db: Database, query: String, showFinance: Boolean): List<TruckItem> {
        val q = query.trim()
        return db.trucks.filter { !it.deleted }
            .filter { t ->
                q.isEmpty() || listOf(t.truckNo, t.plate, t.driverName, t.supplier, t.note, Display.date(t.arrivedOn)).joinToString(" ").contains(q, ignoreCase = true)
            }
            .sortedWith(compareByDescending<Truck> { it.arrivedOn }.thenByDescending { it.arrivedTime ?: "" }.thenByDescending { it.updatedAt })
            .map { TruckItem(it, TruckTotals.compute(db, it), showFinance) }
    }

    fun items(db: Database, truck: Truck, showFinance: Boolean): List<TruckItemRow> {
        val products = db.products.associateBy { it.id }
        return TruckTotals.items(db, truck.id).sortedBy { it.updatedAt }.map { TruckItemRow(it, products[it.productId], showFinance) }
    }

    fun detail(state: AppState, truckId: String): TruckDetailData? {
        val t = state.truck(truckId) ?: return null
        val finance = state.access.canSeeFinance
        val s = TruckTotals.compute(state.db, t)
        return TruckDetailData(
            item = TruckItem(t, s, finance),
            items = items(state.db, t, finance),
            countText = if (s.itemCount == 0) "لا بنود" else "${Display.num(BigDecimal(s.itemCount))} بند · ${Display.num(s.totalQty)} وحدة",
            itemsTotalText = Display.num(s.itemsTotal),
            extraText = Display.num(s.extraCosts),
            grandText = Display.num(s.grandTotal),
        )
    }
}
