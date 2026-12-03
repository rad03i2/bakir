package com.bakir.makhzan.core.logic

import com.bakir.makhzan.core.model.PaymentKind
import com.bakir.makhzan.core.model.PaymentMethod
import java.math.BigDecimal
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

data class SaleReceipt(
    val shop: String, val receiptNo: String, val date: String, val customerName: String, val productName: String, val unit: String,
    val qty: BigDecimal, val price: BigDecimal, val total: BigDecimal, val paid: BigDecimal, val balance: BigDecimal?,
    val footer: String, val currency: String,
)

data class PaymentReceipt(
    val shop: String, val receiptNo: String, val date: String, val customerName: String, val kind: PaymentKind, val method: PaymentMethod,
    val amount: BigDecimal, val note: String, val balance: BigDecimal?, val footer: String, val currency: String,
)

/** نصوص الوصولات والتذكيرات (تُرسل واتساب أو تُشارَك). مطابقة تماماً للمرجع JavaScript. */
object Receipts {
    private const val RULE = "━━━━━━━━━━"

    /** مبلغ للعرض: صحيح بفواصل آلاف، وغيره بخانتين ثابتتين (مثل نص التذكير في الخادم). */
    fun money(v: BigDecimal): String {
        val r = Numbers.r2(v)
        val a = r.abs()
        val whole = a.stripTrailingZeros().scale() <= 0
        val df = DecimalFormat(if (whole) "#,##0" else "#,##0.00", DecimalFormatSymbols(Locale.US))
        return (if (r.signum() < 0) "-" else "") + df.format(a)
    }

    /** قالب التذكير: {name} {amount} {currency} {shop} {days}. */
    fun renderTemplate(template: String, name: String, amount: String, currency: String, shop: String, days: Int): String =
        template.replace("{name}", name).replace("{amount}", amount).replace("{currency}", currency)
            .replace("{shop}", shop).replace("{days}", days.toString())

    fun methodText(m: PaymentMethod): String = when (m) {
        PaymentMethod.Cash -> "نقداً"
        PaymentMethod.Transfer -> "تحويل"
        PaymentMethod.Check -> "صك"
        PaymentMethod.Other -> "أخرى"
    }

    fun saleText(r: SaleReceipt): String {
        val c = r.currency
        return join(
            "*${r.shop}*",
            if (r.receiptNo.isNotEmpty()) "وصل بيع رقم ${r.receiptNo}" else "وصل بيع",
            "التاريخ: ${r.date}",
            if (r.customerName.isNotEmpty()) "الزبون: ${r.customerName}" else "",
            RULE,
            r.productName,
            "${money(r.qty)} ${r.unit} × ${money(r.price)} = ${money(r.total)} $c",
            RULE,
            "الإجمالي: ${money(r.total)} $c",
            "المدفوع: ${money(r.paid)} $c",
            "المتبقي: ${money(r.total.subtract(r.paid))} $c",
            r.balance?.let { "رصيدكم الحالي: ${money(it)} $c" } ?: "",
            r.footer,
        )
    }

    fun paymentText(r: PaymentReceipt): String {
        val c = r.currency
        val title = when (r.kind) { PaymentKind.Discount -> "وصل خصم"; PaymentKind.Charge -> "إشعار زيادة"; else -> "وصل قبض" }
        val label = when (r.kind) { PaymentKind.Discount -> "مبلغ الخصم"; PaymentKind.Charge -> "مبلغ الزيادة"; else -> "المبلغ المقبوض" }
        return join(
            "*${r.shop}*",
            if (r.receiptNo.isNotEmpty()) "$title رقم ${r.receiptNo}" else title,
            "التاريخ: ${r.date}",
            if (r.customerName.isNotEmpty()) "الزبون: ${r.customerName}" else "",
            RULE,
            "$label: ${money(r.amount)} $c",
            if (r.kind == PaymentKind.Payment) "طريقة الدفع: ${methodText(r.method)}" else "",
            if (r.note.isNotEmpty()) "ملاحظة: ${r.note}" else "",
            RULE,
            r.balance?.let { "رصيدكم الآن: ${money(it)} $c" } ?: "",
            r.footer,
        )
    }

    private fun join(vararg lines: String): String = lines.filter { it.isNotEmpty() }.joinToString("\n")
}
