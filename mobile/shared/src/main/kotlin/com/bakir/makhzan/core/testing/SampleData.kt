package com.bakir.makhzan.core.testing

import com.bakir.makhzan.core.model.Customer
import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.Payment
import com.bakir.makhzan.core.model.PaymentKind
import com.bakir.makhzan.core.model.PaymentMethod
import com.bakir.makhzan.core.model.Truck
import com.bakir.makhzan.core.model.TruckExtra
import com.bakir.makhzan.core.model.Product
import com.bakir.makhzan.core.model.Transaction
import com.bakir.makhzan.core.model.TransactionType
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID

/**
 * بيانات عيّنة للاختبار (منتجات ومبيعات واقعية) — لا تُستعمل في التطبيق.
 * التواريخ تجريبية.
 */
object SampleData {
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

    /** زبائن وديون وتريلات تجريبية فوق [addTo] (يلزم استدعاؤها بعده). مطابقة لنسخة C#. */
    fun addCustomersAndTrucks(db: Database, now: Long, today: LocalDate): Database {
        val customers = listOf(
            Customer(id = "c-rafidain", name = "مطعم الرافدين", phone = "0770 123 4567", area = "الكرادة", category = "مطعم", openingBalance = BigDecimal(450000), openingDate = today.minusDays(48), paymentTermDays = 30, creditLimit = BigDecimal(1_500_000), updatedAt = now),
            Customer(id = "c-baghdad", name = "سوبرماركت بغداد", phone = "0781 555 0102", area = "المنصور", category = "محل", paymentTermDays = 15, updatedAt = now),
            Customer(id = "c-ahmed", name = "أحمد الساعدي", phone = "07901234567", notes = "يدفع نهاية الشهر", openingBalance = BigDecimal(120000), openingDate = today.minusDays(9), paymentTermDays = 30, updatedAt = now),
            Customer(id = "c-noor", name = "كافتريا النور", area = "الجادرية", updatedAt = now),
        )
        val product = db.products.first { it.name == "بطل 500ml" }
        val cup = db.products.first { it.name == "كاسة سولاف" }
        val p420 = db.products.first { it.name == "بطل 420ml" }
        val sells = listOf(
            Transaction(id = "s-1", type = TransactionType.Sell, productId = product.id, qty = BigDecimal(30), price = BigDecimal(935), date = today.minusDays(3), party = "مطعم الرافدين", customerId = "c-rafidain", paidAmount = BigDecimal(10000), receiptNo = "A-0001", updatedAt = now),
            Transaction(id = "s-2", type = TransactionType.Sell, productId = cup.id, qty = BigDecimal(10), price = BigDecimal(2000), date = today.minusDays(1), party = "سوبرماركت بغداد", customerId = "c-baghdad", paidAmount = BigDecimal.ZERO, receiptNo = "A-0002", updatedAt = now),
            // مبيعات استنفدت بضاعة التريلة t-0 بشرائح أسعار مختلفة (FIFO: الأقدم أولاً)
            Transaction(id = "so-1", type = TransactionType.Sell, productId = product.id, qty = BigDecimal(400), price = BigDecimal(935), date = today.minusDays(33), party = "زبون تجريبي", updatedAt = now),
            Transaction(id = "so-2", type = TransactionType.Sell, productId = product.id, qty = BigDecimal(200), price = BigDecimal(925), date = today.minusDays(24), party = "زبون تجريبي", updatedAt = now),
            Transaction(id = "so-3", type = TransactionType.Sell, productId = cup.id, qty = BigDecimal(120), price = BigDecimal(2000), date = today.minusDays(26), party = "زبون تجريبي", updatedAt = now),
            Transaction(id = "so-4", type = TransactionType.Sell, productId = p420.id, qty = BigDecimal(600), price = BigDecimal(925), date = today.minusDays(30), party = "زبون تجريبي", updatedAt = now),
            Transaction(id = "so-5", type = TransactionType.Sell, productId = p420.id, qty = BigDecimal(400), price = BigDecimal(915), date = today.minusDays(22), party = "زبون تجريبي", updatedAt = now),
        )
        val payments = listOf(
            Payment(id = "p-1", customerId = "c-rafidain", amount = BigDecimal(200000), kind = PaymentKind.Payment, method = PaymentMethod.Cash, date = today.minusDays(12), receiptNo = "A-0003", updatedAt = now),
            Payment(id = "p-2", customerId = "c-ahmed", amount = BigDecimal(20000), kind = PaymentKind.Payment, method = PaymentMethod.Transfer, date = today.minusDays(2), receiptNo = "A-0004", updatedAt = now),
        )
        val trucks = listOf(
            // تريلة منتهية (بِيعت كلها) اشتُريت قبل وصولها بيومين: لها تاريخ شراء مستقل وإيجار ومصروفات
            Truck(id = "t-0", truckNo = "11", plate = "بغداد 33214 ج", driverName = "مصطفى جاسم", driverPhone = "07712223344", supplier = "معمل الينابيع", arrivedOn = today.minusDays(38), freightCost = BigDecimal(130000), otherCosts = BigDecimal(20000), extra = TruckExtra(purchasedOn = today.minusDays(40)), updatedAt = now),
            Truck(id = "t-1", truckNo = "12", plate = "بغداد 45821 ك", driverName = "حيدر علي", driverPhone = "07705551234", supplier = "معمل الينابيع", arrivedOn = today.minusDays(4), arrivedTime = "08:30", freightCost = BigDecimal(150000), otherCosts = BigDecimal(25000), updatedAt = now),
            Truck(id = "t-2", truckNo = "13", plate = "بغداد 12987 ب", driverName = "كرار حسن", supplier = "معمل الينابيع", arrivedOn = today.minusDays(1), freightCost = BigDecimal(120000), updatedAt = now),
        )
        val items = listOf(
            Transaction(id = "ti-0a", type = TransactionType.Buy, productId = product.id, qty = BigDecimal(600), price = BigDecimal(828), date = today.minusDays(40), party = "معمل الينابيع", truckId = "t-0", updatedAt = now),
            Transaction(id = "ti-0b", type = TransactionType.Buy, productId = cup.id, qty = BigDecimal(120), price = BigDecimal(1563), date = today.minusDays(40), party = "معمل الينابيع", truckId = "t-0", updatedAt = now),
            Transaction(id = "ti-0c", type = TransactionType.Buy, productId = p420.id, qty = BigDecimal(1000), price = BigDecimal(803), date = today.minusDays(40), party = "معمل الينابيع", truckId = "t-0", updatedAt = now),
            Transaction(id = "ti-1", type = TransactionType.Buy, productId = product.id, qty = BigDecimal(200), price = BigDecimal(833), date = today.minusDays(4), party = "معمل الينابيع", truckId = "t-1", updatedAt = now),
            Transaction(id = "ti-2", type = TransactionType.Buy, productId = cup.id, qty = BigDecimal(90), price = BigDecimal(1568), date = today.minusDays(4), party = "معمل الينابيع", truckId = "t-1", updatedAt = now),
            Transaction(id = "ti-3", type = TransactionType.Buy, productId = product.id, qty = BigDecimal(300), price = BigDecimal(833), date = today.minusDays(1), party = "معمل الينابيع", truckId = "t-2", updatedAt = now),
        )
        return db.copy(
            customers = db.customers + customers, transactions = db.transactions + sells + items,
            payments = db.payments + payments, trucks = db.trucks + trucks,
        )
    }
}
