package com.bakir.makhzan.presentation

import com.bakir.makhzan.cloud.FakeHub
import com.bakir.makhzan.core.cloud.MemorySyncStateStore
import com.bakir.makhzan.core.cloud.MeInfo
import com.bakir.makhzan.core.cloud.RealtimeClient
import com.bakir.makhzan.core.cloud.SyncEngine
import com.bakir.makhzan.core.cloud.SyncOptions
import com.bakir.makhzan.core.cloud.testing.InMemoryCloud
import com.bakir.makhzan.core.model.Customer
import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.Product
import com.bakir.makhzan.core.storage.DatabaseStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private class LiveStore : DatabaseStore {
    var saved: Database? = null
    override fun load(): Database? = saved
    override fun save(db: Database) { saved = db }
}

private class LiveClk : Clock {
    private var n = System.currentTimeMillis()
    @Synchronized override fun nowMs() = ++n
    override fun today(): LocalDate = LocalDate.of(2026, 12, 2)
}

private class LiveDevice(val app: AppModel, val sync: SyncCoordinator, val incoming: CopyOnWriteArrayList<IncomingChanges>)

/** جهازان (ويندوز وهاتف) يتزامنان لحظياً عبر خادم في الذاكرة وقناة وقت فعلي وهمية. */
class LiveSyncTest {
    private fun device(scope: CoroutineScope, server: InMemoryCloud, hub: FakeHub, me: MeInfo, name: String): LiveDevice {
        val syncStore = MemorySyncStateStore()
        val app = AppModel.load(LiveStore(), LiveClk(), syncStore)
        app.setMe(me)
        val cloud = server.clientFor(me)
        val engine = SyncEngine(cloud, app, app.syncState, syncStore, SyncOptions(name, "test", "0.5.0"))
        val rt = { shop: String ->
            RealtimeClient(scope, hub::newSocket, "wss://x", RealtimeClient.channelFor(shop), app.db.deviceId, heartbeatMs = 5_000, backoffMs = listOf(20L))
        }
        val sync = SyncCoordinator(engine, app, scope, debounceMs = 5, periodMs = 30_000, realtimeFactory = rt, userName = { name })
        val incoming = CopyOnWriteArrayList<IncomingChanges>()
        scope.launch(Dispatchers.Default) { sync.incoming.collect { incoming += it } }
        return LiveDevice(app, sync, incoming)
    }

    private suspend fun waitFor(ms: Long = 4000, cond: () -> Boolean): Boolean {
        val until = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < until) {
            if (cond()) return true
            delay(5)
        }
        return cond()
    }

    @Test
    fun `an edit on one device reaches the other almost at once and raises a change notice`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val server = InMemoryCloud()
        val hub = FakeHub()
        val a = device(scope, server, hub, InMemoryCloud.manager("a@x"), "ويندوز")
        val b = device(scope, server, hub, InMemoryCloud.manager("b@x"), "الهاتف")
        a.sync.start(); b.sync.start()
        assertTrue(waitFor { a.sync.isLive && b.sync.isLive })

        val started = System.currentTimeMillis()
        a.app.commit { it.copy(products = it.products + Product(id = "p1", name = "ماء 500", updatedAt = a.app.now())) }
        assertTrue(waitFor { b.app.db.products.any { it.id == "p1" } })
        assertTrue(System.currentTimeMillis() - started < 2000, "يجب أن يصل خلال أقل من ثانيتين")
        assertTrue(waitFor { b.incoming.any { i -> i.changes.any { it.table == "products" && it.id == "p1" && it.isNew } } })
        assertEquals("ويندوز", b.incoming.first().by)
        assertTrue(a.incoming.isEmpty()) // لا إشعار بتغييرك أنت

        // والعكس
        b.app.commit { it.copy(customers = it.customers + Customer(id = "c1", name = "زبون", updatedAt = b.app.now())) }
        assertTrue(waitFor { a.app.db.customers.any { it.id == "c1" } })
        a.sync.stop(); b.sync.stop(); scope.cancel()
    }

    @Test
    fun `a burst of edits is pushed together and the status returns to idle and live`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val server = InMemoryCloud()
        val a = device(scope, server, FakeHub(), InMemoryCloud.manager("a@x"), "ويندوز")
        a.sync.start()
        assertTrue(waitFor { a.sync.isLive })
        repeat(20) { i -> a.app.commit { it.copy(products = it.products + Product(id = "p$i", name = "p$i", updatedAt = a.app.now())) } }
        assertTrue(waitFor { server.snapshot().products.size == 20 })
        assertTrue(waitFor { a.sync.ui.value.pending == 0 && a.sync.ui.value.status == SyncStatus.Idle })
        assertEquals("متزامن لحظياً", a.sync.ui.value.statusText)
        a.sync.stop(); scope.cancel()
    }

    @Test
    fun `without realtime the periodic pull still converges`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val server = InMemoryCloud()
        val me = InMemoryCloud.manager("a@x")
        val syncStore = MemorySyncStateStore()
        val app = AppModel.load(LiveStore(), LiveClk(), syncStore)
        app.setMe(me)
        val engine = SyncEngine(server.clientFor(me), app, app.syncState, syncStore, SyncOptions("x", "test", "0.5.0"))
        val sync = SyncCoordinator(engine, app, scope, debounceMs = 5, periodMs = 100)
        sync.start()
        delay(150)
        server.seed("products", "px", Product(id = "px", name = "من الخادم", updatedAt = 1))
        assertTrue(waitFor { app.db.products.any { it.id == "px" } })
        sync.stop(); scope.cancel()
    }
}
