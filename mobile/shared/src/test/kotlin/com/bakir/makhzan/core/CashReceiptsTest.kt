package com.bakir.makhzan.core

import com.bakir.makhzan.core.model.*
import com.bakir.makhzan.presentation.CashReceipts
import java.time.LocalDate
import kotlin.test.*

class CashReceiptsTest {
    @Test fun sourcesAndCorrections(){
        val day=LocalDate.of(2027,1,2)
        val p=Payment(id="p",customerId="c",amount=300000.toBigDecimal(),date=day,updatedAt=1)
        val t=Transaction(id="s",type=TransactionType.Sell,qty=1.toBigDecimal(),price=200000.toBigDecimal(),date=day.minusDays(2))
        val db=Database(customers=listOf(Customer(id="c",openingBalance=1000000.toBigDecimal())),
            transactions=listOf(t,t,t.copy(id="credit",paidAmount=0.toBigDecimal()),t.copy(id="part",paidAmount=50000.toBigDecimal()),
                t.copy(id="buy",type=TransactionType.Buy),t.copy(id="void",deleted=true)),
            payments=listOf(p,p.copy(updatedAt=2,amount=200000.toBigDecimal()),p.copy(id="discount",kind=PaymentKind.Discount),
                p.copy(id="charge",kind=PaymentKind.Charge)))
        val rows=CashReceipts.entries(db)
        assertEquals(3,rows.size)
        assertEquals(450000,rows.sumOf{it.amount}.intValueExact())
        val month=CashReceipts.range(3,day,day,day)
        assertEquals(200000,rows.single{it.date in month}.amount.intValueExact())
        val previous=CashReceipts.range(4,day,day,day)
        assertEquals(250000,rows.filter{it.date in previous}.sumOf{it.amount}.intValueExact())
        assertTrue(CashReceipts.range(7,day,day,day.minusDays(1)).isEmpty())
        val next=db.copy(payments=db.payments+p.copy(updatedAt=3,deleted=true))
        assertEquals(250000,CashReceipts.entries(next).sumOf{it.amount}.intValueExact())
    }
}
