namespace Makhzan.Presentation.Services;

/// <summary>حوارات التأكيد وعرض نوافذ التحرير (تنفّذها طبقة الواجهة).</summary>
public interface IDialogService
{
    Task<bool> ConfirmAsync(string message, string okText, bool danger = false);

    /// <summary>يعرض نافذة تحرير ويُرجع true إن حُفظ التعديل.</summary>
    Task<bool> ShowEditorAsync(Editors.EditorViewModel editor);
}

public interface INotificationService
{
    /// <summary>رسالة عابرة مع صوتها: الخطأ يُصدر صوت الخطأ، وغيره <paramref name="cue"/> (الافتراضي صوت النجاح).</summary>
    void Show(string message, bool isError = false, SoundCue? cue = null);
}

/// <summary>أفعال النظام: فتح رابط (واتساب) ونسخ نص (تنفّذها طبقة الواجهة).</summary>
public interface ILauncher
{
    /// <summary>يفتح رابطاً في التطبيق/المتصفح الافتراضي. يُرجع false إن تعذّر.</summary>
    Task<bool> OpenUrlAsync(string url);

    Task CopyTextAsync(string text);

    /// <summary>يرسم صورة الوصل وينسخها إلى الحافظة (للصقها في المحادثة بـ Ctrl+V). يُرجع false إن تعذّر.</summary>
    Task<bool> CopyImageAsync(ReceiptCard card);
}

/// <summary>
/// إشعارات النظام (خارج نافذة التطبيق): نافذة منبثقة بويندوز وإشعار أندرويد. تُستدعى عند وصول تغيير من جهاز آخر.
/// <paramref name="target"/> مفتاح الصفحة التي يفتحها النقر على الإشعار (انظر <see cref="NoticeTarget"/>؛ فارغ = الرئيسية).
/// </summary>
public interface ISystemNotifier
{
    void Notify(string title, string body, string target = "");
}

/// <summary>التشغيل مع النظام (ويندوز فقط): يبقى البرنامج في الشريط فتصل الإشعارات.</summary>
public interface IStartupService
{
    bool IsSupported { get; }

    bool IsEnabled { get; }

    void Set(bool enabled);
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
    Customers,
    Trucks,
    Users,
    More,
    FollowUp,
    InventoryTable,
    Reports,
    Activity,
    Chat,
    Bookings,
    Money,
}

public interface INavigator
{
    void GoTo(PageId page);

    /// <summary>يفتح صفحة الزبائن على تفاصيل زبون.</summary>
    void OpenCustomer(string customerId);

    /// <summary>يفتح صفحة التريلات على تفاصيل تريلة.</summary>
    void OpenTruck(string truckId);
    void OpenBooking(string bookingId) => GoTo(PageId.Bookings);
    void OpenCash() => GoTo(PageId.Money);
    void OpenMoney(bool sales) => GoTo(PageId.Money);
}

/// <summary>معلومات للعرض في صفحة «المزيد».</summary>
public sealed record AppInfo(string Version, string DataPath, string Platform = "windows", string DeviceName = "ويندوز");
