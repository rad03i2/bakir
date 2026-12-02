namespace Makhzan.Presentation.Services;

public enum FileKind
{
    Csv,
    Json,
}

/// <summary>حوارات التأكيد وعرض نوافذ التحرير (تنفّذها طبقة الواجهة).</summary>
public interface IDialogService
{
    Task<bool> ConfirmAsync(string message, string okText, bool danger = false);

    /// <summary>يعرض نافذة تحرير ويُرجع true إن حُفظ التعديل.</summary>
    Task<bool> ShowEditorAsync(Editors.EditorViewModel editor);
}

/// <summary>حفظ الملفات واختيارها (تنفّذها طبقة الواجهة).</summary>
public interface IFileService
{
    /// <summary>يحفظ نصاً (CSV بترميز UTF-8 مع BOM ليفتح في الإكسل). يُرجع المسار أو null عند الإلغاء.</summary>
    Task<string?> SaveTextAsync(string suggestedName, string content, FileKind kind);

    /// <summary>يفتح نافذة اختيار ملف ويُرجع محتواه نصاً، أو null عند الإلغاء.</summary>
    Task<string?> PickTextAsync();
}

public interface INotificationService
{
    void Show(string message, bool isError = false);
}

public interface IClock
{
    /// <summary>الوقت الحالي بالمللي ثانية (طابع التعديل للمزامنة).</summary>
    long NowMs { get; }

    DateOnly Today { get; }
}

public sealed class SystemClock : IClock
{
    private long _last;

    /// <summary>يضمن أن كل استدعاء يعطي قيمة أكبر من السابقة فيتميّز آخر تعديل دائماً.</summary>
    public long NowMs
    {
        get
        {
            var now = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
            var next = Math.Max(now, _last + 1);
            _last = next;
            return next;
        }
    }

    public DateOnly Today => DateOnly.FromDateTime(DateTime.Today);
}

public enum PageId
{
    Dashboard,
    Inventory,
    Transactions,
    Products,
    More,
}

public interface INavigator
{
    void GoTo(PageId page);
}

/// <summary>معلومات للعرض في صفحة «المزيد».</summary>
public sealed record AppInfo(string Version, string DataPath, string ExportHint);
