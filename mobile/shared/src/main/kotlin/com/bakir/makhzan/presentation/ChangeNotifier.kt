package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.logic.RecordChange
import com.bakir.makhzan.core.logic.Tables
import com.bakir.makhzan.core.model.PaymentKind
import com.bakir.makhzan.core.model.Transaction
import com.bakir.makhzan.core.model.TransactionType
import com.bakir.makhzan.core.model.Truck
import java.math.BigDecimal

/**
 * وجهة النقر على إشعار: الصفحة التي يفتحها التطبيق. تُخزَّن نصاً ([key]) كي تمرّ عبر Intent في أندرويد وكما هي في ويندوز.
 * مطابق لـ Makhzan.Presentation.NoticeTarget.
 */
data class NoticeTarget(val kind: String, val id: String = "") {
    val key: String get() = if (id.isEmpty()) kind else "$kind:$id"

    companion object {
        const val CUSTOMER = "customer"
        const val TRUCK = "truck"
        const val TRANSACTIONS = "transactions"
        const val INVENTORY = "inventory"
        const val CUSTOMERS = "customers"
        const val TRUCKS = "trucks"

        fun customer(id: String) = NoticeTarget(CUSTOMER, id)
        fun truck(id: String) = NoticeTarget(TRUCK, id)

        /** يقرأ مفتاحاً نصياً؛ null إن كان فارغاً أو غير معروف. */
        fun parse(key: String?): NoticeTarget? {
            if (key.isNullOrBlank()) return null
            val i = key.indexOf(':')
            val kind = if (i < 0) key else key.substring(0, i)
            val id = if (i < 0) "" else key.substring(i + 1)
            return when (kind) {
                "chat", "booking", "product" -> NoticeTarget(kind,id)
                CUSTOMER, TRUCK -> if (id.isEmpty()) null else NoticeTarget(kind, id)
                TRANSACTIONS, INVENTORY, CUSTOMERS, TRUCKS -> if (id.isEmpty()) NoticeTarget(kind) else null
                else -> null
            }
        }
    }
}

/** إشعار جاهز للعرض: عنوان قصير ونص، و[target] مفتاح الصفحة التي يفتحها النقر عليه (فارغ = الرئيسية). */
data class ChangeNotice(val title: String, val body: String, val target: String = "") {
    /** سطر واحد للإشعار المنبثق داخل التطبيق. */
    val oneLine: String get() = if (body.isEmpty()) title else "$title: $body"

    /** الوجهة بعد التحليل (null = الرئيسية). */
    val destination: NoticeTarget? get() = NoticeTarget.parse(target)
}

/**
 * يحوّل ما وصل من الأجهزة الأخرى (سجلات جديدة/معدَّلة/محذوفة) إلى إشعارات مفهومة بالعربية، بحسب صلاحيات المستخدم الحالي
 * (لا يُذكر ما لا يراه). عند كثرة التغييرات يُجمَع في إشعار واحد. مطابق لـ ChangeNotifier في C#.
 */
object ChangeNotifier {
    const val MAX_INDIVIDUAL = 3

    fun describe(state: AppState, changes: List<RecordChange>, by: String?): List<ChangeNotice> {
        val visible = changes.filter { state.access.canSee(it.table) }
        if (visible.isEmpty()) return emptyList()
        val author = by?.trim()?.takeIf { it.isNotEmpty() }
        val notices = visible.mapNotNull { one(state, it) }
        if (notices.isEmpty()) return emptyList()
        if (notices.size > MAX_INDIVIDUAL) {
            return listOf(ChangeNotice("${Display.num(BigDecimal(notices.size))} تغييرات جديدة", if (author == null) "تحقق من الصفحات المتأثرة" else "من $author"))
        }
        return if (author == null) notices else notices.map { it.copy(title = "$author: ${it.title}") }
    }

    private fun one(state: AppState, c: RecordChange): ChangeNotice? {
        val db = state.db
        when (c.table) {
            Tables.TRANSACTIONS -> {
                val t: Transaction = db.transactions.firstOrNull { it.id == c.id } ?: return null
                val product = db.products.firstOrNull { it.id == t.productId }?.name ?: "منتج"
                val truck = t.truckId?.let { id -> db.trucks.firstOrNull { it.id == id } }
                val kind = if (t.type == TransactionType.Sell) "بيع" else if (truck != null) "منتج تريلة" else "شراء"
                var what = "$product × ${Display.num(t.qty)}"
                if (t.type == TransactionType.Sell) t.customerId?.let { cid -> state.customer(cid)?.let { what += " — " + it.name } }
                if (truck != null) what += " — " + truckName(truck)
                val target = when {
                    truck != null -> NoticeTarget.truck(truck.id)
                    t.type == TransactionType.Sell && t.customerId != null && state.customer(t.customerId!!) != null -> NoticeTarget.customer(t.customerId!!)
                    else -> NoticeTarget(NoticeTarget.TRANSACTIONS)
                }.key
                return if (c.deleted) ChangeNotice("حذف $kind", what, target) else ChangeNotice(if (c.isNew) "$kind جديد" else "تعديل $kind", what, target)
            }
            Tables.PAYMENTS -> {
                val p = db.payments.firstOrNull { it.id == c.id } ?: return null
                val who = db.customers.firstOrNull { it.id == p.customerId }?.name ?: "زبون"
                val kind = when (p.kind) { PaymentKind.Discount -> "خصم"; PaymentKind.Charge -> "زيادة على الدين"; else -> "تسديد" }
                val body = "$who: ${Display.money(p.amount)}"
                val target = (if (state.customer(p.customerId) != null) NoticeTarget.customer(p.customerId) else NoticeTarget(NoticeTarget.CUSTOMERS)).key
                return if (c.deleted) ChangeNotice("حذف $kind", body, target) else ChangeNotice(if (c.isNew) "$kind جديد" else "تعديل $kind", body, target)
            }
            Tables.CUSTOMERS -> {
                val x = db.customers.firstOrNull { it.id == c.id } ?: return null
                return ChangeNotice(
                    if (c.deleted) "حذف زبون" else if (c.isNew) "زبون جديد" else "تعديل زبون", x.name,
                    (if (c.deleted) NoticeTarget(NoticeTarget.CUSTOMERS) else NoticeTarget.customer(x.id)).key,
                )
            }
            Tables.TRUCKS -> {
                val x = db.trucks.firstOrNull { it.id == c.id } ?: return null
                return ChangeNotice(
                    if (c.deleted) "حذف تريلة" else if (c.isNew) "تريلة جديدة" else "تعديل تريلة",
                    truckName(x) + if (x.supplier.isNotEmpty()) " · " + x.supplier else "",
                    (if (c.deleted) NoticeTarget(NoticeTarget.TRUCKS) else NoticeTarget.truck(x.id)).key,
                )
            }
            Tables.PRODUCTS -> {
                val x = db.products.firstOrNull { it.id == c.id } ?: return null
                return ChangeNotice(if (c.deleted) "حذف منتج" else if (c.isNew) "منتج جديد" else "تعديل منتج", x.name, NoticeTarget.INVENTORY)
            }
            Tables.MESSAGES -> {
                val msg = db.messages.firstOrNull { it.id == c.id && it.status == "sent" } ?: return null
                val name = msg.customerId?.let { state.customer(it)?.name } ?: "زبون"
                return ChangeNotice(if (msg.channel == "sms") "رسالة SMS مرسلة" else "رسالة مرسلة", name,
                    msg.customerId?.let { NoticeTarget.customer(it).key } ?: NoticeTarget.CUSTOMERS)
            }
            else -> return null
        }
    }

    private fun truckName(t: Truck) = if (t.truckNo.isNotEmpty()) "تريلة ${t.truckNo}" else "تريلة ${Display.date(t.arrivedOn)}"
}
