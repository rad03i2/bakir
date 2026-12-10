package com.bakir.makhzan

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** بعد إعادة تشغيل الهاتف أو تحديث التطبيق: إن كان المستخدم مسجَّلاً تبدأ الخدمة الأمامية فتصل الإشعارات دون فتح التطبيق. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if ((intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) && KeystoreSessionStore(context.filesDir).load() != null) {
            SyncService.start(context)
            BackgroundGuard.schedule(context)
        }
    }
}
