package com.bakir.makhzan

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/** هل واجهة التطبيق ظاهرة الآن؟ (إن كانت ظاهرة نكتفي بالإشعار الداخلي ولا نُظهر إشعار النظام.) */
object AppForeground {
    @Volatile var visible = false
}

/**
 * إشعارات النظام: قناة «تغييرات المحل» عالية الأهمية بصوت التطبيق (snd_notification) واهتزاز خفيف مزدوج،
 * وقناة صامتة لإشعار الخدمة الأمامية. الإشعارات تُجمَّع في مجموعة واحدة بملخص (آخر التغييرات) كي لا يمتلئ الشريط،
 * والصوت للإشعارات الفردية فقط (لا يتكرر مع الملخص). النقر على إشعار يفتح الصفحة المعنية (زبون، تريلة، الحركات...).
 */
object AndroidNotifier {
    /** صوت القناة يُثبَّت عند إنشائها ولا يتغير بعدها، لذلك القناة الجديدة باسم جديد والقديمة (بصوت النظام) تُحذف. */
    const val CHANNEL_CHANGES = "changes_v4"
    private val CHANNELS_OLD = listOf("changes", "changes_v2", "changes_v3")
    const val CHANNEL_SYNC = "sync"
    const val GROUP_CHANGES = "makhzan.changes"

    /** مفتاح وجهة النقر في Intent (انظر NoticeTarget). */
    const val EXTRA_TARGET = "makhzan.target"
    private const val SUMMARY_ID = 99
    private const val BRAND = 0xFF0F766E.toInt()
    private const val MAX_SUMMARY_LINES = 6
    private var nextId = 100
    private val recent = ArrayDeque<String>()

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        CHANNELS_OLD.forEach { nm.deleteNotificationChannel(it) }
        val sound = Uri.parse("android.resource://${context.packageName}/${R.raw.snd_notification}")
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        nm.createNotificationChannel(NotificationChannel(CHANNEL_CHANGES, "تغييرات المحل", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(sound, attrs)
            description = "إشعار عند إضافة أو تعديل شيء من مدير أو مشرف أو جهاز آخر"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 35, 70, 35)
            enableLights(true)
            lightColor = BRAND
            setShowBadge(true)
        })
        nm.createNotificationChannel(NotificationChannel(CHANNEL_SYNC, "المزامنة اللحظية", NotificationManager.IMPORTANCE_MIN).apply {
            description = "يبقي التطبيق متصلاً لتصلك التغييرات فوراً"
            setShowBadge(false)
        })
    }

    private fun open(context: Context, requestCode: Int, target: String): PendingIntent =
        PendingIntent.getActivity(
            context, requestCode,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra(EXTRA_TARGET, target),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun canPost(context: Context) =
        Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** إشعار تغيير جاء من آخرين. يتطلب إذن الإشعارات على أندرويد 13+ (يُطلب عند فتح التطبيق). [target] مفتاح الصفحة التي يفتحها النقر. */
    fun change(context: Context, title: String, body: String, target: String = "") {
        if (!canPost(context)) return
        ensureChannels(context)
        val nm = context.getSystemService(NotificationManager::class.java)
        val id = synchronized(recent) { nextId++ }
        val n = NotificationCompat.Builder(context, CHANNEL_CHANGES)
            .setSmallIcon(R.drawable.ava_notification)
            .setColor(BRAND)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open(context, id, target))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setShowWhen(true)
            .setWhen(System.currentTimeMillis())
            .setGroup(GROUP_CHANGES)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .build()
        nm.notify(id, n)

        // الملخص: آخر التغييرات في إشعار واحد قابل للتوسيع (يصمت: الصوت للأبناء)
        val lines = synchronized(recent) {
            recent.addFirst(if (body.isEmpty()) title else "$title: $body")
            while (recent.size > MAX_SUMMARY_LINES) recent.removeLast()
            recent.toList()
        }
        val inbox = NotificationCompat.InboxStyle().setBigContentTitle("تغييرات المحل")
        lines.forEach { inbox.addLine(it) }
        nm.notify(
            SUMMARY_ID,
            NotificationCompat.Builder(context, CHANNEL_CHANGES)
                .setSmallIcon(R.drawable.ava_notification)
                .setColor(BRAND)
                .setContentTitle("مخزن ئاڤا")
                .setContentText("تغييرات جديدة في المحل")
                .setStyle(inbox)
                .setContentIntent(open(context, SUMMARY_ID, ""))
                .setAutoCancel(true)
                .setGroup(GROUP_CHANGES)
                .setGroupSummary(true)
                .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
                .build(),
        )
    }

    fun booking(context:Context,title:String,body:String,target:String,id:Int):Boolean{
        if(!canPost(context))return false
        val nm=context.getSystemService(NotificationManager::class.java)
        val channel="bookings_v1"
        val sound=Uri.parse("android.resource://${context.packageName}/${R.raw.snd_notification}")
        nm.createNotificationChannel(NotificationChannel(channel,"مواعيد الحجوزات",NotificationManager.IMPORTANCE_HIGH).apply{
            description="تذكيرات الوصول ومواعيد الحجوزات";enableVibration(true);setSound(sound,AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build())
        })
        nm.notify(id,NotificationCompat.Builder(context,channel).setSmallIcon(R.drawable.ava_notification).setColor(BRAND)
            .setContentTitle(title).setContentText(body).setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open(context,id,target)).setAutoCancel(true).setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH).setGroup("makhzan.bookings").build())
        nm.notify(97,NotificationCompat.Builder(context,channel).setSmallIcon(R.drawable.ava_notification).setContentTitle("الحجوزات")
            .setContentText("مواعيد وطلبات الحجوزات").setGroup("makhzan.bookings").setGroupSummary(true).setSilent(true)
            .setContentIntent(open(context,97,"booking")).setAutoCancel(true).build())
        return true
    }

    /** يمسح إشعارات التغييرات (عند فتح التطبيق: صار المستخدم يرى البيانات المحدَّثة بنفسه). */
    fun clearChanges(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.activeNotifications.filter { it.notification.group == GROUP_CHANGES || it.id == SUMMARY_ID }.forEach { nm.cancel(it.id) }
        synchronized(recent) { recent.clear() }
    }

    fun serviceNotification(context: Context): Notification {
        ensureChannels(context)
        return NotificationCompat.Builder(context, CHANNEL_SYNC)
            .setSmallIcon(R.drawable.ph_cloud_check_fill)
            .setContentTitle("مخزن ئاڤا — المزامنة اللحظية")
            .setContentText("متصل: تصلك التغييرات فوراً")
            .setContentIntent(open(context, 1, ""))
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setSilent(true)
            .build()
    }
}
