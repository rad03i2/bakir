package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.logic.CustomerAccounts
import com.bakir.makhzan.core.logic.Receipts
import com.bakir.makhzan.core.model.Customer
import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.Money
import com.bakir.makhzan.core.model.Payment
import com.bakir.makhzan.core.model.PaymentKind
import com.bakir.makhzan.core.model.Transaction
import java.math.BigDecimal
import java.time.LocalDate

/** سطر «عنوان: قيمة» في بطاقة الوصل. */
data class ReceiptLine(val label: String, val value: String, val strong: Boolean = false)

/** قيد في كشف الحساب (التاريخ، النوع، المبلغ؛ [credit] = تخفيض للدين: تسديد أو خصم). */
data class ReceiptEntry(val date: String, val title: String, val amount: String, val credit: Boolean)

/**
 * محتوى «وصل الصورة» (بيع/قبض/تذكير/كشف حساب) المشترك بين التطبيقين؛ كل منصة ترسمه بخطها وألوانها (Canvas في أندرويد، Avalonia في ويندوز).
 * [kind]: sale | payment | discount | charge | reminder | statement. [highlightTone]: neg (دين) | pos (لا دين). ≡ ReceiptCard.cs
 */
data class ReceiptCard(
    val brand: String,
    val title: String,
    val kind: String,
    val number: String,
    val date: String,
    val customer: String,
    val code: String,
    val lines: List<ReceiptLine>,
    val entries: List<ReceiptEntry>,
    val highlightLabel: String,
    val highlightValue: String,
    val highlightTone: String,
    val footer: String,
) {
    val hasHighlight: Boolean get() = highlightValue.isNotEmpty()
    val isPositive: Boolean get() = highlightTone == "pos"
}

object ReceiptBrand {
    const val NAME = "مخزن آفا"

    /** اسم الواجهة: اسم المحل من الخادم، وإن كان الاسم الافتراضي العام («المخزن») أو فارغاً فالعلامة «مخزن آفا». */
    fun name(shopName: String): String = shopName.trim().let { if (it.isEmpty() || it == "المخزن") NAME else it }
}

object ReceiptCards {
    private const val CLOSING = "شكراً لتعاملكم"
    private const val STATEMENT_ROWS = 12

    /** رمز حساب الزبون القصير للكشف: أول 6 خانات من المعرّف بحروف كبيرة. */
    fun customerCode(id: String): String = id.filter { it.isLetterOrDigit() }.take(6).uppercase()

    private fun tone(balance: BigDecimal) = if (balance.signum() > 0) "neg" else "pos"
    private fun money(v: BigDecimal) = Receipts.money(v) + " " + Money.SYMBOL

    fun sale(brand: String, tx: Transaction, customerName: String, productName: String, unit: String, balance: BigDecimal?, footer: String): ReceiptCard {
        val remaining = tx.roundedTotal.subtract(tx.paid)
        val lines = buildList {
            add(ReceiptLine("المنتج", productName))
            add(ReceiptLine("الكمية", (Receipts.money(tx.qty) + " " + unit).trim()))
            add(ReceiptLine("السعر", money(tx.price)))
            add(ReceiptLine("الإجمالي", money(tx.roundedTotal), strong = true))
            add(ReceiptLine("المدفوع", money(tx.paid)))
            if (balance != null) add(ReceiptLine("رصيدكم الحالي", money(balance)))
        }
        return ReceiptCard(brand, "وصل بيع", "sale", tx.receiptNo, Display.date(tx.date), customerName, "", lines, emptyList(), "المتبقي من هذا الوصل", money(remaining), tone(remaining), footer)
    }

    fun payment(brand: String, p: Payment, customerName: String, balance: BigDecimal?, footer: String): ReceiptCard {
        val title = when (p.kind) { PaymentKind.Discount -> "وصل خصم"; PaymentKind.Charge -> "إشعار زيادة"; else -> "وصل قبض" }
        val label = when (p.kind) { PaymentKind.Discount -> "مبلغ الخصم"; PaymentKind.Charge -> "مبلغ الزيادة"; else -> "المبلغ المقبوض" }
        val lines = buildList {
            add(ReceiptLine(label, money(p.amount), strong = true))
            if (p.kind == PaymentKind.Payment) add(ReceiptLine("طريقة الدفع", Receipts.methodText(p.method)))
            if (p.note.isNotEmpty()) add(ReceiptLine("ملاحظة", p.note))
        }
        val kind = when (p.kind) { PaymentKind.Discount -> "discount"; PaymentKind.Charge -> "charge"; else -> "payment" }
        return ReceiptCard(
            brand, title, kind, p.receiptNo, Display.date(p.date), customerName, "", lines, emptyList(),
            if (balance != null) "رصيدكم المتبقي" else "", balance?.let(::money) ?: "", balance?.let(::tone) ?: "pos", footer,
        )
    }

    fun reminder(brand: String, c: Customer, balance: BigDecimal, overdueDays: Int, today: LocalDate): ReceiptCard {
        val lines = if (overdueDays > 0) listOf(ReceiptLine("مدة التأخير", Display.days(overdueDays))) else emptyList()
        return ReceiptCard(brand, "تذكير بالدين", "reminder", "", Display.date(today), c.name, "", lines, emptyList(), "المبلغ المستحق", money(balance), tone(balance), CLOSING)
    }

    fun statement(brand: String, db: Database, c: Customer, balance: BigDecimal, today: LocalDate): ReceiptCard {
        val rows = CustomerAccounts.statement(db, c).takeLast(STATEMENT_ROWS)
        val entries = rows.map { r ->
            val title = when (r.kind) { "opening" -> "دين سابق"; "sale" -> "بيع"; "payment" -> "تسديد"; "discount" -> "خصم"; else -> "زيادة" }
            if (r.debit.signum() > 0) ReceiptEntry(Display.date(r.date), title, "+" + Receipts.money(r.debit), false)
            else ReceiptEntry(Display.date(r.date), title, "−" + Receipts.money(r.credit), true)
        }
        return ReceiptCard(brand, "كشف حساب", "statement", "", Display.date(today), c.name, customerCode(c.id), emptyList(), entries, "الرصيد الحالي", money(balance), tone(balance), CLOSING)
    }
}
