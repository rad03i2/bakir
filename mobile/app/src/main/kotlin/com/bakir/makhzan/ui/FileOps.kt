package com.bakir.makhzan.ui

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import java.io.IOException

/** حفظ الملفات في «التنزيلات/Makhzan» ومشاركتها وقراءة ملف مختار (بلا أي صلاحيات: minSdk 29). */
object FileOps {
    private const val FOLDER = "Makhzan"

    /** CSV بترميز UTF-8 مع BOM ليفتح الإكسل العربية صحيحة؛ JSON بلا BOM. */
    fun saveToDownloads(context: Context, name: String, mime: String, text: String, bom: Boolean): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, safeName(name))
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$FOLDER")
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw IOException("تعذّر إنشاء الملف")
        resolver.openOutputStream(uri)?.use { out ->
            if (bom) out.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
            out.write(text.toByteArray(Charsets.UTF_8))
        } ?: throw IOException("تعذّر فتح الملف للكتابة")
        return uri
    }

    fun share(context: Context, uri: Uri, mime: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri("", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "مشاركة النسخة الاحتياطية").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun readText(context: Context, uri: Uri): String =
        context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: throw IOException("تعذّر فتح الملف")

    private fun safeName(name: String): String {
        val n = name.replace('\\', '/').substringAfterLast('/').replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_").trim()
        return if (n.isEmpty() || n == "." || n == "..") "export-${System.currentTimeMillis()}" else n
    }
}
