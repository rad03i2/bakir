package com.bakir.makhzan.core.logic

import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.Product
import com.bakir.makhzan.core.model.Transaction
import com.bakir.makhzan.core.model.TransactionType
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID

/**
 * بيانات تجريبية مأخوذة من نموذج الإكسل الذي أرسله العميل — لتجربة التطبيق والتحقق من الحسابات.
 * التواريخ تجريبية.
 */
object DemoData {
    private data class P(val name: String, val pallet: Int, val buy: Int, val sell: Int, val color: String, val min: Int)
    private data class T(val product: String, val type: TransactionType, val qty: Int, val price: Int)

    private val products = listOf(
        P("بطل 500ml", 200, 833, 935, "#38bdf8", 50),
        P("بطل 420ml", 220, 808, 925, "#facc15", 200),
        P("بطل 330ml", 0, 1598, 1950, "#94a3b8", 0),
        P("بطل 1.5L سولاف", 140, 933, 1250, "#fb923c", 30),
        P("كاسة سولاف", 90, 1568, 2000, "#86efac", 20),
        P("دبة 15L", 50, 1598, 2125, "#cbd5e1", 0),
        P("كولا", 0, 8000, 8500, "#3b82f6", 0),
        P("كاسة ضفاف 2", 0, 1550, 1750, "#ea580c", 0),
        P("كاسة الضيف", 0, 1400, 1750, "#22c55e", 0),
        P("كاسة الاين", 90, 1350, 1750, "#ef4444", 0),
    )

    private val transactions = listOf(
        T("بطل 500ml", TransactionType.Buy, 400, 833), T("بطل 500ml", TransactionType.Sell, 100, 935), T("بطل 500ml", TransactionType.Sell, 90, 925),
        T("بطل 420ml", TransactionType.Buy, 3960, 808), T("بطل 420ml", TransactionType.Sell, 355, 925), T("بطل 420ml", TransactionType.Sell, 320, 915), T("بطل 420ml", TransactionType.Sell, 440, 900),
        T("بطل 1.5L سولاف", TransactionType.Buy, 140, 933), T("بطل 1.5L سولاف", TransactionType.Sell, 40, 1250),
        T("كاسة سولاف", TransactionType.Buy, 90, 1568), T("كاسة سولاف", TransactionType.Sell, 45, 2000),
        T("دبة 15L", TransactionType.Buy, 100, 1598),
        T("كولا", TransactionType.Buy, 35, 8000), T("كولا", TransactionType.Sell, 35, 8500),
        T("كاسة الضيف", TransactionType.Buy, 317, 1400), T("كاسة الضيف", TransactionType.Sell, 317, 1750),
        T("كاسة الاين", TransactionType.Buy, 350, 1350), T("كاسة الاين", TransactionType.Sell, 25, 1750),
    )

    /** يضيف البيانات التجريبية إلى قاعدة البيانات ويُرجع النسخة الجديدة. */
    fun addTo(db: Database, now: Long, today: LocalDate = LocalDate.now()): Database {
        val ids = HashMap<String, String>()
        val newProducts = products.map {
            val id = UUID.randomUUID().toString()
            ids[it.name] = id
            Product(
                id = id, name = it.name, perPallet = BigDecimal(it.pallet), buyPrice = BigDecimal(it.buy), sellPrice = BigDecimal(it.sell),
                color = it.color, minStock = BigDecimal(it.min), updatedAt = now,
            )
        }
        val newTx = transactions.mapIndexed { i, t ->
            Transaction(
                id = UUID.randomUUID().toString(), type = t.type, productId = ids.getValue(t.product), qty = BigDecimal(t.qty), price = BigDecimal(t.price),
                // تواريخ موزّعة على آخر أيام (المبيعات تبدأ من اليوم) فيظهر رسم النشاط ببيانات حيّة
                date = if (t.type == TransactionType.Buy) today.minusDays(2L + (i * 5) % 8) else today.minusDays(Math.floorMod(i - 1, 12).toLong()),
                party = if (t.type == TransactionType.Buy) "مورد تجريبي" else "زبون تجريبي", updatedAt = now + i,
            )
        }
        return db.copy(products = db.products + newProducts, transactions = db.transactions + newTx)
    }
}
