package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.model.*
import java.math.BigDecimal
import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class FollowUpRow(val customer: Customer, val balance: BigDecimal, val overdue: BigDecimal,
    val age: Int, val lateDays: Int, val sent: OutboundMessage?) {
    val bucket: Int get() = when { age >= 90 -> 4; age >= 60 -> 3; age >= 30 -> 2; else -> 1 }
}

object FollowUp {
    fun rows(state: AppState): List<FollowUpRow> {
        if (!state.access.canFollowUp) return emptyList()
        val db = state.db
        val sales = db.transactions.filter { it.type == TransactionType.Sell }.groupBy { it.customerId }
        val payments = db.payments.groupBy { it.customerId }
        val sent = db.messages.filter { !it.deleted && it.status == "sent" && it.kind in listOf("reminder", "statement") }
            .groupBy { it.customerId }
        return state.activeCustomers.mapNotNull { c ->
            val account = state.accountOf(c.id)
            val oldest = account.oldestUnpaidDate ?: return@mapNotNull null
            val age = ChronoUnit.DAYS.between(oldest, state.today).toInt().coerceAtLeast(0)
            if (!account.hasDebt || (account.overdueDays == 0 && age < 30)) return@mapNotNull null
            val tx = sales[c.id].orEmpty()
            val pay = payments[c.id].orEmpty()
            fun late(date: LocalDate) = date.plusDays(c.paymentTermDays.toLong()).isBefore(state.today)
            val due = (if (late(c.openingDate ?: state.today)) c.openingBalance else BigDecimal.ZERO) +
                tx.filter { !it.deleted && late(it.date) }.fold(BigDecimal.ZERO) { n, t -> n + t.remaining.max(BigDecimal.ZERO) } +
                pay.filter { !it.deleted && it.kind == PaymentKind.Charge && late(it.date) }.fold(BigDecimal.ZERO) { n, p -> n + p.amount }
            val credits = pay.filter { !it.deleted && it.kind != PaymentKind.Charge }.fold(BigDecimal.ZERO) { n, p -> n + p.amount }
            val lastChange = maxOf(c.updatedAt, tx.maxOfOrNull { it.updatedAt } ?: 0, pay.maxOfOrNull { it.updatedAt } ?: 0)
            val last = sent[c.id].orEmpty().filter { it.updatedAt >= lastChange && it.balanceSnapshot?.compareTo(account.balance) == 0 }.maxByOrNull { it.updatedAt }
            FollowUpRow(c, account.balance, (due - credits).max(BigDecimal.ZERO).min(account.balance), age, account.overdueDays, last)
        }.sortedWith(compareByDescending<FollowUpRow> { it.lateDays }.thenByDescending { it.age }.thenByDescending { it.balance })
    }
}
