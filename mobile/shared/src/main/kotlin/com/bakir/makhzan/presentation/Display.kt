package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.logic.InventoryRow
import com.bakir.makhzan.core.logic.Numbers
import com.bakir.makhzan.core.logic.StockStatus
import com.bakir.makhzan.core.model.Product
import com.bakir.makhzan.core.model.Transaction
import com.bakir.makhzan.core.model.TransactionType
import java.math.BigDecimal

/** تنسيقات العرض المشتركة بين كل الشاشات. */
object Display {
    fun num(v: BigDecimal): String = Numbers.format(v)

    /** عدد بخانتين ثابتتين (للباليتات: 0.50). */
    fun fixed2(v: BigDecimal): String = Numbers.fixed2(v)

    fun statusText(s: StockStatus): String = when (s) {
        StockStatus.Ok -> "متوفر"
        StockStatus.Low -> "قارب على النفاد"
        StockStatus.Out -> "نفد"
        StockStatus.Negative -> "خطأ: كمية سالبة"
        StockStatus.None -> "بدون حركة"
    }

    fun typeText(t: TransactionType): String = if (t == TransactionType.Buy) "شراء" else "بيع"

    /** الإشارة: 1 موجب، -1 سالب، 0 صفر (لتلوين الأرقام). */
    fun sign(v: BigDecimal): Int = Numbers.r2(v).signum()
}

/** سطر حركة بقيم جاهزة للعرض. */
data class TransactionItem(
    val model: Transaction,
    val productName: String,
    val color: String,
) {
    val isBuy: Boolean get() = model.type == TransactionType.Buy
    val typeText: String get() = Display.typeText(model.type)
    val qtyText: String get() = Display.num(model.qty)
    val priceText: String get() = Display.num(model.price)
    val totalText: String get() = Display.num(model.total)
    val sub: String
        get() = listOf(model.date.toString(), model.party, model.note).filter { it.isNotBlank() }.joinToString(" · ")

    companion object {
        fun of(t: Transaction, products: Map<String, Product>): TransactionItem {
            val p = products[t.productId]
            return TransactionItem(t, p?.name ?: "(صنف محذوف)", p?.color ?: "#999999")
        }
    }
}

/** سطر جدول المخزن مع نصوصه الجاهزة. */
data class InventoryItem(val row: InventoryRow) {
    val productId: String get() = row.id
    val name: String get() = row.product.name
    val color: String get() = row.product.color
    val available: String get() = Display.num(row.available)
    val pallets: String get() = row.pallets?.let(Display::fixed2) ?: "-"
    val boughtQty: String get() = Display.num(row.boughtQty)
    val soldQty: String get() = Display.num(row.soldQty)
    val avgBuy: String get() = Display.num(row.avgBuy)
    val avgSell: String get() = if (row.soldQty.signum() > 0) Display.num(row.avgSell) else "-"
    val balance: String get() = Display.num(row.balance)
    val balanceSign: Int get() = Display.sign(row.balance)
    val profit: String get() = Display.num(row.profit)
    val profitSign: Int get() = Display.sign(row.profit)
    val statusText: String get() = Display.statusText(row.status)
}
