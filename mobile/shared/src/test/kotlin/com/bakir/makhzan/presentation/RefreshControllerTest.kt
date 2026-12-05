package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.cloud.SyncReport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class RefreshControllerTest {
    @Test
    fun `refresh runs once at a time and reports the result`() = runTest {
        val gate = CompletableDeferred<Unit>()
        var runs = 0
        val c = RefreshController(backgroundScope, minVisibleMs = 0, nowMs = { testScheduler.currentTime }) {
            runs++
            gate.await()
            RefreshResult.Updated(2)
        }
        val results = ArrayList<RefreshResult>()
        backgroundScope.launch { c.results.collect { results += it } }
        runCurrent()

        assertFalse(c.refreshing.value)
        assertTrue(c.refresh())
        assertTrue(c.refreshing.value)
        assertFalse(c.refresh(), "طلب ثانٍ أثناء التحديث يُتجاهل")
        runCurrent()
        assertEquals(1, runs)

        gate.complete(Unit)
        runCurrent()
        assertFalse(c.refreshing.value)
        assertEquals(listOf<RefreshResult>(RefreshResult.Updated(2)), results)
        assertTrue(c.refresh(), "يمكن البدء من جديد بعد الانتهاء")
    }

    @Test
    fun `indicator stays visible for the minimum time even when sync is instant`() = runTest {
        val c = RefreshController(backgroundScope, minVisibleMs = 700, nowMs = { testScheduler.currentTime }) { RefreshResult.Updated(0) }
        c.refresh()
        runCurrent()
        assertTrue(c.refreshing.value, "انتهت المزامنة فوراً لكن المؤشر يبقى")
        advanceTimeBy(650)
        assertTrue(c.refreshing.value)
        advanceTimeBy(100)
        assertFalse(c.refreshing.value)
    }

    @Test
    fun `an unexpected exception becomes a failed result and frees the indicator`() = runTest {
        val c = RefreshController(backgroundScope, minVisibleMs = 0, nowMs = { testScheduler.currentTime }) { error("انقطع") }
        val results = ArrayList<RefreshResult>()
        backgroundScope.launch { c.results.collect { results += it } }
        runCurrent()
        c.refresh()
        runCurrent()
        assertFalse(c.refreshing.value)
        assertEquals(listOf<RefreshResult>(RefreshResult.Failed("انقطع")), results)
    }

    @Test
    fun `results map sync outcomes to user text`() {
        val withIncoming = SyncReport().apply {
            incoming += com.bakir.makhzan.core.logic.RecordChange("products", "p1", isNew = true, deleted = false)
        }
        assertEquals(RefreshResult.Updated(1), RefreshResult.from(withIncoming, SyncUi()))
        assertEquals(RefreshResult.Updated(0), RefreshResult.from(SyncReport(), SyncUi()))
        assertEquals(RefreshResult.Offline, RefreshResult.from(null, SyncUi(status = SyncStatus.Offline)))
        assertEquals(RefreshResult.Failed("رفض الخادم"), RefreshResult.from(null, SyncUi(status = SyncStatus.Error, error = "رفض الخادم")))
        assertEquals(RefreshResult.Failed("تعذّر التحديث"), RefreshResult.from(null, SyncUi(status = SyncStatus.Error)))

        assertEquals("البيانات محدَّثة", RefreshResult.Updated(0).text)
        assertEquals("تم التحديث — 3 تغيير جديد", RefreshResult.Updated(3).text)
        assertEquals("لا يوجد اتصال بالإنترنت", RefreshResult.Offline.text)
        assertEquals("سجّل الدخول أولاً", RefreshResult.NotSignedIn.text)
        assertFalse(RefreshResult.Updated(0).isError)
        assertTrue(RefreshResult.Offline.isError)
    }
}
