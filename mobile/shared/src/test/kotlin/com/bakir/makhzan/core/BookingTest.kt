package com.bakir.makhzan.core

import com.bakir.makhzan.core.model.*
import com.bakir.makhzan.core.logic.InventoryCalculator
import java.math.BigDecimal
import java.time.Instant
import kotlin.test.*

class BookingTest {
    private fun valid() = Booking(id="b",customerId="c",name="حفل زفاف",phone="07701234567",location="قاعة",
        date="2026-12-21",time="18:30",payment="debt",lines=listOf(BookingLine("p","كولا",BigDecimal("20"),BigDecimal("1000")),BookingLine("q","كاسات",BigDecimal("10"),BigDecimal("500"))),updatedAt=10,pending=true)
    @Test fun requiredFieldsAndArrival(){
        val b=valid()
        assertNull(BookingRules.validate(b))
        assertEquals(0,BigDecimal("25000").compareTo(b.total))
        assertEquals(Instant.parse("2026-12-21T15:30:00Z"),b.arrival)
        assertNotNull(BookingRules.validate(b.copy(phone="")))
        assertNotNull(BookingRules.validate(b.copy(location="")))
        assertNotNull(BookingRules.validate(b.copy(time="")))
        assertNotNull(BookingRules.validate(b.copy(lines=emptyList())))
        assertNotNull(BookingRules.validate(b.copy(reminders=emptyList())))
    }
    @Test fun shopThresholdControlsInventory() {
        val db=Database(products=listOf(Product(id="p",minStock=99.toBigDecimal())),
            transactions=listOf(Transaction(productId="p",type=TransactionType.Buy,qty=10.toBigDecimal())))
        val low=InventoryCalculator.compute(db)
        assertEquals(1,low.totals.lowCount)
        val lower=InventoryCalculator.compute(db.copy(settings=db.settings.copy(stockAlertLimit=5)))
        assertEquals(0,lower.totals.lowCount)
        assertEquals(low.rows.first().available,lower.rows.first().available)
    }
    @Test fun bookableStockAndPhones() {
        val stock=mapOf("p" to BigDecimal("13"))
        fun line(n:Int)=BookingLine("p","كولا",n.toBigDecimal(),BigDecimal.ONE)
        val b=valid().copy(lines=listOf(line(5)))
        val all=listOf(b,b.copy(id="d",status="delivered"),b.copy(id="c",status="cancelled"))
        val free=BookingRules.available(stock,all,null)
        assertEquals(8.toBigDecimal(),free["p"])
        assertNull(BookingRules.shortage(free,listOf(line(5),line(3))))
        assertNotNull(BookingRules.shortage(free,listOf(line(5),line(4))))
        assertNotNull(BookingRules.shortage(stock,listOf(line(15))))
        assertEquals(stock,BookingRules.available(stock,all,b.id))
        val rejected=b.copy(status="conflict",rejectedAt=10,pending=false)
        assertEquals(rejected,BookingRules.merge(listOf(b),listOf(rejected)).single())
        assertTrue(BookingRules.merge(listOf(b.copy(updatedAt=11)),listOf(rejected)).single().pending)
        for (raw in listOf("٠٧٥١-٢٣٤ ٥٦٧٨","\u202e+964 (751) 234-5678","0096407512345678","۷۵۱۲۳۴۵۶۷۸"))
            assertEquals("07512345678",com.bakir.makhzan.core.logic.Phone.local(raw))
        assertEquals("07701234567",com.bakir.makhzan.core.logic.Phone.local("07701234567"))
    }
    @Test fun pendingAndAccounting(){
        val b=valid()
        assertTrue(BookingRules.merge(listOf(b),listOf(b.copy(updatedAt=5,pending=false))).single().pending)
        assertFalse(BookingRules.merge(listOf(b),listOf(b)).single().pending)
        assertEquals("cancelled",BookingRules.merge(listOf(b),listOf(b.copy(status="cancelled",updatedAt=11))).single().status)
        val db=Database()
        val next=db.copy(bookings=listOf(b))
        assertEquals(db.transactions,next.transactions)
        assertEquals(db.payments,next.payments)
        assertEquals(InventoryCalculator.compute(db).totals,InventoryCalculator.compute(next).totals)
    }
}
