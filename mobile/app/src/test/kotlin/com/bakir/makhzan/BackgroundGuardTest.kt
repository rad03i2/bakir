package com.bakir.makhzan

import android.app.job.JobScheduler
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** طبقات إبقاء الإشعارات حيّة خارج التطبيق: المهمة الدورية (15 دقيقة، تبقى بعد إعادة التشغيل) والمنبّه، وإلغاؤهما عند الخروج. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BackgroundGuardTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val jobs get() = ctx.getSystemService(JobScheduler::class.java)

    @Test
    fun `schedule registers one persisted periodic job and is idempotent`() {
        BackgroundGuard.cancel(ctx)
        BackgroundGuard.schedule(ctx)
        BackgroundGuard.schedule(ctx)
        val job = jobs.allPendingJobs.single()
        assertTrue(job.isPeriodic)
        assertTrue(job.isPersisted)
        assertEquals(15 * 60_000L, job.intervalMillis)
        assertEquals(PullJobService::class.java.name, job.service.className)
    }

    @Test
    fun `cancel removes the job`() {
        BackgroundGuard.schedule(ctx)
        BackgroundGuard.cancel(ctx)
        assertTrue(jobs.allPendingJobs.isEmpty())
    }
}
