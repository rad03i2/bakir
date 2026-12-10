package com.bakir.makhzan.ui.components

import android.view.MotionEvent
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import com.bakir.makhzan.presentation.NoSounds
import com.bakir.makhzan.presentation.SoundCue
import com.bakir.makhzan.presentation.SoundPlayer

/** مشغّل الأصوات الحالي (صامت افتراضياً: اختبارات الشاشات بلا نظام صوت). */
val LocalSounds = staticCompositionLocalOf<SoundPlayer> { NoSounds }

/**
 * صوت «النقرة الحالية». الأصل أن كل نقرة تُصدر [SoundCue.Tap]؛ والمكوّن الذي يريد صوتاً أدق (تبويب، اختيار، مفتاح)
 * يستدعي [next] داخل معالج نقرته، فيقرؤه خطّاف [tapSounds] في مرور الحدث نفسه ويشغّله بدل النقرة العامة.
 */
class TapCue {
    @Volatile
    private var pending: SoundCue? = null

    @Volatile
    private var muted = false

    fun next(cue: SoundCue) {
        pending = cue
        muted = false
    }

    /** النقرة الحالية بلا صوت (زر يفتح نافذة لها صوت فتحها الخاص). */
    fun mute() {
        pending = null
        muted = true
    }

    fun reset() {
        pending = null
        muted = false
    }

    /** صوت النقرة (null = صامتة). */
    fun take(): SoundCue? {
        val c = if (muted) null else pending ?: SoundCue.Tap
        pending = null
        muted = false
        return c
    }
}

val LocalTapCue = staticCompositionLocalOf { TapCue() }

/**
 * يشغّل صوت النقر لكل ضغطة اكتملت على عنصر قابل للنقر تحت هذا المحيط (أي زر أو بطاقة أو صف) دون تعديل كل موضع نقر:
 * يراقب الحدث في مرحلة Final (بعد أن عالجه الأبناء) فإن وُجد أن الرفع «مُستهلَك» (التقطته نقرة) ولم يتحرك الإصبع
 * أكثر من حد اللمس فهي نقرة لا تمرير. اللمس على فراغ أو التمرير لا يُصدر شيئاً.
 * النوافذ المنفصلة (الأوراق السفلية والحوارات) تحتاج استدعاءه داخل محتواها أيضاً.
 */
@Composable
fun Modifier.tapSounds(): Modifier {
    val sounds = LocalSounds.current
    val cue = LocalTapCue.current
    return pointerInput(sounds, cue) {
        val slop = viewConfiguration.touchSlop
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            cue.reset()
            var moved = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Final)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (event.changes.size > 1 || (change.position - down.position).getDistance() > slop) moved = true
                if (change.changedToUpIgnoreConsumed()) {
                    // إيماءات النظام (الرجوع/الرئيسية من الحافة) تُلغي اللمس (ACTION_CANCEL) فيُرسل Compose حدث «رفع» مُصطنعاً بلا MotionEvent حقيقي: لا صوت له
                    val cancelled = event.motionEvent == null || event.motionEvent?.actionMasked == MotionEvent.ACTION_CANCEL
                    if (!moved && !cancelled && change.isConsumed) cue.take()?.let { sounds.play(it) }
                    break
                }
                if (!change.pressed) break
            }
        }
    }
}
