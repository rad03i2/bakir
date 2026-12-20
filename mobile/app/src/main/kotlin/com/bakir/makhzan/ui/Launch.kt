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

    /**
     * يفتح محادثة [phone] (أرقام دولية) في واتساب وصورة الوصل [image] مرفقة والنص [caption] تحتها، فيبقى الضغط على «إرسال» فقط.
     * يستعمل مشاركة الصور مع `jid` (معرّف المحادثة) كي لا تُعرض قائمة جهات الاتصال. يجرّب واتساب العادي ثم الأعمال.
     * false إن لم يكن واتساب مثبّتاً (فيُرجَع إلى رابط wa.me بالنص).
     */
    fun whatsappImage(context: Context, image: java.io.File, caption: String, phone: String): Boolean {
        val uri = try {
            androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.updates", image)
        } catch (_: IllegalArgumentException) {
            return false
        }
        for (pkg in listOf("com.whatsapp", "com.whatsapp.w4b")) {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, caption)
                if (phone.isNotEmpty()) putExtra("jid", "$phone@s.whatsapp.net")
                setPackage(pkg)
                clipData = ClipData.newRawUri("", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(intent)
                return true
            } catch (_: ActivityNotFoundException) {
                // جرّب التطبيق التالي
            }
        }
        return false
    }

    fun sms(context: Context, digits: String, text: String): Boolean = try {
        context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:+$digits")).putExtra("sms_body", text).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) { false }

    fun copy(context: Context, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("المخزن", text))
    }

    /**
     * إعدادات «التشغيل التلقائي/الخلفية» الخاصة بشركات مصنِّعة معروفة (شاومي، هواوي، أوبو، فيفو، سامسونج...): تقتل خدماتٍ لا يستثنيها المستخدم هنا.
     * يجرّب الشاشات المعروفة بالترتيب، وإلا يفتح تفاصيل التطبيق. لا يُضمن وجود أي منها (تتغير بين الإصدارات).
     */
    fun autostartSettings(context: Context) {
        val candidates = listOf(
            "com.miui.securitycenter" to "com.miui.permcenter.autostart.AutoStartManagementActivity",
            "com.huawei.systemmanager" to "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
            "com.huawei.systemmanager" to "com.huawei.systemmanager.optimize.process.ProtectActivity",
            "com.coloros.safecenter" to "com.coloros.safecenter.permission.startup.StartupAppListActivity",
            "com.oppo.safe" to "com.oppo.safe.permission.startup.StartupAppListActivity",
            "com.vivo.permissionmanager" to "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
            "com.iqoo.secure" to "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity",
            "com.samsung.android.lool" to "com.samsung.android.sm.ui.battery.BatteryActivity",
            "com.transsion.phonemaster" to "com.cyin.himgr.autostart.AutoStartActivity",
        )
        for ((pkg, cls) in candidates) {
            try {
                context.startActivity(Intent().setComponent(android.content.ComponentName(pkg, cls)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: Exception) {
                // غير موجودة على هذا الجهاز: التالية
            }
        }
        try {
            context.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            // لا شيء آخر نفعله
        }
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
