package com.bakir.makhzan.core

import com.bakir.makhzan.core.logic.CsvExporter
import com.bakir.makhzan.core.logic.DatabaseMerger
import com.bakir.makhzan.core.logic.InventoryCalculator
import com.bakir.makhzan.core.logic.Ledger
import com.bakir.makhzan.core.logic.Numbers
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
    fun `csv matches reference`() {
        for (c in Vectors.section("csv")) {
            val o = c.jsonObject
            val db = Vectors.named(o.getValue("db").str())
            assertEquals(o.getValue("inventory").str(), CsvExporter.inventory(db))
            assertEquals(o.getValue("transactions").str(), CsvExporter.transactions(db))
        }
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
}
