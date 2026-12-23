package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.cloud.ActivityEntry
import com.bakir.makhzan.core.cloud.MeInfo
import com.bakir.makhzan.core.cloud.Perm
import com.bakir.makhzan.core.model.TransactionType
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Never reuse an account's journal in another shop, account or permission set. */
fun activityScope(me: MeInfo?): String = me?.let {
    listOf(it.shopId, it.userId, it.role, it.effectivePermissions.sorted().joinToString(",")).joinToString("|")
}.orEmpty()

@Serializable
data class ActivityPage(val owner: String = "", val rows: List<ActivityEntry> = emptyList(),
    val more: Boolean = false, val status: String = "", val ready: Boolean = false)

/** Called on IO. Keep the last page available on disk, older pages only in this session. */
class ActivityFeed(private val file: File, private val owner: () -> String,
    private val request: suspend (Long?) -> List<ActivityEntry>) {
    private val gate = Mutex()
    private val current = MutableStateFlow(ActivityPage())
    val page = current.asStateFlow()

    suspend fun refresh(older: Boolean = false) = gate.withLock {
        val key = owner()
        if (key.isEmpty()) { current.value = ActivityPage(); return@withLock }
        if (current.value.owner != key) {
            current.value = runCatching { Json.decodeFromString<ActivityPage>(file.readText()) }
                .getOrNull()?.takeIf { it.owner == key } ?: ActivityPage(key)
        }
        val previous = current.value
        if (older && !previous.more) return@withLock
        val before = if (older) previous.rows.lastOrNull()?.id?.toLongOrNull() ?: return@withLock else null
        try {
            val next = request(before)
            if (owner() != key) return@withLock
            // After a long absence the new page may not overlap the saved one. Never skip the gap.
            val keep = older || (next.size >= 100 && previous.rows.firstOrNull()?.id?.let { id -> next.any { it.id == id } } == true)
            val rows = (if (keep) next + previous.rows else next).distinctBy { it.id }.sortedByDescending { it.id.toLongOrNull() }
            val more = if (older || !keep || previous.rows.size <= 100) next.size >= 100 else previous.more
            current.value = ActivityPage(key, rows, more, ready = true)
            if (!older && (rows.take(100) != previous.rows.take(100) || !previous.ready)) {
                val cache = ActivityPage(key, rows.take(100), rows.size >= 100, ready = true)
                runCatching {
                    val temp = File(file.parentFile, file.name + ".tmp")
                    temp.writeText(Json.encodeToString(ActivityPage.serializer(),cache))
                    if (!temp.renameTo(file)) temp.delete()
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) {
            if (owner() == key) current.value = previous.copy(status = "تعذّر التحديث الآن  تحقق من الاتصال")
        }
    }
}

/** Only route to a current, permitted record. Missing/deleted targets use the historical event instead. */
fun ActivityEntry.destination(state: AppState): NoticeTarget? {
    if (rowId.isEmpty() || op == "delete") return null
    val a = state.access
    return when (table) {
        "transactions" -> {
            val tx = state.db.transactions.firstOrNull { it.id == rowId && !it.deleted } ?: return null
            if (tx.type == TransactionType.Sell) {
                if (a.can(Perm.SALES_VIEW) && a.canViewProducts && (tx.customerId == null || a.canViewCustomers && a.canViewPayments))
                    NoticeTarget("sale",rowId) else null
            } else (tx.truckId ?: truckId).takeIf { a.canViewTrucks && state.truck(it) != null }?.let { NoticeTarget.truck(it) }
        }
        "payments" -> if (a.canViewPayments && a.canViewCustomers &&
            state.db.payments.any { it.id == rowId && !it.deleted && state.customer(it.customerId) != null })
            NoticeTarget("payment",rowId) else null
        "bookings" -> if (a.canViewBookings && state.db.bookings.any { it.id == rowId }) NoticeTarget("booking",rowId) else null
        "products" -> if (a.canViewProducts && state.product(rowId) != null) NoticeTarget("product",rowId) else null
        "customers" -> if (a.canViewCustomers && state.customer(rowId) != null) NoticeTarget.customer(rowId) else null
        "outbound_messages" -> if (a.canSendReminders && a.canViewCustomers && state.customer(customerId) != null) NoticeTarget.customer(customerId) else null
        "trucks" -> if (a.canViewTrucks && state.truck(rowId) != null) NoticeTarget.truck(rowId) else null
        else -> null
    }
}
