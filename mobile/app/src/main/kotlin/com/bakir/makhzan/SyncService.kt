package com.bakir.makhzan

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * خدمة أمامية خفيفة تُبقي عملية التطبيق (والقناة اللحظية) حيّة في الخلفية فتصل التغييرات والإشعارات فوراً حتى والشاشة مغلقة.
 * إشعارها الدائم صامت ومصغَّر. تبدأ بعد الدخول، وتتوقف بتسجيل الخروج، وتعود بعد إعادة تشغيل الهاتف (BootReceiver).
 */
class SyncService : Service() {
    override fun onCreate() {
        super.onCreate()
        try {
            ServiceCompat.startForeground(
                this, 1, AndroidNotifier.serviceNotification(this),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } catch (e: RuntimeException) {
            android.util.Log.w("Makhzan", "Foreground service unavailable", e)
            stopSelf()
            return
        }
        (application as MakhzanApplication).vm // يُنشئ المحرك إن كانت العملية قد بدأت من الخدمة (بعد إعادة التشغيل)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    /** مسح التطبيق من «الأخيرة»: بعض الأجهزة تقتل الخدمة معه، فنطلب من المنبّه إعادة تشغيلها بعد لحظات. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        BackgroundGuard.scheduleAlarm(applicationContext, 2_000L)
        super.onTaskRemoved(rootIntent)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, SyncService::class.java))
            } catch (_: Exception) {
                // قيود الخلفية في أندرويد 12+: تبدأ عند فتح التطبيق التالي
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, SyncService::class.java))
        }
    }
}
