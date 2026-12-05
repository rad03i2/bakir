package com.bakir.makhzan.core

import com.bakir.makhzan.core.logic.CustomerAccounts
import com.bakir.makhzan.core.logic.DatabaseMerger
import com.bakir.makhzan.core.logic.InventoryCalculator
import com.bakir.makhzan.core.logic.Ledger
import com.bakir.makhzan.core.logic.Numbers
import com.bakir.makhzan.core.logic.PaymentReceipt
import com.bakir.makhzan.core.logic.Phone
import com.bakir.makhzan.core.logic.Receipts
import com.bakir.makhzan.core.logic.SaleReceipt
import com.bakir.makhzan.core.logic.TrailerReports
import com.bakir.makhzan.core.logic.TruckTotals
import com.bakir.makhzan.core.model.PaymentKind
import com.bakir.makhzan.core.model.PaymentMethod
import java.time.LocalDate
import com.bakir.makhzan.core.model.TransactionType
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GoldenTest {
    private fun same(expected: BigDecimal, actual: BigDecimal, what: String) =
        assertTrue(expected.compareTo(actual) == 0, "$what: المتوقع $expected لكن $actual")

    @Test
    fun `compute matches reference`() {
        for (c in Vectors.section("compute")) {
            val name = c.jsonObject.getValue("name").str()
            val report = InventoryCalculator.compute(Vectors.db(c.jsonObject.getValue("db")))
            val expected = c.jsonObject.getValue("expected").jsonObject
            val rows = expected.getValue("rows").jsonArray
            assertEquals(rows.size, report.rows.size, name)
            for (e in rows) {
                val o = e.jsonObject
                val id = o.getValue("id").str()
                val r = assertNotNull(report.find(id), "$name: $id غير موجود")
                fun eq(field: String, actual: BigDecimal) = same(o.getValue(field).dec(), Numbers.r2(actual), "$name/$id/$field")
                eq("boughtQty", r.boughtQty); eq("boughtTotal", r.boughtTotal)
                eq("soldQty", r.soldQty); eq("soldTotal", r.soldTotal)
                eq("avgBuy", r.avgBuy); eq("avgSell", r.avgSell)
                eq("available", r.available); eq("balance", r.balance)
                eq("profit", r.profit); eq("stockValue", r.stockValue)
                if (o.getValue("pallets").isNull()) assertNull(r.pallets, "$name/$id/pallets")
                else eq("pallets", assertNotNull(r.pallets))
                assertEquals(o.getValue("status").str(), r.status.name.lowercase(), "$name/$id/status")
            }
            val t = expected.getValue("totals").jsonObject
            same(t.getValue("boughtTotal").dec(), report.totals.boughtTotal, "$name/totals/boughtTotal")
            same(t.getValue("soldTotal").dec(), report.totals.soldTotal, "$name/totals/soldTotal")
            same(t.getValue("balance").dec(), report.totals.balance, "$name/totals/balance")
            same(t.getValue("profit").dec(), report.totals.profit, "$name/totals/profit")
            same(t.getValue("stockValue").dec(), report.totals.stockValue, "$name/totals/stockValue")
            assertEquals(t.getValue("productCount").jsonPrimitive.int, report.totals.productCount)
            assertEquals(t.getValue("lowCount").jsonPrimitive.int, report.totals.lowCount)
            assertEquals(t.getValue("outCount").jsonPrimitive.int, report.totals.outCount)
        }
    }

    @Test
    fun `excel totals are correct and the 420ml bug is fixed`() {
        val r = InventoryCalculator.compute(Vectors.named("demo"))
        same(BigDecimal(5_160_720), r.totals.boughtTotal, "الشراء")
        same(BigDecimal(2_229_925), r.totals.soldTotal, "المبيعات")
        same(BigDecimal(-2_930_795), r.totals.balance, "الرصيد") // الإكسل يعرض -3,619,595 (خطأ)
        same(BigDecimal(305_305), r.totals.profit, "الربح الفعلي")
        same(r.totals.profit, r.totals.balance + r.totals.stockValue, "الرصيد + المخزون = الربح")
        val ml = r.rows.single { it.product.name == "بطل 420ml" }
        same(BigDecimal(1115), ml.soldQty, "المباع")
        same(BigDecimal(2845), ml.available, "المتوفر")      // الإكسل يعرض 3605
        same(BigDecimal(-2_182_505), ml.balance, "الرصيد")   // الإكسل يعرض -2,871,305
    }

    @Test
    fun `merge matches reference and is idempotent`() {
        for (c in Vectors.section("merge")) {
            val o = c.jsonObject
            val name = o.getValue("name").str()
            val local = Vectors.db(o.getValue("local"))
            val remote = Vectors.db(o.getValue("remote"))
            val e = o.getValue("expected").jsonObject
            val res = DatabaseMerger.merge(local, remote)
            assertEquals(e.getValue("added").jsonPrimitive.int, res.added, name)
            assertEquals(e.getValue("updated").jsonPrimitive.int, res.updated, name)
            assertEquals(e.getValue("deviceId").str(), res.database.deviceId, name)
            val s = e.getValue("settings").jsonObject
            assertEquals(s.getValue("updatedAt").jsonPrimitive.long, res.database.settings.updatedAt, name)
            assertEquals(s.getValue("shopName").str(), res.database.settings.shopName, name)

            val prods = res.database.products.associateBy { it.id }
            val expProds = e.getValue("products").jsonArray
            assertEquals(expProds.size, prods.size, name)
            for (p in expProds) {
                val a = assertNotNull(prods[p.jsonObject.getValue("id").str()], name)
                assertEquals(p.jsonObject.getValue("name").str(), a.name, name)
                assertEquals(p.jsonObject.getValue("deleted").jsonPrimitive.content.toBoolean(), a.deleted, name)
                assertEquals(p.jsonObject.getValue("updatedAt").jsonPrimitive.long, a.updatedAt, name)
            }
            val txs = res.database.transactions.associateBy { it.id }
            val expTx = e.getValue("transactions").jsonArray
            assertEquals(expTx.size, txs.size, name)
            for (t in expTx) {
                val a = assertNotNull(txs[t.jsonObject.getValue("id").str()], name)
                same(t.jsonObject.getValue("price").dec(), a.price, "$name/price")
                same(t.jsonObject.getValue("qty").dec(), a.qty, "$name/qty")
                assertEquals(t.jsonObject.getValue("deleted").jsonPrimitive.content.toBoolean(), a.deleted, name)
                assertEquals(t.jsonObject.getValue("updatedAt").jsonPrimitive.long, a.updatedAt, name)
            }
            assertFalse(DatabaseMerger.merge(res.database, remote).hasChanges, "$name: غير متماثل")
        }
    }

    @Test
    fun `parseNum and fmt match reference`() {
        for (a in Vectors.section("parseNum")) same(a.jsonArray[1].dec(), Numbers.parse(a.jsonArray[0].str()), "parse(${a.jsonArray[0]})")
        for (a in Vectors.section("fmt")) assertEquals(a.jsonArray[1].str(), Numbers.format(a.jsonArray[0].dec()), "fmt(${a.jsonArray[0]})")
    }

    @Test
    fun `availableFor and lastPrice match reference`() {
        for (c in Vectors.section("availableFor")) {
            val o = c.jsonObject
            val db = Vectors.named(o.getValue("db").str())
            val exclude = o.getValue("exclude").let { if (it.isNull()) null else it.str() }
            same(o.getValue("expected").dec(), Ledger.availableFor(db, o.getValue("productId").str(), exclude), "availableFor")
        }
        for (c in Vectors.section("lastPrice")) {
            val o = c.jsonObject
            val db = Vectors.named(o.getValue("db").str())
            val type = if (o.getValue("type").str() == "buy") TransactionType.Buy else TransactionType.Sell
            val actual = Ledger.lastPrice(db, o.getValue("productId").str(), type)
            val exp = o.getValue("expected")
            if (exp.isNull()) assertNull(actual) else same(exp.dec(), assertNotNull(actual), "lastPrice")
        }
    }

    // ---------------------------------------------------------------- الإصدار 0.4: ديون وهاتف ووصولات
    private fun d(s: String): LocalDate = LocalDate.parse(s)
    private fun dn(e: kotlinx.serialization.json.JsonElement): LocalDate? = if (e.isNull()) null else d(e.str())

    @Test
    fun `customer accounts and statements match reference`() {
        for (c in Vectors.section("debts")) {
            val o = c.jsonObject
            val name = o.getValue("name").str()
            val db = Vectors.db(o.getValue("db"))
            val asOf = d(o.getValue("asOf").str())
            for (e in o.getValue("expected").jsonArray) {
                val x = e.jsonObject
                val customer = db.customers.single { it.id == x.getValue("customerId").str() }
                val a = CustomerAccounts.compute(db, customer, asOf)
                val tag = "$name/${customer.id}"
                same(x.getValue("balance").dec(), a.balance, "$tag balance")
                same(x.getValue("totalSales").dec(), a.totalSales, "$tag sales")
                same(x.getValue("totalPaid").dec(), a.totalPaid, "$tag paid")
                same(x.getValue("totalDiscounts").dec(), a.totalDiscounts, "$tag discounts")
                assertEquals(dn(x.getValue("lastSaleDate")), a.lastSaleDate, "$tag lastSale")
                assertEquals(dn(x.getValue("lastPaymentDate")), a.lastPaymentDate, "$tag lastPay")
                assertEquals(dn(x.getValue("oldestUnpaidDate")), a.oldestUnpaidDate, "$tag oldest")
                assertEquals(x.getValue("overdueDays").jsonPrimitive.int, a.overdueDays, "$tag overdue")

                val rows = CustomerAccounts.statement(db, customer)
                val exp = x.getValue("statement").jsonArray
                assertEquals(exp.size, rows.size, "$tag statement size")
                exp.forEachIndexed { i, r ->
                    val ro = r.jsonObject
                    assertEquals(d(ro.getValue("date").str()), rows[i].date, "$tag[$i] date")
                    assertEquals(ro.getValue("kind").str(), rows[i].kind, "$tag[$i] kind")
                    assertEquals(ro.getValue("id").str(), rows[i].id, "$tag[$i] id")
                    same(ro.getValue("debit").dec(), rows[i].debit, "$tag[$i] debit")
                    same(ro.getValue("credit").dec(), rows[i].credit, "$tag[$i] credit")
                    same(ro.getValue("total").dec(), rows[i].total, "$tag[$i] total")
                    same(ro.getValue("paid").dec(), rows[i].paid, "$tag[$i] paid")
                    same(ro.getValue("balance").dec(), rows[i].balance, "$tag[$i] balance")
                }
            }
        }
    }

    @Test
    fun `phone normalization matches reference`() {
        for (a in Vectors.section("phone")) assertEquals(a.jsonArray[1].str(), Phone.normalize(a.jsonArray[0].str()), "phone(${a.jsonArray[0]})")
        assertEquals("", Phone.normalize(null))
        assertEquals("https://wa.me/9647701234567?text=%D9%85%D8%B1%D8%AD%D8%A8%D8%A7%20x", Phone.waLink("0770 123 4567", "مرحبا x"))
        assertEquals("", Phone.waLink("123", "x"))
    }

    @Test
    fun `money and reminder template match reference`() {
        for (a in Vectors.section("money")) assertEquals(a.jsonArray[1].str(), Receipts.money(a.jsonArray[0].dec()), "money(${a.jsonArray[0]})")
        for (c in Vectors.section("template")) {
            val o = c.jsonObject
            val v = o.getValue("vars").jsonObject
            assertEquals(
                o.getValue("expected").str(),
                Receipts.renderTemplate(
                    o.getValue("template").str(), v.getValue("name").str(), v.getValue("amount").str(), v.getValue("currency").str(),
                    v.getValue("shop").str(), v.getValue("days").jsonPrimitive.int,
                ),
            )
        }
    }

    private fun decN(e: kotlinx.serialization.json.JsonElement) = if (e.isNull()) null else e.dec()

    @Test
    fun `receipt texts match reference`() {
        val rs = Vectors.root.getValue("receipts").jsonObject
        for (c in rs.getValue("sale").jsonArray) {
            val i = c.jsonObject.getValue("input").jsonObject
            val r = SaleReceipt(
                i.getValue("shop").str(), i.getValue("receiptNo").str(), i.getValue("date").str(), i.getValue("customerName").str(),
                i.getValue("productName").str(), i.getValue("unit").str(), i.getValue("qty").dec(), i.getValue("price").dec(),
                i.getValue("total").dec(), i.getValue("paid").dec(), decN(i.getValue("balance")), i.getValue("footer").str(), i.getValue("currency").str(),
            )
            assertEquals(c.jsonObject.getValue("expected").str(), Receipts.saleText(r))
        }
        for (c in rs.getValue("payment").jsonArray) {
            val i = c.jsonObject.getValue("input").jsonObject
            val kind = PaymentKind.valueOf(i.getValue("kind").str().replaceFirstChar { it.uppercase() })
            val method = PaymentMethod.valueOf(i.getValue("method").str().replaceFirstChar { it.uppercase() })
            val r = PaymentReceipt(
                i.getValue("shop").str(), i.getValue("receiptNo").str(), i.getValue("date").str(), i.getValue("customerName").str(),
                kind, method, i.getValue("amount").dec(), i.getValue("note").str(), decN(i.getValue("balance")),
                i.getValue("footer").str(), i.getValue("currency").str(),
            )
            assertEquals(c.jsonObject.getValue("expected").str(), Receipts.paymentText(r))
        }
    }

    @Test
    fun `truck totals match reference`() {
        for (c in Vectors.section("trucks")) {
            val db = Vectors.db(c.jsonObject.getValue("db"))
            for (e in c.jsonObject.getValue("expected").jsonArray) {
                val o = e.jsonObject
                val s = TruckTotals.compute(db, db.trucks.single { it.id == o.getValue("id").str() })
                assertEquals(o.getValue("itemCount").jsonPrimitive.int, s.itemCount)
                same(o.getValue("totalQty").dec(), s.totalQty, "qty")
                same(o.getValue("itemsTotal").dec(), s.itemsTotal, "items")
                same(o.getValue("extraCosts").dec(), s.extraCosts, "extra")
                same(o.getValue("grandTotal").dec(), s.grandTotal, "grand")
            }
        }
    }

    @Test
    fun `trailer reports match reference`() {
        var cases = 0
        for (c in Vectors.section("trailers")) {
            cases++
            val name = c.jsonObject.getValue("name").str()
            val db = Vectors.db(c.jsonObject.getValue("db"))
            val reports = TrailerReports.compute(db, LocalDate.parse(c.jsonObject.getValue("asOf").str()))
            val expected = c.jsonObject.getValue("expected").jsonArray
            assertEquals(expected.size, reports.size, name)

            expected.forEachIndexed { i, ev ->
                val e = ev.jsonObject
                val r = reports[i]
                val at = "$name/${r.truckId}"
                assertEquals(e.getValue("truckId").str(), r.truckId)
                assertEquals(LocalDate.parse(e.getValue("entryDate").str()), r.entryDate, at)
                assertEquals(LocalDate.parse(e.getValue("purchaseDate").str()), r.purchaseDate, at)
                assertEquals(dn(e.getValue("closedOn")), r.closedOn, at)
                assertEquals(dn(e.getValue("quantityEndedOn")), r.quantityEndedOn, at)
                assertEquals(dn(e.getValue("firstSaleOn")), r.firstSaleOn, at)
                assertEquals(dn(e.getValue("endDate")), r.endDate, at)
                assertEquals(e.getValue("isClosed").jsonPrimitive.content.toBoolean(), r.isClosed, at)
                assertEquals(e.getValue("days").jsonPrimitive.int, r.days, at)

                val t = e.getValue("totals").jsonObject
                same(t.getValue("purchases").dec(), r.totals.purchases, "$at/purchases")
                same(t.getValue("sales").dec(), r.totals.sales, "$at/sales")
                same(t.getValue("soldCost").dec(), r.totals.soldCost, "$at/soldCost")
                same(t.getValue("rent").dec(), r.totals.rent, "$at/rent")
                same(t.getValue("expenses").dec(), r.totals.expenses, "$at/expenses")
                same(t.getValue("cost").dec(), r.totals.cost, "$at/cost")
                same(t.getValue("balance").dec(), r.totals.balance, "$at/balance")
                same(t.getValue("profit").dec(), r.totals.profit, "$at/profit")
                same(t.getValue("availableCost").dec(), r.totals.availableCost, "$at/availableCost")

                val lines = e.getValue("lines").jsonArray
                assertEquals(lines.size, r.lines.size, at)
                lines.forEachIndexed { k, lv ->
                    val l = lv.jsonObject
                    val a = r.lines[k]
                    val lat = "$at/${a.productId}"
                    assertEquals(l.getValue("productId").str(), a.productId, lat)
                    same(l.getValue("purchasedQty").dec(), a.purchasedQty, "$lat/purchasedQty")
                    same(l.getValue("purchaseTotal").dec(), a.purchaseTotal, "$lat/purchaseTotal")
                    same(l.getValue("soldQty").dec(), a.soldQty, "$lat/soldQty")
                    same(l.getValue("salesTotal").dec(), a.salesTotal, "$lat/salesTotal")
                    same(l.getValue("soldCost").dec(), a.soldCost, "$lat/soldCost")
                    same(l.getValue("availableQty").dec(), a.availableQty, "$lat/availableQty")
                    same(l.getValue("balance").dec(), a.balance, "$lat/balance")
                    same(l.getValue("profit").dec(), a.profit, "$lat/profit")
                    val pal = l.getValue("pallets")
                    if (pal.isNull()) assertNull(a.pallets, "$lat/pallets") else same(pal.dec(), assertNotNull(a.pallets), "$lat/pallets")

                    val tiers = l.getValue("tiers").jsonArray
                    assertEquals(tiers.size, a.tiers.size, lat)
                    tiers.forEachIndexed { j, tv ->
                        same(tv.jsonObject.getValue("price").dec(), a.tiers[j].price, "$lat/tier$j/price")
                        same(tv.jsonObject.getValue("qty").dec(), a.tiers[j].qty, "$lat/tier$j/qty")
                        same(tv.jsonObject.getValue("total").dec(), a.tiers[j].total, "$lat/tier$j/total")
                    }
                }
            }
        }
        assertEquals(3, cases)
    }

    @Test
    fun `trailer report reproduces the customers excel blocks`() {
        // أرقام ملف إكسل العميل الفعلي: مشتريات ومبيعات وربح كل «تاريخ التريلة من … لغاية …»
        val c = Vectors.section("trailers").first { it.jsonObject.getValue("name").str() == "excel-real" }
        val (a, b, open) = TrailerReports.compute(Vectors.db(c.jsonObject.getValue("db")), LocalDate.of(2026, 12, 5))

        fun eq(expected: Long, actual: BigDecimal, what: String) = same(BigDecimal(expected), actual, what)
        eq(5519120, a.totals.purchases, "A purchases"); eq(6196550, a.totals.sales, "A sales"); eq(677430, a.totals.balance, "A balance")
        eq(5485720, b.totals.purchases, "B purchases"); eq(6248525, b.totals.sales, "B sales"); eq(762805, b.totals.balance, "B balance")
        eq(5523304, open.totals.purchases, "C purchases"); eq(2114225, open.totals.sales, "C sales"); eq(-3409079, open.totals.balance, "C balance")

        assertEquals(LocalDate.of(2026, 10, 22), a.quantityEndedOn) // نفدت كمية التريلة الأولى يوم 22/10
        assertNull(b.quantityEndedOn)                              // بقي منها 80 دبة، فأُغلقت يدوياً 19/11
        assertEquals(LocalDate.of(2026, 11, 19), b.endDate)
        assertFalse(open.isClosed)

        val p500 = open.lines.single { it.productId == "p500" }
        eq(595, p500.availableQty, "p500 available"); same(BigDecimal("2.98"), assertNotNull(p500.pallets), "p500 pallets"); eq(-471575, p500.balance, "p500 balance")
        assertEquals(listOf(935, 925), p500.tiers.map { it.price.toInt() })
        assertEquals(listOf(120, 85), p500.tiers.map { it.qty.toInt() })
    }
}
