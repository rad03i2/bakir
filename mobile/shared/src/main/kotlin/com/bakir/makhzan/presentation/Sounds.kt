package com.bakir.makhzan.presentation

/**
 * مفاتيح أصوات التطبيق. لكل مفتاح ملف صوتي بالاسم نفسه [id] (مولَّد بـ design/sounds/generate.py ويتشاركه التطبيقان).
 * [priority] أهمية الصوت (الأعلى لا يقطعه الأدنى)، و[durationMs] مدته، و[volume] مستواه النسبي (0..1) فوق مستوى الملف نفسه.
 * مطابق لـ Makhzan.Presentation.Sounds.SoundCue في C# (نفس الأسماء والقيم؛ يفحصه اختبار).
 */
enum class SoundCue(val id: String, val priority: Int, val durationMs: Int, val volume: Float = 1f) {
    /** نقرة عامة على أي زر أو بطاقة. */
    Tap("tap", 0, 55, 0.6f),

    /** اختيار من مجموعة (قرص فلترة، مفتاح مقسّم). */
    Select("select", 0, 70, 0.6f),

    /** تبديل التبويب السفلي. */
    Tab("tab", 0, 160, 0.6f),

    /** فتح نافذة أو ورقة سفلية. */
    Open("open", 1, 200, 0.9f),

    /** إغلاق نافذة. */
    Close("close", 1, 180, 0.9f),

    /** تشغيل مفتاح (Switch/Checkbox). */
    On("on", 1, 140, 0.6f),

    /** إيقاف مفتاح. */
    Off("off", 1, 140, 0.6f),

    /** بدء التحديث اليدوي (سحب الشاشة). */
    Refresh("refresh", 1, 220),

    /** اكتملت المزامنة. */
    Synced("synced", 2, 500),

    /** نجاح عملية (حفظ، تحديث، تغيير). */
    Success("success", 3, 970),

    /** إضافة سجل جديد (منتج، زبون، حركة، تريلة). */
    Add("add", 3, 850),

    /** تسجيل تسديد من زبون. */
    Payment("payment", 3, 1100),

    /** حذف سجل. */
    Delete("delete", 3, 320, 0.8f),

    /** رفض أو خطأ (لطيف لا مزعج). */
    Error("error", 4, 450, 0.8f),

    /** تنبيه قبل إجراء حسّاس (تأكيد حذف أو خروج). */
    Warning("warning", 3, 340),

    /** إشعار وصل من جهاز آخر. */
    Notify("notify", 5, 1750),

    /** دخول ناجح. */
    Welcome("welcome", 4, 2000),

    /** تسجيل الخروج. */
    Logout("logout", 3, 1050),
    ;

    /**
     * اسم ملف العيّنة الصوتية (بلا امتداد) لهذا المفتاح، أو null = صامت. عدة مفاتيح تتشارك عيّنة واحدة؛ العيّنات من تطبيق «taha» + صوت الانبثاق القديم.
     * أندرويد: res/raw/snd_<file>.wav، وويندوز: Assets/Sounds/<file>.wav.
     */
    val file: String?
        get() = when (this) {
            Tap, Select, Tab, On, Off -> "touch"
            Open -> "open"
            Success, Payment -> "payment_success"
            Add -> "subscriber_added"
            Error, Delete -> "payment_failed"
            Notify -> "notification"
            else -> null
        }

    companion object {
        /** صوت الرسالة العابرة: الخطأ خطأ، وإلا نجاح ما لم يُحدَّد صوت أدق (إضافة/حذف/تسديد). */
        fun forNotice(isError: Boolean, cue: SoundCue? = null): SoundCue = if (isError && cue != Warning) Error else cue ?: Success
    }
}

/** مشغّل الأصوات الذي تنفّذه كل منصة (SoundPool في أندرويد، winmm في ويندوز). */
interface SoundPlayer {
    /** يشغّل الصوت إن كانت الأصوات مفعّلة وسمحت به [SoundGate]. لا يرمي أبداً (فشل الصوت لا يوقف العمل). */
    fun play(cue: SoundCue)
}

/** مشغّل صامت: للاختبارات والشاشات المعروضة بلا نظام صوت. */
object NoSounds : SoundPlayer {
    override fun play(cue: SoundCue) = Unit
}

/**
 * سياسة التشغيل (مشتركة): تمنع تكرار الصوت نفسه خلال [minRepeatMs] (ضغطتان متتاليتان في إطار واحد)،
 * وإن كان [exclusive] (مشغّل يقطع الصوت السابق عند بدء الجديد كـ PlaySound في ويندوز) فلا يقطع صوتاً أهم لم ينتهِ بعد.
 * أما أندرويد فيخلط الأصوات معاً ([exclusive] = false).
 */
class SoundGate(private val exclusive: Boolean, private val minRepeatMs: Long = 35, private val nowMs: () -> Long = System::currentTimeMillis) {
    private var busyUntil = 0L
    private var busyPriority = -1
    private val last = HashMap<SoundCue, Long>()

    @Synchronized
    fun allow(cue: SoundCue): Boolean {
        val t = nowMs()
        val prev = last[cue]
        if (prev != null && t - prev < minRepeatMs) return false
        if (exclusive && t < busyUntil && cue.priority < busyPriority) return false
        last[cue] = t
        busyUntil = t + cue.durationMs
        busyPriority = cue.priority
        return true
    }
}
