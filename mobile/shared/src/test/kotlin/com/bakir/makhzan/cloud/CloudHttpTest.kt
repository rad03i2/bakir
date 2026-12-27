package com.bakir.makhzan.cloud

import com.bakir.makhzan.core.cloud.CloudConfig
import com.bakir.makhzan.core.cloud.CloudErrorKind
import com.bakir.makhzan.core.cloud.CloudException
import com.bakir.makhzan.core.cloud.HttpResult
import com.bakir.makhzan.core.cloud.HttpTransport
import com.bakir.makhzan.core.cloud.MemorySessionStore
import com.bakir.makhzan.core.cloud.NewUser
import com.bakir.makhzan.core.cloud.ReceiptSettings
import com.bakir.makhzan.core.cloud.ReminderSettings
import com.bakir.makhzan.core.cloud.ShopPatch
import com.bakir.makhzan.core.cloud.SupabaseCloud
import com.bakir.makhzan.core.cloud.UserPatch
import com.bakir.makhzan.core.model.Customer
import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.PaymentKind
import com.bakir.makhzan.core.model.PaymentMethod
import com.bakir.makhzan.core.model.Transaction
import com.bakir.makhzan.core.model.TransactionType
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StubTransport : HttpTransport {
    data class Call(val method: String, val path: String, val bearer: String?, val apiKey: String?, val body: String, val baghdadDate: String?)

    val calls = ArrayList<Call>()
    val script = ArrayDeque<(Call) -> HttpResult>()
    var failWith: IOException? = null

    override suspend fun execute(method: String, url: String, headers: Map<String, String>, body: String?): HttpResult {
        val call = Call(method, url.removePrefix("https://x.supabase.co"), headers["Authorization"]?.removePrefix("Bearer "), headers["apikey"], body ?: "", headers["X-Makhzan-Date"])
        calls += call
        failWith?.let { throw it }
        return script.removeFirstOrNull()?.invoke(call) ?: HttpResult(404, "{}")
    }

    fun reply(status: Int, json: String) = script.addLast { HttpResult(status, json) }
}

class CloudHttpTest {
    private val tokenJson = """{"access_token":"AT1","refresh_token":"RT1","expires_in":3600,"user":{"id":"u1","email":"smoke@users.makhzan.invalid"}}"""
    private val meJson = """
        {"server_time":"2026-12-03T10:00:00.000001+00:00","server_ms":1700000000000,
         "user":{"id":"u1","email":"m@x","full_name":"باكر","phone":"","role":"manager","preset":"all","active":true,"is_owner":true,"permissions":[],"effective_permissions":["products.view","sales.view","finance.view"]},
         "shop":{"id":"s1","name":"مخزن الماء","phone":"","address":"","currency_code":"IQD","currency_symbol":"د.ع","timezone":"Asia/Baghdad",
           "settings":{"reminders":{"enabled":true,"auto_send":false,"min_balance":1,"min_days":7,"repeat_every_days":7,"hour_local":9,"template":"مرحبا {name}"},"receipt":{"footer":"شكراً","show_balance":true}}},
         "config":{"schema_version":1,"min_client_version":"0.4.0"}}
    """.trimIndent()

    private class Rig {
        val stub = StubTransport()
        val store = MemorySessionStore()
        var now = 1_000_000L
        val cloud = SupabaseCloud(stub, CloudConfig("https://x.supabase.co", "PUBKEY"), store) { now }
    }

    private fun obj(s: String) = Json.parseToJsonElement(s).jsonObject

    @Test
    fun `permission catalog uses the trailer wording`() = runTest {
        val r = Rig()
        r.stub.reply(200, tokenJson)
        r.cloud.login("Smoke", "pw")
        r.stub.reply(200, """{"groups":[{"key":"trucks","label":"الشاحنات","permissions":[{"key":"trucks.view","label":"عرض"}]}],"presets":[{"key":"warehouse","label":"أمين مخزن (منتجات وشراء وشاحنات)","permissions":["trucks.view"]}]}""")
        val c = r.cloud.catalog()
        assertEquals("التريلات", c.groups[0].label)
        assertEquals("أمين مخزن (منتجات وشراء وتريلات)", c.presets[0].label)
        assertEquals("عرض", c.groups[0].permissions[0].label)
    }

    @Test
    fun `login with username maps to internal email and saves the session`() = runTest {
        val r = Rig()
        r.stub.reply(200, tokenJson)
        val s = r.cloud.login("Smoke", "pw")
        val call = r.stub.calls.single()
        assertEquals("/auth/v1/token?grant_type=password", call.path)
        assertEquals("PUBKEY", call.apiKey)
        assertNull(call.bearer)
        assertEquals("smoke@users.makhzan.invalid", obj(call.body).getValue("email").jsonPrimitive.content)
        assertEquals("AT1", s.accessToken)
        assertEquals(1_000_000 + 3_600_000L, s.expiresAtMs)
        assertEquals("RT1", r.store.load()!!.refreshToken)
        assertTrue(r.cloud.hasSession)
        r.cloud.logout()
        assertFalse(r.cloud.hasSession)
        assertNull(r.store.load())
    }

    @Test
    fun `the same account can be signed in on several devices at once`() = runTest {
        // كل جهاز له جلسته ورمز تحديثه؛ إنهاء جلسة جهاز محلي فقط ولا يرسل شيئاً للخادم فلا يمسّ الأجهزة الأخرى
        val a = Rig()
        val b = Rig()
        a.stub.reply(200, tokenJson)
        b.stub.reply(200, tokenJson)
        a.cloud.login("bakir20r@gmail.com", "x")
        b.cloud.login("bakir20r@gmail.com", "x")
        assertTrue(a.cloud.hasSession && b.cloud.hasSession)
        val before = a.stub.calls.size
        a.cloud.logout()
        assertEquals(before, a.stub.calls.size, "الخروج لا يستدعي /auth/v1/logout (نطاقه عام ويُنهي كل الأجهزة)")
        assertFalse(a.cloud.hasSession)
        assertTrue(b.cloud.hasSession)
    }

    @Test
    fun `login with email keeps it and errors map`() = runTest {
        val r = Rig()
        r.stub.reply(400, """{"code":400,"error_code":"invalid_credentials","msg":"Invalid login credentials"}""")
        assertEquals(CloudErrorKind.BadCredentials, assertFailsWith<CloudException> { r.cloud.login("Bakir20@Gmail.com", "bad") }.kind)
        assertEquals("bakir20@gmail.com", obj(r.stub.calls[0].body).getValue("email").jsonPrimitive.content)
        r.stub.reply(400, """{"code":400,"error_code":"user_banned","msg":"User is banned"}""")
        assertEquals(CloudErrorKind.AccountDisabled, assertFailsWith<CloudException> { r.cloud.login("a@b.c", "x") }.kind)
    }

    @Test
    fun `me is parsed and sent with both headers`() = runTest {
        val r = Rig()
        r.stub.reply(200, tokenJson)
        r.cloud.login("a@b.c", "x")
        r.stub.reply(200, meJson)
        val me = r.cloud.me()
        val call = r.stub.calls[1]
        assertEquals("/rest/v1/rpc/api_me", call.path)
        assertEquals("AT1", call.bearer)
        assertEquals("PUBKEY", call.apiKey)
        assertEquals("{}", call.body)
        assertTrue(me.isManager)
        assertEquals(true, me.isOwner)
        assertEquals("مخزن الماء", me.shopName)
        assertTrue(me.can("finance.view"))
        assertFalse(me.can("customers.view"))
        assertEquals(1700000000000, me.serverMs)
        assertTrue(me.reminders.enabled)
        assertEquals("مرحبا {name}", me.reminders.template)
        assertEquals("0.4.0", me.minClientVersion)
    }

    @Test
    fun `expiring token is refreshed first and a gateway 401 retries once`() = runTest {
        val r = Rig()
        r.stub.reply(200, tokenJson)
        r.cloud.login("a@b.c", "x")
        r.now += 3_550_000
        r.stub.reply(200, """{"access_token":"AT2","refresh_token":"RT2","expires_in":3600,"user":{"id":"u1","email":"a@b.c"}}""")
        r.stub.reply(200, meJson)
        r.cloud.me()
        assertEquals("/auth/v1/token?grant_type=refresh_token", r.stub.calls[1].path)
        assertTrue("RT1" in r.stub.calls[1].body)
        assertEquals("AT2", r.stub.calls[2].bearer)
        assertEquals("RT2", r.store.load()!!.refreshToken)

        r.stub.reply(401, """{"message":"JWT expired"}""")
        r.stub.reply(200, """{"access_token":"AT3","refresh_token":"RT3","expires_in":3600,"user":{"id":"u1","email":"a@b.c"}}""")
        r.stub.reply(200, meJson)
        r.cloud.me()
        assertEquals("AT3", r.stub.calls.last().bearer)

        r.stub.reply(403, """{"code":"42501","message":"account_disabled"}""")
        val n = r.stub.calls.size
        assertEquals(CloudErrorKind.AccountDisabled, assertFailsWith<CloudException> { r.cloud.me() }.kind)
        assertEquals(n + 1, r.stub.calls.size)
    }

    @Test
    fun `failed refresh clears the session and reports unauthorized`() = runTest {
        val r = Rig()
        r.stub.reply(200, tokenJson)
        r.cloud.login("a@b.c", "x")
        r.now += 3_600_000
        r.stub.reply(400, """{"error_code":"refresh_token_not_found","msg":"x"}""")
        assertEquals(CloudErrorKind.Unauthorized, assertFailsWith<CloudException> { r.cloud.me() }.kind)
        assertFalse(r.cloud.hasSession)
        assertNull(r.store.load())
    }

    @Test
    fun `rpc errors map to kinds`() = runTest {
        val cases = listOf(
            Triple(403, """{"code":"42501","message":"permission_denied: users.manage"}""", CloudErrorKind.Forbidden),
            Triple(401, """{"code":"42501","message":"not_authenticated"}""", CloudErrorKind.Unauthorized),
            Triple(403, """{"code":"42501","message":"not_a_member"}""", CloudErrorKind.AccountDisabled),
            Triple(400, """{"code":"22023","message":"too_many_rows: at most 500"}""", CloudErrorKind.Invalid),
            Triple(409, """{"code":"23505","message":"dup"}""", CloudErrorKind.Conflict),
            Triple(500, """{"message":"boom"}""", CloudErrorKind.Server),
        )
        for ((status, body, kind) in cases) {
            val r = Rig()
            r.stub.reply(200, tokenJson)
            r.cloud.login("a@b.c", "x")
            r.stub.reply(status, body)
            val ex = assertFailsWith<CloudException> { r.cloud.me() }
            assertEquals(kind, ex.kind, body)
            assertTrue(ex.userMessage.isNotBlank())
        }
    }

    @Test
    fun `network failure is reported as network`() = runTest {
        val r = Rig()
        r.stub.failWith = IOException("no route")
        assertEquals(CloudErrorKind.Network, assertFailsWith<CloudException> { r.cloud.login("a@b.c", "x") }.kind)
    }

    @Test
    fun `push sends snake case rows with explicit nulls and parses the result`() = runTest {
        val r = Rig()
        r.stub.reply(200, tokenJson)
        r.cloud.login("a@b.c", "x")
        r.stub.reply(
            200,
            """{"server_time":"t","applied":{"products":0,"customers":1,"trucks":0,"transactions":1,"payments":0,"outbound_messages":0},
                "skipped":{"products":0,"customers":0,"trucks":0,"transactions":0,"payments":0,"outbound_messages":0},
                "rejected":[{"table":"transactions","id":"t2","code":"permission_denied","message":"permission_denied: sales.create","constraint":null}]}""",
        )
        val changes = Database(
            customers = listOf(Customer(id = "c1", name = "زبون", openingBalance = BigDecimal(5000), openingDate = LocalDate.of(2026, 11, 3), updatedAt = 9)),
            transactions = listOf(
                Transaction(id = "t1", type = TransactionType.Sell, productId = "p1", qty = BigDecimal(10), price = BigDecimal("1000.5"), date = LocalDate.of(2026, 12, 3),
                    customerId = "c1", paidAmount = BigDecimal(4000), updatedAt = 10),
            ),
        )
        val res = r.cloud.push("dev-1", changes)
        val call = r.stub.calls.last()
        assertEquals("/rest/v1/rpc/api_sync_push", call.path)
        val ch = obj(call.body).getValue("p_changes").jsonObject
        assertEquals("dev-1", ch.getValue("device_id").jsonPrimitive.content)
        assertFalse(ch.containsKey("products"))
        val c = ch.getValue("customers").jsonArray[0].jsonObject
        assertEquals("2026-11-03", c.getValue("opening_date").jsonPrimitive.content)
        assertEquals(BigDecimal(5000), BigDecimal(c.getValue("opening_balance").jsonPrimitive.content))
        assertTrue(c.getValue("reminders_enabled").jsonPrimitive.boolean)
        assertEquals(0, c.getValue("payment_term_days").jsonPrimitive.int)
        val t = ch.getValue("transactions").jsonArray[0].jsonObject
        assertEquals("sell", t.getValue("type").jsonPrimitive.content)
        assertEquals(BigDecimal("1000.5"), BigDecimal(t.getValue("price").jsonPrimitive.content))
        assertEquals(BigDecimal(4000), BigDecimal(t.getValue("paid_amount").jsonPrimitive.content))
        assertTrue(t.getValue("truck_id") is JsonNull) // null صريح يفرّغ العمود
        assertEquals("c1", t.getValue("customer_id").jsonPrimitive.content)
        assertEquals(1, res.applied.getValue("customers"))
        val rj = res.rejected.single()
        assertEquals("permission_denied", rj.code)
        assertNull(rj.constraint)
    }

    @Test
    fun `pull parses rows including masked nulls and paging`() = runTest {
        val r = Rig()
        r.stub.reply(200, tokenJson)
        r.cloud.login("a@b.c", "x")
        r.stub.reply(
            200,
            """{"server_time":"2026-12-03T10:00:00.5+00:00","has_more":true,"next_since":"2026-12-03T09:59:59.000002+00:00",
             "products":[{"id":"p1","name":"ماء","unit":"كرتون","per_pallet":100,"buy_price":null,"sell_price":1000.5,"min_stock":10,"color":"#0f766e","extra":{},"updated_at":123,"deleted":false,"created_at":"x","created_by":null,"updated_by":null}],
             "customers":[{"id":"c1","name":"زبون","phone":"0770","phone2":"","address":"","area":"","category":"","notes":"","opening_balance":5000,"opening_date":"2026-11-03","credit_limit":0,"payment_term_days":7,"reminders_enabled":false,"updated_at":5,"deleted":false}],
             "trucks":[{"id":"tr1","truck_no":"T-1","plate":"1","driver_name":"","driver_phone":"","supplier":"","arrived_on":"2026-12-01","arrived_time":null,"freight_cost":null,"other_costs":null,"note":"","updated_at":6,"deleted":false}],
             "transactions":[{"id":"t1","type":"buy","product_id":"p1","qty":100,"price":null,"date":"2026-12-01","party":"","note":"","customer_id":null,"paid_amount":null,"truck_id":"tr1","receipt_no":"","device_id":null,"updated_at":7,"deleted":true}],
             "payments":[{"id":"y1","customer_id":"c1","amount":2000,"kind":"discount","method":"transfer","date":"2026-12-02","note":"","receipt_no":"A-0001","device_id":"d","updated_at":8,"deleted":false}],
             "outbound_messages":[{"id":"m1","kind":"reminder","mode":"manual","status":"queued","customer_id":"c1","phone_wa":"9647701234567","body":"نص","ref_type":null,"ref_id":null,"scheduled_for":"2026-12-03T06:00:00+00:00","sent_at":null,"attempts":0,"error":null,"provider_message_id":null,"balance_snapshot":9000,"updated_at":9,"deleted":false}]}""",
        )
        val page = r.cloud.pull("2026-12-03T09:00:00.000000+00:00", 1000)
        val body = obj(r.stub.calls.last().body)
        assertEquals("2026-12-03T09:00:00.000000+00:00", body.getValue("p_since").jsonPrimitive.content)
        assertEquals(1000, body.getValue("p_limit").jsonPrimitive.int)
        assertTrue(page.hasMore)
        assertEquals("2026-12-03T09:59:59.000002+00:00", page.nextSince)
        assertEquals("2026-12-03T10:00:00.5+00:00", page.serverTime)
        val p = page.data.products.single()
        assertEquals(0, p.buyPrice.signum())
        assertEquals(0, BigDecimal("1000.5").compareTo(p.sellPrice))
        val c = page.data.customers.single()
        assertEquals(LocalDate.of(2026, 11, 3), c.openingDate)
        assertFalse(c.remindersEnabled)
        val tr = page.data.trucks.single()
        assertEquals(0, tr.freightCost.signum())
        assertNull(tr.arrivedTime)
        val t = page.data.transactions.single()
        assertTrue(t.deleted)
        assertEquals("tr1", t.truckId)
        assertNull(t.paidAmount)
        val y = page.data.payments.single()
        assertEquals(PaymentKind.Discount, y.kind)
        assertEquals(PaymentMethod.Transfer, y.method)
        val m = page.data.messages.single()
        assertEquals(0, BigDecimal(9000).compareTo(m.balanceSnapshot))
        assertEquals("9647701234567", m.phoneWa)
    }

    @Test
    fun `admin calls go to the edge function and map errors`() = runTest {
        val r = Rig()
        r.stub.reply(200, tokenJson)
        r.cloud.login("a@b.c", "x")
        r.stub.reply(200, """{"ok":true,"user":{"id":"u9","email":"ali@users.makhzan.invalid","full_name":"علي","role":"supervisor","permissions":["sales.create"],"effective_permissions":["sales.create","sales.view"],"active":true,"phone":"","preset":"custom"}}""")
        val u = r.cloud.createUser(NewUser("Ali", "Passw0rd!", "علي", "supervisor", listOf("sales.create"), "0770"))
        val call = r.stub.calls.last()
        assertEquals("/functions/v1/admin-users", call.path)
        assertEquals("AT1", call.bearer)
        val b = obj(call.body)
        assertEquals("create", b.getValue("action").jsonPrimitive.content)
        assertEquals("ali", b.getValue("username").jsonPrimitive.content)
        assertFalse(b.containsKey("email"))
        assertEquals("sales.create", b.getValue("permissions").jsonArray[0].jsonPrimitive.content)
        assertEquals("u9", u.id)
        assertTrue("sales.view" in u.effectivePermissions)

        r.stub.reply(409, """{"ok":false,"error":{"code":"email_exists","message":"x"}}""")
        assertEquals(CloudErrorKind.Conflict, assertFailsWith<CloudException> { r.cloud.createUser(NewUser("ali@x.com", "Passw0rd!", "x", "manager", emptyList())) }.kind)
        assertEquals("ali@x.com", obj(r.stub.calls.last().body).getValue("email").jsonPrimitive.content)

        r.stub.reply(403, """{"ok":false,"error":{"code":"forbidden","message":"managers only"}}""")
        assertEquals(CloudErrorKind.Forbidden, assertFailsWith<CloudException> { r.cloud.setPassword("u9", "Passw0rd!") }.kind)

        r.stub.reply(200, """{"ok":true,"user":{"id":"u9","active":false,"role":"supervisor","permissions":[],"effective_permissions":[]}}""")
        val off = r.cloud.updateUser("u9", UserPatch(active = false))
        assertFalse(off.active)
        val d2 = obj(r.stub.calls.last().body)
        assertEquals("update", d2.getValue("action").jsonPrimitive.content)
        assertFalse(d2.getValue("active").jsonPrimitive.boolean)
        assertFalse(d2.containsKey("role"))
    }

    @Test
    fun `stats users catalog register and settings calls`() = runTest {
        val r = Rig()
        r.stub.reply(200, tokenJson)
        r.cloud.login("a@b.c", "x")
        r.stub.reply(200, """{"server_time":"t","device_id":"d1","code":"B"}""")
        assertEquals("B", r.cloud.registerDevice("d1", "جهازي", "android", "0.4.0").code)
        assertEquals("1970-01-01", r.stub.calls.last().baghdadDate)
        assertNull(r.stub.calls.first().baghdadDate)
        val reg = obj(r.stub.calls.last().body)
        assertEquals("android", reg.getValue("p_platform").jsonPrimitive.content)
        assertEquals("0.4.0", reg.getValue("p_app_version").jsonPrimitive.content)

        r.stub.reply(200, """{"server_time":"t","tables":{"products":{"total":2,"active":1,"last_server_ts":"x","checksum":"abc"}},"negative_stock_products":null,"debts":null,"queued_reminders":3}""")
        val st = r.cloud.stats()
        assertEquals("abc", st.tables.getValue("products").checksum)
        assertNull(st.negativeStockProducts)
        assertEquals(3, st.queuedReminders)

        r.stub.reply(200, """[{"id":"u1","email":"m@x","full_name":"مدير","phone":"","role":"manager","preset":"all","permissions":[],"effective_permissions":["a"],"active":true,"created_at":"x","last_sign_in_at":"2026-12-01T00:00:00+00:00","devices":2}]""")
        val users = r.cloud.listUsers()
        assertTrue(users[0].isManager)
        assertEquals(2, users[0].devices)

        r.stub.reply(200, """{"groups":[{"key":"products","label":"المنتجات","permissions":[{"key":"products.view","label":"عرض"}]}],"presets":[{"key":"cashier","label":"كاشير","permissions":["sales.create"]}]}""")
        val cat = r.cloud.catalog()
        assertEquals("products.view", cat.groups[0].permissions[0].key)
        assertEquals(listOf("sales.create"), cat.presets[0].permissions)

        r.stub.reply(200, """{"created":4,"server_time":"t"}""")
        assertEquals(4, r.cloud.generateReminders(true))
        assertTrue(obj(r.stub.calls.last().body).getValue("p_ignore_repeat").jsonPrimitive.boolean)

        r.stub.reply(200, "{}")
        r.cloud.updateShop(ShopPatch(ReminderSettings(true, false, BigDecimal(1000), 3, 5, 10, "قالب"), ReceiptSettings("تذييل", false)))
        val patch = obj(r.stub.calls.last().body).getValue("p_patch").jsonObject
        assertTrue(patch.getValue("reminders").jsonObject.getValue("enabled").jsonPrimitive.boolean)
        assertEquals(5, patch.getValue("reminders").jsonObject.getValue("repeat_every_days").jsonPrimitive.int)
        assertFalse(patch.getValue("receipt").jsonObject.getValue("show_balance").jsonPrimitive.boolean)
    }
}
