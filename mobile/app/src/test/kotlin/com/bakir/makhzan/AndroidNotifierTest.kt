package com.bakir.makhzan

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import org.robolectric.RuntimeEnvironment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** إشعارات النظام: قناة بصوت التطبيق، تجميع بملخص صامت، ووجهة النقر. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidNotifierTest {
    private val context: Application = RuntimeEnvironment.getApplication()
    private val nm: NotificationManager get() = context.getSystemService(NotificationManager::class.java)

    @Before
    fun setUp() {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        AndroidNotifier.clearChanges(context)
    }

    @Test
    fun `the changes channel replaces the old ones`() {
        nm.createNotificationChannel(NotificationChannel("changes", "قديمة", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel("changes_v3", "قديمة", NotificationManager.IMPORTANCE_HIGH))
        AndroidNotifier.ensureChannels(context)

        assertNull(nm.getNotificationChannel("changes"))
        val ch = nm.getNotificationChannel(AndroidNotifier.CHANNEL_CHANGES)
        assertNotNull(ch)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, ch.importance)
        assertNull(nm.getNotificationChannel("changes_v3"))
        assertTrue("صوت القناة snd_notification", ch.sound.toString().endsWith("/${R.raw.snd_notification}"))
        assertTrue(ch.shouldVibrate())
        assertNotNull(nm.getNotificationChannel(AndroidNotifier.CHANNEL_SYNC))
    }

    @Test
    fun `each change is a child notification with one silent summary and tapping carries the target`() {
        AndroidNotifier.change(context, "بيع جديد", "ماء × 3", "customer:c1")
        AndroidNotifier.change(context, "تسديد جديد", "علي: 200,000", "customer:c2")

        val all = shadowOf(nm).allNotifications
        val summary = all.single { it.flags and Notification.FLAG_GROUP_SUMMARY != 0 }
        val children = all.filter { it.flags and Notification.FLAG_GROUP_SUMMARY == 0 }
        assertEquals(2, children.size)
        assertTrue(all.all { it.group == AndroidNotifier.GROUP_CHANGES })
        assertEquals("الملخص لا يُصدر صوتاً (الصوت للأبناء)", Notification.GROUP_ALERT_CHILDREN, summary.groupAlertBehavior)
        // الملخص يعرض آخر التغييرات
        val lines = summary.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)!!.map { it.toString() }
        assertEquals(listOf("تسديد جديد: علي: 200,000", "بيع جديد: ماء × 3"), lines)

        val targets = children.map { shadowOf(it.contentIntent).savedIntent.getStringExtra(AndroidNotifier.EXTRA_TARGET) }.toSet()
        assertEquals(setOf("customer:c1", "customer:c2"), targets)
        assertEquals("", shadowOf(summary.contentIntent).savedIntent.getStringExtra(AndroidNotifier.EXTRA_TARGET))
    }

    @Test
    fun `the summary keeps only the latest lines and opening the app clears everything`() {
        repeat(9) { AndroidNotifier.change(context, "تعديل $it", "", "inventory") }
        val summary = shadowOf(nm).allNotifications.single { it.flags and Notification.FLAG_GROUP_SUMMARY != 0 }
        assertEquals(6, summary.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)!!.size)

        AndroidNotifier.clearChanges(context)
        assertTrue(shadowOf(nm).allNotifications.isEmpty())
    }

    @Test
    fun `without the notifications permission nothing is posted`() {
        shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        AndroidNotifier.change(context, "بيع جديد", "ماء", "")
        assertTrue(shadowOf(nm).allNotifications.isEmpty())
    }
}
