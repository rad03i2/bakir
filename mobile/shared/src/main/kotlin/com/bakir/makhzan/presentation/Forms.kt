package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.logic.Ledger
import com.bakir.makhzan.core.logic.Numbers
import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.Customer
import com.bakir.makhzan.core.model.Product
import com.bakir.makhzan.core.model.Truck
import com.bakir.makhzan.core.model.Transaction
import com.bakir.makhzan.core.model.TransactionType
import java.math.BigDecimal
import java.time.LocalDate

/** ألوان المنتجات المتاحة (نفس لوحة تطبيق ويندوز). */
val ProductPalette = listOf(
    "#38bdf8", "#3b82f6", "#8b5cf6", "#ec4899", "#ef4444", "#fb923c",
    "#facc15", "#86efac", "#22c55e", "#14b8a6", "#94a3b8", "#78716c",
)

val ProductUnits = listOf("قطعة", "كرتون", "باليتة", "كغم", "لتر")

private fun opt(v: BigDecimal): String = if (v.signum() == 0) "" else Numbers.plain(v)

// ------------------------------------------------------------------ المنتج

/** حقول نموذج المنتج كنصوص كما يكتبها المستخدم (تقبل الأرقام العربية). */
data class ProductForm(
    val name: String = "",
    val unit: String = "قطعة",
    val perPallet: String = "",
    val buyPrice: String = "",
    val sellPrice: String = "",
    val minStock: String = "",
    val color: String = ProductPalette[0],
) {
    companion object {
        fun empty(db: Database) = ProductForm(color = ProductPalette[db.products.size % ProductPalette.size])
        fun from(p: Product) = ProductForm(
            p.name, p.unit, opt(p.perPallet), opt(p.buyPrice), opt(p.sellPrice), opt(p.minStock), p.color,
        )
    }
}

data class ProductFormResult(val product: Product? = null, val nameError: String? = null) {
    val ok: Boolean get() = product != null
}

object ProductFormLogic {
    /** يتحقق من النموذج ويبني المنتج (جديداً أو معدّلاً). لا يحفظ شيئاً. */
    fun validate(form: ProductForm, db: Database, editing: Product?, now: Long, newId: () -> String, showBuyPrice: Boolean = true): ProductFormResult {
        val name = form.name.trim()
        if (name.isEmpty()) return ProductFormResult(nameError = "اكتب اسم المنتج")
        if (db.products.any { !it.deleted && it.id != editing?.id && it.name.trim() == name }) {
            return ProductFormResult(nameError = "يوجد منتج بنفس الاسم")
        }
        val base = editing ?: Product(id = newId())
        return ProductFormResult(
            base.copy(
                name = name,
                unit = form.unit.trim().ifEmpty { "قطعة" },
                perPallet = Numbers.parse(form.perPallet),
                buyPrice = if (showBuyPrice) Numbers.parse(form.buyPrice) else editing?.buyPrice ?: BigDecimal.ZERO,
                sellPrice = Numbers.parse(form.sellPrice),
                minStock = Numbers.parse(form.minStock),
                color = form.color,
                updatedAt = now,
            ),
        )
    }

    fun save(db: Database, product: Product): Database =
        if (db.products.any { it.id == product.id }) db.copy(products = db.products.map { if (it.id == product.id) product else it })
        else db.copy(products = db.products + product)
}

// ------------------------------------------------------------------ الحركة

/** خيار «زبون نقدي» (بلا حساب) في قائمة الزبائن عند البيع. */
data class CustomerChoice(val id: String?, val name: String)

/**
 * نموذج الشراء/البيع. في البيع يمكن اختيار زبون مسجَّل ودفع جزء من الإجمالي (الباقي دين عليه): [paid] فارغ = دفع كامل.
 * في وضع «منتج تريلة» ([truckId]) يُسجَّل شراءً مرتبطاً بالتريلة (تاريخه ومورده منها) فيدخل المخزون تلقائياً.
 */
data class TransactionForm(
    val type: TransactionType = TransactionType.Buy,
    val productId: String? = null,
    val qty: String = "",
    val price: String = "",
    val date: LocalDate = LocalDate.now(),
    val party: String = "",
    val note: String = "",
    val customerId: String? = null,
    val paid: String = "",
    val truckId: String? = null,
    val walkIn: Boolean = false,
)

data class TransactionFormErrors(val product: String? = null, val qty: String? = null, val price: String? = null, val paid: String? = null) {
    val any: Boolean get() = product != null || qty != null || price != null || paid != null
}

data class TransactionFormResult(val transaction: Transaction? = null, val errors: TransactionFormErrors = TransactionFormErrors()) {
    val ok: Boolean get() = transaction != null
}

object TransactionFormLogic {
    fun validSaleCustomer(state: AppState, form: TransactionForm): Boolean =
        if (form.walkIn) form.customerId == null && form.paid.isBlank()
        else form.customerId?.let { state.customer(it) } != null

    fun searchCustomers(customers: List<Customer>, query: String): List<Customer> {
        val q = query.trim()
        if (q.isEmpty()) return customers
        fun digits(s: String) = s.mapNotNull { it.digitToIntOrNull() }.joinToString("")
        val number = digits(q)
        return customers.filter { it.name.contains(q, ignoreCase = true) ||
            (number.isNotEmpty() && (digits(it.phone).contains(number) || digits(it.phone2).contains(number))) }
    }

    /** نموذج جديد على منتج (أو أول منتج) بسعره الافتراضي. */
    fun newForm(state: AppState, type: TransactionType, productId: String?, today: LocalDate, customerId: String? = null, truck: Truck? = null): TransactionForm {
        val p = state.activeProducts.firstOrNull { it.id == productId } ?: state.activeProducts.firstOrNull()
        val t = if (truck != null) TransactionType.Buy else type
        return TransactionForm(
            type = t, productId = p?.id, price = p?.let { defaultPrice(state, it, t) } ?: "", date = truck?.purchaseDate ?: today,
            customerId = if (t == TransactionType.Sell) customerId else null, truckId = truck?.id,
        )
    }

    fun fromTransaction(t: Transaction) = TransactionForm(
        type = t.type, productId = t.productId, qty = Numbers.plain(t.qty), price = Numbers.plain(t.price),
        date = t.date, party = t.party, note = t.note, customerId = t.customerId, paid = t.paidAmount?.let { Numbers.plain(it) } ?: "", truckId = t.truckId,
    )

    /** سعر الشراء يُدخَل لمن يملك finance.view فقط (غيره يسجّل الكمية بسعر صفر). */
    fun showPrice(state: AppState, form: TransactionForm): Boolean = form.type == TransactionType.Sell || state.access.canSeeFinance

    /** آخر سعر استُعمل لهذا المنتج/النوع، وإلا السعر الافتراضي للمنتج (بلا سعر شراء لمن لا يرى المالية). */
    fun defaultPrice(state: AppState, p: Product, type: TransactionType): String =
        if (type == TransactionType.Buy && !state.access.canSeeFinance) ""
        else opt(if (type == TransactionType.Buy) (Ledger.lastPrice(state.db, p.id, type) ?: p.buyPrice) else p.sellPrice)

    fun total(form: TransactionForm): BigDecimal = Numbers.r2(Numbers.parse(form.qty) * Numbers.parse(form.price))

    /** المدفوع الفعلي: الإجمالي إن تُرك الحقل فارغاً. */
    fun paidOf(form: TransactionForm): BigDecimal = if (form.paid.isBlank()) total(form) else Numbers.parse(form.paid)

    fun remaining(form: TransactionForm): BigDecimal = (total(form) - paidOf(form)).max(BigDecimal.ZERO)

    /** عرض خانة الزبون/المدفوع: بيع لزبون مسجَّل ولمن يرى الزبائن. */
    fun showCustomer(state: AppState, form: TransactionForm): Boolean =
        form.type == TransactionType.Sell && state.access.canViewCustomers && state.activeCustomers.isNotEmpty()

    fun customerChoices(state: AppState): List<CustomerChoice> =
        listOf(CustomerChoice(null, "زبون نقدي (بلا حساب)")) + state.activeCustomers.sortedBy { it.name.lowercase() }.map { CustomerChoice(it.id, it.name) }

    /** تحذير تجاوز حدّ الدين (لا يمنع الحفظ). */
    fun creditWarning(state: AppState, form: TransactionForm, editing: Transaction?): String? {
        val cid = form.customerId ?: return null
        val c = state.customer(cid) ?: return null
        if (c.creditLimit.signum() <= 0 || form.type != TransactionType.Sell) return null
        val current = state.accountOf(cid).balance - (if (editing?.customerId == cid) editing.remaining else BigDecimal.ZERO)
        return if (current + remaining(form) > c.creditLimit) "يتجاوز حدّ الدين المسموح لهذا الزبون (${Display.num(c.creditLimit)} ${state.currency})" else null
    }

    fun available(db: Database, form: TransactionForm, editingId: String?): BigDecimal? =
        form.productId?.let { pid -> if(form.type==TransactionType.Sell && form.truckId!=null) Ledger.trailerAvailable(db,form.truckId,pid,editingId) else Ledger.availableFor(db,pid,editingId) }

    fun isOverdraw(db: Database, form: TransactionForm, editingId: String?): Boolean {
        val av = available(db, form, editingId) ?: return false
        return form.type == TransactionType.Sell && Numbers.parse(form.qty) > av
    }

    fun partyLabel(type: TransactionType) = if (type == TransactionType.Buy) "المورد (اختياري)" else "الزبون (اختياري)"

    fun validate(
        state: AppState, form: TransactionForm, editing: Transaction?, now: Long, newId: () -> String,
        newReceiptNo: () -> String = { "" },
    ): TransactionFormResult {
        val db = state.db
        val product = form.productId?.let { state.product(it) } ?: return TransactionFormResult(errors = TransactionFormErrors(product = "اختر المنتج"))
        val qty = Numbers.parse(form.qty)
        val showPrice = showPrice(state, form)
        val price = if (showPrice) Numbers.parse(form.price) else BigDecimal.ZERO
        if (qty.signum() <= 0) return TransactionFormResult(errors = TransactionFormErrors(qty = "اكتب كمية أكبر من صفر"))
        if (showPrice && (form.price.isBlank() || price.signum() < 0)) return TransactionFormResult(errors = TransactionFormErrors(price = "اكتب السعر"))

        val total = Numbers.r2(qty * price)
        val truck = form.truckId?.let { state.truck(it) }
        val customerId = if (form.type == TransactionType.Sell) form.customerId else null
        val buyTruck = if(form.type==TransactionType.Buy) truck else null
        if(form.type==TransactionType.Sell && (form.truckId!=null || (editing==null && db.settings.sellFromTrailers))) {
            if(truck==null) return TransactionFormResult(errors=TransactionFormErrors(product="اختر التريلة"))
            val available=Ledger.trailerAvailable(db,truck.id,product.id,editing?.id)
            if(qty>available) return TransactionFormResult(errors=TransactionFormErrors(qty="متوفر التريلة: ${Display.num(available)} فقط"))
        }
        var paidAmount: BigDecimal? = null
        if (customerId != null && form.paid.isNotBlank()) {
            val paid = Numbers.parse(form.paid)
            if (paid.signum() < 0) return TransactionFormResult(errors = TransactionFormErrors(paid = "المبلغ المدفوع لا يكون سالباً"))
            if (paid > total) return TransactionFormResult(errors = TransactionFormErrors(paid = "المدفوع أكبر من إجمالي الفاتورة"))
            paidAmount = if (paid.compareTo(total) == 0) null else paid
        }
        val customerName = customerId?.let { state.customer(it)?.name }
        val receipt = editing?.receiptNo?.takeIf { it.isNotEmpty() } ?: if (form.type == TransactionType.Sell) newReceiptNo() else ""
        val tx = Transaction(
            id = editing?.id ?: newId(), type = form.type, productId = product.id, qty = qty, price = price,
            date = buyTruck?.purchaseDate ?: form.date,
            party = if (buyTruck != null) buyTruck.supplier else customerName ?: form.party.trim(),
            note = form.note.trim(), customerId = customerId, paidAmount = paidAmount,
            truckId = if(form.type==TransactionType.Sell) truck?.id else truck?.id ?: editing?.truckId, receiptNo = receipt, deviceId = editing?.deviceId, updatedAt = now,
        )
        if(!Ledger.trailerReservationValid(db,tx)) return TransactionFormResult(errors=TransactionFormErrors(qty="التعديل يتجاوز كمية التريلة المخصصة للبيع"))
        Ledger.productGoingNegative(db, tx, editing?.productId)?.let { pid ->
            val name = state.product(pid)?.name
            val av = Ledger.availableFor(db, pid, editing?.id)
            return if (tx.type == TransactionType.Sell) {
                TransactionFormResult(errors = TransactionFormErrors(qty = "الكمية المتوفرة من «$name» هي ${Display.num(av)} فقط"))
            } else {
                TransactionFormResult(errors = TransactionFormErrors(product = "هذا التعديل يجعل متوفر «$name» سالباً (بيع أكثر مما اشتريت)"))
            }
        }
        return TransactionFormResult(tx)
    }

    fun save(db: Database, tx: Transaction): Database =
        if (db.transactions.any { it.id == tx.id }) db.copy(transactions = db.transactions.map { if (it.id == tx.id) tx else it })
        else db.copy(transactions = db.transactions + tx)
}

// ------------------------------------------------------------------ الحذف

/** نتيجة فحص الحذف: إما مسموح أو رسالة سبب المنع. */
data class DeleteCheck(val blockedReason: String? = null) {
    val allowed: Boolean get() = blockedReason == null
}

object DeleteRules {
    fun checkTransaction(state: AppState, tx: Transaction): DeleteCheck {
        val gone = tx.copy(deleted = true)
        if(!Ledger.trailerReservationValid(state.db,gone)) return DeleteCheck("لا يمكن حذف شراء مرتبط بمبيعات من التريلة")
        val pid = com.bakir.makhzan.core.logic.Ledger.productGoingNegative(state.db, gone) ?: return DeleteCheck()
        val name = state.product(pid)?.name ?: "؟"
        return DeleteCheck("لا يمكن حذف هذه الحركة: سيصبح متوفر «$name» سالباً. احذف حركات البيع أولاً.")
    }

    fun deleteTransaction(db: Database, id: String, now: Long): Database =
        db.copy(transactions = db.transactions.map { if (it.id == id) it.copy(deleted = true, updatedAt = now) else it })

    fun checkProduct(db: Database, productId: String): DeleteCheck =
        if (db.transactions.any { !it.deleted && it.productId == productId }) DeleteCheck("لا يمكن حذف منتج عليه حركات. احذف حركاته أولاً.") else DeleteCheck()

    fun deleteProduct(db: Database, id: String, now: Long): Database =
        db.copy(products = db.products.map { if (it.id == id) it.copy(deleted = true, updatedAt = now) else it })
}
