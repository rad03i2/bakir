package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.logic.Ledger
import com.bakir.makhzan.core.logic.Numbers
import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.Product
import com.bakir.makhzan.core.model.Transaction
import com.bakir.makhzan.core.model.TransactionType
import java.math.BigDecimal
import java.time.LocalDate

/** ألوان الأصناف المتاحة (نفس لوحة تطبيق ويندوز). */
val ProductPalette = listOf(
    "#38bdf8", "#3b82f6", "#8b5cf6", "#ec4899", "#ef4444", "#fb923c",
    "#facc15", "#86efac", "#22c55e", "#14b8a6", "#94a3b8", "#78716c",
)

val ProductUnits = listOf("قطعة", "كرتون", "باليتة", "كغم", "لتر")

private fun opt(v: BigDecimal): String = if (v.signum() == 0) "" else Numbers.plain(v)

// ------------------------------------------------------------------ الصنف

/** حقول نموذج الصنف كنصوص كما يكتبها المستخدم (تقبل الأرقام العربية). */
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
    /** يتحقق من النموذج ويبني الصنف (جديداً أو معدّلاً). لا يحفظ شيئاً. */
    fun validate(form: ProductForm, db: Database, editing: Product?, now: Long, newId: () -> String): ProductFormResult {
        val name = form.name.trim()
        if (name.isEmpty()) return ProductFormResult(nameError = "اكتب اسم الصنف")
        if (db.products.any { !it.deleted && it.id != editing?.id && it.name.trim() == name }) {
            return ProductFormResult(nameError = "يوجد صنف بنفس الاسم")
        }
        val base = editing ?: Product(id = newId())
        return ProductFormResult(
            base.copy(
                name = name,
                unit = form.unit.trim().ifEmpty { "قطعة" },
                perPallet = Numbers.parse(form.perPallet),
                buyPrice = Numbers.parse(form.buyPrice),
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

data class TransactionForm(
    val type: TransactionType = TransactionType.Buy,
    val productId: String? = null,
    val qty: String = "",
    val price: String = "",
    val date: LocalDate = LocalDate.now(),
    val party: String = "",
    val note: String = "",
)

data class TransactionFormErrors(val product: String? = null, val qty: String? = null, val price: String? = null) {
    val any: Boolean get() = product != null || qty != null || price != null
}

data class TransactionFormResult(val transaction: Transaction? = null, val errors: TransactionFormErrors = TransactionFormErrors()) {
    val ok: Boolean get() = transaction != null
}

object TransactionFormLogic {
    /** نموذج جديد على صنف (أو أول صنف) بسعره الافتراضي. */
    fun newForm(state: AppState, type: TransactionType, productId: String?, today: LocalDate): TransactionForm {
        val p = state.activeProducts.firstOrNull { it.id == productId } ?: state.activeProducts.firstOrNull()
        return TransactionForm(type = type, productId = p?.id, price = p?.let { defaultPrice(state.db, it, type) } ?: "", date = today)
    }

    fun fromTransaction(t: Transaction) = TransactionForm(
        type = t.type, productId = t.productId, qty = Numbers.plain(t.qty), price = Numbers.plain(t.price),
        date = t.date, party = t.party, note = t.note,
    )

    /** آخر سعر استُعمل لهذا الصنف/النوع، وإلا السعر الافتراضي للصنف. */
    fun defaultPrice(db: Database, p: Product, type: TransactionType): String =
        opt(Ledger.lastPrice(db, p.id, type) ?: if (type == TransactionType.Buy) p.buyPrice else p.sellPrice)

    fun total(form: TransactionForm): BigDecimal = Numbers.parse(form.qty) * Numbers.parse(form.price)

    fun available(db: Database, form: TransactionForm, editingId: String?): BigDecimal? =
        form.productId?.let { Ledger.availableFor(db, it, editingId) }

    fun isOverdraw(db: Database, form: TransactionForm, editingId: String?): Boolean {
        val av = available(db, form, editingId) ?: return false
        return form.type == TransactionType.Sell && Numbers.parse(form.qty) > av
    }

    fun partyLabel(type: TransactionType) = if (type == TransactionType.Buy) "المورد (اختياري)" else "الزبون (اختياري)"

    fun validate(state: AppState, form: TransactionForm, editing: Transaction?, now: Long, newId: () -> String): TransactionFormResult {
        val db = state.db
        val product = form.productId?.let { state.product(it) } ?: return TransactionFormResult(errors = TransactionFormErrors(product = "اختر الصنف"))
        val qty = Numbers.parse(form.qty)
        val price = Numbers.parse(form.price)
        if (qty.signum() <= 0) return TransactionFormResult(errors = TransactionFormErrors(qty = "اكتب كمية أكبر من صفر"))
        if (form.price.isBlank() || price.signum() < 0) return TransactionFormResult(errors = TransactionFormErrors(price = "اكتب السعر"))

        val tx = Transaction(
            id = editing?.id ?: newId(), type = form.type, productId = product.id, qty = qty, price = price,
            date = form.date, party = form.party.trim(), note = form.note.trim(), updatedAt = now,
        )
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
        val pid = com.bakir.makhzan.core.logic.Ledger.productGoingNegative(state.db, gone) ?: return DeleteCheck()
        val name = state.product(pid)?.name ?: "؟"
        return DeleteCheck("لا يمكن حذف هذه الحركة: سيصبح متوفر «$name» سالباً. احذف حركات البيع أولاً.")
    }

    fun deleteTransaction(db: Database, id: String, now: Long): Database =
        db.copy(transactions = db.transactions.map { if (it.id == id) it.copy(deleted = true, updatedAt = now) else it })

    fun checkProduct(db: Database, productId: String): DeleteCheck =
        if (db.transactions.any { !it.deleted && it.productId == productId }) DeleteCheck("لا يمكن حذف صنف عليه حركات. احذف حركاته أولاً.") else DeleteCheck()

    fun deleteProduct(db: Database, id: String, now: Long): Database =
        db.copy(products = db.products.map { if (it.id == id) it.copy(deleted = true, updatedAt = now) else it })
}
