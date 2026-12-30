package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.cloud.Access
import com.bakir.makhzan.core.cloud.Perm
import com.bakir.makhzan.core.model.*
import java.math.BigDecimal
import java.time.LocalDate

data class CashEntry(val name:String, val detail:String, val date:LocalDate, val stamp:Long, val amount:BigDecimal,
    val sale:Transaction?=null, val payment:Payment?=null)

object CashReceipts {
    val periods=listOf("اليوم","أمس","هذا الأسبوع","هذا الشهر","الشهر السابق","هذه السنة","كل الفترات","فترة مخصصة")
    val kinds=listOf("الكل","من البيع","تسديد الديون")
    fun allowed(a:Access)=a.canSeeFinance && a.canViewPayments && a.canViewCustomers && a.canViewProducts && a.can(Perm.SALES_VIEW)
    fun range(index:Int,today:LocalDate,from:LocalDate,to:LocalDate):ClosedRange<LocalDate> {
        val month=today.withDayOfMonth(1)
        return when(index){
            0->today..today
            1->today.minusDays(1)..today.minusDays(1)
            2->today.minusDays((today.dayOfWeek.value+1L)%7)..today
            3->month..today
            4->month.minusMonths(1)..month.minusDays(1)
            5->today.withDayOfYear(1)..today
            6->LocalDate.MIN..LocalDate.MAX
            else->from..to
        }
    }

    // One source per entry. UpdatedAt orders edits but never sets the receipt date.
    fun entries(db:Database):List<CashEntry> {
        val customers=db.customers.associate{it.id to it.name}
        val products=db.products.associate{it.id to it.name}
        fun detail(vararg values:String)=values.filter{it.isNotBlank()}.joinToString(" · ")
        fun number(no:String)=if(no.isBlank())"" else "وصل "+no
        val rows=mutableListOf<CashEntry>()
        for(t in db.transactions.groupBy{it.id}.values.map{items->items.maxBy{it.updatedAt}}){
            if(t.deleted || t.type!=TransactionType.Sell || t.paid.signum()<=0)continue
            val name=t.customerId?.let{customers[it]}?:t.party.ifBlank{if(t.customerId==null)"بيع نقدي" else "زبون سابق"}
            val source=if(t.paid<t.roundedTotal)"دفعة عند البيع" else "بيع مدفوع"
            rows+=CashEntry(name,detail(source,products[t.productId].orEmpty(),number(t.receiptNo),t.note),t.date,t.updatedAt,t.paid,sale=t)
        }
        for(p in db.payments.groupBy{it.id}.values.map{items->items.maxBy{it.updatedAt}}){
            if(p.deleted || p.kind!=PaymentKind.Payment || p.amount.signum()<=0)continue
            val method=when(p.method){PaymentMethod.Cash->"نقداً";PaymentMethod.Transfer->"تحويل";PaymentMethod.Check->"صك";else->"أخرى"}
            rows+=CashEntry(customers[p.customerId]?:"زبون سابق",detail("تسديد دين",method,number(p.receiptNo),p.note),
                p.date,p.updatedAt,p.amount,payment=p)
        }
        return rows.sortedWith(compareByDescending<CashEntry>{it.date}.thenByDescending{it.stamp})
    }
}
