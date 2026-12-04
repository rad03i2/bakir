package com.bakir.makhzan.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri

/** أفعال النظام: فتح رابط (واتساب أو المتصفح) ونسخ نص إلى الحافظة. */
object Launch {
    /** يفتح الرابط. https://wa.me/… يفتح واتساب مباشرة إن كان مثبّتاً وإلا المتصفح. false إن تعذّر. */
    fun openUrl(context: Context, url: String): Boolean = try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }

    fun copy(context: Context, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("المخزن", text))
    }

    /** يفتح طلب استثناء التطبيق من توفير البطارية (ليبقى متصلاً)، وإلا إعدادات الإشعارات. */
    fun backgroundSettings(context: Context) {
        val pm = context.getSystemService(android.os.PowerManager::class.java)
        val intent = if (!pm.isIgnoringBatteryOptimizations(context.packageName)) {
            Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
        } else {
            Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            context.startActivity(Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
