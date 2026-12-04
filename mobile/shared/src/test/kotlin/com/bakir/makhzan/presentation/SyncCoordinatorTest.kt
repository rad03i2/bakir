package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.cloud.CloudErrorKind
import com.bakir.makhzan.core.cloud.CloudException
import com.bakir.makhzan.core.cloud.MemorySyncStateStore
import com.bakir.makhzan.core.cloud.MeInfo
import com.bakir.makhzan.core.cloud.SyncEngine
import com.bakir.makhzan.core.cloud.SyncOptions
import com.bakir.makhzan.core.cloud.testing.InMemoryCloud
import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.Product
import com.bakir.makhzan.core.storage.DatabaseStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class Store : DatabaseStore {
    var saved: Database? = null
    override fun load(): Database? = saved
    override fun save(db: Database) { saved = db }
}

private class Clk : Clock {
    private var n = System.currentTimeMillis()
    override fun nowMs() = ++n
    override fun today(): LocalDate = LocalDate.of(2026, 12, 2)
}

@OptIn(ExperimentalCoroutinesApi::class)
class SyncCoordinatorTest {
    private fun setup(server: InMemoryCloud, scope: TestScope, me: MeInfo = InMemoryCloud.manager()): Pair<AppModel, SyncCoordinator> {
        val syncStore = MemorySyncStateStore()
        val app = AppModel.load(Store(), Clk(), syncStore)
        val engine = SyncEngine(server.clientFor(me), app, app.syncState, syncStore, SyncOptions("اختبار", "android", "0.4.0"))
        return app to SyncCoordinator(engine, app, scope.backgroundScope, debounceMs = 100, periodMs = 10_000)
    }

    @Test
    fun `sync now uploads local changes and reports idle`() = runTest {
        val server = InMemoryCloud()
        val (app, co) = setup(server, this)
        app.commit { it.copy(products = listOf(Product(id = "p1", name = "ماء", updatedAt = app.now()))) }
        assertEquals(1, app.syncState.pendingCount)
        val report = assertNotNull(co.syncNow())
        assertEquals(1, report.pushed)
        assertEquals(SyncStatus.Idle, co.ui.value.status)
        assertEquals(0, co.ui.value.pending)
        assertTrue(co.ui.value.lastSyncMs > 0)
        assertEquals("متزامن مع السحابة", co.ui.value.statusText)
        assertEquals(1, server.snapshot().products.size)
    }

    @Test
    fun `offline keeps changes pending and recovers`() = runTest {
        val server = InMemoryCloud()
        val (app, co) = setup(server, this)
        server.online = false
        app.commit { it.copy(products = listOf(Product(id = "p1", name = "ماء", updatedAt = app.now()))) }
        assertNull(co.syncNow())
        assertEquals(SyncStatus.Offline, co.ui.value.status)
        assertTrue(co.ui.value.statusText.contains("سيُرفع"))
        server.online = true
        assertNotNull(co.syncNow())
        assertEquals(SyncStatus.Idle, co.ui.value.status)
    }

    @Test
    fun `a disabled account raises auth lost`() = runTest {
        val server = InMemoryCloud()
        val me = InMemoryCloud.manager()
        val (_, co) = setup(server, this, me)
        server.failure = CloudException(CloudErrorKind.AccountDisabled, "disabled")
        var lost: CloudException? = null
        val job = backgroundScope.let { sc ->
            sc.launch2 { co.authLost.collect { lost = it } }
        }
        runCurrent()
        co.syncNow()
        runCurrent()
        job.cancel()
        assertEquals(CloudErrorKind.AccountDisabled, lost?.kind)
        assertEquals(SyncStatus.Error, co.ui.value.status)
    }

    @Test
    fun `starting syncs at once and local edits are pushed after the debounce`() = runTest {
        val server = InMemoryCloud()
        val (app, co) = setup(server, this)
        co.start()
        runCurrent()
        assertEquals(SyncStatus.Idle, co.ui.value.status)
        app.commit { it.copy(products = listOf(Product(id = "p2", name = "عصير", updatedAt = app.now()))) }
        runCurrent()
        assertEquals(0, server.snapshot().products.size) // ما زال في فترة التجميع
        advanceTimeBy(500)
        runCurrent()
        assertEquals(1, server.snapshot().products.size)
        assertEquals(0, co.ui.value.pending)
        co.stop()
    }
}

private fun kotlinx.coroutines.CoroutineScope.launch2(block: suspend () -> Unit) = this.launch { block()  }
