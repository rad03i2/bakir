using Makhzan.Core.Model;

namespace Makhzan.Core.Cloud;

/// <summary>عنوان مشروع Supabase والمفتاح العام (publishable) — معرِّفات عامة وليست أسراراً.</summary>
public sealed record CloudConfig(string Url, string Key)
{
    public const string UsernameDomain = "users.makhzan.invalid";

    /// <summary>مشروع الإنتاج. يمكن تجاوزه بمتغيري البيئة MAKHZAN_CLOUD_URL و MAKHZAN_CLOUD_KEY (للاختبار).</summary>
    public static CloudConfig Production { get; } = new(
        Environment.GetEnvironmentVariable("MAKHZAN_CLOUD_URL") ?? "https://lyhmuifjxwuutgnukugf.supabase.co",
        Environment.GetEnvironmentVariable("MAKHZAN_CLOUD_KEY") ?? "sb_publishable_j449jC9kw0dTkUeDY2TN2w_gPrsmOXi");

    /// <summary>اسم المستخدم بلا @ يُحوَّل إلى بريد داخلي (يطابق ما تنشئه دالة admin-users).</summary>
    public static string LoginEmail(string login)
    {
        var l = login.Trim();
        return l.Contains('@', StringComparison.Ordinal) ? l.ToLowerInvariant() : $"{l.ToLowerInvariant()}@{UsernameDomain}";
    }
}

/// <summary>واجهة الخادم السحابي بأنواع قوية. كل الأخطاء تُرمى <see cref="CloudException"/>.</summary>
public interface ICloud
{
    Task<IReadOnlyList<Booking>> SyncBookingsAsync(IReadOnlyList<Booking> pending, CancellationToken ct = default) => Task.FromResult<IReadOnlyList<Booking>>([]);
    Task<StockLimit> SetStockLimitAsync(int limit, CancellationToken ct = default) => throw new NotSupportedException();
    Task<ChatInbox> TeamInboxAsync(string? after, CancellationToken ct = default) => Task.FromResult(new ChatInbox(after ?? "", []));
    Task<IReadOnlyList<TeamMember>> TeamMembersAsync(CancellationToken ct = default) => Task.FromResult<IReadOnlyList<TeamMember>>([]);
    Task<IReadOnlyList<TeamMessage>> TeamMessagesAsync(string? peer, string? before = null, CancellationToken ct = default) => Task.FromResult<IReadOnlyList<TeamMessage>>([]);
    Task SendTeamMessageAsync(string id, string? peer, string body, CancellationToken ct = default) => Task.FromException(new NotSupportedException("Messaging unavailable"));
    Task<IReadOnlyList<ActivityEntry>> ActivityFeedAsync(long? before = null, CancellationToken ct = default) => Task.FromResult<IReadOnlyList<ActivityEntry>>([]);
    Task<MeInfo> MeAsync(CancellationToken ct = default);

    Task<DeviceInfo> RegisterDeviceAsync(string deviceId, string name, string platform, string appVersion, CancellationToken ct = default);

    Task<PullPage> PullAsync(string? since, int limit, CancellationToken ct = default);

    /// <summary>يرفع السجلات المتغيرة (حتى 500 صف). <paramref name="changes"/> يحوي القوائم المرسلة فقط.</summary>
    Task<PushResult> PushAsync(string deviceId, Database changes, CancellationToken ct = default);

    Task<StatsInfo> StatsAsync(CancellationToken ct = default);

    /// <summary>يولّد طابور التذكيرات الآن ويعيد عدد ما أُنشئ.</summary>
    Task<int> GenerateRemindersAsync(bool ignoreRepeat, CancellationToken ct = default);

    Task<IReadOnlyList<CloudUser>> ListUsersAsync(CancellationToken ct = default);

    Task<PermissionCatalog> CatalogAsync(CancellationToken ct = default);

    Task<CloudUser> CreateUserAsync(NewUser user, CancellationToken ct = default);

    Task<CloudUser> UpdateUserAsync(string userId, UserPatch patch, CancellationToken ct = default);

    Task SetPasswordAsync(string userId, string password, CancellationToken ct = default);

    Task UpdateShopAsync(ShopPatch patch, CancellationToken ct = default);
}

/// <summary>تسجيل الدخول والخروج وحفظ الجلسة.</summary>
public interface ICloudAuth
{
    /// <summary>هل توجد جلسة محفوظة (لا يتطلب اتصالاً).</summary>
    bool HasSession { get; }

    string? CurrentEmail { get; }

    Task<SessionInfo> LoginAsync(string login, string password, CancellationToken ct = default);

    Task LogoutAsync();
}

/// <summary>تخزين الجلسة (على ويندوز DPAPI، وفي الاختبارات ذاكرة).</summary>
public interface ISessionStore
{
    SessionInfo? Load();

    void Save(SessionInfo session);

    void Clear();
}

public sealed class MemorySessionStore : ISessionStore
{
    private SessionInfo? _s;

    public SessionInfo? Load() => _s;

    public void Save(SessionInfo session) => _s = session;

    public void Clear() => _s = null;
}
