package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.cloud.Access
import com.bakir.makhzan.core.cloud.MeInfo
import com.bakir.makhzan.core.cloud.ReminderSettings
import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.Product
import com.bakir.makhzan.core.model.Settings
import com.bakir.makhzan.core.model.Transaction
import com.bakir.makhzan.core.model.TransactionType
import com.bakir.makhzan.core.model.Truck
import com.bakir.makhzan.core.model.TruckExtra
import com.bakir.makhzan.core.storage.MakhzanJson
import com.bakir.makhzan.core.cloud.CloudJson
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** حساب كل تريلة بوحدها: تواريخها (دخول وشراء وانتهاء الكمية والانتهاء) وإيجارها ومصروفاتها وربحها. مطابق لـ TrailerTests في C#. */
class TrailerPresentationTest {
    private val today = LocalDate.of(2026, 12, 2)
    private fun l(date: String) = Display.ltr(date)
    private fun d(s: String) = LocalDate.parse(s)

    private fun me(role: String, vararg perms: String) = MeInfo(
        userId = "u1", email = "m@x", fullName = "x", role = role, shopId = "s", shopName = "محل", effectivePermissions = perms.toList(), reminders = ReminderSettings(),
    )

    private val manager = me("manager", "trucks.view", "trucks.create", "trucks.edit", "finance.view", "products.view")

    /**
     * ماء (10 في الباليتة). التريلة A دخلت 11-28 واشتُريت 11-26: 100 × 10 بإيجار 100 ومصروفات 50؛ بيع منها 60 × 15 يوم 11-30 و40 × 14 يوم 12-01 فنفدت.
     * التريلة B دخلت 12-01: 50 × 12 ولم يُبع منها شيء. اليوم 12-02.
     */
    private fun db(): Database {
        fun buy(id: String, truck: String, qty: Int, price: Int, date: String) =
            Transaction(id = id, type = TransactionType.Buy, productId = "p1", qty = BigDecimal(qty), price = BigDecimal(price), date = d(date), truckId = truck, updatedAt = 1)
        fun sell(id: String, qty: Int, price: Int, date: String) =
            Transaction(id = id, type = TransactionType.Sell, productId = "p1", qty = BigDecimal(qty), price = BigDecimal(price), date = d(date), updatedAt = 1)
        return Database.empty().copy(
            settings = Settings(shopName = "محل"),
            products = listOf(Product(id = "p1", name = "ماء", unit = "كرتون", perPallet = BigDecimal(10), updatedAt = 1)),
            trucks = listOf(
                Truck(id = "A", truckNo = "A1", supplier = "مورد", arrivedOn = d("2026-11-28"), freightCost = BigDecimal(100), otherCosts = BigDecimal(50), extra = TruckExtra(purchasedOn = d("2026-11-26")), updatedAt = 1),
                Truck(id = "B", truckNo = "B2", arrivedOn = d("2026-12-01"), updatedAt = 1),
            ),
            transactions = listOf(buy("ba", "A", 100, 10, "2026-11-26"), buy("bb", "B", 50, 12, "2026-12-01"), sell("s1", 60, 15, "2026-11-30"), sell("s2", 40, 14, "2026-12-01")),
        )
    }

    private fun state(db: Database = db(), me: MeInfo = manager) = AppState.of(db, Access(me), today)

    @Test
    fun activityLinksRespectCurrentPermissionsAndDeletes() {
        val row = com.bakir.makhzan.core.cloud.ActivityEntry("9","باكر","2026-12-23","transactions","insert","بيع","s1")
        assertNull(row.destination(state()))
        val all = state(me = me("manager","sales.view","products.view","trucks.view"))
        assertEquals("sale:s1",row.destination(all)?.key)
        assertNull(row.copy(op="delete").destination(all))
        assertEquals("truck:A",row.copy(rowId="ba").destination(all)?.key)
        assertNull(row.copy(rowId="missing").destination(all))
    }

    @Test
    fun activityHistoryHasNoGapAfterLongAbsence() = kotlinx.coroutines.runBlocking {
        val file = java.io.File.createTempFile("activity-page", ".json")
        try {
            var latest = 1L
            val feed = ActivityFeed(file,{"owner"}) { before ->
                val top = before?.minus(1) ?: latest
                (top downTo maxOf(1L,top-99)).map {
                    com.bakir.makhzan.core.cloud.ActivityEntry(it.toString(),"باكر","2026-12-23","transactions","insert","بيع","s1")
                }
            }
            feed.refresh()
            latest = 220L
            feed.refresh()
            feed.refresh(older = true)
            assertEquals("21",feed.page.value.rows.last().id)
            assertEquals(200,feed.page.value.rows.size)
        } finally { file.delete() }
    }

    @Test
    fun activityCacheSurvivesNetworkLossAndIsScopedToTheAccount() = kotlinx.coroutines.runBlocking {
        val file = java.io.File.createTempFile("activity-test", ".json")
        val row = com.bakir.makhzan.core.cloud.ActivityEntry("10","باكر","2026-12-23","transactions","insert","بيع","s1")
        try {
            var owner = activityScope(manager)
            val feed = ActivityFeed(file,{owner}) { listOf(row.copy(id="9"),row,row) }
            feed.refresh()
            assertEquals(listOf("10","9"),feed.page.value.rows.map { it.id })
            val offline = ActivityFeed(file,{owner}) { throw java.io.IOException() }
            offline.refresh()
            assertEquals(row,offline.page.value.rows.first())
            owner = activityScope(manager.copy(effectivePermissions=emptyList()))
            offline.refresh()
            assertTrue(offline.page.value.rows.isEmpty())
        } finally { file.delete() }
    }

    @Test
    fun `expenses validate as a batch and retain old costs across editing and sync`() {
        val db = db()
        val truck = db.trucks.first()
        val access = Access(manager)
        val drafts = listOf(ExpenseDraft("legacy", "مصروفات سابقة", "50"), ExpenseDraft(null, "صيانة", "٦٠"), ExpenseDraft(null, "تفويل سيارة", "20"))
        assertNull(TruckExpenses.apply(db, Access.NONE, truck, drafts, 2).database)
        for (bad in listOf("", "0", "-9", "12x", "3.222", "1,2"))
            assertNull(TruckExpenses.apply(db, access, truck, drafts.dropLast(1) + drafts.last().copy(amount = bad), 2).database)
        assertNull(TruckExpenses.apply(db, access, truck, drafts + ExpenseDraft(null, " ", "1"), 2).database)
        assertEquals(BigDecimal("25000.25"), TruckExpenses.parseAmount("٢٥٬٠٠٠٫٢٥"))
        val next = assertNotNull(TruckExpenses.apply(db, access, truck, drafts, 2).database)
        val saved = next.trucks.first()
        assertEquals(BigDecimal(130), saved.otherCosts)
        assertEquals(truck.purchaseDate, saved.purchaseDate)
        assertEquals(db.trucks[1], next.trucks[1])
        assertEquals(db.transactions, next.transactions)
        val report = TruckList.detail(state(next), "A")!!
        assertEquals("1,230", report.grandText)
        assertEquals("230", report.item.profitText)
        assertNull(TruckExpenses.apply(next, access, truck, drafts, 3).database)
        val wire = CloudJson.format.encodeToString(saved)
        assertEquals(saved, CloudJson.format.decodeFromString<Truck>(wire))
        val rows = TruckExpenses.visible(saved).map { ExpenseDraft(it.id, it.description, it.amount.toPlainString()) }
        val edited = assertNotNull(TruckExpenses.apply(next, access, saved, listOf(rows[0], rows[1].copy(amount = "30"), rows[2].copy(removed = true)), 3).database)
        val form = TruckForm.from(saved).copy(supplier = "مورد جديد")
        val update = TruckFormLogic.validate(form, saved, true, 4) { "unused" }.truck!!
        val resultDb = TruckFormLogic.save(edited, update)
        val restored = MakhzanJson.deserialize(MakhzanJson.serialize(resultDb)).trucks.first()
        assertEquals(BigDecimal(80), restored.otherCosts)
        assertEquals(2, TruckExpenses.visible(restored).size)
        assertTrue(restored.extra.expenses.any { it.deleted })
    }

    @Test
    fun `explicit sale is taken from selected trailer`() {
        val db=db().let { it.copy(transactions=it.transactions.filter{t->t.type==TransactionType.Buy}) }
        val sale=Transaction(id="explicit",type=TransactionType.Sell,productId="p1",truckId="B",qty=BigDecimal(20),price=BigDecimal(18),date=today,updatedAt=1)
        val ledger=com.bakir.makhzan.core.logic.Ledger
        assertTrue(ledger.trailerReservationValid(db,sale))
        val next=db.copy(transactions=db.transactions+sale)
        val reports=com.bakir.makhzan.core.logic.TrailerReports.compute(next,today)
        assertEquals(0,BigDecimal(100).compareTo(reports.first{it.truckId=="A"}.lines.single().availableQty))
        assertEquals(0,BigDecimal(30).compareTo(reports.first{it.truckId=="B"}.lines.single().availableQty))
        assertEquals(0,BigDecimal(120).compareTo(reports.first{it.truckId=="B"}.lines.single().profit))
        assertEquals(0,BigDecimal(120).compareTo(PeriodReports.compute(next,today,today).grossProfit))
        assertFalse(ledger.trailerReservationValid(next,sale.copy(id="more",qty=BigDecimal(31))))
        assertFalse(ledger.trailerReservationValid(next,next.transactions.first{it.id=="bb"}.copy(deleted=true)))
    }

    @Test
    fun `list shows each trailer with status dates and its own profit`() {
        val s = state()
        val rows = TruckList.rows(s.db, "", true, today)
        assertEquals(listOf("B2", "A1"), rows.map { it.model.truckNo })
        val (b, a) = rows

        // A: منتهية (نفدت كميتها يوم 12-01) وربحها وحدها
        assertEquals("منتهية", a.statusText)
        assertEquals("none", a.statusKind)
        assertEquals("من ${l("2026-11-28")} إلى ${l("2026-12-01")} · 3 أيام", a.periodText)
        assertEquals(l("2026-11-26"), a.purchaseText)
        assertEquals(l("2026-12-01"), a.quantityEndText)
        assertEquals(l("2026-12-01"), a.endText)
        assertEquals(l("2026-11-30"), a.firstSaleText)
        assertEquals("1,000", a.purchasesText)
        assertEquals("1,460", a.salesText)
        assertEquals("100", a.rentText)
        assertEquals("50", a.expensesText)
        assertEquals("1,150", a.costText)
        assertEquals("310", a.netText)
        assertEquals("310", a.profitText)
        assertEquals("pos", a.profitTag)

        // B: جارية منذ يوم، لم يُبع منها شيء
        assertEquals("جارية", b.statusText)
        assertEquals("buy", b.statusKind)
        assertEquals("من ${l("2026-12-01")} · جارية منذ يوم واحد", b.periodText)
        assertEquals("لم تنتهِ", b.quantityEndText)
        assertEquals("لم يبدأ البيع", b.firstSaleText)
        assertEquals("جارية", b.endText)
        assertEquals("-600", b.netText)
        assertEquals("0", b.profitText)

        val st = TruckList.stats(rows, true)
        assertEquals("2", st.countText)
        assertEquals("1", st.openCountText)
        assertEquals("310", st.totalProfitText)
    }

    @Test
    fun `detail lists the trailer products with price tiers pallets and profit`() {
        val s = state()
        val dA = assertNotNull(TruckList.detail(s, "A"))
        assertEquals("منتهية", dA.item.statusText)
        val line = dA.lines.single()
        assertEquals("ماء", line.productName)
        assertEquals("100", line.purchasedText)
        assertEquals("10", line.avgBuyText)
        assertEquals("100", line.soldText)
        assertEquals(listOf("60 × 15", "40 × 14"), line.tierTexts)
        assertEquals("1,460", line.salesTotalText)
        assertEquals("0", line.availableText)
        assertTrue(line.isSoldOut)
        assertEquals("0.00", line.palletsText)
        assertEquals("460", line.profitText) // ربح المنتج قبل الإيجار والمصروفات
        assertEquals("1,150", dA.grandText) // الإجمالي الكلي كما كان: منتجات + إيجار + مصروفات

        val bl = assertNotNull(TruckList.detail(s, "B")).lines.single()
        assertEquals("50", bl.availableText)
        assertEquals("5.00", bl.palletsText)
        assertTrue(bl.tierTexts.isEmpty())
        assertEquals("-600", bl.netText)
    }

    @Test
    fun `without finance view the trailer shows quantities and dates only`() {
        val sup = me("supervisor", "products.view", "purchases.view", "sales.view", "trucks.view")
        val s = state(me = sup)
        val rows = TruckList.rows(s.db, "", false, today)
        assertEquals("", TruckList.stats(rows, false).totalProfitText)
        val a = rows.single { it.model.id == "A" }
        assertEquals("منتهية", a.statusText)
        assertEquals(l("2026-11-26"), a.purchaseText)
        listOf(a.purchasesText, a.salesText, a.rentText, a.expensesText, a.costText, a.netText, a.profitText, a.profitTag, a.availableCostText).forEach { assertEquals("", it) }

        val dd = assertNotNull(TruckList.detail(s, "A"))
        val line = dd.lines[0]
        assertEquals("100", line.soldText)
        assertEquals("0", line.availableText)
        listOf(line.avgBuyText, line.purchaseTotalText, line.salesTotalText, line.profitText, line.netText, line.tiersText).forEach { assertEquals("", it) }
        assertTrue(line.tierTexts.isEmpty())
        assertFalse(dd.canClose) // الإنهاء يحتاج trucks.edit
    }

    @Test
    fun `an auto ended trailer cannot be closed again but an open one can`() {
        val s = state()
        val a = TruckList.detail(s, "A")!! // نفدت كميتها تلقائياً
        assertFalse(a.canClose)
        assertFalse(a.canReopen) // لا إغلاق يدوي لتُعاد فتحه
        assertTrue(TruckList.detail(s, "B")!!.canClose)
    }

    @Test
    fun `form keeps the purchase date following the entry and moves the items`() {
        val db = db()
        val b = db.trucks.first { it.id == "B" }

        // يتبع تاريخ الشراء تاريخ الدخول ما لم يُغيَّر: تأخّر الدخول إلى 12-03 فتأخّر الشراء معه وتبعته المنتجات
        var form = TruckForm.from(b)
        assertEquals(d("2026-12-01"), form.purchaseDate)
        form = form.withEntry(d("2026-12-03"))
        assertEquals(d("2026-12-03"), form.purchaseDate)
        val r = TruckFormLogic.validate(form, b, true, 5, { "x" })
        val saved = TruckFormLogic.save(db, r.truck!!)
        val b2 = saved.trucks.first { it.id == "B" }
        assertEquals(d("2026-12-03"), b2.arrivedOn)
        assertNull(b2.extra.purchasedOn) // مساوٍ للدخول فلا يُخزَّن
        assertEquals(d("2026-12-03"), saved.transactions.first { it.id == "bb" }.date)

        // تاريخ شراء مستقل يسبق الدخول، وتاريخ انتهاء يدوي يغلب انتهاء الكمية
        val a = saved.trucks.first { it.id == "A" }
        val fa = TruckForm.from(a)
        assertEquals(d("2026-11-26"), fa.purchaseDate)
        val ra = TruckFormLogic.validate(fa.copy(purchaseDate = d("2026-11-25"), closedDate = d("2026-12-05")), a, true, 6, { "x" })
        val s2 = state(TruckFormLogic.save(saved, ra.truck!!))
        val a2 = s2.db.trucks.first { it.id == "A" }
        assertEquals(d("2026-11-25"), a2.extra.purchasedOn)
        assertEquals(d("2026-12-05"), a2.extra.closedOn)
        assertEquals(d("2026-11-25"), s2.db.transactions.first { it.id == "ba" }.date)
        assertEquals(d("2026-12-03"), s2.db.transactions.first { it.id == "bb" }.date) // منتجات غيرها لا تتأثر
        val item = TruckList.one(s2.db, "A", true, today)!!
        assertEquals(l("2026-12-05") + " (يدوي)", item.endText)
        assertEquals(l("2026-12-01"), item.quantityEndText) // تاريخ نفاد الكمية يبقى محسوباً
        val det = TruckList.detail(s2, "A")!!
        assertTrue(det.canReopen)
        assertFalse(det.canClose)
    }

    @Test
    fun `form rejects an end date before the entry date`() {
        val a = db().trucks.first { it.id == "A" }
        val r = TruckFormLogic.validate(TruckForm.from(a).copy(closedDate = d("2026-11-20")), a, true, 5, { "x" })
        assertEquals("تاريخ الانتهاء قبل تاريخ الدخول", r.closedError)
        assertNull(r.truck)
    }

    @Test
    fun `close and reopen set and clear the manual end date`() {
        val db = db()
        val d0 = TruckList.detail(state(db), "B")!!
        assertTrue(d0.canClose)
        assertFalse(d0.canReopen)

        val closed = TruckFormLogic.setClosed(db, "B", true, today, 9)
        assertEquals(d("2026-12-02"), closed.trucks.first { it.id == "B" }.extra.closedOn) // اليوم
        val item = TruckList.one(closed, "B", true, today)!!
        assertEquals("منتهية", item.statusText)
        assertEquals(l("2026-12-02") + " (يدوي)", item.endText)
        val d1 = TruckList.detail(state(closed), "B")!!
        assertFalse(d1.canClose)
        assertTrue(d1.canReopen)

        val reopened = TruckFormLogic.setClosed(closed, "B", false, today, 10)
        assertNull(reopened.trucks.first { it.id == "B" }.extra.closedOn)
        assertEquals("جارية", TruckList.one(reopened, "B", true, today)!!.statusText)
    }

    @Test
    fun `new trailer items take the trailers purchase date`() {
        val s = state()
        val truck = s.truck("A")!! // تاريخ شرائها 11-26 وتاريخ دخولها 11-28
        val form = TransactionFormLogic.newForm(s, TransactionType.Buy, "p1", today, truck = truck).copy(qty = "10", price = "11")
        assertEquals(d("2026-11-26"), form.date)
        val tx = TransactionFormLogic.validate(s, form, null, 3, { "n" }).transaction!!
        assertEquals(d("2026-11-26"), tx.date)
    }

    @Test
    fun `trailer extra survives cloud json and the local file`() {
        val truck = Truck(id = "x", truckNo = "9", arrivedOn = d("2026-12-01"), extra = TruckExtra(purchasedOn = d("2026-11-29"), closedOn = d("2026-12-04")), updatedAt = 5)

        // الخادم: snake_case داخل عمود extra
        val wire = CloudJson.format.encodeToString(truck)
        assertTrue(wire.contains("\"extra\":{\"purchased_on\":\"2026-11-29\",\"closed_on\":\"2026-12-04\"}"), wire)
        assertFalse(wire.contains("purchase_date"))
        assertEquals(truck.extra, CloudJson.format.decodeFromString<Truck>(wire).extra)

        // خادم قديم أو سجل بلا extra أو extra فارغ أو null: قيم فارغة لا استثناء
        for (raw in listOf("{\"id\":\"y\"}", "{\"id\":\"y\",\"extra\":{}}", "{\"id\":\"y\",\"extra\":null}")) {
            val parsed = CloudJson.format.decodeFromString<Truck>(raw)
            assertNull(parsed.extra.purchasedOn)
            assertNull(parsed.extra.closedOn)
        }

        // الملف المحلي: camelCase
        val json = MakhzanJson.serialize(Database.empty().copy(trucks = listOf(truck)))
        assertTrue(json.contains("\"extra\":{\"purchasedOn\":\"2026-11-29\",\"closedOn\":\"2026-12-04\"}"), json)
        assertEquals(truck.extra, MakhzanJson.deserialize(json).trucks[0].extra)
    }
}
