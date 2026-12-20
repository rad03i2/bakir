namespace Makhzan.Presentation.Services;

/// <summary>
/// مفاتيح أصوات التطبيق. لكل مفتاح ملف صوتي بالاسم نفسه (<see cref="Id"/>) مولَّد بـ design/sounds/generate.py ويتشاركه التطبيقان.
/// <see cref="Priority"/> أهمية الصوت (الأعلى لا يقطعه الأدنى)، و<see cref="DurationMs"/> مدته، و<see cref="Volume"/> مستواه النسبي (0..1).
/// مطابق لـ SoundCue في Kotlin (نفس الأسماء والقيم؛ يفحصه اختبار).
/// </summary>
public sealed record SoundCue(string Id, int Priority, int DurationMs, float Volume = 1f)
{
    /// <summary>نقرة عامة على أي زر أو بطاقة.</summary>
    public static readonly SoundCue Tap = new("tap", 0, 55, 0.6f);

    /// <summary>اختيار من مجموعة (قرص فلترة، مفتاح مقسّم).</summary>
    public static readonly SoundCue Select = new("select", 0, 70, 0.6f);

    /// <summary>تبديل الصفحة في القائمة.</summary>
    public static readonly SoundCue Tab = new("tab", 0, 160, 0.6f);

    /// <summary>فتح نافذة.</summary>
    public static readonly SoundCue Open = new("open", 1, 200, 0.9f);

    /// <summary>إغلاق نافذة.</summary>
    public static readonly SoundCue Close = new("close", 1, 180, 0.9f);

    /// <summary>تشغيل مفتاح.</summary>
    public static readonly SoundCue On = new("on", 1, 140, 0.6f);

    /// <summary>إيقاف مفتاح.</summary>
    public static readonly SoundCue Off = new("off", 1, 140, 0.6f);

    /// <summary>بدء التحديث اليدوي (F5 أو سحب الشاشة).</summary>
    public static readonly SoundCue Refresh = new("refresh", 1, 220);

    /// <summary>اكتملت المزامنة.</summary>
    public static readonly SoundCue Synced = new("synced", 2, 500);

    /// <summary>نجاح عملية (حفظ، تحديث، تغيير).</summary>
    public static readonly SoundCue Success = new("success", 3, 970);

    /// <summary>إضافة سجل جديد (منتج، زبون، حركة، تريلة).</summary>
    public static readonly SoundCue Add = new("add", 3, 850);

    /// <summary>تسجيل تسديد من زبون.</summary>
    public static readonly SoundCue Payment = new("payment", 3, 1100);

    /// <summary>حذف سجل.</summary>
    public static readonly SoundCue Delete = new("delete", 3, 320, 0.8f);

    /// <summary>رفض أو خطأ (لطيف لا مزعج).</summary>
    public static readonly SoundCue Error = new("error", 4, 450, 0.8f);

    /// <summary>تنبيه قبل إجراء حسّاس (تأكيد حذف أو خروج).</summary>
    public static readonly SoundCue Warning = new("warning", 3, 340);

    /// <summary>إشعار وصل من جهاز آخر.</summary>
    public static readonly SoundCue Notify = new("notify", 5, 1750);

    /// <summary>دخول ناجح.</summary>
    public static readonly SoundCue Welcome = new("welcome", 4, 2000);

    /// <summary>تسجيل الخروج.</summary>
    public static readonly SoundCue Logout = new("logout", 3, 1050);

    /// <summary>
    /// اسم ملف العيّنة الصوتية (بلا امتداد) أو null = صامت. عدة مفاتيح تتشارك عيّنة واحدة؛ العيّنات من تطبيق «taha» + صوت الانبثاق القديم.
    /// ويندوز: Assets/Sounds/&lt;file&gt;.wav.
    /// </summary>
    public string? File => Id switch
    {
        "tap" or "select" or "tab" or "on" or "off" => "touch",
        "open" => "open",
        "success" or "payment" => "payment_success",
        "add" => "subscriber_added",
        "error" or "delete" => "payment_failed",
        "notify" => "notification",
        _ => null,
    };

    /// <summary>كل الأصوات بترتيب Kotlin نفسه.</summary>
    public static IReadOnlyList<SoundCue> All { get; } =
        [Tap, Select, Tab, Open, Close, On, Off, Refresh, Synced, Success, Add, Payment, Delete, Error, Warning, Notify, Welcome, Logout];

    /// <summary>صوت الرسالة العابرة: الخطأ خطأ، وإلا نجاح ما لم يُحدَّد صوت أدق (إضافة/حذف/تسديد).</summary>
    public static SoundCue ForNotice(bool isError, SoundCue? cue = null) => isError && cue != Warning ? Error : cue ?? Success;
}

/// <summary>مشغّل الأصوات الذي تنفّذه الواجهة (winmm في ويندوز). لا يرمي أبداً: فشل الصوت لا يوقف العمل.</summary>
public interface ISoundPlayer
{
    /// <summary>هل الأصوات مفعّلة (مفتاح «أصوات التطبيق» في المزيد؛ يُحفظ بين التشغيلات).</summary>
    bool Enabled { get; set; }

    /// <summary>يشغّل الصوت إن كانت الأصوات مفعّلة وسمحت به <see cref="SoundGate"/>.</summary>
    void Play(SoundCue cue);
}

/// <summary>مشغّل صامت: للاختبارات والشاشات المعروضة بلا نظام صوت.</summary>
public sealed class NoSounds : ISoundPlayer
{
    public static NoSounds Instance { get; } = new();

    public bool Enabled { get; set; } = true;

    public void Play(SoundCue cue)
    {
    }
}

/// <summary>
/// سياسة التشغيل (مشتركة): تمنع تكرار الصوت نفسه خلال <c>minRepeatMs</c> (ضغطتان في إطار واحد)،
/// وإن كان <c>exclusive</c> (مشغّل يقطع الصوت السابق عند بدء الجديد كـ PlaySound في ويندوز) فلا يقطع صوتاً أهم لم ينتهِ بعد.
/// مطابق لـ SoundGate في Kotlin.
/// </summary>
public sealed class SoundGate(bool exclusive, long minRepeatMs = 35, Func<long>? nowMs = null)
{
    private readonly Func<long> _now = nowMs ?? (() => Environment.TickCount64);
    private readonly Dictionary<SoundCue, long> _last = [];
    private readonly object _lock = new();
    private long _busyUntil;
    private int _busyPriority = -1;

    public bool Allow(SoundCue cue)
    {
        ArgumentNullException.ThrowIfNull(cue);
        lock (_lock)
        {
            var t = _now();
            if (_last.TryGetValue(cue, out var prev) && t - prev < minRepeatMs)
            {
                return false;
            }

            if (exclusive && t < _busyUntil && cue.Priority < _busyPriority)
            {
                return false;
            }

            _last[cue] = t;
            _busyUntil = t + cue.DurationMs;
            _busyPriority = cue.Priority;
            return true;
        }
    }
}
