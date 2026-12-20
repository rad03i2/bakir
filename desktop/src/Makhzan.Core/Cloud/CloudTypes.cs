using Makhzan.Core.Model;

namespace Makhzan.Core.Cloud;

/// <summary>جلسة الدخول (توكنات Supabase Auth).</summary>
public sealed record SessionInfo(string AccessToken, string RefreshToken, long ExpiresAtMs, string UserId, string Email);

/// <summary>إعدادات التذكير في المحل (يضبطها من يملك reminders.manage).</summary>
public sealed record ReminderSettings(
    bool Enabled = false,
    bool AutoSend = false,
    decimal MinBalance = 1,
    int MinDays = 7,
    int RepeatEveryDays = 7,
    int HourLocal = 9,
    string Template = "",
    string StatementTemplate = "",
    string DaysTemplate = "");

public sealed record ReceiptSettings(string Footer = "شكراً لتعاملكم", bool ShowBalance = true);

/// <summary>من أنا: الهوية والصلاحيات والمحل (نتيجة api_me).</summary>
public sealed record MeInfo
{
    public string UserId { get; init; } = "";
    public string Email { get; init; } = "";
    public string FullName { get; init; } = "";
    public string Phone { get; init; } = "";
    /// <summary>manager | supervisor.</summary>
    public string Role { get; init; } = "supervisor";
    public string Preset { get; init; } = "";
    /// <summary>المالك («باكر»): وحده يدير المستخدمين. null = خادم قديم بلا الحقل (يُعامَل كل مدير مالكاً).</summary>
    public bool? IsOwner { get; init; }
    public IReadOnlyList<string> EffectivePermissions { get; init; } = [];
    public string ShopId { get; init; } = "";
    public string ShopName { get; init; } = "المخزن";
    public string ShopPhone { get; init; } = "";
    public string ShopAddress { get; init; } = "";
    public string Timezone { get; init; } = "Asia/Baghdad";
    public ReminderSettings Reminders { get; init; } = new();
    public ReceiptSettings Receipt { get; init; } = new();
    public long ServerMs { get; init; }
    public string MinClientVersion { get; init; } = "0.0.0";

    public bool IsManager => Role == "manager";

    public bool Can(string permission) => EffectivePermissions.Contains(permission);
}

public sealed record DeviceInfo(string DeviceId, string Code);

/// <summary>صفحة سحب: السجلات المتغيرة منذ مؤشر زمني.</summary>
public sealed record PullPage(string ServerTime, bool HasMore, string? NextSince, Database Data);

public sealed record Rejection(string Table, string Id, string Code, string Message, string? Constraint);

public sealed record PushResult(IReadOnlyDictionary<string, int> Applied, IReadOnlyDictionary<string, int> Skipped, IReadOnlyList<Rejection> Rejected);

public sealed record TableStats(int Total, int Active, string Checksum);

public sealed record StatsInfo(IReadOnlyDictionary<string, TableStats> Tables, int? NegativeStockProducts, int? QueuedReminders);

/// <summary>مستخدم في المحل (يراه المدير فقط).</summary>
public sealed record CloudUser
{
    public string Id { get; init; } = "";
    public string Email { get; init; } = "";
    public string FullName { get; init; } = "";
    public string Phone { get; init; } = "";
    public string Role { get; init; } = "supervisor";
    public string Preset { get; init; } = "";
    public IReadOnlyList<string> Permissions { get; init; } = [];
    public IReadOnlyList<string> EffectivePermissions { get; init; } = [];
    public bool Active { get; init; } = true;
    public string? LastSignInAt { get; init; }
    public int Devices { get; init; }

    public bool IsManager => Role == "manager";
}

public sealed record NewUser(
    string Login, string Password, string FullName, string Role, IReadOnlyList<string> Permissions, string Phone = "", string? Preset = null);

public sealed record UserPatch(
    string? FullName = null, string? Phone = null, string? Role = null, IReadOnlyList<string>? Permissions = null,
    string? Preset = null, bool? Active = null);

public sealed record PermissionItem(string Key, string Label);

public sealed record PermissionGroup(string Key, string Label, IReadOnlyList<PermissionItem> Permissions);

public sealed record PermissionPreset(string Key, string Label, IReadOnlyList<string> Permissions);

public sealed record PermissionCatalog(IReadOnlyList<PermissionGroup> Groups, IReadOnlyList<PermissionPreset> Presets);

/// <summary>تعديل إعدادات المحل (الاسم يبقى كما أُنشئ؛ هنا إعدادات التذكير والوصل فقط).</summary>
public sealed record ShopPatch(ReminderSettings? Reminders = null, ReceiptSettings? Receipt = null);

public enum CloudErrorKind
{
    /// <summary>لا اتصال بالخادم (أو مهلة).</summary>
    Network,
    /// <summary>الجلسة منتهية أو غير صالحة (بعد محاولة التجديد).</summary>
    Unauthorized,
    /// <summary>الحساب معطَّل أو ليس عضواً في محل.</summary>
    AccountDisabled,
    /// <summary>الميزة خارج الصلاحية.</summary>
    Forbidden,
    /// <summary>بيانات الدخول خاطئة.</summary>
    BadCredentials,
    /// <summary>طلب غير صالح (إدخال أو خلل).</summary>
    Invalid,
    /// <summary>تعارض (مثل بريد مستعمل).</summary>
    Conflict,
    /// <summary>خطأ من الخادم.</summary>
    Server,
}

public sealed class CloudException(CloudErrorKind kind, string message, string? code = null, int status = 0, Exception? inner = null)
    : Exception(message, inner)
{
    public CloudErrorKind Kind { get; } = kind;
    public string? Code { get; } = code;
    public int Status { get; } = status;

    /// <summary>رسالة عربية مناسبة للمستخدم.</summary>
    public string UserMessage => Kind switch
    {
        CloudErrorKind.Network => "لا يوجد اتصال بالإنترنت أو بالخادم",
        CloudErrorKind.Unauthorized => "انتهت جلسة الدخول، سجّل الدخول من جديد",
        CloudErrorKind.AccountDisabled => "هذا الحساب معطَّل. راجع مدير المحل",
        CloudErrorKind.Forbidden => "ليست لديك صلاحية لهذه العملية",
        CloudErrorKind.BadCredentials => "اسم المستخدم أو كلمة المرور غير صحيحة",
        CloudErrorKind.Conflict => "هذا الاسم مستعمل مسبقاً",
        CloudErrorKind.Invalid => "طلب غير صالح: " + Message,
        _ => "خطأ في الخادم، حاول لاحقاً",
    };
}

/// <summary>مصطلحات الواجهة: الخادم يسمّي «الشاحنات» وللعميل «التريلات» (نصوص الصلاحيات تصل من الخادم).</summary>
internal static class Wording
{
    public static string Fix(string label) =>
        label.Replace("الشاحنات", "التريلات", StringComparison.Ordinal).Replace("شاحنات", "تريلات", StringComparison.Ordinal)
            .Replace("الشاحنة", "التريلة", StringComparison.Ordinal).Replace("شاحنة", "تريلة", StringComparison.Ordinal);
}
