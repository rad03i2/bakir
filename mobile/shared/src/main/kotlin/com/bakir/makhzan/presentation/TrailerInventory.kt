package com.bakir.makhzan.presentation
import com.bakir.makhzan.core.logic.*
import java.math.BigDecimal
object TrailerInventory {
    fun filtered(state: AppState, truckId: String?): AppState {
        if (truckId == null) return state
        val trailer=state.trailerReports.firstOrNull { it.truckId==truckId }
        val rows=trailer?.lines.orEmpty().mapNotNull { line ->
            val p=state.product(line.productId) ?: return@mapNotNull null
            val avgBuy=if(line.purchasedQty.signum()>0) line.purchaseTotal.divide(line.purchasedQty,Numbers.MC) else p.buyPrice
            val avgSell=if(line.soldQty.signum()>0) line.salesTotal.divide(line.soldQty,Numbers.MC) else p.sellPrice
            val status=when {line.availableQty.signum()<0 -> StockStatus.Negative; line.availableQty.signum()==0 -> StockStatus.Out; line.availableQty<=state.db.settings.stockAlertLimit.toBigDecimal() -> StockStatus.Low; else -> StockStatus.Ok}
            InventoryRow(p,line.purchasedQty,line.purchaseTotal,line.soldQty,line.salesTotal,avgBuy,avgSell,line.availableQty,line.pallets,line.balance,line.profit,line.purchaseTotal-line.soldCost,status)
        }
        fun sum(f:(InventoryRow)->BigDecimal)=rows.fold(BigDecimal.ZERO){a,r->a+f(r)}
        return state.copy(report=InventoryReport(rows,InventoryTotals(sum{it.boughtTotal},sum{it.soldTotal},sum{it.balance},sum{it.profit},sum{it.stockValue},rows.size,rows.count{it.status==StockStatus.Low},rows.count{it.status==StockStatus.Out})))
    }
}
