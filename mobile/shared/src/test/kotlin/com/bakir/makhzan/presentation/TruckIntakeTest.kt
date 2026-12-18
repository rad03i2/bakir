package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.cloud.Access
import com.bakir.makhzan.core.cloud.MeInfo
import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.Product
import com.bakir.makhzan.core.model.Truck
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class TruckIntakeTest {
    @Test
    fun `intake validates all rows and reuses product id`() {
        val access = Access(MeInfo(role = "manager", effectivePermissions = listOf("finance.view", "trucks.create", "products.create", "products.edit")))
        val truck = Truck(id = "t", arrivedOn = LocalDate.of(2026, 12, 18))
        val db = Database.empty().copy(trucks = listOf(truck), products = listOf(Product(id = "p", name = "ماء", sellPrice = BigDecimal(50))))
        var n = 0
        val first = IntakeLine("ماء", "20", "30", "55", "10")
        val second = IntakeLine("عصير", "10", "40", "60", "5")
        val result = TruckIntake.apply(db, access, "t", listOf(first, second), { 1L }, { "new-${++n}" })
        val saved = assertNotNull(result.database)
        assertEquals(2, saved.products.size)
        assertEquals(BigDecimal(55), saved.products.single { it.id == "p" }.sellPrice)
        assertEquals(2, saved.transactions.size)
        assertEquals(listOf("t", "t"), saved.transactions.map { it.truckId })
        assertEquals(BigDecimal(1000), saved.transactions.fold(BigDecimal.ZERO) { acc, tx -> acc + tx.qty * tx.price })
        val bad = TruckIntake.apply(db, access, "t", listOf(first, second.copy(quantity = "0")), { 1L }, { "new-${++n}" })
        assertNull(bad.database)
        assertEquals(0, db.transactions.size)
    }
}
