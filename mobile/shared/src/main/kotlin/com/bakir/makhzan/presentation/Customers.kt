package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.logic.CustomerAccount
import com.bakir.makhzan.core.logic.Numbers
import com.bakir.makhzan.core.logic.Phone
import com.bakir.makhzan.core.logic.Receipts
import com.bakir.makhzan.core.logic.StatementRow
import com.bakir.makhzan.core.model.Customer
import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.OutboundMessage
import com.bakir.makhzan.core.model.Payment
import com.bakir.makhzan.core.model.PaymentKind
import com.bakir.makhzan.core.model.Transaction
import java.math.BigDecimal
import java.time.LocalDate

enum class CustomerSort(val label: String) {
    /** الأكثر ديناً أولاً. */
    Balance("الأكثر ديناً"),

    /** الأكثر تأخراً عن السداد أولاً. */
    Overdue("الأكثر تأخراً"),

    /** أبجدياً. */
    Name("الاسم"),

    /** من لم يسدّد منذ أطول مدة أولاً (للمدينين). */
    LastPayment("الأقدم تسديداً"),

    /** الأكثر مشتريات أولاً. */
    Sales("الأكثر مشتريات"),

    /** الأحدث شراءً أولاً. */
    Recent("الأحدث شراءً"),
}

enum class CustomerFilter(val label: String) { All("الكل"), Debt("عليهم دين"), Overdue("متأخرون"), Clear("مسدَّدون") }

/** إحصاءات الديون في أعلى صفحة الزبائن. */
data class CustomerStats(val receivable: BigDecimal, val withDebt: Int, val overdue: Int, val collectedThisMonth: BigDecimal, val total: Int)

/** سطر زبون بقيم جاهزة للعرض. [rank] ترتيبه بين المدينين بالرصيد (0 = بلا دين). */
class CustomerItem(val model: Customer, val account: CustomerAccount, val rank: Int) {
    val id: String get() = model.id
    val name: String get() = model.name
    val phone: String get() = model.phone
    val canWhatsApp: Boolean get() = Phone.normalize(model.phone).isNotEmpty() || Phone.normalize(model.phone2).isNotEmpty()
    val initial: String get() = Display.initial(model.name)
    val rankText: String get() = if (rank > 0) "#$rank" else ""
    val balanceText: String get() = Display.num(account.balance)

    /** debt (يدين لنا) | credit (له رصيد عندنا) | zero. */
    val balanceKind: String get() = if (account.balance.signum() > 0) "debt" else if (account.balance.signum() < 0) "credit" else "zero"

    /** لون الرقم: neg (دين، أحمر) | pos (رصيد له، أخضر) | zero. */
    val balanceTag: String get() = if (account.balance.signum() > 0) "neg" else if (account.balance.signum() < 0) "pos" else "zero"

    /** نوع الشارة: out (متأخر) | low (مستحق) | ok (مسدَّد). */
    val badgeKind: String get() = if (account.overdueDays > 0) "out" else if (account.balance.signum() > 0) "low" else "ok"
    val isOverdue: Boolean get() = account.overdueDays > 0
    val overdueText: String get() = if (account.overdueDays > 0) "متأخر ${Display.num(BigDecimal(account.overdueDays))} يوماً" else ""
    val dueText: String
        get() = when {
            account.overdueDays > 0 -> overdueText
            account.balance.signum() > 0 -> "مستحق"
            account.balance.signum() < 0 -> "له رصيد"
            else -> "مسدَّد"
        }
    val lastPaymentText: String
        get() = account.lastPaymentDate?.let { "آخر تسديد: " + Display.ltr(Display.date(it)) }
            ?: if (account.balance.signum() > 0) "لم يسدّد بعد" else ""
    val totalSalesText: String get() = Display.num(account.totalSales)
    val sub: String get() = listOf(model.phone, model.area, model.category).filter { it.isNotEmpty() }.joinToString(" · ")
}

/** قائمة الزبائن: بحث وفرز وترشيح وترتيب وإحصاءات. كلها مشتقة من الحركات (لا شيء مخزَّن). */
object CustomerList {
    fun matches(c: Customer, query: String): Boolean {
        val q = query.trim()
        return q.isEmpty() || c.name.contains(q, ignoreCase = true) || c.phone.contains(q) || c.phone2.contains(q) ||
            c.area.contains(q, ignoreCase = true) || c.category.contains(q, ignoreCase = true) || c.notes.contains(q, ignoreCase = true)
    }

    fun passes(a: CustomerAccount, f: CustomerFilter): Boolean = when (f) {
        CustomerFilter.Debt -> a.balance.signum() > 0
        CustomerFilter.Overdue -> a.overdueDays > 0
        CustomerFilter.Clear -> a.balance.signum() <= 0
        CustomerFilter.All -> true
    }

    /** الترتيب بين المدينين: 1 = أكبر دين. الزبون بلا دين يأخذ 0. */
    fun ranks(all: List<Pair<Customer, CustomerAccount>>): Map<String, Int> =
        all.filter { it.second.balance.signum() > 0 }
            .sortedWith(compareByDescending<Pair<Customer, CustomerAccount>> { it.second.balance }.thenBy { it.first.name })
            .mapIndexed { i, x -> x.first.id to i + 1 }.toMap()

    private fun empty(id: String) = CustomerAccount(id, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, null, null, null, 0)

    fun rows(db: Database, accounts: Map<String, CustomerAccount>, query: String, sort: CustomerSort, filter: CustomerFilter): List<CustomerItem> {
        val all = db.customers.filter { !it.deleted }.map { it to (accounts[it.id] ?: empty(it.id)) }
        val ranks = ranks(all)
        val ci = String.CASE_INSENSITIVE_ORDER
        val list = all.filter { matches(it.first, query) && passes(it.second, filter) }
        val min = LocalDate.MIN
        val sorted = when (sort) {
            CustomerSort.Overdue -> list.sortedWith(compareByDescending<Pair<Customer, CustomerAccount>> { it.second.overdueDays }.thenByDescending { it.second.balance })
            CustomerSort.Name -> list.sortedWith(compareBy(ci) { it.first.name })
            CustomerSort.LastPayment -> list.sortedWith(
                compareByDescending<Pair<Customer, CustomerAccount>> { it.second.balance.signum() > 0 }
                    .thenBy { it.second.lastPaymentDate ?: min }.thenByDescending { it.second.balance },
            )
            CustomerSort.Sales -> list.sortedWith(compareByDescending<Pair<Customer, CustomerAccount>> { it.second.totalSales }.thenBy(ci) { it.first.name })
            CustomerSort.Recent -> list.sortedWith(compareByDescending<Pair<Customer, CustomerAccount>> { it.second.lastSaleDate ?: min }.thenBy(ci) { it.first.name })
            CustomerSort.Balance -> list.sortedWith(compareByDescending<Pair<Customer, CustomerAccount>> { it.second.balance }.thenBy(ci) { it.first.name })
        }
        return sorted.map { CustomerItem(it.first, it.second, ranks[it.first.id] ?: 0) }
    }

    fun stats(db: Database, accounts: Map<String, CustomerAccount>, today: LocalDate): CustomerStats {
        val active = db.customers.filter { !it.deleted }
        val ids = active.map { it.id }.toHashSet()
        var receivable = BigDecimal.ZERO
        var withDebt = 0
        var overdue = 0
        for (c in active) {
            val a = accounts[c.id] ?: continue
            if (a.balance.signum() <= 0) continue
            receivable = receivable.add(a.balance)
            withDebt++
            if (a.overdueDays > 0) overdue++
        }
        val collected = db.payments
            .filter { !it.deleted && it.kind == PaymentKind.Payment && it.customerId in ids && it.date.year == today.year && it.date.month == today.month }
            .fold(BigDecimal.ZERO) { s, p -> s.add(p.amount) }
        return CustomerStats(Numbers.r2(receivable), withDebt, overdue, Numbers.r2(collected), active.size)
    }
}

/** سطر في كشف حساب الزبون بقيم جاهزة للعرض. */
class StatementItem(val row: StatementRow, val sale: Transaction?, val payment: Payment?, private val productName: String) {
    val kind: String get() = row.kind
    val dateText: String get() = Display.ltr(Display.date(row.date))
    val title: String
        get() = when (row.kind) { "opening" -> "دين سابق"; "sale" -> "بيع"; "payment" -> "تسديد"; "discount" -> "خصم"; else -> "زيادة" }

    /** وصف قصير: للبيع «ماء × 10» وللتسديد طريقة الدفع والملاحظة. */
    val detail: String
        get() = when {
            row.kind == "sale" && sale != null -> "$productName × ${Display.num(sale.qty)}"
            row.kind == "payment" && payment != null -> listOf(Receipts.methodText(payment.method), payment.note).filter { it.isNotEmpty() }.joinToString(" · ")
            payment != null -> payment.note
            else -> ""
        }
    val receiptNo: String get() = sale?.receiptNo ?: payment?.receiptNo ?: ""

    /** مدين (يزيد الدين): الباقي من البيع أو الدين السابق أو الزيادة. */
    val debitText: String get() = if (row.debit.signum() > 0) Display.num(row.debit) else ""
    val creditText: String get() = if (row.credit.signum() > 0) Display.num(row.credit) else ""
    val balanceText: String get() = Display.num(row.balance)
    val balanceTag: String get() = if (row.balance.signum() > 0) "neg" else if (row.balance.signum() < 0) "pos" else "zero"
    val iconName: String
        get() = when (row.kind) { "opening" -> "notebook"; "sale" -> "arrow-up-right"; "payment" -> "hand-coins"; "discount" -> "percent"; else -> "plus-circle" }

    /** ملخص السطر للبيع: «الإجمالي 10,000 · مدفوع 4,000». */
    val saleSummary: String get() = if (row.kind == "sale") "الإجمالي ${Display.num(row.total)} · مدفوع ${Display.num(row.paid)}" else ""
    val canEdit: Boolean get() = row.kind != "opening"
}

/** ملخص تفاصيل زبون (الأعلى في الشاشة). */
data class CustomerDetailData(
    val customer: Customer,
    val name: String,
    val phoneText: String,
    val subText: String,
    val notes: String,
    val balanceText: String,
    val balanceKind: String,
    val balanceTag: String,
    val balanceCaption: String,
    val salesText: String,
    val paidText: String,
    val lastPaymentText: String,
    val dueKind: String,
    val dueText: String,
    val limitText: String,
    val canWhatsApp: Boolean,
    val statement: List<StatementItem>,
)

object CustomerDetail {
    fun build(state: AppState, customerId: String): CustomerDetailData? {
        val c = state.customer(customerId) ?: return null
        val a = state.accountOf(c.id)
        val sales = state.db.transactions.filter { !it.deleted }.associateBy { it.id }
        val pays = state.db.payments.filter { !it.deleted }.associateBy { it.id }
        val products = state.db.products.associateBy { it.id }
        val rows = com.bakir.makhzan.core.logic.CustomerAccounts.statement(state.db, c).reversed() // الأحدث أولاً
        val statement = rows.map { r ->
            val sale = if (r.kind == "sale") sales[r.id] else null
            val pay = if (r.kind == "payment" || r.kind == "discount" || r.kind == "charge") pays[r.id] else null
            StatementItem(r, sale, pay, sale?.let { products[it.productId]?.name } ?: "")
        }
        val bal = a.balance
        return CustomerDetailData(
            customer = c,
            name = c.name,
            phoneText = if (c.phone.isNotEmpty()) Display.ltr(c.phone) else "بلا رقم هاتف",
            subText = listOf(c.area, c.category, c.address).filter { it.isNotEmpty() }.joinToString(" · "),
            notes = c.notes,
            balanceText = Display.num(bal),
            balanceKind = if (bal.signum() > 0) "debt" else if (bal.signum() < 0) "credit" else "zero",
            balanceTag = if (bal.signum() > 0) "neg" else if (bal.signum() < 0) "pos" else "zero",
            balanceCaption = if (bal.signum() > 0) "دين على الزبون" else if (bal.signum() < 0) "رصيد للزبون عندنا" else "الحساب مسدَّد",
            salesText = Display.num(a.totalSales),
            paidText = Display.num(a.totalPaid),
            lastPaymentText = a.lastPaymentDate?.let { Display.ltr(Display.date(it)) } ?: "-",
            dueKind = if (a.overdueDays > 0) "overdue" else if (bal.signum() > 0) "due" else "clear",
            dueText = if (a.overdueDays > 0) "متأخر ${Display.num(BigDecimal(a.overdueDays))} يوماً" else if (bal.signum() > 0) "ضمن المهلة" else "",
            limitText = if (c.creditLimit.signum() > 0) "حدّ الدين ${Display.num(c.creditLimit)}" else "",
            canWhatsApp = Phone.normalize(c.phone).isNotEmpty() || Phone.normalize(c.phone2).isNotEmpty(),
            statement = statement,
        )
    }
}

/** تذكير في الطابور أو في السجل الأخير. */
data class ReminderItem(val message: OutboundMessage, val customerName: String, val phone: String) {
    val amountText: String get() = message.balanceSnapshot?.let { Display.num(it) } ?: ""
    val preview: String get() = message.body.replace('\n', ' ')
    val canSend: Boolean get() = Phone.normalize(message.phoneWa).isNotEmpty()
    val initial: String get() = Display.initial(customerName)
    val modeText: String get() = if (message.mode == "auto") "تلقائي" else "يدوي"
}

data class RemindersData(val queue: List<ReminderItem>, val recent: List<ReminderItem>) {
    val queueText: String
        get() = if (queue.isEmpty()) "لا توجد تذكيرات بانتظار الإرسال" else "${Display.num(BigDecimal(queue.size))} تذكير بانتظار الإرسال"
}

object Reminders {
    fun build(db: Database): RemindersData {
        val customers = db.customers.associateBy { it.id }
        fun make(m: OutboundMessage) = ReminderItem(m, m.customerId?.let { customers[it]?.name } ?: "؟", m.phoneWa)
        val rems = db.messages.filter { !it.deleted && it.kind == OutboundMessage.REMINDER }
        return RemindersData(
            queue = rems.filter { it.status == "queued" }.sortedByDescending { it.balanceSnapshot ?: BigDecimal.ZERO }.map(::make),
            recent = rems.filter { it.status == "sent" || it.status == "failed" }.sortedByDescending { it.updatedAt }.take(15).map(::make),
        )
    }

    fun skip(db: Database, messageId: String, now: Long): Database =
        db.copy(messages = db.messages.map { if (it.id == messageId) it.copy(status = "skipped", updatedAt = now) else it })
}
