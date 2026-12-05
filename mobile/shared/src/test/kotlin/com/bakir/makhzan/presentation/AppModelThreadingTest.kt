package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.storage.DatabaseStore
import com.bakir.makhzan.core.testing.SampleData
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** يحفظ ببطء متحكَّم به: يحتجز قفل البيانات كما يفعل الحفظ الحقيقي (تسلسل JSON + fsync). */
private class BlockingStore : DatabaseStore {
    @Volatile var block = false
    val started = CountDownLatch(1)
    val release = CountDownLatch(1)
    override fun load(): Database? = null
    override fun save(db: Database) {
        if (!block) return
        started.countDown()
        release.await(10, TimeUnit.SECONDS)
    }
}

class AppModelThreadingTest {
    @Test
    fun `now never waits for a save in progress`() {
        val store = BlockingStore()
        val m = AppModel.load(store, SystemClock())
        store.block = true
        val saver = thread { m.commit { it.copy(settings = it.settings.copy(shopName = "محل")) } }
        assertTrue(store.started.await(5, TimeUnit.SECONDS), "الحفظ لم يبدأ")

        // الواجهة تطلب طابعاً جديداً عند كل حفظ نموذج؛ يجب ألا تتجمّد خلف حفظ ثقيل جارٍ في الخلفية
        val done = CountDownLatch(1)
        thread {
            m.now()
            m.setClockOffset(5)
            m.now()
            done.countDown()
        }
        assertTrue(done.await(2, TimeUnit.SECONDS), "now() انتظرت حفظاً جارياً")

        store.release.countDown()
        saver.join(5_000)
    }

    @Test
    fun `stamps keep increasing across threads`() {
        val m = AppModel.load(BlockingStore(), SystemClock())
        val seen = java.util.Collections.synchronizedList(ArrayList<Long>())
        val workers = List(4) { thread { repeat(500) { seen += m.now() } } }
        workers.forEach { it.join() }
        assertEquals(2_000, seen.size)
        assertEquals(2_000, seen.toSet().size, "طوابع مكررة")
    }

    @Test
    fun `warm precomputes the heavy derived values once`() {
        val m = AppModel.load(BlockingStore(), SystemClock())
        m.commit { SampleData.addTo(it, m.now(), m.clock.today()) }
        val s = m.state.value
        assertSame(s, s.warm())
        // بعد التسخين تعيد كل قراءة النسخة المحسوبة نفسها (لا إعادة حساب أثناء الرسم)
        assertSame(s.dashboard, s.dashboard)
        assertSame(s.accounts, s.accounts)
        assertSame(s.trailerReports, s.trailerReports)
        assertEquals(s.accounts.size, s.activeCustomers.size)
    }
}
