using CommunityToolkit.Mvvm.ComponentModel;
using Makhzan.Core.Cloud;

namespace Makhzan.Presentation.Sync;

/// <summary>نتيجة تحديث يدوي (F5 أو سحب الشاشة): ما يلزم لإبلاغ المستخدم. مطابق لـ RefreshResult في Kotlin.</summary>
public abstract record RefreshResult
{
    /// <summary>تمت المزامنة؛ <see cref="Changes"/> ما وصل من الآخرين (0 = لا جديد).</summary>
    public sealed record Updated(int Changes) : RefreshResult;

    public sealed record Offline : RefreshResult;

    public sealed record Failed(string Message) : RefreshResult;

    /// <summary>لا جلسة مزامنة بعد (لم يُسجَّل الدخول).</summary>
    public sealed record NotSignedIn : RefreshResult;

    public bool IsError => this is not Updated;

    /// <summary>جملة قصيرة للعرض.</summary>
    public string Text => this switch
    {
        Updated { Changes: > 0 } u => $"تم التحديث — {Display.Num(u.Changes)} تغيير جديد",
        Updated => "البيانات محدَّثة",
        Offline => "لا يوجد اتصال بالإنترنت",
        Failed f => f.Message,
        _ => "سجّل الدخول أولاً",
    };

    /// <summary>يحوّل ناتج دورة مزامنة وحالة العرض بعدها إلى نتيجة.</summary>
    public static RefreshResult From(SyncReport? report, SyncStatus status, string? error) =>
        report is not null ? new Updated(report.Incoming.Count)
        : status == SyncStatus.Offline ? new Offline()
        : new Failed(error ?? "تعذّر التحديث");
}

/// <summary>
/// التحديث اليدوي (F5 أو السحب اللمسي): يشغّل مزامنة واحدة في كل مرة ويُبقي المؤشر ظاهراً حداً أدنى من الوقت (كي لا يومض عند مزامنة
/// سريعة جداً) ثم يُعلن <see cref="Completed"/>. المزامنة التلقائية تبقى لحظية؛ هذا للضرورة فقط. مطابق لـ RefreshController في Kotlin.
/// </summary>
public sealed partial class RefreshController(Func<Task<RefreshResult>> run, SynchronizationContext? ui = null, TimeSpan? minVisible = null, Func<long>? nowMs = null) : ObservableObject
{
    private readonly TimeSpan _minVisible = minVisible ?? TimeSpan.FromMilliseconds(700);
    private readonly Func<long> _now = nowMs ?? (() => Environment.TickCount64);
    private int _running;

    /// <summary>هل التحديث جارٍ (يغذّي مؤشر السحب).</summary>
    [ObservableProperty]
    private bool _refreshing;

    /// <summary>نتيجة كل تحديث بعد انتهائه (للصوت والرسائل)، على مجرى الواجهة.</summary>
    public event Action<RefreshResult>? Completed;

    /// <summary>يبدأ تحديثاً. يُرجع false إن كان هناك تحديث جارٍ (يُتجاهل الطلب).</summary>
    public bool Refresh()
    {
        if (Interlocked.CompareExchange(ref _running, 1, 0) != 0)
        {
            return false;
        }

        Refreshing = true;
        _ = Task.Run(async () =>
        {
            var started = _now();
            RefreshResult result;
            try
            {
                result = await run().ConfigureAwait(false);
            }
            catch (Exception ex) when (ex is not OperationCanceledException)
            {
                result = new RefreshResult.Failed(ex.Message);
            }

            var rest = _minVisible - TimeSpan.FromMilliseconds(_now() - started);
            if (rest > TimeSpan.Zero)
            {
                await Task.Delay(rest).ConfigureAwait(false);
            }

            Post(() =>
            {
                Refreshing = false;
                Interlocked.Exchange(ref _running, 0);
                Completed?.Invoke(result);
            });
        });
        return true;
    }

    private void Post(Action a)
    {
        if (ui is null || SynchronizationContext.Current == ui)
        {
            a();
        }
        else
        {
            ui.Post(_ => a(), null);
        }
    }
}
