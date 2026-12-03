package com.bakir.makhzan

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.bakir.makhzan.core.cloud.HttpTransport
import com.bakir.makhzan.core.updates.ReleaseInfo
import com.bakir.makhzan.core.updates.UpdateCheck
import com.bakir.makhzan.core.updates.UpdateChecker
import com.bakir.makhzan.presentation.UpdateService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * تحديث أندرويد: يبحث عن أحدث إصدار على GitHub، ينزّل ملف APK (ويتحقق من بصمته) إلى ذاكرة التخزين المؤقت،
 * ثم يفتح مثبّت النظام عبر FileProvider. إن لم يسمح النظام بالتثبيت من هذا التطبيق يفتح صفحة السماح أولاً.
 * التحديث فوق الإصدار الحالي (نفس المفتاح) يحفظ البيانات.
 */
class AndroidUpdateService(private val context: Context, http: HttpTransport) : UpdateService {
    private val checker = UpdateChecker(http)

    override val currentVersion: String = BuildConfig.VERSION_NAME

    override suspend fun check(): UpdateCheck = checker.check(currentVersion)

    override suspend fun downloadAndInstall(release: ReleaseInfo, onProgress: (Double) -> Unit) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() } // لا نكدّس نسخاً قديمة
        val apk = File(dir, "Makhzan-${release.version}.apk")
        withContext(Dispatchers.IO) { checker.download(release, "android", apk, onProgress) }
        withContext(Dispatchers.Main) { install(apk) }
    }

    private fun install(apk: File) {
        if (!context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
