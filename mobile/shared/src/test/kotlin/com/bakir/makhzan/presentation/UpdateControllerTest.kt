package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.updates.CorruptDownloadException
import com.bakir.makhzan.core.updates.ReleaseInfo
import com.bakir.makhzan.core.updates.UpdateCheck
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private class FakeService(var latest: ReleaseInfo?, var failCheck: Boolean = false, var failInstall: Exception? = null) : UpdateService {
    override val currentVersion = "0.4.0"
    var installed: ReleaseInfo? = null
    override suspend fun check(): UpdateCheck {
        if (failCheck) throw IOException("x")
        val l = latest
        return UpdateCheck(l != null && com.bakir.makhzan.core.updates.UpdateChecker.isNewer(currentVersion, l.version), l, currentVersion)
    }
    override suspend fun downloadAndInstall(release: ReleaseInfo, onProgress: (Double) -> Unit) {
        failInstall?.let { throw it }
        onProgress(0.5)
        installed = release
        onProgress(1.0)
    }
}

private fun release(v: String) = ReleaseInfo(v, "v$v", "ملاحظات", null, "https://x/a.apk", null, "https://x")

class UpdateControllerTest {
    @Test
    fun `up to date then available then installed`() = runTest {
        val s = FakeService(release("0.4.0"))
        val c = UpdateController(s)
        c.check()
        assertEquals(UpdateState.UpToDate, c.ui.value.state)
        assertEquals("أنت تستعمل أحدث إصدار", c.ui.value.message)
        s.latest = release("0.5.0")
        c.check()
        assertTrue(c.ui.value.isAvailable)
        assertEquals("0.5.0", c.ui.value.latestVersion)
        assertEquals("يتوفر إصدار جديد: 0.5.0", c.ui.value.message)
        c.install()
        assertEquals("0.5.0", s.installed?.version)
        assertEquals(1.0, c.ui.value.progress)
    }

    @Test
    fun `errors are reported in arabic`() = runTest {
        val s = FakeService(release("0.5.0"), failCheck = true)
        val c = UpdateController(s)
        c.check()
        assertEquals(UpdateState.Error, c.ui.value.state)
        s.failCheck = false
        c.check()
        s.failInstall = CorruptDownloadException()
        c.install()
        assertEquals("الملف المنزَّل تالف. حاول مجدداً.", c.ui.value.message)
        c.check() // يمكن البحث مجدداً بعد الخطأ
        s.failInstall = IOException("لا اتصال")
        c.install()
        assertTrue(c.ui.value.message.startsWith("تعذّر تنزيل التحديث"))
    }

    @Test
    fun `install does nothing without an available release`() = runTest {
        val s = FakeService(null)
        val c = UpdateController(s)
        c.install()
        assertEquals(UpdateState.Idle, c.ui.value.state)
    }
}
