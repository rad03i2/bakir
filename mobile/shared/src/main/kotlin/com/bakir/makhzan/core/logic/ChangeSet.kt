package com.bakir.makhzan.core.logic

import com.bakir.makhzan.core.model.Database

/** تغيير واحد وصل من السحابة: سجل جديد أو معدَّل أو محذوف (حذف ناعم). */
data class RecordChange(val table: String, val id: String, val isNew: Boolean, val deleted: Boolean)

/** يقارن نسختين من قاعدة البيانات ويُرجع السجلات الجديدة والمتغيّرة (لإشعارات «تغيّر شيء عند غيرك»). مطابق لـ ChangeSet في C#. */
object ChangeSet {
    fun between(before: Database, after: Database): List<RecordChange> {
        val list = ArrayList<RecordChange>()
        diff(Tables.PRODUCTS, before.products, after.products, { it.id }, { it.updatedAt }, { it.deleted }, list)
        diff(Tables.CUSTOMERS, before.customers, after.customers, { it.id }, { it.updatedAt }, { it.deleted }, list)
        diff(Tables.TRUCKS, before.trucks, after.trucks, { it.id }, { it.updatedAt }, { it.deleted }, list)
        diff(Tables.TRANSACTIONS, before.transactions, after.transactions, { it.id }, { it.updatedAt }, { it.deleted }, list)
        diff(Tables.PAYMENTS, before.payments, after.payments, { it.id }, { it.updatedAt }, { it.deleted }, list)
        return list
    }

    private fun <T> diff(table: String, before: List<T>, after: List<T>, id: (T) -> String, stamp: (T) -> Long, deleted: (T) -> Boolean, into: MutableList<RecordChange>) {
        if (before === after) return
        val old = HashMap<String, Long>(before.size * 2)
        for (x in before) old[id(x)] = stamp(x)
        for (x in after) {
            val s = old[id(x)]
            if (s == null) {
                if (!deleted(x)) into += RecordChange(table, id(x), true, false)
            } else if (stamp(x) > s) {
                into += RecordChange(table, id(x), false, deleted(x))
            }
        }
    }
}
