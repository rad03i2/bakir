package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.logic.InventoryCalculator
import com.bakir.makhzan.core.logic.TrailerReports
import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.TransactionType
import java.math.BigDecimal
import java.time.LocalDate

data class PeriodResult(val sales: BigDecimal, val purchases: BigDecimal, val grossProfit: BigDecimal, val soldUnits: BigDecimal, val operations: Int, val products: List<Pair<String, BigDecimal>>)
object PeriodReports {
    fun compute(db: Database, start: LocalDate, end: LocalDate): PeriodResult {
        val history = db.transactions.filter { !it.deleted && it.date <= end }
        val cost = InventoryCalculator.compute(db.copy(transactions = history, products = db.products.map { it.copy(deleted = false) })).rows.associate { it.id to it.avgBuy }
        val allocations = mutableMapOf<String, Pair<BigDecimal, BigDecimal>>()
        TrailerReports.compute(db.copy(transactions = history), end, allocations)
        val rows = history.filter { it.date >= start }
        val sales = rows.filter { it.type == TransactionType.Sell }
        val total = sales.fold(BigDecimal.ZERO) { a, t -> a + t.total }
        val purchases = rows.filter { it.type == TransactionType.Buy }.fold(BigDecimal.ZERO) { a, t -> a + t.total }
        val margin = sales.fold(BigDecimal.ZERO) { a, t ->
            val allocated = allocations[t.id] ?: (BigDecimal.ZERO to BigDecimal.ZERO)
            val remaining = (t.qty - allocated.first).max(BigDecimal.ZERO)
            a + t.total - allocated.second - (cost[t.productId] ?: BigDecimal.ZERO) * remaining
        }
        val names = db.products.associate { it.id to it.name }
        val products = sales.groupBy { it.productId }.map { (id, ts) -> (names[id] ?: "منتج") to ts.fold(BigDecimal.ZERO) { a, t -> a + t.total } }.sortedByDescending { it.second }
        return PeriodResult(total, purchases, margin, sales.fold(BigDecimal.ZERO) { a, t -> a + t.qty }, rows.size, products)
    }
}
