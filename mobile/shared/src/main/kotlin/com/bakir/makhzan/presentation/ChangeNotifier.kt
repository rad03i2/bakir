package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.logic.RecordChange
import com.bakir.makhzan.core.logic.Tables
import com.bakir.makhzan.core.model.PaymentKind
import com.bakir.makhzan.core.model.Transaction
import com.bakir.makhzan.core.model.TransactionType
import com.bakir.makhzan.core.model.Truck
import java.math.BigDecimal

/** إشعار جاهز للعرض: عنوان قصير ونص. */
data class ChangeNotice(val title: String, val body: String) {
    /** سطر واحد للإشعار المنبثق داخل التطبيق. */
    val oneLine: String get() = if (body.isEmpty()) title else "$title: $body"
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
        return if (author == null) notices else notices.map { it.copy(body = if (it.body.isEmpty()) "من $author" else "${it.body} — $author") }
    }

    private fun one(state: AppState, c: RecordChange): ChangeNotice? {
        val db = state.db
        when (c.table) {
            Tables.TRANSACTIONS -> {
                val t: Transaction = db.transactions.firstOrNull { it.id == c.id } ?: return null
                val product = db.products.firstOrNull { it.id == t.productId }?.name ?: "صنف"
                val truck = t.truckId?.let { id -> db.trucks.firstOrNull { it.id == id } }
                val kind = if (t.type == TransactionType.Sell) "بيع" else if (truck != null) "بند شاحنة" else "شراء"
                var what = "$product × ${Display.num(t.qty)}"
                if (t.type == TransactionType.Sell) t.customerId?.let { cid -> state.customer(cid)?.let { what += " — " + it.name } }
                if (truck != null) what += " — " + truckName(truck)
                return if (c.deleted) ChangeNotice("حذف $kind", what) else ChangeNotice(if (c.isNew) "$kind جديد" else "تعديل $kind", what)
            }
            Tables.PAYMENTS -> {
                val p = db.payments.firstOrNull { it.id == c.id } ?: return null
                val who = db.customers.firstOrNull { it.id == p.customerId }?.name ?: "زبون"
                val kind = when (p.kind) { PaymentKind.Discount -> "خصم"; PaymentKind.Charge -> "زيادة على الدين"; else -> "تسديد" }
                val body = "$who: ${Display.money(p.amount)}"
                return if (c.deleted) ChangeNotice("حذف $kind", body) else ChangeNotice(if (c.isNew) "$kind جديد" else "تعديل $kind", body)
            }
            Tables.CUSTOMERS -> {
                val x = db.customers.firstOrNull { it.id == c.id } ?: return null
                return ChangeNotice(if (c.deleted) "حذف زبون" else if (c.isNew) "زبون جديد" else "تعديل زبون", x.name)
            }
            Tables.TRUCKS -> {
                val x = db.trucks.firstOrNull { it.id == c.id } ?: return null
                return ChangeNotice(
                    if (c.deleted) "حذف شاحنة" else if (c.isNew) "شاحنة جديدة" else "تعديل شاحنة",
                    truckName(x) + if (x.supplier.isNotEmpty()) " · " + x.supplier else "",
                )
            }
            Tables.PRODUCTS -> {
                val x = db.products.firstOrNull { it.id == c.id } ?: return null
                return ChangeNotice(if (c.deleted) "حذف صنف" else if (c.isNew) "صنف جديد" else "تعديل صنف", x.name)
            }
            else -> return null
        }
    }

    private fun truckName(t: Truck) = if (t.truckNo.isNotEmpty()) "شاحنة ${t.truckNo}" else "شاحنة ${Display.date(t.arrivedOn)}"
}
