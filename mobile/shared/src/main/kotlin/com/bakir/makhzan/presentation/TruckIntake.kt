package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.cloud.Access
import com.bakir.makhzan.core.logic.Numbers
import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.Product
import com.bakir.makhzan.core.model.Transaction
import com.bakir.makhzan.core.model.TransactionType
import java.math.BigDecimal

data class IntakeLine(val name: String = "", val quantity: String = "", val buyPrice: String = "", val sellPrice: String = "", val perPallet: String = "")
data class IntakeResult(val database: Database? = null, val error: String? = null)

/** الوارد من التريلة؛ لا تُنشأ منتجات يتيمة، والتحقق يشمل كل الحقول قبل حفظ الدفعة. */
object TruckIntake {
    private val limit = BigDecimal("1000000000")
    fun total(quantity: String, price: String): BigDecimal {
        val q = Numbers.parse(quantity)
        val p = Numbers.parse(price)
        return if (q.signum() > 0 && q <= limit && p.signum() > 0 && p <= limit) q * p else BigDecimal.ZERO
    }

    fun apply(db: Database, access: Access, truckId: String, lines: List<IntakeLine>, now: () -> Long, id: () -> String): IntakeResult {
        val truck = db.trucks.firstOrNull { it.id == truckId && !it.deleted }
        if (truck == null || !access.canCreateTrucks) return IntakeResult(error = "لا يمكن إضافة وارد لهذه التريلة")
        if (lines.isEmpty()) return IntakeResult(error = "أضف منتجاً واحداً على الأقل")
        val products = db.products.toMutableList()
        val txs = db.transactions.toMutableList()
        val names = mutableListOf<String>()
        lines.forEachIndexed { i, line ->
            fun error(message: String) = IntakeResult(error = "المنتج ${i + 1}: $message")
            val name = line.name.trim()
            val qty = Numbers.parse(line.quantity)
            val buy = Numbers.parse(line.buyPrice)
            val sell = Numbers.parse(line.sellPrice)
            val pallet = Numbers.parse(line.perPallet)
            if (name.isBlank()) return error("اكتب اسم المنتج")
            if (names.any { it.equals(name, ignoreCase = true) }) return error("المنتج مكرر في هذه الدفعة")
            names.add(name)
            if (qty.signum() <= 0 || qty > limit) return error("اكتب كمية صحيحة أكبر من صفر")
            if (access.canSeeFinance && (buy.signum() <= 0 || buy > limit)) return error("اكتب سعر الشراء الصحيح")
            if (sell.signum() <= 0 || sell > limit) return error("اكتب سعر البيع الصحيح")
            if (pallet.signum() < 0 || pallet > limit) return error("عدد القطع في الباليتة غير صحيح")
            val index = products.indexOfFirst { !it.deleted && it.name.trim().equals(name, ignoreCase = true) }
            val product: Product
            if (index < 0) {
                if (!access.canCreateProducts) return error("تحتاج صلاحية إنشاء المنتجات الجديدة")
                val suggestion = ProductCatalog.suggestions.firstOrNull { it.name.equals(name, ignoreCase = true) }
                product = Product(id = id(), name = name, unit = suggestion?.unit ?: "قطعة",
                    perPallet = if (pallet.signum() > 0) pallet else BigDecimal(suggestion?.perPallet ?: 0),
                    buyPrice = if (access.canSeeFinance) buy else BigDecimal.ZERO, sellPrice = sell, updatedAt = now())
                products.add(product)
            } else {
                val old = products[index]
                val changed = old.copy(
                    buyPrice = if (access.canSeeFinance && access.canEditProducts && buy.compareTo(old.buyPrice) != 0) buy else old.buyPrice,
                    sellPrice = if (sell.compareTo(old.sellPrice) != 0) sell else old.sellPrice,
                    perPallet = if (pallet.signum() > 0 && pallet.compareTo(old.perPallet) != 0) pallet else old.perPallet,
                )
                if (changed != old && !access.canEditProducts) return error("تغيير السعر الافتراضي أو الباليتة يحتاج صلاحية تعديل المنتجات")
                product = if (changed == old) old else changed.copy(updatedAt = now())
                products[index] = product
            }
            txs.add(Transaction(id = id(), type = TransactionType.Buy, productId = product.id, truckId = truck.id,
                qty = qty, price = if (access.canSeeFinance) buy else BigDecimal.ZERO, date = truck.purchaseDate, party = truck.supplier, updatedAt = now()))
        }
        return IntakeResult(database = db.copy(products = products.toList(), transactions = txs.toList()))
    }
}
