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
