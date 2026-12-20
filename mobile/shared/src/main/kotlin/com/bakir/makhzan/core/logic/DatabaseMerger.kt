package com.bakir.makhzan.core.logic

import com.bakir.makhzan.core.model.Database

data class MergeResult(val database: Database, val added: Int, val updated: Int) {
    val hasChanges: Boolean get() = added > 0 || updated > 0
}

/** أسماء الجداول المتزامنة (كما في الخادم). */
object Tables {
    const val PRODUCTS = "products"
    const val CUSTOMERS = "customers"
    const val TRUCKS = "trucks"
    const val TRANSACTIONS = "transactions"
    const val PAYMENTS = "payments"
    const val MESSAGES = "outbound_messages"

    /** ترتيب الرفع: الآباء قبل الأبناء. */
    val ALL = listOf(PRODUCTS, CUSTOMERS, TRUCKS, TRANSACTIONS, PAYMENTS, MESSAGES)
}

/**
 * دمج نسخة قادمة (من السحابة) في النسخة المحلية: لكل معرّف يفوز الأحدث
 * `updatedAt` (Last-Write-Wins)، والتعادل يُبقي المحلي. الحذف الناعم ينتشر.
 * العملية متماثلة (إعادتها لا تغيّر شيئاً) ولا تعدّل المدخلات.
 * [force] يُجبر أخذ نسخة الخادم لسجلات مرفوضة (جدول، معرّف) مهما كان توقيتها.
 */
object DatabaseMerger {
    fun merge(local: Database, remote: Database, force: ((String, String) -> Boolean)? = null): MergeResult {
        val l = Normalizer.normalize(local, local.deviceId)
        val r = Normalizer.normalize(remote)
        var added = 0
        var updated = 0

        fun <T> mergeList(table: String, a: List<T>, b: List<T>, id: (T) -> String, stamp: (T) -> Long): List<T> {
            val result = ArrayList<T>(a)
            val index = HashMap<String, Int>()
            result.forEachIndexed { i, x -> index[id(x)] = i }
            for (x in b) {
                val i = index[id(x)]
                if (i == null) {
                    index[id(x)] = result.size
                    result += x
                    added++
                } else if (stamp(x) > stamp(result[i]) || (force?.invoke(table, id(x)) == true && x != result[i])) {
                    result[i] = x
                    updated++
                }
            }
            return result
        }

        val merged = Database(
            version = Database.CURRENT_VERSION,
            deviceId = l.deviceId, // يبقى معرّف الجهاز المحلي
            settings = if (r.settings.updatedAt > l.settings.updatedAt) r.settings else l.settings,
            products = mergeList(Tables.PRODUCTS, l.products, r.products, { it.id }, { it.updatedAt }),
            transactions = mergeList(Tables.TRANSACTIONS, l.transactions, r.transactions, { it.id }, { it.updatedAt }),
            customers = mergeList(Tables.CUSTOMERS, l.customers, r.customers, { it.id }, { it.updatedAt }),
            payments = mergeList(Tables.PAYMENTS, l.payments, r.payments, { it.id }, { it.updatedAt }),
            trucks = mergeList(Tables.TRUCKS, l.trucks, r.trucks, { it.id }, { it.updatedAt }),
            bookings = com.bakir.makhzan.core.model.BookingRules.merge(l.bookings,r.bookings),
            messages = mergeList(Tables.MESSAGES, l.messages, r.messages, { it.id }, { it.updatedAt }),
        )
        return MergeResult(merged, added, updated)
    }
}
