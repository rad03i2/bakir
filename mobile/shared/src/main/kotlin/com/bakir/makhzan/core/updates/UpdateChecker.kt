package com.bakir.makhzan.core.updates

import com.bakir.makhzan.core.cloud.HttpTransport
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.security.MessageDigest

/** إصدار منشور على GitHub مع روابط التنزيل لكل منصة. */
data class ReleaseInfo(
    val version: String,
    val tag: String,
    val notes: String,
    val windowsUrl: String?,
    val androidUrl: String?,
    val sumsUrl: String?,
    val pageUrl: String,
) {
    fun urlFor(platform: String): String? = if (platform == "android") androidUrl else windowsUrl
}

data class UpdateCheck(val isNewer: Boolean, val latest: ReleaseInfo?, val current: String)

/** ملف منزَّل تالف أو غير مطابق للبصمة المنشورة. */
class CorruptDownloadException : IOException("الملف المنزَّل تالف أو غير مطابق للبصمة المنشورة")

/**
 * يبحث عن أحدث إصدار على GitHub (Releases) ويقارنه بالحالي، وينزّله مع التحقق من SHA-256 إن وُجد ملف SHA256SUMS.txt.
 * الاختيار: ملف ينتهي بـ «-windows-x64.exe» لويندوز، و«.apk» لأندرويد. مطابق لـ Makhzan.Core.Updates.UpdateChecker.
 */
class UpdateChecker(private val http: HttpTransport, private val repo: String = "rad03i2/bakir") {
    suspend fun check(currentVersion: String): UpdateCheck {
        val res = http.execute(
            "GET", apiUrl(repo),
            mapOf("Accept" to "application/vnd.github+json", "User-Agent" to "Makhzan-Updater"), null,
        )
        if (res.status !in 200..299) throw IOException("GitHub: ${res.status}")
        val latest = parseRelease(res.body)
        return UpdateCheck(latest != null && isNewer(currentVersion, latest.version), latest, currentVersion)
    }

    /** ينزّل الملف إلى [destination] (عبر ملف مؤقت) ويتحقق من SHA-256 إن وُجد ملف المجاميع. */
    fun download(release: ReleaseInfo, platform: String, destination: File, onProgress: (Double) -> Unit = {}) {
        val url = release.urlFor(platform) ?: throw IllegalStateException("لا يوجد ملف لهذه المنصة في الإصدار")
        val expected = release.sumsUrl?.let { findHash(readText(it), url.substringAfterLast('/').substringBefore('?')) }
        destination.absoluteFile.parentFile?.mkdirs()
        val tmp = File(destination.path + ".part")
        val c = openFollowingRedirects(url)
        try {
            val total = c.contentLengthLong
            c.inputStream.use { src ->
                tmp.outputStream().use { dst ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = src.read(buf)
                        if (n <= 0) break
                        dst.write(buf, 0, n)
                        done += n
                        if (total > 0) onProgress(done.toDouble() / total)
                    }
                }
            }
        } finally {
            c.disconnect()
        }
        if (expected != null && !sha256(tmp).equals(expected, ignoreCase = true)) {
            tmp.delete()
            throw CorruptDownloadException()
        }
        if (destination.exists()) destination.delete()
        if (!tmp.renameTo(destination)) throw IOException("تعذّر حفظ الملف المنزَّل")
        onProgress(1.0)
    }

    private fun readText(url: String): String {
        val c = openFollowingRedirects(url)
        return try {
            c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    /** GitHub يعيد توجيه تنزيل الملفات إلى مضيف آخر (https فقط). */
    private fun openFollowingRedirects(start: String): HttpURLConnection {
        var url = start
        repeat(6) {
            require(url.startsWith("https://")) { "رابط غير آمن" }
            val c = java.net.URI(url).toURL().openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 30_000
            c.readTimeout = 60_000
            c.setRequestProperty("User-Agent", "Makhzan-Updater")
            val code = c.responseCode
            if (code in 300..399) {
                url = c.getHeaderField("Location") ?: throw IOException("إعادة توجيه بلا عنوان")
                c.disconnect()
            } else {
                if (code !in 200..299) {
                    c.disconnect()
                    throw IOException("HTTP $code")
                }
                return c
            }
        }
        throw IOException("إعادة توجيه كثيرة")
    }

    companion object {
        fun apiUrl(repo: String) = "https://api.github.com/repos/$repo/releases/latest"

        /** يقارن «0.4.0» و«v0.3.9»: true إن كان [latest] أحدث. المدخل غير الصالح = ليس أحدث. */
        fun isNewer(current: String, latest: String): Boolean {
            val c = parse(current) ?: return false
            val l = parse(latest) ?: return false
            for (i in 0..2) if (l[i] != c[i]) return l[i] > c[i]
            return false
        }

        /** «v1.2.3-beta+5» ← [1,2,3]، و«1.2» ← [1,2,0]. null إن لم يكن رقم إصدار. */
        fun parse(text: String?): IntArray? {
            if (text.isNullOrBlank()) return null
            var t = text.trim().trimStart('v', 'V')
            val cut = t.indexOfFirst { it == '-' || it == '+' || it == ' ' }
            if (cut >= 0) t = t.substring(0, cut)
            val parts = t.split('.')
            if (parts.size !in 2..4) return null
            val nums = parts.map { it.toIntOrNull() ?: return null }
            if (nums.any { it < 0 }) return null
            return intArrayOf(nums[0], nums[1], nums.getOrElse(2) { 0 })
        }

        /** يحلّل رد GitHub «releases/latest». null إن لم يكن إصداراً صالحاً (مسودة أو بلا وسم). */
        fun parseRelease(json: String): ReleaseInfo? {
            val r = try {
                Json.parseToJsonElement(json) as? JsonObject
            } catch (_: Exception) {
                null
            } ?: return null
            val tag = r["tag_name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() } ?: return null
            if (r["draft"]?.jsonPrimitive?.booleanOrNull == true) return null
            var win: String? = null
            var apk: String? = null
            var sums: String? = null
            for (a in r["assets"]?.jsonArray.orEmpty()) {
                val o = a.jsonObject
                val name = o["name"]?.jsonPrimitive?.contentOrNull ?: ""
                val url = o["browser_download_url"]?.jsonPrimitive?.contentOrNull ?: continue
                when {
                    name.endsWith("-windows-x64.exe", ignoreCase = true) -> win = win ?: url
                    name.endsWith(".apk", ignoreCase = true) -> apk = apk ?: url
                    name.equals("SHA256SUMS.txt", ignoreCase = true) -> sums = url
                }
            }
            return ReleaseInfo(
                tag.trimStart('v', 'V'), tag, r["body"]?.jsonPrimitive?.contentOrNull ?: "",
                win, apk, sums, r["html_url"]?.jsonPrimitive?.contentOrNull ?: "",
            )
        }

        /** يقرأ بصمة ملف من محتوى SHA256SUMS.txt (سطر: «بصمة  اسم-الملف»). */
        fun findHash(sums: String, fileName: String): String? {
            for (raw in sums.split('\n')) {
                val line = raw.trim()
                val i = line.indexOf(' ')
                if (i != 64) continue
                val name = line.substring(i).trim().trimStart('*')
                if (name.substringAfterLast('/').equals(fileName, ignoreCase = true)) return line.substring(0, i).lowercase()
            }
            return null
        }

        fun sha256(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { s ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = s.read(buf)
                    if (n <= 0) break
                    md.update(buf, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
