package com.bakir.makhzan

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import com.bakir.makhzan.presentation.SoundCue
import com.bakir.makhzan.presentation.SoundGate
import com.bakir.makhzan.presentation.SoundPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.EnumMap
import java.util.Random
import java.util.concurrent.ConcurrentHashMap

/**
 * أصوات الواجهة عبر SoundPool (زمن استجابة منخفض ويخلط عدة أصوات معاً). تُحمَّل الملفات (res/raw/snd_*.wav) مرة واحدة عند الإقلاع؛ مفتاح بلا ملف يبقى صامتاً (الموجود حالياً: snd_open فقط).
 * تستعمل خاصية «أصوات النظام» (USAGE_ASSISTANCE_SONIFICATION): تصمت في وضع الصامت/الاهتزاز وتتبع مستوى صوت النظام،
 * ولا تقاطع موسيقى المستخدم. الكتم من داخل التطبيق يُحفظ ويبقى بعد إعادة التشغيل.
 */
class UiSounds(private val context: Context) : SoundPlayer {
    private val prefs = context.getSharedPreferences("ui", Context.MODE_PRIVATE)
    private val _enabled = MutableStateFlow(prefs.getBoolean(KEY_ENABLED, true))

    /** هل الأصوات مفعّلة (مفتاح «أصوات التطبيق» في المزيد). */
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    fun setEnabled(on: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, on).apply()
        _enabled.value = on
    }

    private val gate = SoundGate(exclusive = false) // SoundPool يخلط الأصوات فلا حاجة لحماية الأهم من الأقل
    private val random = Random()
    private val ready = ConcurrentHashMap.newKeySet<Int>()
    private val ids = EnumMap<SoundCue, Int>(SoundCue::class.java)
    // الصوت ثانوي: أي فشل في إنشاء المشغّل أو تحميل ملف يُسكت الأصوات فقط ولا يوقف التطبيق
    private val pool: SoundPool? = try {
        SoundPool.Builder()
            .setMaxStreams(6)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .build()
    } catch (_: RuntimeException) {
        null
    }

    init {
        pool?.let { p ->
            p.setOnLoadCompleteListener { _, id, status -> if (status == 0) ready.add(id) }
            for (cue in SoundCue.entries) {
                try {
                    // الملف اختياري: مفتاح بلا ملف (res/raw/snd_<id>.wav) يبقى صامتاً حتى يُضاف صوته
                    val res = if (cue == SoundCue.Open) R.raw.snd_open else context.resources.getIdentifier("snd_${cue.id}", "raw", context.packageName)
                    if (res != 0) ids[cue] = p.load(context, res, 1)
                } catch (_: RuntimeException) {
                    // ملف تالف: يصمت هذا الصوت وحده
                }
            }
        }
    }

    override fun play(cue: SoundCue) {
        // أصوات الواجهة لا تُسمع والتطبيق في الخلفية (إشعارات النظام لها صوت قناتها الخاص)
        if (!_enabled.value || !AppForeground.visible) return
        val p = pool ?: return
        val id = ids[cue] ?: return
        if (id !in ready || !gate.allow(cue)) return
        // تباين طفيف جداً في طبقة النقرات المتكررة (±3%) كي لا تبدو آلية ومملة
        val rate = if (cue == SoundCue.Tap || cue == SoundCue.Select) 0.97f + random.nextFloat() * 0.06f else 1f
        try {
            p.play(id, cue.volume, cue.volume, cue.priority, 0, rate)
        } catch (_: RuntimeException) {
            // فشل الصوت لا يوقف العمل
        }
    }

    fun release() {
        pool?.release()
    }

    companion object {
        private const val KEY_ENABLED = "sounds"
    }
}
