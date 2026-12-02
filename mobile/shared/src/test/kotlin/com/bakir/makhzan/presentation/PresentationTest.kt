package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.Vectors
import com.bakir.makhzan.core.logic.DemoData
import com.bakir.makhzan.core.logic.StockStatus
import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.Product
import com.bakir.makhzan.core.model.Transaction
import com.bakir.makhzan.core.model.TransactionType
import com.bakir.makhzan.core.storage.DatabaseStore
import com.bakir.makhzan.core.storage.MakhzanJson
import java.io.IOException
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertIs

private class MemoryStore : DatabaseStore {
    var saved: Database? = null
    var saves = 0
    var failing = false
    override fun load(): Database? = saved
    override fun save(db: Database) {
        if (failing) throw IOException("القرص ممتلئ")
        saved = db
        saves++
    }
}

private class FakeClock : Clock {
    private var now = 1_800_000_000_000
    override fun nowMs() = ++now
    override fun today(): LocalDate = LocalDate.of(2026, 12, 2)
}

private fun model(demo: Boolean = false, store: MemoryStore = MemoryStore()): AppModel {
    val clock = FakeClock()
    val m = AppModel.load(store, clock)
    if (demo) m.commit { DemoData.addTo(it, m.now(), m.clock.today()) }
    return m
}

private var counter = 0
private fun id() = "id-${++counter}"
private fun d(v: Int) = BigDecimal(v)

class DashboardTest {
    @Test
    fun `empty database shows onboarding not kpis`() {
        val data = DashboardBuilder.build(model().state.value)
        assertFalse(data.hasProducts)
        assertTrue(data.kpis.isEmpty())
    }

    @Test
    fun `demo data reproduces the excel totals`() {
        val data = DashboardBuilder.build(model(demo = true).state.value)
        assertEquals(6, data.kpis.size)
        fun v(label: String) = data.kpis.single { it.label == label }.value
        assertEquals("5,160,720", v("إجمالي الشراء"))
        assertEquals("2,229,925", v("إجمالي المبيعات"))
        assertEquals("-2,930,795", v("الرصيد"))
        assertEquals("305,305", v("الربح الفعلي"))
        assertEquals("3,236,100", v("قيمة المخزون"))
        assertTrue(data.alerts.any { it.name == "كولا" && it.status == StockStatus.Out })
        assertEquals(6, data.recent.size)
        assertEquals(1.0f, data.bars.first().ratio)
    }
}

class InventoryTest {
    @Test
    fun `rows show corrected 420ml values`() {
        val rows = InventoryList.rows(model(demo = true).state.value, "")
        assertEquals(10, rows.size)
        val r = rows.single { it.name == "بطل 420ml" }
        assertEquals("2,845", r.available)
        assertEquals("12.93", r.pallets)
        assertEquals("-2,182,505", r.balance)
        assertEquals(-1, r.balanceSign)
        assertEquals("0.50", rows.single { it.name == "كاسة سولاف" }.pallets)
        assertEquals("-", rows.single { it.name == "كولا" }.pallets)
    }

    @Test
    fun `search filters rows`() {
        val s = model(demo = true).state.value
        assertEquals(4, InventoryList.rows(s, "كاسة").size)
        assertTrue(InventoryList.rows(s, "zzz").isEmpty())
    }
}

class TransactionFormTest {
    private fun setup(): AppModel {
        val m = model()
        m.commit { it.copy(products = listOf(Product(id = "a", name = "بطل", buyPrice = d(800), sellPrice = d(900), updatedAt = 1))) }
        return m
    }

    private fun submit(m: AppModel, form: TransactionForm, editing: Transaction? = null): TransactionFormResult {
        val r = TransactionFormLogic.validate(m.state.value, form, editing, m.now(), ::id)
        r.transaction?.let { tx -> m.commit { TransactionFormLogic.save(it, tx) } }
        return r
    }

    @Test
    fun `buy then sell updates stock and remembers last price`() {
        val m = setup()
        val buy = TransactionFormLogic.newForm(m.state.value, TransactionType.Buy, "a", LocalDate.of(2026, 12, 2))
        assertEquals("800", buy.price)
        assertTrue(submit(m, buy.copy(qty = "١٠٠", price = "٨٣٣", party = "مورد")).ok)

        val sell = TransactionFormLogic.newForm(m.state.value, TransactionType.Sell, "a", LocalDate.of(2026, 12, 2))
        assertEquals("900", sell.price)
        assertTrue(submit(m, sell.copy(qty = "40")).ok)

        val row = m.report.find("a")!!
        assertEquals(0, d(60).compareTo(row.available))
        assertEquals(0, d(833).compareTo(row.avgBuy))
        assertEquals(2, m.db.transactions.size)
    }

    @Test
    fun `selling more than available is rejected`() {
        val m = setup()
        m.commit { it.copy(transactions = listOf(Transaction(id = "b1", productId = "a", type = TransactionType.Buy, qty = d(10), price = d(800)))) }
        val form = TransactionFormLogic.newForm(m.state.value, TransactionType.Sell, "a", LocalDate.of(2026, 12, 2)).copy(qty = "11")
        assertTrue(TransactionFormLogic.isOverdraw(m.db, form, null))
        val r = submit(m, form)
        assertFalse(r.ok)
        assertTrue(r.errors.qty!!.contains("10"))
        assertEquals(1, m.db.transactions.size)
    }

    @Test
    fun `validation messages and labels`() {
        val m = setup()
        val form = TransactionFormLogic.newForm(m.state.value, TransactionType.Buy, "a", LocalDate.of(2026, 12, 2))
        assertEquals("اكتب كمية أكبر من صفر", submit(m, form).errors.qty)
        assertEquals("اكتب السعر", submit(m, form.copy(qty = "1", price = "")).errors.price)
        assertEquals("اختر الصنف", submit(m, form.copy(productId = null)).errors.product)
        assertEquals("المورد (اختياري)", TransactionFormLogic.partyLabel(TransactionType.Buy))
        assertEquals("الزبون (اختياري)", TransactionFormLogic.partyLabel(TransactionType.Sell))
        assertEquals("833,000", Display.num(TransactionFormLogic.total(form.copy(qty = "1,000", price = "833"))))
    }

    @Test
    fun `editing keeps price and blocks shrinking below sold`() {
        val m = model(demo = true)
        val cola = m.db.products.single { it.name == "كولا" }
        val buy = m.db.transactions.single { it.productId == cola.id && it.type == TransactionType.Buy }
        val form = TransactionFormLogic.fromTransaction(buy)
        assertEquals("8000", form.price)

        val bad = submit(m, form.copy(qty = "10"), buy)
        assertNotNull(bad.errors.product) // 35 بِيعت بينما الشراء صار 10
        assertEquals(0, d(35).compareTo(m.db.transactions.single { it.id == buy.id }.qty))

        assertTrue(submit(m, form.copy(qty = "50"), buy).ok)
        assertEquals(0, d(15).compareTo(m.report.find(cola.id)!!.available))
    }
}

class DeleteAndProductTest {
    @Test
    fun `cannot delete a product with transactions but can delete an unused one`() {
        val m = model(demo = true)
        assertFalse(DeleteRules.checkProduct(m.db, m.db.products[0].id).allowed)

        val r = ProductFormLogic.validate(ProductForm(name = "صنف مؤقت"), m.db, null, m.now(), ::id)
        m.commit { ProductFormLogic.save(it, r.product!!) }
        assertTrue(DeleteRules.checkProduct(m.db, r.product!!.id).allowed)
        m.commit { DeleteRules.deleteProduct(it, r.product!!.id, m.now()) }
        assertEquals(10, m.report.rows.size)
        assertTrue(m.db.products.single { it.id == r.product!!.id }.deleted) // حذف ناعم يبقى للمزامنة
    }

    @Test
    fun `deleting a purchase that was sold is blocked but a sale can go`() {
        val m = model(demo = true)
        val cola = m.db.products.single { it.name == "كولا" }
        val buy = m.db.transactions.single { it.productId == cola.id && it.type == TransactionType.Buy }
        val sell = m.db.transactions.single { it.productId == cola.id && it.type == TransactionType.Sell }

        assertFalse(DeleteRules.checkTransaction(m.state.value, buy).allowed)
        assertTrue(DeleteRules.checkTransaction(m.state.value, sell).allowed)
        m.commit { DeleteRules.deleteTransaction(it, sell.id, m.now()) }
        assertEquals(0, d(35).compareTo(m.report.find(cola.id)!!.available))
        assertTrue(DeleteRules.checkTransaction(m.state.value, buy).allowed)
    }

    @Test
    fun `product form validates name and duplicates`() {
        val m = model(demo = true)
        fun v(f: ProductForm) = ProductFormLogic.validate(f, m.db, null, m.now(), ::id)
        assertEquals("اكتب اسم الصنف", v(ProductForm()).nameError)
        assertEquals("يوجد صنف بنفس الاسم", v(ProductForm(name = " كولا ")).nameError)
        val ok = v(ProductForm(name = "صنف جديد", buyPrice = "١٬٢٥٠"))
        assertEquals(0, d(1250).compareTo(ok.product!!.buyPrice))
    }

    @Test
    fun `editing a product may keep its own name`() {
        val m = model(demo = true)
        val p = m.db.products.first()
        assertTrue(ProductFormLogic.validate(ProductForm.from(p).copy(sellPrice = "1000"), m.db, p, m.now(), ::id).ok)
    }
}

class TransactionsPageTest {
    @Test
    fun `filters by type product and search`() {
        val s = model(demo = true).state.value
        assertEquals(18, TransactionList.build(s, TransactionFilter()).items.size)
        assertEquals(8, TransactionList.build(s, TransactionFilter(type = TypeFilter.Buy)).items.size)
        assertEquals(10, TransactionList.build(s, TransactionFilter(type = TypeFilter.Sell)).items.size)
        val ml420 = s.db.products.single { it.name == "بطل 420ml" }.id
        assertEquals(4, TransactionList.build(s, TransactionFilter(productId = ml420)).items.size)
        val r = TransactionList.build(s, TransactionFilter(query = "زبون"))
        assertEquals(10, r.items.size)
        assertTrue(r.summary.contains("10 حركة"))
    }

    @Test
    fun `sorted newest first`() {
        val dates = TransactionList.build(model(demo = true).state.value, TransactionFilter()).items.map { it.model.date.toString() }
        assertEquals(dates.sortedDescending(), dates)
    }
}

class ModelAndImportTest {
    @Test
    fun `commit saves and failure keeps memory state`() {
        val store = MemoryStore()
        val m = model(store = store)
        m.commit { it.copy(settings = it.settings.copy(shopName = "مخزن النور")) }
        assertEquals("مخزن النور", store.saved!!.settings.shopName)

        store.failing = true
        val err = m.commit { it.copy(settings = it.settings.copy(shopName = "س")) }
        assertEquals("س", m.db.settings.shopName)
        assertTrue(err!!.contains("القرص ممتلئ"))
    }

    @Test
    fun `import parses and merges and rejects invalid files`() {
        val local = model(demo = true)
        val other = model()
        other.replace(local.db.copy(deviceId = "other"))
        val first = other.db.products.first()
        val remote = other.db.copy(
            products = other.db.products.map { if (it.id == first.id) it.copy(name = "اسم معدّل", updatedAt = it.updatedAt + 5000) else it },
            transactions = other.db.transactions + Transaction(id = "new", productId = first.id, type = TransactionType.Buy, qty = d(5), price = d(10), updatedAt = 9_999_999_999_999),
        )

        val parsed = assertIs<ImportParse.Valid>(BackupImport.parse(MakhzanJson.serialize(remote)))
        val merged = BackupImport.merge(local.db, parsed.remote)
        assertEquals(1, merged.added)
        assertEquals(1, merged.updated)
        assertTrue(BackupImport.confirmText(merged).contains("1 سجل جديد"))
        local.replace(merged.database)
        assertEquals("اسم معدّل", local.db.products.single { it.id == first.id }.name)

        assertIs<ImportParse.Invalid>(BackupImport.parse("not json"))
        assertIs<ImportParse.Invalid>(BackupImport.parse("""{"hello":1}"""))
        // نفس البيانات: لا جديد
        val same = assertIs<ImportParse.Valid>(BackupImport.parse(MakhzanJson.serialize(local.db)))
        assertFalse(BackupImport.merge(local.db, same.remote).hasChanges)
    }

    @Test
    fun `system clock is strictly increasing and last change text`() {
        val c = SystemClock()
        assertTrue(c.nowMs() < c.nowMs())
        assertEquals("-", lastChangeText(Database.empty()))
        assertTrue(lastChangeText(Vectors.named("demo")).matches(Regex("""\d{4}-\d{2}-\d{2} \d{2}:\d{2}""")))
    }
}
