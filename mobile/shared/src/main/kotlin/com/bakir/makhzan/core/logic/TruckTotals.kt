package com.bakir.makhzan.core.logic

import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.Transaction
import com.bakir.makhzan.core.model.TransactionType
import com.bakir.makhzan.core.model.Truck
import java.math.BigDecimal

data class TruckSummary(val itemCount: Int, val totalQty: BigDecimal, val itemsTotal: BigDecimal, val extraCosts: BigDecimal, val grandTotal: BigDecimal)

/** إجماليات التريلة: منتجاتها حركات شراء ([Transaction.truckId]) وتكاليفها الإضافية (نقل وغيره). */
object TruckTotals {
    fun items(db: Database, truckId: String): List<Transaction> =
        db.transactions.filter { !it.deleted && it.type == TransactionType.Buy && it.truckId == truckId }

    fun compute(db: Database, truck: Truck): TruckSummary {
        var items = BigDecimal.ZERO
        var qty = BigDecimal.ZERO
        val list = items(db, truck.id)
        for (t in list) {
            items = items.add(t.total)
            qty = qty.add(t.qty)
        }
        val extra = truck.freightCost.add(truck.otherCosts)
        return TruckSummary(list.size, Numbers.r2(qty), Numbers.r2(items), Numbers.r2(extra), Numbers.r2(items.add(extra)))
    }
}
