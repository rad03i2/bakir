package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.cloud.Access
import com.bakir.makhzan.core.logic.Numbers
import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.Truck
import com.bakir.makhzan.core.model.TruckExpense
import java.math.BigDecimal
import java.util.UUID

data class ExpenseDraft(val id: String? = null, val description: String = "", val amount: String = "", val removed: Boolean = false)
data class ExpenseResult(val database: Database? = null, val error: String? = null)

object TruckExpenses {
    // otherCosts is the single total consumed by reports and pre-0.9.5 clients.
    fun visible(truck: Truck): List<TruckExpense> =
        if (truck.extra.expenses.isEmpty() && truck.otherCosts.signum() > 0)
            listOf(TruckExpense("legacy", "مصروفات سابقة", truck.otherCosts, 0))
        else truck.extra.expenses.filterNot { it.deleted }

    fun canEdit(access: Access) = access.canViewTrucks && access.canEditTrucks && access.canSeeFinance

    private val money = Regex("""(?:[0-9٠-٩۰-۹]+|[0-9٠-٩۰-۹]{1,3}(?:[,٬،][0-9٠-٩۰-۹]{3})+)(?:[.٫][0-9٠-٩۰-۹]{1,2})?""")
    private val limit = BigDecimal("999999999999.99")
    fun parseAmount(text: String): BigDecimal {
        val s = text.trim()
        if (s.length > 24 || !money.matches(s)) return BigDecimal.ZERO
        val amount = Numbers.parse(s)
        return if (amount.signum() > 0 && amount <= limit) amount else BigDecimal.ZERO
    }

    fun apply(db: Database, access: Access, initial: Truck, drafts: List<ExpenseDraft>, now: Long): ExpenseResult {
        fun error(message: String) = ExpenseResult(error = message)
        val truck = db.trucks.firstOrNull { it.id == initial.id && !it.deleted }
        if (truck == null || !canEdit(access)) return error("لا يمكن تعديل مصروفات هذه التريلة")
        val rows = visible(truck)
        val stale = "تغيّرت المصروفات على جهاز آخر، افتح المصروفات من جديد"
        if (rows != visible(initial)) return error(stale)
        if (rows.isEmpty() && drafts.isEmpty()) return error("أضف مصروفاً واحداً على الأقل")
        val old = rows.associateBy { it.id }.toMutableMap()
        val stamp = maxOf(now, truck.updatedAt + 1)
        val saved = truck.extra.expenses.filter { it.deleted }.toMutableList()
        for ((i, draft) in drafts.withIndex()) {
            val previous = draft.id?.let { old.remove(it) ?: return error(stale) }
            if (draft.removed) {
                if (previous != null) saved.add(previous.copy(deleted = true, updatedAt = stamp))
                continue
            }
            val description = draft.description.trim()
            if (description.length !in 1..160) return error("المصروف "+(i + 1)+" يحتاج وصفاً من 1 إلى 160 حرفاً")
            val amount = parseAmount(draft.amount)
            if (amount.signum() <= 0) return error("اكتب مبلغاً صحيحاً أكبر من صفر للمصروف "+(i + 1))
            saved.add(if (previous != null && previous.description == description && previous.amount.compareTo(amount) == 0)
                previous else TruckExpense(draft.id ?: UUID.randomUUID().toString(), description, amount, stamp))
        }
        if (old.isNotEmpty()) return error(stale)
        val updated = truck.copy(
            extra = truck.extra.copy(expenses = saved),
            otherCosts = saved.filterNot { it.deleted }.sumOf { it.amount },
            updatedAt = stamp,
        )
        return ExpenseResult(database = db.copy(trucks = db.trucks.map { if (it.id == truck.id) updated else it }))
    }
}
