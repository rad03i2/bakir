package com.bakir.makhzan

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.os.SystemClock
import kotlin.concurrent.thread

/**
 * يُبقي وصول الإشعارات خارج التطبيق بعدّة طبقات (لا يوجد Firebase/FCM في هذا المشروع، فالاعتماد على:)
 *  1) الخدمة الأمامية [SyncService] + القناة اللحظية (الأسرع)؛
 *  2) منبّه [KeepAliveReceiver] كل ~4 دقائق (`setAndAllowWhileIdle`: يعمل أثناء Doze) يعيد تشغيل الخدمة ويسحب التغييرات؛
 *  3) مهمة دورية [PullJobService] كل 15 دقيقة (JobScheduler، تبقى بعد إعادة التشغيل) تسحب وتنبّه حتى لو قُتلت العملية؛
 *  4) استثناء التطبيق من توفير البطارية ([isExempt]) كي لا توقف الشبكةُ في Doze ولا تقتل الشركات المصنِّعة الخدمة.
 */
object BackgroundGuard {
    private const val JOB_ID = 4711
    private const val ALARM_REQUEST = 4712
    private const val ALARM_EVERY_MS = 4 * 60_000L
    private const val JOB_EVERY_MS = 15 * 60_000L

    fun isExempt(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true

    /** يجدول المنبّه والمهمة الدورية (يُستدعى بعد الدخول وعند إقلاع التطبيق/الهاتف). آمن للتكرار. */
    fun schedule(context: Context) {
        scheduleAlarm(context)
        val js = context.getSystemService(JobScheduler::class.java) ?: return
        try {
        if (js.getPendingJob(JOB_ID) != null) return
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, PullJobService::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPeriodic(JOB_EVERY_MS)
            .setPersisted(true)
            .build()
            js.schedule(job)
        } catch (_: RuntimeException) {
            // ثانوي: يبقى المنبّه والخدمة
        }
    }

    fun scheduleAlarm(context: Context, delayMs: Long = ALARM_EVERY_MS) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        try {
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + delayMs, alarmIntent(context))
        } catch (_: RuntimeException) {
            // لا نوقف التطبيق لفشل جدولة ثانوية
        }
    }

    fun cancel(context: Context) {
        context.getSystemService(AlarmManager::class.java)?.cancel(alarmIntent(context))
        context.getSystemService(JobScheduler::class.java)?.cancel(JOB_ID)
    }

    private fun alarmIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, ALARM_REQUEST, Intent(context, KeepAliveReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** سحب واحد في الخلفية: ينتظر جاهزية المحرك (بعد إقلاع بارد) ثم يزامن ويمنح الإشعارات لحظة لتُرسَل. false إن لم يكن مسجَّلاً. */
    fun pullBlocking(context: Context): Boolean {
        val app = context.applicationContext as MakhzanApplication
        return app.vm.backgroundPullBlocking()
    }
}

/** منبّه دوري: يعيد جدولة نفسه، يتأكد أن الخدمة الأمامية تعمل، ويسحب التغييرات. */
class KeepAliveReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext
        if (KeystoreSessionStore(app.filesDir).load() == null) return // غير مسجَّل: لا شيء
        BackgroundGuard.scheduleAlarm(app)
        SyncService.start(app)
        val pending = goAsync()
        val wl = app.getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "makhzan:keepalive")
        try { wl?.acquire(30_000L) } catch (e: RuntimeException) { android.util.Log.w("Makhzan", "Wake lock unavailable", e) }
        thread(name = "makhzan-keepalive") {
            try {
                BackgroundGuard.pullBlocking(app)
            } catch (e: Exception) {
                android.util.Log.w("Makhzan", "Background pull failed", e)
            } finally {
                if (wl?.isHeld == true) wl.release()
                pending.finish()
            }
        }
    }
}

/** مهمة JobScheduler دورية (15 دقيقة): تعمل حتى بعد قتل العملية وإعادة التشغيل. */
class PullJobService : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        thread(name = "makhzan-pulljob") {
            try {
                if (KeystoreSessionStore(filesDir).load() != null) {
                    SyncService.start(applicationContext)
                    BackgroundGuard.pullBlocking(applicationContext)
                }
            } catch (e: Exception) {
                android.util.Log.w("Makhzan", "Scheduled pull failed", e)
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true
}
