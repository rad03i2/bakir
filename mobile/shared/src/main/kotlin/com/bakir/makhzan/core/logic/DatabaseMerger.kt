package com.bakir.makhzan.core.logic

import com.bakir.makhzan.core.model.Database

data class MergeResult(val database: Database, val added: Int, val updated: Int) {
    val hasChanges: Boolean get() = added > 0 || updated > 0
}

/**
 * دمج نسخة من جهاز آخر في نسخة محلية (أساس المزامنة): لكل معرّف يفوز الأحدث
 * `updatedAt` (Last-Write-Wins)، والتعادل يُبقي المحلي. الحذف الناعم ينتشر.
 * العملية متماثلة (إعادتها لا تغيّر شيئاً) ولا تعدّل المدخلات.
 */
object DatabaseMerger {
    fun merge(local: Database, remote: Database): MergeResult {
        val l = Normalizer.normalize(local, local.deviceId)
        val r = Normalizer.normalize(remote)
        var added = 0
        var updated = 0

        fun <T> mergeList(a: List<T>, b: List<T>, id: (T) -> String, stamp: (T) -> Long): List<T> {
            val result = ArrayList<T>(a)
            val index = HashMap<String, Int>()
            result.forEachIndexed { i, x -> index[id(x)] = i }
            for (x in b) {
                val i = index[id(x)]
                if (i == null) {
                    index[id(x)] = result.size
                    result += x
                    added++
                } else if (stamp(x) > stamp(result[i])) {
                    result[i] = x
                    updated++
                }
            }
            return result
        }

        val products = mergeList(l.products, r.products, { it.id }, { it.updatedAt })
        val transactions = mergeList(l.transactions, r.transactions, { it.id }, { it.updatedAt })
        val merged = Database(
            version = Database.CURRENT_VERSION,
            deviceId = l.deviceId, // يبقى معرّف الجهاز المحلي
            settings = if (r.settings.updatedAt > l.settings.updatedAt) r.settings else l.settings,
            products = products,
            transactions = transactions,
        )
        return MergeResult(merged, added, updated)
    }
}
