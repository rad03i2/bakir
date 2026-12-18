package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.cloud.Access
import com.bakir.makhzan.core.cloud.MeInfo
import com.bakir.makhzan.core.cloud.PermissionCatalog
import com.bakir.makhzan.core.cloud.PermissionGroup
import com.bakir.makhzan.core.cloud.PermissionItem
import com.bakir.makhzan.core.cloud.PermissionPreset
import com.bakir.makhzan.core.cloud.ReminderSettings
import com.bakir.makhzan.core.cloud.CloudUser
import com.bakir.makhzan.core.model.Customer
import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.OutboundMessage
import com.bakir.makhzan.core.model.Payment
import com.bakir.makhzan.core.model.PaymentKind
import com.bakir.makhzan.core.model.Product
import com.bakir.makhzan.core.model.Transaction
import com.bakir.makhzan.core.model.TransactionType
import com.bakir.makhzan.core.model.Truck
import com.bakir.makhzan.core.testing.SampleData
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val TODAY = LocalDate.of(2026, 12, 2)
private val ALL_PERMS = listOf(
    "products.view", "products.create", "products.edit", "products.delete", "sales.view", "sales.create", "sales.edit", "sales.delete",
    "purchases.view", "purchases.create", "purchases.edit", "purchases.delete", "trucks.view", "trucks.create", "trucks.edit", "trucks.delete",
    "customers.view", "customers.create", "customers.edit", "customers.delete", "payments.view", "payments.create", "payments.edit", "payments.delete",
    "reminders.send", "reminders.manage", "finance.view", "reports.view", "settings.edit", "users.manage",
)

private fun me(role: String = "manager", vararg perms: String) = MeInfo(
    userId = "u1", email = "m@x", fullName = "مدير", role = role, shopId = "s", shopName = "محل الماء",
    effectivePermissions = if (role == "manager") ALL_PERMS else perms.toList(), reminders = ReminderSettings(),
)

private fun state(db: Database, me: MeInfo = me()) = AppState.of(db, Access(me), TODAY)

private fun sample(): Database {
    val base = SampleData.addTo(Database.empty().copy(settings = com.bakir.makhzan.core.model.Settings(shopName = "محل الماء")), 1000, TODAY)
    return SampleData.addCustomersAndTrucks(base, 1000, TODAY)
}

class CustomersPresentationTest {
    @Test
    fun `list is ranked by debt and filtered`() {
        val s = state(sample())
        val rows = CustomerList.rows(s.db, s.accounts, "", CustomerSort.Balance, CustomerFilter.All)
        assertEquals(listOf("c-ahmed", "c-baghdad", "c-rafidain", "c-noor").sorted(), rows.map { it.id }.sorted())
        // الأكبر دينا أولا: الرافدين ثم أحمد ثم بغداد
        val debtors = rows.filter { it.rank > 0 }
        assertEquals(3, debtors.size)
        assertEquals(listOf(1, 2, 3), debtors.map { it.rank })
        assertEquals("#1", debtors.first().rankText)
        assertEquals("مسدَّد", rows.first { it.id == "c-noor" }.dueText)
        assertEquals(3, CustomerList.rows(s.db, s.accounts, "", CustomerSort.Name, CustomerFilter.Debt).size)
        assertEquals(listOf("c-noor"), CustomerList.rows(s.db, s.accounts, "", CustomerSort.Name, CustomerFilter.Clear).map { it.id })
        assertEquals(listOf("c-baghdad"), CustomerList.rows(s.db, s.accounts, "بغداد", CustomerSort.Name, CustomerFilter.All).map { it.id })
        assertEquals(listOf("c-rafidain"), CustomerList.rows(s.db, s.accounts, "0770", CustomerSort.Name, CustomerFilter.All).map { it.id })
    }

    @Test
    fun `stats count debts overdue and collections of this month`() {
        val s = state(sample())
        val st = CustomerList.stats(s.db, s.accounts, TODAY)
        assertEquals(4, st.total)
        assertEquals(3, st.withDebt)
        assertEquals(s.accounts.values.filter { it.balance.signum() > 0 }.fold(BigDecimal.ZERO) { a, x -> a + x.balance }.setScale(2), st.receivable.setScale(2))
        assertTrue(st.overdue >= 1)
        assertEquals(0, st.collectedThisMonth.compareTo(BigDecimal.ZERO)) // التسديدات في الشهر السابق
    }

    @Test
    fun `statement is newest first with prepared texts`() {
        val s = state(sample())
        val d = assertNotNull(CustomerDetail.build(s, "c-rafidain"))
        assertEquals("دين على الزبون", d.balanceCaption)
        assertEquals("neg", d.balanceTag)
        assertEquals(listOf("sale", "payment", "opening"), d.statement.map { it.kind })
        val sale = d.statement.first()
        assertTrue(sale.detail.startsWith("بطل 500ml ×"))
        assertTrue(sale.saleSummary.contains("مدفوع"))
        assertEquals("A-0001", sale.receiptNo)
        assertFalse(d.statement.last().canEdit)
        assertTrue(d.canWhatsApp)
    }

    @Test
    fun `reminders queue is split into queued and recent`() {
        val db = sample().copy(
            messages = listOf(
                OutboundMessage(id = "m1", status = "queued", customerId = "c-ahmed", phoneWa = "9647901234567", body = "تذكير", balanceSnapshot = BigDecimal(5000)),
                OutboundMessage(id = "m2", status = "queued", customerId = "c-rafidain", phoneWa = "9647701234567", body = "تذكير", balanceSnapshot = BigDecimal(90000)),
                OutboundMessage(id = "m3", status = "sent", customerId = "c-noor", phoneWa = "", body = "x", updatedAt = 5),
                OutboundMessage(id = "m4", kind = OutboundMessage.RECEIPT, status = "queued"),
            ),
        )
        val r = Reminders.build(db)
        assertEquals(listOf("m2", "m1"), r.queue.map { it.message.id }) // الأكبر دينا أولا
        assertEquals(listOf("m3"), r.recent.map { it.message.id })
        assertTrue(r.queue.first().canSend)
        assertFalse(r.recent.first().canSend)
        assertEquals("2 تذكير بانتظار الإرسال", r.queueText)
        val skipped = Reminders.skip(db, "m1", 99)
        assertEquals(listOf("m2"), Reminders.build(skipped).queue.map { it.message.id })
    }
}

class TrucksPresentationTest {
    @Test
    fun `truck list and details with totals`() {
        val s = state(sample())
        val rows = TruckList.rows(s.db, "", true, TODAY)
        assertEquals(listOf("t-2", "t-1", "t-0"), rows.map { it.id }) // الأحدث أولاً
        val d = assertNotNull(TruckList.detail(s, "t-1"))
        assertEquals(2, d.items.size)
        assertEquals("تريلة ${Display.ltr("12")}", d.item.title)
        assertEquals(BigDecimal("175000.00"), s.db.trucks.first { it.id == "t-1" }.let { it.freightCost + it.otherCosts }.setScale(2))
        assertTrue(d.grandText.isNotEmpty())
        assertEquals(1, TruckList.rows(s.db, "45821", true, TODAY).size) // يبحث في اللوحة
    }

    @Test
    fun `prices are hidden without the finance permission`() {
        val sup = me("supervisor", "trucks.view", "trucks.create", "products.view")
        val s = state(sample(), sup)
        val d = assertNotNull(TruckList.detail(s, "t-1"))
        assertEquals("", d.item.totalText)
        assertTrue(d.items.all { it.priceText.isEmpty() && it.totalText.isEmpty() })
    }
}

class MessagingTest {
    private fun messaging(db: Database, me: MeInfo = me()) = Messaging({ state(db, me) }) { "new-id" }

    @Test
    fun `sale receipt reflects the customer, amounts and the balance`() {
        val db = sample()
        val m = messaging(db).saleReceipt(db.transactions.first { it.id == "s-1" })
        assertEquals("وصل بيع", m.title)
        assertEquals("c-rafidain", m.customerId)
        assertTrue(m.text.contains("A-0001"))
        assertTrue(m.text.contains("مطعم الرافدين"))
        assertTrue(m.text.contains("*مخزن ئاڤا*"))
        assertNotNull(m.balance)
        assertEquals("0770 123 4567", m.phone)
    }

    @Test
    fun `payment receipt and reminder use the shop template`() {
        val db = sample()
        val ms = messaging(db)
        val p = ms.paymentReceipt(db.payments.first { it.id == "p-1" })!!
        assertEquals("وصل قبض", p.title)
        val c = db.customers.first { it.id == "c-ahmed" }
        val rem = ms.reminderFor(c)
        assertTrue(rem.text.contains("أحمد الساعدي"))
        assertTrue(rem.text.contains("مخزن ئاڤا"))
        assertTrue(rem.text.contains("د.ع"))
        assertEquals("9647901234567", com.bakir.makhzan.core.logic.Phone.normalize(rem.phone))
        assertNull(ms.paymentReceipt(Payment(id = "x", customerId = "nobody")))
    }

    @Test
    fun `sending records the message once and can update a queued one`() {
        val db = sample()
        val ms = messaging(db)
        val m = ms.reminderFor(db.customers.first { it.id == "c-ahmed" })
        val after = ms.recordSent(db, m, "نص معدّل", null, 5000)
        val sent = after.messages.single()
        assertEquals("sent", sent.status)
        assertEquals("manual", sent.mode)
        assertEquals("نص معدّل", sent.body)
        assertEquals(1, sent.attempts)
        val again = ms.recordSent(after, m, "ثانية", sent, 6000)
        assertEquals(1, again.messages.size)
        assertEquals(2, again.messages.single().attempts)
        assertTrue(ms.link(m, "x").startsWith("https://wa.me/964"))
    }

    @Test
    fun `statement text lists recent entries and the balance`() {
        val db = sample()
        val t = messaging(db).statement(db.customers.first { it.id == "c-rafidain" }, TODAY)
        assertTrue(t.text.contains("كشف حساب: مطعم الرافدين"))
        assertTrue(t.text.contains("الرصيد الحالي"))
        val card = t.card!!
        assertEquals("كشف حساب", card.title)
        assertEquals("مطعم الرافدين", card.customer)
        assertEquals(ReceiptCards.customerCode("c-rafidain"), card.code)
        assertTrue(card.entries.isNotEmpty() && card.hasHighlight)
        assertEquals("مخزن ئاڤا", card.brand) // اسم محل الخادم يظهر كما هو
        assertEquals("مخزن ئاڤا", ReceiptBrand.name("المخزن")) // والاسم الافتراضي العام يُستبدل بعلامة العميل
        assertEquals("مخزن ئاڤا", ReceiptBrand.name("  "))
    }

    @Test
    fun `recording rights depend on the permissions`() {
        val onlySales = me("supervisor", "sales.create", "customers.view")
        val ms = messaging(sample(), onlySales)
        assertTrue(ms.canRecord(OutboundMessage.RECEIPT))
        assertFalse(ms.canRecord(OutboundMessage.REMINDER))
    }
}

class CloudFormsTest {
    private var n = 0
    private fun id() = "id-${++n}"

    @Test
    fun `customer form validates name phone and opening balance`() {
        val db = sample()
        assertEquals("اكتب اسم الزبون", CustomerFormLogic.validate(CustomerForm(), db, null, 1, ::id).nameError)
        assertEquals("يوجد زبون بنفس الاسم", CustomerFormLogic.validate(CustomerForm(name = " كافتريا النور "), db, null, 1, ::id).nameError)
        assertNotNull(CustomerFormLogic.validate(CustomerForm(name = "س", phone = "abc"), db, null, 1, ::id).phoneError)
        assertNotNull(CustomerFormLogic.validate(CustomerForm(name = "س", openingBalance = "-5"), db, null, 1, ::id).openingError)
        val ok = CustomerFormLogic.validate(CustomerForm(name = "زبون جديد", phone = "0770 111 2222", openingBalance = "75,000", termDays = "20", openingDate = TODAY), db, null, 7, ::id)
        val c = assertNotNull(ok.customer)
        assertEquals(BigDecimal(75000), c.openingBalance)
        assertEquals(TODAY, c.openingDate)
        assertEquals(20, c.paymentTermDays)
        // بلا دين سابق = بلا تاريخ
        assertNull(CustomerFormLogic.validate(CustomerForm(name = "آخر"), db, null, 7, ::id).customer!!.openingDate)
        // تعديل نفس الزبون باسمه لا يعدّ تكراراً
        assertTrue(CustomerFormLogic.validate(CustomerForm.from(db.customers.first { it.id == "c-noor" }, TODAY), db, db.customers.first { it.id == "c-noor" }, 8, ::id).ok)
    }

    @Test
    fun `customers with history cannot be deleted`() {
        val db = sample()
        assertFalse(CustomerFormLogic.checkDelete(db, db.customers.first { it.id == "c-rafidain" }).allowed)
        assertFalse(CustomerFormLogic.checkDelete(db, db.customers.first { it.id == "c-baghdad" }).allowed)
        val noor = db.customers.first { it.id == "c-noor" }
        assertTrue(CustomerFormLogic.checkDelete(db, noor).allowed)
        assertTrue(CustomerFormLogic.delete(db, noor.id, 9).customers.first { it.id == noor.id }.deleted)
    }

    @Test
    fun `payment form defaults to the full debt and numbers receipts`() {
        val s = state(sample())
        val f = PaymentForm.new(s, "c-ahmed", PaymentKind.Payment, TODAY)
        assertEquals(com.bakir.makhzan.core.logic.Numbers.plain(s.accountOf("c-ahmed").balance), f.amount)
        assertEquals(BigDecimal.ZERO.signum(), PaymentFormLogic.balanceAfter(s, "c-ahmed", f, null).signum())
        assertEquals("اكتب مبلغاً أكبر من صفر", PaymentFormLogic.validate(f.copy(amount = "0"), "c-ahmed", null, 1, ::id) { "A-9" }.amountError)
        val p = PaymentFormLogic.validate(f.copy(note = " ملاحظة "), "c-ahmed", null, 5, ::id) { "A-0009" }.payment!!
        assertEquals("A-0009", p.receiptNo)
        assertEquals("ملاحظة", p.note)
        // خصم: الطريقة نقد دائماً
        val disc = PaymentFormLogic.validate(f.copy(kind = PaymentKind.Discount, method = com.bakir.makhzan.core.model.PaymentMethod.Check), "c-ahmed", null, 5, ::id) { "A-1" }.payment!!
        assertEquals(com.bakir.makhzan.core.model.PaymentMethod.Cash, disc.method)
        // زيادة تزيد الرصيد بعد العملية
        val up = PaymentFormLogic.balanceAfter(s, "c-ahmed", PaymentForm(kind = PaymentKind.Charge, amount = "1000"), null)
        assertEquals(s.accountOf("c-ahmed").balance + BigDecimal(1000), up)
    }

    @Test
    fun `truck form validates the arrival time and hides costs from non finance users`() {
        val t = TruckFormLogic.validate(TruckForm(truckNo = "5", time = "8:30", freight = "1000", other = "250"), null, true, 3, ::id)
        val truck = t.truck!!
        assertEquals("08:30", truck.arrivedTime)
        assertEquals(BigDecimal(1000), truck.freightCost)
        assertEquals("اكتب الوقت هكذا 08:30", TruckFormLogic.validate(TruckForm(time = "25:00"), null, true, 3, ::id).timeError)
        val editedBySupervisor = TruckFormLogic.validate(TruckForm.from(truck).copy(freight = "9"), truck, false, 4, ::id).truck!!
        assertEquals(BigDecimal(1000), editedBySupervisor.freightCost) // لا تتغير التكاليف بلا finance.view
    }

    @Test
    fun `a truck with items cannot be deleted`() {
        val db = sample()
        assertFalse(TruckFormLogic.checkDelete(db, db.trucks.first { it.id == "t-1" }).allowed)
        val empty = Truck(id = "t-9")
        assertTrue(TruckFormLogic.checkDelete(db.copy(trucks = db.trucks + empty), empty).allowed)
    }

    @Test
    fun `credit sale to a customer keeps the unpaid part as debt`() {
        val s = state(sample())
        val product = s.activeProducts.first { it.name == "كاسة سولاف" }
        val form = TransactionFormLogic.newForm(s, TransactionType.Sell, product.id, TODAY, customerId = "c-noor")
            .copy(qty = "5", price = "2000", paid = "4000")
        assertTrue(TransactionFormLogic.showCustomer(s, form))
        assertEquals(BigDecimal(6000), TransactionFormLogic.remaining(form))
        val r = TransactionFormLogic.validate(s, form, null, 10, ::id) { "A-0007" }
        val tx = assertNotNull(r.transaction)
        assertEquals("c-noor", tx.customerId)
        assertEquals(BigDecimal(4000), tx.paidAmount)
        assertEquals("A-0007", tx.receiptNo)
        assertEquals("كافتريا النور", tx.party)
        val after = state(TransactionFormLogic.save(s.db, tx))
        assertEquals(BigDecimal(6000).setScale(2), after.accountOf("c-noor").balance.setScale(2))
        // دفع أكبر من الإجمالي مرفوض، والدفع الكامل لا يخزّن مبلغاً
        assertNotNull(TransactionFormLogic.validate(s, form.copy(paid = "99999"), null, 10, ::id).errors.paid)
        assertNull(TransactionFormLogic.validate(s, form.copy(paid = "10000"), null, 10, ::id) { "A-8" }.transaction!!.paidAmount)
    }

    @Test
    fun `credit limit warning`() {
        val s = state(sample())
        val product = s.activeProducts.first { it.name == "كاسة سولاف" }
        val big = TransactionFormLogic.newForm(s, TransactionType.Sell, product.id, TODAY, customerId = "c-rafidain").copy(qty = "80", price = "20000", paid = "0")
        assertNotNull(TransactionFormLogic.creditWarning(s, big, null))
        assertNull(TransactionFormLogic.creditWarning(s, big.copy(qty = "1", price = "100"), null))
    }

    @Test
    fun `truck item purchases are linked and need no price for non finance users`() {
        val sup = me("supervisor", "trucks.view", "trucks.create", "products.view")
        val s = state(sample(), sup)
        val truck = s.truck("t-2")!!
        val product = s.activeProducts.first()
        val form = TransactionFormLogic.newForm(s, TransactionType.Sell, product.id, TODAY, truck = truck).copy(qty = "40")
        assertEquals(TransactionType.Buy, form.type)
        assertFalse(TransactionFormLogic.showPrice(s, form))
        val tx = TransactionFormLogic.validate(s, form, null, 3, ::id).transaction!!
        assertEquals("t-2", tx.truckId)
        assertEquals(BigDecimal.ZERO, tx.price)
        assertEquals(truck.purchaseDate, tx.date)
        assertEquals("معمل الينابيع", tx.party)
    }

    @Test
    fun `product form keeps the buy price for non finance users`() {
        val p = Product(id = "p", name = "منتج", buyPrice = BigDecimal(700), sellPrice = BigDecimal(900))
        val db = Database.empty().copy(products = listOf(p))
        val r = ProductFormLogic.validate(ProductForm.from(p).copy(buyPrice = "5"), db, p, 5, ::id, showBuyPrice = false)
        assertEquals(BigDecimal(700), r.product!!.buyPrice)
    }
}

class UsersFormTest {
    private val catalog = PermissionCatalog(
        groups = listOf(PermissionGroup("s", "المبيعات", listOf(PermissionItem("sales.view", "عرض"), PermissionItem("sales.create", "إضافة"), PermissionItem("users.manage", "المستخدمون")))),
        presets = listOf(PermissionPreset("cashier", "كاشير", listOf("sales.view", "sales.create"))),
    )

    @Test
    fun `new user form validates names, logins and passwords`() {
        assertNotNull((UserFormLogic.validate(UserForm(), null, catalog) as UserFormResult.Invalid).errors.name)
        val badLogin = UserFormLogic.validate(UserForm(fullName = "أحمد", login = "ا", password = "12345678"), null, catalog) as UserFormResult.Invalid
        assertNotNull(badLogin.errors.login)
        val badPwd = UserFormLogic.validate(UserForm(fullName = "أحمد", login = "ahmed", password = "123"), null, catalog) as UserFormResult.Invalid
        assertNotNull(badPwd.errors.password)
    }

    @Test
    fun `a preset is recognised until permissions are changed by hand`() {
        var f = UserForm(fullName = "أحمد", login = "ahmed", password = "12345678")
        f = UserFormLogic.applyPreset(f, catalog.presets.single())
        val a = UserFormLogic.validate(f, null, catalog) as UserFormResult.Create
        assertEquals("cashier", a.user.preset)
        assertEquals(listOf("sales.create", "sales.view"), a.user.permissions)
        assertEquals("supervisor", a.user.role)
        f = UserFormLogic.togglePermission(f, "sales.view", false)
        val b = UserFormLogic.validate(f, null, catalog) as UserFormResult.Create
        assertEquals("custom", b.user.preset)
        f = UserFormLogic.selectAll(f, catalog)
        assertFalse("users.manage" in f.permissions)
    }

    @Test
    fun `manager role sends no permissions and an edit becomes a patch`() {
        val m = UserFormLogic.validate(UserForm(fullName = "مدير ثان", login = "boss2", password = "12345678", isManager = true), null, catalog) as UserFormResult.Create
        assertEquals("manager", m.user.role)
        assertTrue(m.user.permissions.isEmpty())
        val u = CloudUser(id = "u9", email = "ali@users.makhzan.invalid", fullName = "علي", role = "supervisor", permissions = listOf("sales.view"), preset = "custom")
        val form = UserForm.from(u).copy(active = false)
        assertEquals("ali", form.login)
        val patch = UserFormLogic.validate(form, u, catalog) as UserFormResult.Update
        assertEquals("u9", patch.userId)
        assertEquals(false, patch.patch.active)
        assertNull(UserFormLogic.passwordError("12345678"))
        assertNotNull(UserFormLogic.passwordError("123"))
    }

    @Test
    fun `user rows show login names, roles and a sorted order`() {
        val users = listOf(
            CloudUser(id = "2", email = "z@users.makhzan.invalid", fullName = "ز", role = "supervisor", preset = "cashier"),
            CloudUser(id = "1", email = "boss@x.com", fullName = "المدير", role = "manager"),
        )
        val items = UserItem.sorted(users, selfId = "1")
        assertEquals(listOf("1", "2"), items.map { it.model.id })
        assertEquals("z", items[1].login)
        assertEquals("كاشير", items[1].presetText)
        assertEquals("كل الصلاحيات", items[0].presetText)
        assertFalse(items[0].canToggle)
        assertEquals("لم يدخل بعد", items[1].lastSeen)
    }
}


class ChangeNotifierTest {
    private fun n(table: String, id: String, isNew: Boolean = true, deleted: Boolean = false) = com.bakir.makhzan.core.logic.RecordChange(table, id, isNew, deleted)

    @Test
    fun `a new credit sale names the product, quantity, customer and the author`() {
        val s = state(sample())
        val notice = ChangeNotifier.describe(s, listOf(n("transactions", "s-1")), "علي").single()
        assertEquals("علي: بيع جديد", notice.title) // من فعلها يظهر في العنوان
        assertTrue(notice.body.contains("بطل 500ml × 30"))
        assertTrue(notice.body.contains("مطعم الرافدين"))
        assertTrue(notice.oneLine.startsWith("علي: بيع جديد: "))
    }

    @Test
    fun `truck items, payments, customers, trucks and products have their own wording`() {
        val s = state(sample())
        val d = ChangeNotifier.describe(s, listOf(n("transactions", "ti-1")), null).single()
        assertEquals("منتج تريلة جديد", d.title)
        assertTrue(d.body.contains("تريلة 12"))
        val pay = ChangeNotifier.describe(s, listOf(n("payments", "p-1")), null).single()
        assertEquals("تسديد جديد", pay.title)
        assertTrue(pay.body.contains("مطعم الرافدين") && pay.body.contains("200,000"))
        assertEquals("زبون جديد", ChangeNotifier.describe(s, listOf(n("customers", "c-noor")), null).single().title)
        assertEquals("تريلة جديدة", ChangeNotifier.describe(s, listOf(n("trucks", "t-2")), null).single().title)
        val prod = s.db.products.first()
        assertEquals("منتج جديد", ChangeNotifier.describe(s, listOf(n("products", prod.id)), null).single().title)
        assertEquals("تعديل منتج", ChangeNotifier.describe(s, listOf(n("products", prod.id, isNew = false)), null).single().title)
        assertEquals("حذف زبون", ChangeNotifier.describe(s, listOf(n("customers", "c-noor", isNew = false, deleted = true)), null).single().title)
    }

    @Test
    fun `each notice carries the page that a tap opens`() {
        val s = state(sample())
        val sale = s.db.transactions.first { it.id == "s-1" }
        assertEquals(NoticeTarget.customer(sale.customerId!!), ChangeNotifier.describe(s, listOf(n("transactions", "s-1")), null).single().destination)
        val item = s.db.transactions.first { it.id == "ti-1" }
        assertEquals(NoticeTarget.truck(item.truckId!!), ChangeNotifier.describe(s, listOf(n("transactions", "ti-1")), null).single().destination)
        val pay = s.db.payments.first { it.id == "p-1" }
        assertEquals(NoticeTarget.customer(pay.customerId), ChangeNotifier.describe(s, listOf(n("payments", "p-1")), null).single().destination)
        assertEquals(NoticeTarget.customer("c-noor"), ChangeNotifier.describe(s, listOf(n("customers", "c-noor")), null).single().destination)
        assertEquals(NoticeTarget(NoticeTarget.CUSTOMERS), ChangeNotifier.describe(s, listOf(n("customers", "c-noor", isNew = false, deleted = true)), null).single().destination)
        assertEquals(NoticeTarget.truck("t-2"), ChangeNotifier.describe(s, listOf(n("trucks", "t-2")), null).single().destination)
        assertEquals(NoticeTarget(NoticeTarget.INVENTORY), ChangeNotifier.describe(s, listOf(n("products", s.db.products.first().id)), null).single().destination)
        // الإشعار المجمَّع بلا وجهة معيّنة: يفتح الرئيسية
        val many = ChangeNotifier.describe(s, listOf(n("customers", "c-noor"), n("customers", "c-ahmed"), n("trucks", "t-1"), n("trucks", "t-2")), null).single()
        assertNull(many.destination)
    }

    @Test
    fun `notice target keys round trip and reject garbage`() {
        for (t in listOf(NoticeTarget.customer("c1"), NoticeTarget.truck("t1"), NoticeTarget(NoticeTarget.TRANSACTIONS), NoticeTarget(NoticeTarget.INVENTORY), NoticeTarget(NoticeTarget.CUSTOMERS), NoticeTarget(NoticeTarget.TRUCKS))) {
            assertEquals(t, NoticeTarget.parse(t.key))
        }
        assertEquals("customer:c1", NoticeTarget.customer("c1").key)
        assertNull(NoticeTarget.parse(null))
        assertNull(NoticeTarget.parse(""))
        assertNull(NoticeTarget.parse("customer"), "زبون بلا معرّف")
        assertNull(NoticeTarget.parse("transactions:x"), "صفحة عامة بمعرّف")
        assertNull(NoticeTarget.parse("rm -rf"))
    }

    @Test
    fun `many changes collapse into one notice`() {
        val s = state(sample())
        val list = listOf(n("customers", "c-noor"), n("customers", "c-ahmed"), n("trucks", "t-1"), n("trucks", "t-2"))
        val notice = ChangeNotifier.describe(s, list, "حسن").single()
        assertEquals("4 تغييرات جديدة", notice.title)
        assertEquals("من حسن", notice.body)
    }

    @Test
    fun `tables the user cannot see produce no notice and unknown records are ignored`() {
        val sup = me("supervisor", "products.view", "sales.view")
        val s = state(sample(), sup)
        assertTrue(ChangeNotifier.describe(s, listOf(n("payments", "p-1"), n("customers", "c-noor"), n("trucks", "t-1")), "علي").isEmpty())
        assertEquals(1, ChangeNotifier.describe(s, listOf(n("transactions", "s-1")), null).size)
        assertTrue(ChangeNotifier.describe(state(sample()), listOf(n("customers", "nope")), null).isEmpty())
    }
}
