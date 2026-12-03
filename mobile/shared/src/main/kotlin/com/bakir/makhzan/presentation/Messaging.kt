package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.cloud.Perm
import com.bakir.makhzan.core.logic.CustomerAccounts
import com.bakir.makhzan.core.logic.PaymentReceipt
import com.bakir.makhzan.core.logic.Phone
import com.bakir.makhzan.core.logic.Receipts
import com.bakir.makhzan.core.logic.SaleReceipt
import com.bakir.makhzan.core.model.Customer
import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.Money
import com.bakir.makhzan.core.model.OutboundMessage
import com.bakir.makhzan.core.model.Payment
import com.bakir.makhzan.core.model.PaymentKind
import com.bakir.makhzan.core.model.Transaction
import java.math.BigDecimal
import java.time.Instant

/** نص جاهز للإرسال مع رقم الزبون ومرجعه (لتسجيل الرسالة بعد الإرسال). */
data class ComposedMessage(
    val kind: String,
    val title: String,
    val text: String,
    val phone: String,
    val customerId: String?,
    val refType: String?,
    val refId: String?,
    val balance: BigDecimal?,
)

/** يبني نصوص الوصولات والتذكيرات من البيانات وإعدادات المحل. مطابق لـ Makhzan.Presentation.Messaging. */
class Messaging(private val appState: () -> AppState, private val newId: () -> String = { java.util.UUID.randomUUID().toString() }) {
    private val state get() = appState()
    private val receiptCfg get() = state.me?.receipt ?: com.bakir.makhzan.core.cloud.ReceiptSettings()

    private fun bestPhone(c: Customer?): String = if (c == null) "" else if (Phone.normalize(c.phone).isNotEmpty()) c.phone else c.phone2

    fun saleReceipt(tx: Transaction): ComposedMessage {
        val s = state
        val c = tx.customerId?.let { s.customer(it) }
        val product = s.product(tx.productId)
        val balance = if (c != null && receiptCfg.showBalance) s.accountOf(c.id).balance else null
        val r = SaleReceipt(
            s.shopName, tx.receiptNo, Display.date(tx.date), c?.name ?: tx.party, product?.name ?: "؟", product?.unit ?: "",
            tx.qty, tx.price, tx.roundedTotal, tx.paid, balance, receiptCfg.footer, Money.SYMBOL,
        )
        return ComposedMessage(OutboundMessage.RECEIPT, "وصل بيع", Receipts.saleText(r), bestPhone(c), c?.id, "transaction", tx.id, balance)
    }

    fun paymentReceipt(p: Payment): ComposedMessage? {
        val s = state
        val c = s.customer(p.customerId) ?: return null
        val balance = if (receiptCfg.showBalance) s.accountOf(c.id).balance else null
        val r = PaymentReceipt(s.shopName, p.receiptNo, Display.date(p.date), c.name, p.kind, p.method, p.amount, p.note, balance, receiptCfg.footer, Money.SYMBOL)
        val title = when (p.kind) { PaymentKind.Discount -> "وصل خصم"; PaymentKind.Charge -> "إشعار زيادة"; else -> "وصل قبض" }
        return ComposedMessage(OutboundMessage.RECEIPT, title, Receipts.paymentText(r), bestPhone(c), c.id, "payment", p.id, balance)
    }

    /** تذكير بالدين الحالي بقالب المحل. */
    fun reminderFor(c: Customer): ComposedMessage {
        val s = state
        val a = s.accountOf(c.id)
        val tpl = s.me?.reminders?.template?.takeIf { it.isNotEmpty() } ?: DEFAULT_TEMPLATE
        val text = Receipts.renderTemplate(tpl, c.name, Receipts.money(a.balance), Money.SYMBOL, s.shopName, a.overdueDays)
        return ComposedMessage(OutboundMessage.REMINDER, "تذكير بالدين", text, bestPhone(c), c.id, null, null, a.balance)
    }

    /** كشف حساب نصي مختصر (آخر 15 حركة). */
    fun statement(c: Customer, today: java.time.LocalDate): ComposedMessage {
        val s = state
        val rows = CustomerAccounts.statement(s.db, c)
        val a = s.accountOf(c.id)
        val lines = mutableListOf("*${s.shopName}*", "كشف حساب: ${c.name}", "التاريخ: ${Display.date(today)}", "━━━━━━━━━━")
        for (r in rows.takeLast(15)) {
            val title = when (r.kind) { "opening" -> "دين سابق"; "sale" -> "بيع"; "payment" -> "تسديد"; "discount" -> "خصم"; else -> "زيادة" }
            val amount = if (r.debit.signum() > 0) "+" + Receipts.money(r.debit) else "−" + Receipts.money(r.credit)
            lines.add("${Display.date(r.date)}  $title  $amount")
        }
        lines.add("━━━━━━━━━━")
        lines.add("الرصيد الحالي: ${Receipts.money(a.balance)} ${Money.SYMBOL}")
        return ComposedMessage(OutboundMessage.STATEMENT, "كشف حساب", lines.joinToString("\n"), bestPhone(c), c.id, null, null, a.balance)
    }

    fun canRecord(kind: String): Boolean {
        val acc = state.access
        return acc.canSendReminders || (kind != OutboundMessage.REMINDER && (acc.can(Perm.SALES_CREATE) || acc.can(Perm.PAYMENTS_CREATE)))
    }

    /** رابط واتساب بالنص، أو فارغ إن كان رقم الزبون غير صالح. */
    fun link(m: ComposedMessage, text: String): String = Phone.waLink(m.phone, text)

    /** يسجّل الرسالة «مُرسلة» في الطابور (يُستدعى بعد فتح واتساب). */
    fun recordSent(db: Database, m: ComposedMessage, text: String, existing: OutboundMessage?, now: Long): Database {
        val sentAt = Instant.ofEpochMilli(now).toString()
        return if (existing == null) {
            db.copy(
                messages = db.messages + OutboundMessage(
                    id = newId(), kind = m.kind, mode = "manual", status = "sent", customerId = m.customerId, phoneWa = Phone.normalize(m.phone),
                    body = text, refType = m.refType, refId = m.refId, sentAt = sentAt, attempts = 1, balanceSnapshot = m.balance, updatedAt = now,
                ),
            )
        } else {
            db.copy(
                messages = db.messages.map {
                    if (it.id == existing.id) it.copy(status = "sent", sentAt = sentAt, attempts = it.attempts + 1, body = text, updatedAt = now) else it
                },
            )
        }
    }

    companion object {
        const val DEFAULT_TEMPLATE = "السلام عليكم {name}،\nنذكّركم بأن رصيدكم المستحق لدى {shop} هو {amount} {currency}.\nنرجو التفضل بالتسديد. شكراً لتعاملكم."
    }
}
