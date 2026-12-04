package com.bakir.makhzan

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/** هل واجهة التطبيق ظاهرة الآن؟ (إن كانت ظاهرة نكتفي بالإشعار الداخلي ولا نُظهر إشعار النظام.) */
object AppForeground {
    @Volatile var visible = false
}

/** إشعارات النظام: قناة «تغييرات المحل» عالية الأهمية، وقناة صامتة لإشعار الخدمة الأمامية. */
object AndroidNotifier {
    const val CHANNEL_CHANGES = "changes"
    const val CHANNEL_SYNC = "sync"
    private var nextId = 100

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL_CHANGES, "تغييرات المحل", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "إشعار عند إضافة أو تعديل شيء من مدير أو مشرف أو جهاز آخر"
            enableVibration(true)
        })
        nm.createNotificationChannel(NotificationChannel(CHANNEL_SYNC, "المزامنة اللحظية", NotificationManager.IMPORTANCE_MIN).apply {
            description = "يبقي التطبيق متصلاً لتصلك التغييرات فوراً"
            setShowBadge(false)
        })
    }

    private fun open(context: Context): PendingIntent =
        PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** إشعار تغيير جاء من آخرين. يتطلب إذن الإشعارات على أندرويد 13+ (يُطلب عند فتح التطبيق). */
    fun change(context: Context, title: String, body: String) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        ensureChannels(context)
        val n = NotificationCompat.Builder(context, CHANNEL_CHANGES)
            .setSmallIcon(R.drawable.ph_storefront_fill)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open(context))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(Notification.DEFAULT_ALL)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(nextId++, n)
    }

    fun serviceNotification(context: Context): Notification {
        ensureChannels(context)
        return NotificationCompat.Builder(context, CHANNEL_SYNC)
            .setSmallIcon(R.drawable.ph_cloud_check_fill)
            .setContentTitle("المخزن — المزامنة اللحظية")
            .setContentText("متصل: تصلك التغييرات فوراً")
            .setContentIntent(open(context))
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setSilent(true)
            .build()
    }
}
