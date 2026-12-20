package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.cloud.Access
import com.bakir.makhzan.core.cloud.MeInfo
import com.bakir.makhzan.core.model.*
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.*

class FollowUpTest {
    @Test fun fifoAndArchive() {
        val today = LocalDate.of(2026,12,20)
        val c = Customer(id="c", name="مطعم", openingBalance=BigDecimal(9000), openingDate=today.minusDays(65), paymentTermDays=30, updatedAt=1)
        val db = Database(customers=listOf(c), payments=listOf(
            Payment(id="charge",customerId=c.id,kind=PaymentKind.Charge,amount=BigDecimal(4000),date=today.minusDays(5),updatedAt=2),
            Payment(id="paid",customerId=c.id,kind=PaymentKind.Payment,amount=BigDecimal(2000),date=today,updatedAt=3)))
        val access = Access(MeInfo(role="manager",effectivePermissions=listOf("products.view","customers.view","payments.view","reminders.send")))
        fun rows(data: Database) = FollowUp.rows(AppState.of(data,access,today))
        val row = rows(db).single()
        assertEquals(0,row.balance.compareTo(BigDecimal(11000)))
        assertEquals(0,row.overdue.compareTo(BigDecimal(7000)))
        assertEquals(3,row.bucket)
        assertNull(row.sent)
        val archived = db.copy(messages=listOf(OutboundMessage(id="m",kind="reminder",status="sent",customerId=c.id,balanceSnapshot=row.balance,updatedAt=4,channel="sms")))
        assertNotNull(rows(archived).single().sent)
        assertNull(rows(archived.copy(payments=archived.payments+Payment(id="paid2",customerId=c.id,amount=BigDecimal.ONE,date=today,updatedAt=5))).single().sent)
    }
}
