package com.bakir.makhzan.core.logic

import com.bakir.makhzan.core.model.Customer
import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.Payment
import com.bakir.makhzan.core.model.PaymentKind
import com.bakir.makhzan.core.model.Transaction
import com.bakir.makhzan.core.model.TransactionType
import java.math.BigDecimal
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** حساب زبون واحد. كل القيم مشتقة من الحركات (لا شيء مخزَّن). */
data class CustomerAccount(
    val customerId: String,
    val balance: BigDecimal,
    val totalSales: BigDecimal,
    val totalPaid: BigDecimal,
    val totalDiscounts: BigDecimal,
    val lastSaleDate: LocalDate?,
    val lastPaymentDate: LocalDate?,
    val oldestUnpaidDate: LocalDate?,
    val overdueDays: Int,
) {
    val hasDebt: Boolean get() = balance.signum() > 0
}

/** سطر في كشف حساب الزبون مع الرصيد الجاري. */
data class StatementRow(
    val date: LocalDate,
    val kind: String,
    val id: String,
    val debit: BigDecimal,
    val credit: BigDecimal,
    val total: BigDecimal,
    val paid: BigDecimal,
    val balance: BigDecimal,
)

/**
 * ديون الزبائن. الرصيد = الدين السابق + باقي المبيعات الآجلة + الزيادات − التسديدات − الخصومات.
 * FIFO: التسديدات والخصومات تُسدّد الأقدم أولاً (الدين السابق ثم المبيعات الآجلة والزيادات بترتيب التاريخ).
 * أيام التأخير = max(0, اليوم − (تاريخ أقدم دين غير مسدَّد + مهلة السداد)). مطابق لـ SQL ولـ core.js.
 */
object CustomerAccounts {
    private class Layer(val date: LocalDate, val rank: Int, val id: String, val amount: BigDecimal)

    fun compute(db: Database, customer: Customer, asOf: LocalDate): CustomerAccount = compute(
        customer,
        db.transactions.filter { !it.deleted && it.type == TransactionType.Sell && it.customerId == customer.id },
        db.payments.filter { !it.deleted && it.customerId == customer.id },
        asOf,
    )

    private fun compute(customer: Customer, sellsOfCustomer: List<Transaction>, paysOfCustomer: List<Payment>, asOf: LocalDate): CustomerAccount {
        val layers = ArrayList<Layer>()
        var sales = BigDecimal.ZERO
        var paidOnSale = BigDecimal.ZERO
        var payments = BigDecimal.ZERO
        var discounts = BigDecimal.ZERO
        var lastSale: LocalDate? = null
        var lastPay: LocalDate? = null

        if (customer.openingBalance.signum() > 0) {
            layers += Layer(customer.openingDate ?: asOf, 0, "", customer.openingBalance)
        }
        for (t in sellsOfCustomer) {
            val total = t.roundedTotal
            sales = sales.add(total)
            paidOnSale = paidOnSale.add(t.paid)
            if (lastSale == null || t.date.isAfter(lastSale)) lastSale = t.date
            if (total.subtract(t.paid).signum() > 0) layers += Layer(t.date, 1, t.id, total.subtract(t.paid))
        }
        for (p in paysOfCustomer) {
            when (p.kind) {
                PaymentKind.Charge -> layers += Layer(p.date, 2, p.id, p.amount)
                PaymentKind.Discount -> discounts = discounts.add(p.amount)
                PaymentKind.Payment -> {
                    payments = payments.add(p.amount)
                    if (lastPay == null || p.date.isAfter(lastPay)) lastPay = p.date
                }
            }
        }

        val credits = payments.add(discounts)
        val balance = Numbers.r2(layers.fold(BigDecimal.ZERO) { a, l -> a.add(l.amount) }.subtract(credits))
        var oldest: LocalDate? = null
        if (balance.signum() > 0) {
            var cum = BigDecimal.ZERO
            for (l in layers.sortedWith(compareBy<Layer>({ it.date }, { it.rank }, { it.id }))) {
                cum = cum.add(l.amount)
                if (cum > credits) {
                    oldest = l.date
                    break
                }
            }
        }
        var overdue = 0
        if (balance.signum() > 0 && oldest != null) {
            overdue = maxOf(0L, ChronoUnit.DAYS.between(oldest.plusDays(customer.paymentTermDays.toLong()), asOf)).toInt()
        }
        return CustomerAccount(
            customer.id, balance, Numbers.r2(sales), Numbers.r2(paidOnSale.add(payments)), Numbers.r2(discounts),
            lastSale, lastPay, oldest, overdue,
        )
    }

    /** حسابات كل الزبائن غير المحذوفين. */
    fun computeAll(db: Database, asOf: LocalDate): List<CustomerAccount> {
        val sells = db.transactions.filter { !it.deleted && it.type == TransactionType.Sell && it.customerId != null }.groupBy { it.customerId!! }
        val pays = db.payments.filter { !it.deleted }.groupBy { it.customerId }
        return db.customers.filter { !it.deleted }.map { compute(it, sells[it.id].orEmpty(), pays[it.id].orEmpty(), asOf) }
    }

    private class Row(val date: LocalDate, val rank: Int, val id: String, val kind: String, val debit: BigDecimal, val credit: BigDecimal, val total: BigDecimal, val paid: BigDecimal)

    fun statement(db: Database, customer: Customer): List<StatementRow> {
        val rows = ArrayList<Row>()
        if (customer.openingBalance.signum() > 0) {
            rows += Row(customer.openingDate ?: LocalDate.MIN, 0, "", "opening", customer.openingBalance, BigDecimal.ZERO, customer.openingBalance, BigDecimal.ZERO)
        }
        for (t in db.transactions) {
            if (!t.deleted && t.type == TransactionType.Sell && t.customerId == customer.id) {
                rows += Row(t.date, 1, t.id, "sale", Numbers.r2(t.remaining), BigDecimal.ZERO, t.roundedTotal, t.paid)
            }
        }
        for (p in db.payments) {
            if (p.deleted || p.customerId != customer.id) continue
            val charge = p.kind == PaymentKind.Charge
            rows += Row(
                p.date, if (charge) 2 else 3, p.id, p.kind.name.lowercase(),
                if (charge) p.amount else BigDecimal.ZERO, if (charge) BigDecimal.ZERO else p.amount, p.amount, BigDecimal.ZERO,
            )
        }
        var bal = BigDecimal.ZERO
        return rows.sortedWith(compareBy<Row>({ it.date }, { it.rank }, { it.id })).map { r ->
            bal = Numbers.r2(bal.add(r.debit).subtract(r.credit))
            StatementRow(r.date, r.kind, r.id, r.debit, r.credit, r.total, r.paid, bal)
        }
    }
}
