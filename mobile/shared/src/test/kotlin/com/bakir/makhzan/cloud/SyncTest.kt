package com.bakir.makhzan.cloud

import com.bakir.makhzan.core.cloud.CloudErrorKind
import com.bakir.makhzan.core.cloud.CloudException
import com.bakir.makhzan.core.cloud.Checksums
import com.bakir.makhzan.core.cloud.FileSyncStateStore
import com.bakir.makhzan.core.cloud.ICloud
import com.bakir.makhzan.core.cloud.MeInfo
import com.bakir.makhzan.core.cloud.MemorySyncStateStore
import com.bakir.makhzan.core.cloud.ReceiptNumbers
import com.bakir.makhzan.core.cloud.Rejection
import com.bakir.makhzan.core.cloud.SyncEngine
import com.bakir.makhzan.core.cloud.SyncHost
import com.bakir.makhzan.core.cloud.SyncOptions
import com.bakir.makhzan.core.cloud.SyncReport
import com.bakir.makhzan.core.cloud.SyncState
import com.bakir.makhzan.core.cloud.testing.InMemoryCloud
import com.bakir.makhzan.core.logic.Tables
import com.bakir.makhzan.core.model.Customer
import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.Payment
import com.bakir.makhzan.core.model.Product
import com.bakir.makhzan.core.model.Transaction
import com.bakir.makhzan.core.model.TransactionType
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

private val lastStamp = AtomicLong()

/** جهاز تجريبي: نسخة محلية + حالة مزامنة + محرك، يتصل بخادم في الذاكرة. */
class Device(server: InMemoryCloud, meInfo: MeInfo, id: String = UUID.randomUUID().toString(), pageSize: Int = 1000) : SyncHost {
    override var db: Database = Database.empty(id)
    val state = SyncState()
    val cloud: ICloud = server.clientFor(meInfo)
    var offset = 0L
    var lastMe: MeInfo? = null
    val engine = SyncEngine(cloud, this, state, MemorySyncStateStore(), SyncOptions("اختبار", "android", "0.4.0", pageSize = pageSize))

    /** ساعة متزايدة دائماً عبر الأجهزة كلها (توقيت حقيقي + فرق ساعة الخادم). */
    fun now(): Long = lastStamp.updateAndGet { maxOf(System.currentTimeMillis() + offset, it + 1) }

    fun commit(change: (Database) -> Database) {
        val before = db
        db = change(db)
        state.markDiff(before, db)
    }

    override suspend fun applyRemote(change: (Database) -> Database) { db = change(db) }
    override fun setClockOffset(offsetMs: Long) { offset = offsetMs }
    override fun setMe(identity: MeInfo) { lastMe = identity }
    suspend fun sync(full: Boolean = false): SyncReport = engine.sync(full)

    fun addProduct(id: String, name: String, buy: Long = 0, sell: Long = 0) =
        Product(id = id, name = name, buyPrice = BigDecimal(buy), sellPrice = BigDecimal(sell), updatedAt = now()).also { p -> commit { it.copy(products = it.products + p) } }

    fun addCustomer(id: String, name: String, opening: Long = 0) =
        Customer(id = id, name = name, openingBalance = BigDecimal(opening), openingDate = if (opening > 0) LocalDate.of(2026, 11, 1) else null, updatedAt = now())
            .also { c -> commit { it.copy(customers = it.customers + c) } }

    fun addTx(id: String, type: TransactionType, productId: String, qty: Long, price: Long, customerId: String? = null, paid: Long? = null) =
        Transaction(
            id = id, type = type, productId = productId, qty = BigDecimal(qty), price = BigDecimal(price), date = LocalDate.of(2026, 12, 1),
            customerId = customerId, paidAmount = paid?.let { BigDecimal(it) }, updatedAt = now(),
        ).also { t -> commit { it.copy(transactions = it.transactions + t) } }
}

class SyncTest {
    @Test
    fun `device refreshes only when Baghdad day changes`() = runTest {
        val server = InMemoryCloud()
        val device = Device(server, InMemoryCloud.manager())
        server.serverOffsetMs = 74_400_000L - System.currentTimeMillis()
        device.sync()
        server.deviceCodes[device.db.deviceId] = "Z"
        device.sync()
        assertNotEquals("Z", device.state.deviceCode)
        server.serverOffsetMs += 2_400_000L
        device.sync()
        assertEquals("Z", device.state.deviceCode)
        assertEquals(0, device.state.pendingCount)
    }

    @Test
    fun `two devices converge and checksums match`() = runTest {
        val server = InMemoryCloud()
        val mgr = InMemoryCloud.manager()
        val a = Device(server, mgr)
        val b = Device(server, mgr)
        a.addProduct("p1", "ماء", 500, 1000)
        a.addCustomer("c1", "زبون", 5000)
        a.addTx("t1", TransactionType.Sell, "p1", 10, 1000, "c1", 4000)
        val ra = a.sync()
        assertEquals(3, ra.pushed)
        assertEquals(0, a.state.pendingCount)
        assertTrue(ra.checksumMismatch.isEmpty())

        val rb = b.sync()
        assertEquals("p1", b.db.products.single().id)
        assertEquals("زبون", b.db.customers.single().name)
        assertEquals(BigDecimal(4000), b.db.transactions[0].paidAmount)
        assertTrue(rb.checksumMismatch.isEmpty())
        assertEquals(0, b.state.pendingCount)
        assertNotEquals(a.state.deviceCode, b.state.deviceCode)

        b.commit { d -> d.copy(products = d.products.map { it.copy(sellPrice = BigDecimal(1200), updatedAt = b.now()) }) }
        b.sync()
        a.sync()
        assertEquals(0, BigDecimal(1200).compareTo(a.db.products[0].sellPrice))
    }

    @Test
    fun `newest edit wins on every device`() = runTest {
        val server = InMemoryCloud()
        val mgr = InMemoryCloud.manager()
        val a = Device(server, mgr)
        val b = Device(server, mgr)
        a.addProduct("p1", "ماء", 500, 1000)
        a.sync(); b.sync()
        a.commit { d -> d.copy(products = d.products.map { it.copy(name = "من A", updatedAt = a.now()) }) }
        b.commit { d -> d.copy(products = d.products.map { it.copy(name = "من B", updatedAt = b.now() + 10_000) }) }
        a.sync(); b.sync(); a.sync()
        assertEquals("من B", a.db.products[0].name)
        assertEquals("من B", b.db.products[0].name)
    }

    @Test
    fun `offline edits queue then upload when back online`() = runTest {
        val server = InMemoryCloud()
        val a = Device(server, InMemoryCloud.manager())
        a.addProduct("p1", "ماء")
        a.sync()
        server.online = false
        a.addProduct("p2", "كاسات")
        val ex = assertFailsWith<CloudException> { a.sync() }
        assertEquals(CloudErrorKind.Network, ex.kind)
        assertEquals(1, a.state.pendingCount)
        assertEquals(2, a.db.products.size)
        server.online = true
        val r = a.sync()
        assertEquals(1, r.pushed)
        assertEquals(0, a.state.pendingCount)
        assertEquals(2, server.tables.getValue(Tables.PRODUCTS).size)
    }

    @Test
    fun `rejected edit is reverted to the server version`() = runTest {
        val server = InMemoryCloud()
        val mgr = Device(server, InMemoryCloud.manager())
        mgr.addProduct("p1", "ماء", 500, 1000)
        mgr.sync()
        val cashier = Device(server, InMemoryCloud.supervisor("c@x", "products.view", "sales.view", "sales.create", "customers.view"))
        cashier.sync()
        assertEquals("ماء", cashier.db.products[0].name)
        cashier.commit { d -> d.copy(products = d.products.map { it.copy(name = "تخريب", updatedAt = cashier.now()) }) }
        val r = cashier.sync()
        assertEquals("permission_denied", r.rejected.single().code)
        assertEquals("ماء", cashier.db.products[0].name)
        assertEquals(0, cashier.state.pendingCount)
        assertEquals(1, cashier.state.rejections.size)
        assertEquals("ماء", server.snapshot().products[0].name)
    }

    @Test
    fun `rejected new record is removed locally`() = runTest {
        val server = InMemoryCloud()
        val cashier = Device(server, InMemoryCloud.supervisor("c@x", "products.view", "sales.view", "sales.create"))
        cashier.addProduct("p-bad", "لا أملك صلاحية")
        assertEquals(1, cashier.sync().rejected.size)
        assertTrue(cashier.db.products.isEmpty())
        assertEquals(0, cashier.state.pendingCount)
    }

    @Test
    fun `hidden tables are wiped and buy prices are masked`() = runTest {
        val server = InMemoryCloud()
        val mgr = Device(server, InMemoryCloud.manager())
        mgr.addProduct("p1", "ماء", 500, 1000)
        mgr.addCustomer("c1", "زبون", 100)
        mgr.addTx("b1", TransactionType.Buy, "p1", 100, 500)
        mgr.sync()

        val viewerMe = InMemoryCloud.supervisor("v@x", "products.view", "sales.view")
        val viewer = Device(server, viewerMe)
        viewer.sync()
        assertTrue(viewer.db.customers.isEmpty())
        assertEquals(0, viewer.db.products[0].buyPrice.signum())
        assertEquals(0, viewer.db.transactions[0].price.signum())
        assertEquals(0, BigDecimal(1000).compareTo(viewer.db.products[0].sellPrice))
        assertFalse(viewer.lastMe!!.can("customers.view"))

        server.users["v@x"] = viewerMe.copy(effectivePermissions = viewerMe.effectivePermissions + "customers.view")
        viewer.sync()
        assertEquals(1, viewer.db.customers.size)
        server.users["v@x"] = viewerMe
        viewer.sync()
        assertTrue(viewer.db.customers.isEmpty())
    }

    @Test
    fun `first sync uploads existing local data and keeps server data`() = runTest {
        val server = InMemoryCloud()
        val other = Device(server, InMemoryCloud.manager())
        other.addProduct("srv", "على الخادم")
        other.sync()
        val fresh = Device(server, InMemoryCloud.manager())
        fresh.applyRemote { it.copy(products = listOf(Product(id = "loc", name = "محلي قديم", updatedAt = 5))) }
        assertEquals(0, fresh.state.pendingCount)
        fresh.sync()
        assertEquals(2, fresh.db.products.size)
        assertEquals(2, server.tables.getValue(Tables.PRODUCTS).size)
        assertTrue(server.snapshot().products.any { it.id == "loc" })
    }

    @Test
    fun `paging pulls everything in chunks`() = runTest {
        val server = InMemoryCloud()
        for (i in 0 until 550) server.seed(Tables.PRODUCTS, "p%04d".format(i), Product(id = "p%04d".format(i), name = "منتج $i", updatedAt = i + 1L))
        for (i in 0 until 230) server.seed(Tables.CUSTOMERS, "c%04d".format(i), Customer(id = "c%04d".format(i), name = "زبون $i", updatedAt = i + 1L))
        val d = Device(server, InMemoryCloud.manager(), pageSize = 100)
        val r = d.sync()
        assertEquals(550, d.db.products.size)
        assertEquals(230, d.db.customers.size)
        assertTrue(r.checksumMismatch.isEmpty())
        assertTrue(server.pullCalls >= 6)
    }

    @Test
    fun `checksum mismatch heals with a full resync`() = runTest {
        val server = InMemoryCloud()
        val a = Device(server, InMemoryCloud.manager())
        a.addProduct("p1", "ماء")
        a.addProduct("p2", "كاسات")
        a.sync()
        a.applyRemote { d -> d.copy(products = d.products.map { if (it.id == "p2") it.copy(name = "معدّل", updatedAt = a.now()) else it }) }
        assertEquals(0, a.state.pendingCount)
        val r = a.sync()
        assertTrue(r.full)
        assertTrue(r.checksumMismatch.isEmpty())
        assertEquals("معدّل", server.snapshot().products.single { it.id == "p2" }.name)
    }

    @Test
    fun `server clock offset is applied to stamps`() = runTest {
        val server = InMemoryCloud().apply { serverOffsetMs = 5 * 60_000 }
        val a = Device(server, InMemoryCloud.manager())
        a.sync()
        assertTrue(a.offset in 4 * 60_000..6 * 60_000)
    }

    @Test
    fun `edit made while pending stays pending until uploaded`() = runTest {
        val server = InMemoryCloud()
        val a = Device(server, InMemoryCloud.manager())
        a.addProduct("p1", "ماء")
        a.sync()
        a.commit { d -> d.copy(products = d.products.map { it.copy(name = "جديد", updatedAt = a.now()) }) }
        assertEquals(1, a.state.pendingCount)
        a.sync()
        assertEquals(0, a.state.pendingCount)
        assertEquals("جديد", server.snapshot().products[0].name)
    }

    @Test
    fun `missing parent is retried then given up`() = runTest {
        val server = InMemoryCloud()
        val a = Device(server, InMemoryCloud.manager())
        a.addTx("t1", TransactionType.Sell, "ghost", 1, 1)
        assertTrue(a.sync().rejected.isEmpty())
        assertEquals(1, a.state.pendingCount)
        assertEquals(1, a.db.transactions.size)
        val all = ArrayList<Rejection>()
        var i = 0
        while (i++ < 4 && a.state.pendingCount > 0) all += a.sync().rejected
        assertEquals(0, a.state.pendingCount)
        assertTrue(all.any { it.code == "missing_reference" })
        assertTrue(a.db.transactions.isEmpty())
    }

    @Test
    fun `receipt numbers are unique per device and resume after reinstall`() = runTest {
        val server = InMemoryCloud()
        val a = Device(server, InMemoryCloud.manager())
        val b = Device(server, InMemoryCloud.manager())
        a.sync(); b.sync()
        val n1 = ReceiptNumbers.next(a.db, a.state)
        val n2 = ReceiptNumbers.next(a.db, a.state)
        val m1 = ReceiptNumbers.next(b.db, b.state)
        assertEquals("${a.state.deviceCode}-0001", n1)
        assertEquals("${a.state.deviceCode}-0002", n2)
        assertTrue(m1.startsWith("${b.state.deviceCode}-"))
        assertNotEquals(n1.take(1), m1.take(1))
        val db = a.db.copy(payments = listOf(Payment(id = "y", customerId = "c", amount = BigDecimal.ONE, date = LocalDate.of(2026, 12, 1), receiptNo = "${a.state.deviceCode}-0007", updatedAt = 1)))
        val fresh = SyncState().also { it.deviceCode = a.state.deviceCode }
        assertEquals("${a.state.deviceCode}-0008", ReceiptNumbers.next(db, fresh))
    }

    @Test
    fun `checksum matches the server formula`() {
        assertEquals("d41d8cd98f00b204e9800998ecf8427e", Checksums.of(emptyList()))
        val a = Checksums.of(listOf(Checksums.Row("b", 2, false), Checksums.Row("a", 1, true)))
        val b = Checksums.of(listOf(Checksums.Row("a", 1, true), Checksums.Row("b", 2, false)))
        assertEquals(a, b)
        val md5 = java.security.MessageDigest.getInstance("MD5").digest("a:1:t,b:2:f".toByteArray()).joinToString("") { "%02x".format(it) }
        assertEquals(md5, a)
    }

    @Test
    fun `state survives a restart through the file store`() {
        val dir = java.nio.file.Files.createTempDirectory("mk-sync").toFile()
        try {
            val store = FileSyncStateStore(dir)
            val s = SyncState().apply { cursor = "2026-12-01T00:00:00.000001+00:00"; deviceCode = "B"; receiptSeq = 7; me = InMemoryCloud.manager() }
            s.markDirty(Tables.PRODUCTS, "p1")
            store.save(s)
            val back = store.load()
            assertEquals("B", back.deviceCode)
            assertEquals(7, back.receiptSeq)
            assertEquals(listOf("p1"), back.dirty.getValue(Tables.PRODUCTS))
            assertTrue(back.me!!.isManager)
            assertEquals(30, back.me!!.effectivePermissions.size)
            store.file.writeText("{ not json")
            assertTrue(store.load().needFull)
        } finally {
            dir.deleteRecursively()
        }
    }
}
