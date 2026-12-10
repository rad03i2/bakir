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

    /**
     * يعزل نصاً (تاريخ، نسبة...) كي يُعرض من اليسار لليمين داخل جملة عربية.
     * بدونه تنقلب مجموعات الأرقام: «2026-12-02» تصير «02-12-2026» لأن الأرقام بعد حرف عربي تُعامل كأرقام عربية
     * والشرطة تفصلها (قواعد يونيكود UAX#9). يستعمل LRI/PDI المدعومة في أندرويد وأفالونيا.
     */
    fun ltr(text: String): String = "\u2066$text\u2069"

    /** أول حرف أو رقم من الاسم (لصورة المنتج الرمزية): «بطل 500ml» → «ب». */
    fun initial(name: String): String = name.trim().firstOrNull { it.isLetterOrDigit() }?.toString() ?: "؟"

    /** مبلغ مع رمز العملة: «9,000 د.ع». */
    fun money(v: BigDecimal): String = Numbers.format(v) + " " + com.bakir.makhzan.core.model.Money.SYMBOL

    fun date(d: java.time.LocalDate): String = d.toString()

    /** عدد أيام بالعربية الصحيحة: «يوم واحد» و«يومان» و«5 أيام» و«25 يوماً». */
    fun days(n: Int): String = when {
        n <= 0 -> "أقل من يوم"
        n == 1 -> "يوم واحد"
        n == 2 -> "يومان"
        n <= 10 -> "${num(BigDecimal(n))} أيام"
        else -> "${num(BigDecimal(n))} يوماً"
    }

    /** اسم الدخول للعرض: البريد الداخلي لأسماء المستخدمين يُعرض اسماً فقط. */
    fun login(email: String): String {
        val suffix = "@" + com.bakir.makhzan.core.cloud.CloudConfig.USERNAME_DOMAIN
        return if (email.endsWith(suffix, ignoreCase = true)) email.dropLast(suffix.length) else email
    }

    /** ok / low / out / none: يحدد لون الشارات. */
    fun statusKind(s: StockStatus): String = when (s) {
        StockStatus.Ok -> "ok"
        StockStatus.Low -> "low"
        StockStatus.Out, StockStatus.Negative -> "out"
        StockStatus.None -> "none"
    }

    /** pos / neg / zero: لون الأرقام. */
    fun signKind(v: BigDecimal): String = when (sign(v)) { 1 -> "pos"; -1 -> "neg"; else -> "zero" }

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
        get() = listOf(Display.ltr(model.date.toString()), model.party, model.note).filter { it.isNotBlank() }.joinToString(" · ")

    companion object {
        fun of(t: Transaction, products: Map<String, Product>): TransactionItem {
            val p = products[t.productId]
            return TransactionItem(t, p?.name ?: "(منتج محذوف)", p?.color ?: "#999999")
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
    val initial: String get() = Display.initial(row.product.name)
    val iconKey: String? get() = ProductCatalog.iconKey(row.product.name)

    /** نسبة المتوفر من المشترى (0..1) لشريط المستوى. */
    val fill: Float
        get() = if (row.boughtQty.signum() <= 0) 0f
        else row.available.divide(row.boughtQty, 6, java.math.RoundingMode.HALF_UP).toFloat().coerceIn(0f, 1f)
}
