package com.bakir.makhzan.core

import com.bakir.makhzan.core.logic.Ledger
import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.Product
import com.bakir.makhzan.core.model.Settings
import com.bakir.makhzan.core.model.Transaction
import com.bakir.makhzan.core.model.TransactionType
import com.bakir.makhzan.core.storage.DataCorruptedException
import com.bakir.makhzan.core.storage.FileDatabaseStore
import com.bakir.makhzan.core.storage.MakhzanJson
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.math.BigDecimal
import java.nio.file.Files
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LedgerTest {
    private fun tx(id: String, type: TransactionType, pid: String, qty: Int, deleted: Boolean = false) =
        Transaction(id = id, type = type, productId = pid, qty = BigDecimal(qty), price = BigDecimal.ONE, date = LocalDate.of(2026, 1, 1), deleted = deleted)

    private fun db(vararg t: Transaction) =
        Database(products = listOf(Product(id = "a", name = "A"), Product(id = "b", name = "B")), transactions = t.toList())

    @Test
    fun `selling more than available goes negative`() {
        val d = db(tx("1", TransactionType.Buy, "a", 10))
        assertNull(Ledger.productGoingNegative(d, tx("2", TransactionType.Sell, "a", 10)))
        assertEquals("a", Ledger.productGoingNegative(d, tx("2", TransactionType.Sell, "a", 11)))
    }

    @Test
    fun `deleting or shrinking a purchase that was sold is blocked`() {
        val d = db(tx("1", TransactionType.Buy, "a", 10), tx("2", TransactionType.Sell, "a", 6))
        assertEquals("a", Ledger.productGoingNegative(d, tx("1", TransactionType.Buy, "a", 10, deleted = true)))
        assertEquals("a", Ledger.productGoingNegative(d, tx("1", TransactionType.Buy, "a", 5)))
        assertNull(Ledger.productGoingNegative(d, tx("1", TransactionType.Buy, "a", 6)))
    }

    @Test
    fun `moving a purchase to another product checks the old product`() {
        val d = db(tx("1", TransactionType.Buy, "a", 10), tx("2", TransactionType.Sell, "a", 6))
        assertEquals("a", Ledger.productGoingNegative(d, tx("1", TransactionType.Buy, "b", 10), oldProductId = "a"))
    }

    @Test
    fun `editing a sale excludes itself from availability`() {
        val d = db(tx("1", TransactionType.Buy, "a", 10), tx("2", TransactionType.Sell, "a", 6))
        assertEquals(0, BigDecimal(4).compareTo(Ledger.availableFor(d, "a")))
        assertEquals(0, BigDecimal(10).compareTo(Ledger.availableFor(d, "a", "2")))
        assertNull(Ledger.productGoingNegative(d, tx("2", TransactionType.Sell, "a", 10)))
    }
}

class NormalizerTest {
    @Test
    fun `bad input is cleaned not thrown`() {
        val db = MakhzanJson.deserialize(
            """{"products":[{"id":"p","name":"  ","buyPrice":"5","perPallet":-3},{"name":"no id"}],
               "transactions":[{"id":"t"},{"id":"t2","productId":"p","qty":-4,"price":"١٢","date":"garbage","type":"sell"}]}""",
        )
        val p = db.products.single()
        assertEquals("بدون اسم", p.name)
        assertEquals(0, BigDecimal(5).compareTo(p.buyPrice))
        assertEquals(0, BigDecimal.ZERO.compareTo(p.perPallet))
        val t = db.transactions.single()
        assertEquals(0, BigDecimal.ZERO.compareTo(t.qty))
        assertEquals(0, BigDecimal(12).compareTo(t.price))
        assertEquals(TransactionType.Sell, t.type)
    }

    @Test
    fun `dates accept iso timestamps`() {
        val db = MakhzanJson.deserialize("""{"transactions":[{"id":"t","productId":"p","date":"2026-12-02T10:00:00.000Z"}]}""")
        assertEquals(LocalDate.of(2026, 12, 2), db.transactions[0].date)
    }

    @Test
    fun `roundtrip keeps the exact backup format`() {
        val db = Vectors.named("demo")
        val json = MakhzanJson.serialize(db)
        val t0 = Json.parseToJsonElement(json).jsonObject.getValue("transactions").jsonArray[0].jsonObject
        assertEquals("buy", t0.getValue("type").jsonPrimitive.content)
        assertTrue(!t0.getValue("qty").jsonPrimitive.isString)
        assertEquals("2026-11-01", t0.getValue("date").jsonPrimitive.content)
        val back = MakhzanJson.deserialize(json)
        assertEquals(db.products.size, back.products.size)
        assertEquals(db.transactions.map { it.id }, back.transactions.map { it.id })
        assertEquals(0, db.transactions.sumOf { it.total }.compareTo(back.transactions.sumOf { it.total }))
    }
}

class FileDatabaseStoreTest {
    private fun tmp(): File = Files.createTempDirectory("makhzan-test").toFile()

    @Test
    fun `first run returns null then roundtrips`() {
        val dir = tmp()
        val store = FileDatabaseStore(dir)
        assertNull(store.load())
        val db = Vectors.named("demo")
        store.save(db)
        val loaded = assertNotNull(store.load())
        assertEquals(db.products.size, loaded.products.size)
        assertEquals(db.transactions.size, loaded.transactions.size)
        assertTrue(dir.listFiles { f -> f.name.endsWith(".tmp") }!!.isEmpty())
        dir.deleteRecursively()
    }

    @Test
    fun `daily backup holds the previous state once per day`() {
        val dir = tmp()
        val store = FileDatabaseStore(dir) { LocalDate.of(2026, 12, 2) }
        store.save(Database.empty("d").copy(settings = Settings(shopName = "v1")))
        store.save(Database.empty("d").copy(settings = Settings(shopName = "v2")))
        store.save(Database.empty("d").copy(settings = Settings(shopName = "v3")))
        val backup = File(store.backupsDirectory, "data-2026-12-02.json")
        assertTrue(backup.readText().contains("v1"))
        assertEquals(1, store.backupsDirectory.listFiles()!!.size)
        assertEquals("v3", store.load()!!.settings.shopName)
        dir.deleteRecursively()
    }

    @Test
    fun `old backups are pruned`() {
        val dir = tmp()
        var day = LocalDate.of(2026, 1, 1)
        val store = FileDatabaseStore(dir) { day }
        repeat(FileDatabaseStore.KEEP_BACKUPS + 5) { i ->
            day = LocalDate.of(2026, 1, 1).plusDays(i.toLong())
            store.save(Database.empty("d"))
        }
        assertEquals(FileDatabaseStore.KEEP_BACKUPS, store.backupsDirectory.listFiles()!!.size)
        dir.deleteRecursively()
    }

    @Test
    fun `corrupt file throws and is never overwritten`() {
        val dir = tmp()
        val file = File(dir, "data.json").apply { writeText("{ this is not json") }
        assertFailsWith<DataCorruptedException> { FileDatabaseStore(dir).load() }
        assertEquals("{ this is not json", file.readText())
        dir.deleteRecursively()
    }
}
