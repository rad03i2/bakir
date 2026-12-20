package com.bakir.makhzan.core.logic

import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.Transaction
import com.bakir.makhzan.core.model.TransactionType
import java.math.BigDecimal

/** قواعد دفتر الحركات: المتوفر، آخر سعر، ومنع الكميات السالبة. */
object Ledger {
    private fun signed(t: Transaction): BigDecimal = if (t.type == TransactionType.Buy) t.qty else t.qty.negate()

    /** المتوفر لمنتج مع استثناء حركة (عند تعديلها). */
    fun availableFor(db: Database, productId: String, excludeTransactionId: String? = null): BigDecimal =
        Numbers.r2(
            db.transactions
                .filter { !it.deleted && it.productId == productId && it.id != excludeTransactionId }
                .fold(BigDecimal.ZERO) { s, t -> s + signed(t) },
        )

    /** آخر سعر استُعمل لمنتج ونوع حركة (الأحدث تعديلاً)، أو null. */
    fun lastPrice(db: Database, productId: String, type: TransactionType): BigDecimal? {
        var best: Transaction? = null
        for (t in db.transactions) {
            if (t.deleted || t.productId != productId || t.type != type) continue
            if (best == null || t.updatedAt >= best.updatedAt) best = t
        }
        return best?.price
    }

    /**
     * هل تجعل هذه الحركة (بعد إضافتها/تعديلها/حذفها) متوفر أي منتج سالباً؟
     * يُرجع معرّف أول منتج يصبح سالباً، أو null إن كان كل شيء سليماً.
     * @param candidate النسخة الجديدة للحركة (deleted=true لحالة الحذف)
     * @param oldProductId منتج الحركة قبل التعديل إن تغيّر المنتج
     */
    fun productGoingNegative(db: Database, candidate: Transaction, oldProductId: String? = null): String? {
        val list = db.transactions.filter { !it.deleted && it.id != candidate.id }.toMutableList()
        if (!candidate.deleted) list += candidate
        val ids = listOfNotNull(candidate.productId, oldProductId).distinct()
        for (id in ids) {
            val q = list.filter { it.productId == id }.fold(BigDecimal.ZERO) { s, t -> s + signed(t) }
            if (Numbers.r2(q).signum() < 0) return id
        }
        return null
    }

    fun trailerAvailable(db: Database, truckId: String, productId: String, excludeId: String? = null): BigDecimal =
        TrailerReports.forTruck(db.copy(transactions=db.transactions.filter { it.id!=excludeId }),truckId,java.time.LocalDate.now())?.lines?.firstOrNull { it.productId==productId }?.availableQty ?: BigDecimal.ZERO

    fun trailerReservationValid(db: Database, candidate: Transaction): Boolean {
        val list=db.transactions.filter { !it.deleted && it.id!=candidate.id } + listOf(candidate).filter { !it.deleted }
        val old=db.transactions.firstOrNull { it.id==candidate.id }
        val keys=listOfNotNull(candidate.truckId?.let { it to candidate.productId },old?.truckId?.let { it to old.productId }).distinct()
        return keys.all { (tid,pid) ->
            val rows=list.filter { it.truckId==tid && it.productId==pid }
            val buys=rows.filter { it.type==TransactionType.Buy }.fold(BigDecimal.ZERO){a,t->a+t.qty}
            val sales=rows.filter { it.type==TransactionType.Sell }.fold(BigDecimal.ZERO){a,t->a+t.qty}
            sales<=buys
        }
    }
}
