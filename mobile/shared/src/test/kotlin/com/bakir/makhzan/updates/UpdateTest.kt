package com.bakir.makhzan.updates

import com.bakir.makhzan.core.cloud.HttpResult
import com.bakir.makhzan.core.cloud.HttpTransport
import com.bakir.makhzan.core.updates.UpdateChecker
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UpdateTest {
    private val release = """
        {"tag_name":"v0.4.1","draft":false,"body":"تحسينات","html_url":"https://github.com/rad03i2/bakir/releases/tag/v0.4.1",
         "assets":[{"name":"Makhzan-0.4.1-windows-x64.exe","browser_download_url":"https://dl/Makhzan-0.4.1-windows-x64.exe"},
                   {"name":"Makhzan-0.4.1.apk","browser_download_url":"https://dl/Makhzan-0.4.1.apk"},
                   {"name":"SHA256SUMS.txt","browser_download_url":"https://dl/sums"}]}
    """.trimIndent()

    @Test
    fun `versions compare numerically`() {
        assertTrue(UpdateChecker.isNewer("0.4.0", "0.4.1"))
        assertTrue(UpdateChecker.isNewer("0.4.0", "v0.5.0"))
        assertFalse(UpdateChecker.isNewer("0.4.1", "0.4.1"))
        assertFalse(UpdateChecker.isNewer("0.10.0", "0.9.9"))
        assertTrue(UpdateChecker.isNewer("0.4.0", "1.0"))
        assertFalse(UpdateChecker.isNewer("0.4.0", "abc"))
        assertFalse(UpdateChecker.isNewer("", "0.4.1"))
        assertTrue(UpdateChecker.isNewer("0.4.0", "0.4.1-beta"))
    }

    @Test
    fun `release json is parsed and assets are picked per platform`() {
        val r = assertNotNull(UpdateChecker.parseRelease(release))
        assertEquals("0.4.1", r.version)
        assertEquals("v0.4.1", r.tag)
        assertEquals("https://dl/Makhzan-0.4.1-windows-x64.exe", r.urlFor("windows"))
        assertEquals("https://dl/Makhzan-0.4.1.apk", r.urlFor("android"))
        assertEquals("https://dl/sums", r.sumsUrl)
        assertNull(UpdateChecker.parseRelease("""{"tag_name":"v1","draft":true}"""))
        assertNull(UpdateChecker.parseRelease("{}"))
        assertNull(UpdateChecker.parseRelease("not json"))
        assertNull(UpdateChecker.parseRelease("""{"tag_name":"v1","assets":[{"name":"x.zip","browser_download_url":"u"}]}""")!!.windowsUrl)
    }

    @Test
    fun `sums file lookup`() {
        val sums = "a".repeat(64) + "  Makhzan-0.4.1.apk\r\n" + "B".repeat(64) + " *Makhzan-0.4.1-windows-x64.exe\n"
        assertEquals("a".repeat(64), UpdateChecker.findHash(sums, "Makhzan-0.4.1.apk"))
        assertEquals("b".repeat(64), UpdateChecker.findHash(sums, "makhzan-0.4.1-windows-x64.exe"))
        assertNull(UpdateChecker.findHash(sums, "x.exe"))
    }

    private class Fake(val status: Int, val body: String) : HttpTransport {
        var url = ""
        override suspend fun execute(method: String, url: String, headers: Map<String, String>, body: String?): HttpResult {
            this.url = url
            return HttpResult(status, this.body)
        }
    }

    @Test
    fun `check reports a newer release and calls the github api`() = runTest {
        val http = Fake(200, release)
        val r = UpdateChecker(http).check("0.4.0")
        assertTrue(r.isNewer)
        assertEquals("https://api.github.com/repos/rad03i2/bakir/releases/latest", http.url)
        assertFalse(UpdateChecker(Fake(200, release)).check("0.4.1").isNewer)
    }

    @Test
    fun `check fails on http errors`() = runTest {
        assertFailsWith<java.io.IOException> { UpdateChecker(Fake(403, "{}")).check("0.4.0") }
    }

    @Test
    fun `sha256 of a file`() {
        val f = java.io.File.createTempFile("upd", ".bin")
        try {
            f.writeText("abc")
            assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", UpdateChecker.sha256(f))
        } finally {
            f.delete()
        }
    }
}
