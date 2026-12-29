package com.bakir.makhzan.core.logic

import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.Product
import com.bakir.makhzan.core.model.TransactionType
import java.math.BigDecimal

enum class StockStatus {
    /** لا شراء ولا بيع بعد. */
    None,
    Ok,

    /** المتوفر ≤ حد التنبيه. */
    Low,

    /** نفد (المتوفر = 0). */
    Out,

    /** بيع أكثر من المشترى (حالة خطأ بيانات). */
    Negative,
}

/** سطر المخزن لمنتج واحد (يقابل صفاً في جدول الإكسل). */
data class InventoryRow(
    val product: Product,
    val boughtQty: BigDecimal,
    val boughtTotal: BigDecimal,
    val soldQty: BigDecimal,
    val soldTotal: BigDecimal,
    val avgBuy: BigDecimal,
    val avgSell: BigDecimal,
    val available: BigDecimal,
    val pallets: BigDecimal?,
    val balance: BigDecimal,
    val profit: BigDecimal,
    val stockValue: BigDecimal,
    val status: StockStatus,
) {
    val id: String get() = product.id
}

data class InventoryTotals(
    val boughtTotal: BigDecimal,
    val soldTotal: BigDecimal,
    val balance: BigDecimal,
    val profit: BigDecimal,
    val stockValue: BigDecimal,
    val productCount: Int,
    val lowCount: Int,
    val outCount: Int,
)

data class InventoryReport(val rows: List<InventoryRow>, val totals: InventoryTotals) {
    fun find(productId: String): InventoryRow? = rows.firstOrNull { it.id == productId }
}

/**
 * حسابات المخزن. القيم "المشتقة" (المتوفر وغيره) لا تُخزَّن أبداً بل تُحسب من الحركات،
 * فلا يمكن أن تختلف بين جهازين.
 *  - المتوفر = Σشراء − Σبيع
 *  - الرصيد = Σمبيعات − Σشراء (يقابل عمود «الربح» في ملف الإكسل)
 *  - الربح الفعلي = Σمبيعات − (المباع × متوسط الشراء المرجّح)
 *  - قيمة المخزون = المتوفر × متوسط الشراء
 */
object InventoryCalculator {
    private class Acc {
        var boughtQty: BigDecimal = BigDecimal.ZERO
        var boughtTotal: BigDecimal = BigDecimal.ZERO
        var soldQty: BigDecimal = BigDecimal.ZERO
        var soldTotal: BigDecimal = BigDecimal.ZERO
    }

    fun compute(db: Database): InventoryReport {
        val acc = LinkedHashMap<String, Pair<Product, Acc>>()
        for (p in db.products) if (!p.deleted && p.id !in acc) acc[p.id] = p to Acc()

        for (t in db.transactions) {
            if (t.deleted) continue
            val a = acc[t.productId]?.second ?: continue
            if (t.type == TransactionType.Buy) {
                a.boughtQty += t.qty
                a.boughtTotal += t.total
            } else {
                a.soldQty += t.qty
                a.soldTotal += t.total
            }
        }

        val rows = acc.values.map { (p, a) ->
            val avgBuy = if (a.boughtQty.signum() > 0) a.boughtTotal.divide(a.boughtQty, Numbers.MC) else p.buyPrice
            val avgSell = if (a.soldQty.signum() > 0) a.soldTotal.divide(a.soldQty, Numbers.MC) else p.sellPrice
            val available = Numbers.r2(a.boughtQty - a.soldQty)
            val pallets = if (p.perPallet.signum() > 0) available.divide(p.perPallet, Numbers.MC) else null
            val status = when {
                a.boughtQty.signum() == 0 && a.soldQty.signum() == 0 -> StockStatus.None
                available.signum() < 0 -> StockStatus.Negative
                available.signum() == 0 -> StockStatus.Out
                available <= db.settings.stockAlertLimit.toBigDecimal() -> StockStatus.Low
                else -> StockStatus.Ok
            }
            InventoryRow(
                product = p, boughtQty = a.boughtQty, boughtTotal = a.boughtTotal, soldQty = a.soldQty, soldTotal = a.soldTotal,
                avgBuy = avgBuy, avgSell = avgSell, available = available, pallets = pallets,
                balance = a.soldTotal - a.boughtTotal,
                profit = a.soldTotal - a.soldQty * avgBuy,
                stockValue = available.max(BigDecimal.ZERO) * avgBuy,
                status = status,
            )
        }

        fun sum(f: (InventoryRow) -> BigDecimal): BigDecimal = Numbers.r2(rows.fold(BigDecimal.ZERO) { s, r -> s + f(r) })
        val totals = InventoryTotals(
            boughtTotal = sum { it.boughtTotal }, soldTotal = sum { it.soldTotal }, balance = sum { it.balance },
            profit = sum { it.profit }, stockValue = sum { it.stockValue },
            productCount = rows.size,
            lowCount = rows.count { it.status == StockStatus.Low },
            outCount = rows.count { it.status == StockStatus.Out },
        )
        return InventoryReport(rows, totals)
    }
}
