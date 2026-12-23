using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Makhzan.Core.Cloud;
using Makhzan.Presentation.Services;
using System.Globalization;

namespace Makhzan.Presentation.Pages;

public sealed record ActivityCache(string Owner, ActivityEntry[] Rows);

public sealed partial class ActivityViewModel(AppModel app, ICloud cloud, string dataPath = "", Func<ActivityEntry,Task<bool>>? navigate = null) : PageViewModel(app)
{
    public BulkObservableCollection<ActivityEntry> Rows { get; } = [];
    [ObservableProperty] private string _status = "";
    [ObservableProperty] private bool _showLog;
    [ObservableProperty] private bool _hasMore;
    [ObservableProperty] private string _archive = "";
    public bool HasArchive => Archive.Length > 0;
    partial void OnArchiveChanged(string value) => OnPropertyChanged(nameof(HasArchive));
    private bool _loading;
    private bool _olderQueued;
    private bool _again;
    private bool _polling;
    private bool _stopped;
    private bool _more;
    private string _owner = "";
    private ActivityEntry[] _all = [];
    private readonly string? _cache = Path.IsPathFullyQualified(dataPath)
        ? Path.Combine(Path.GetDirectoryName(dataPath)!, "activity-v1.json") : null;

    internal static string Scope(MeInfo? user) => user is null ? "" :
        string.Join("|", user.ShopId, user.UserId, user.Role, string.Join(",", user.EffectivePermissions.Order(StringComparer.Ordinal)));

    [RelayCommand] private void Notifications() { ShowLog = false; DisplayRows(); }
    [RelayCommand] private void History() { ShowLog = true; DisplayRows(); }
    [RelayCommand] private void CloseArchive() => Archive = "";
    [RelayCommand] private async Task OlderAsync()
    {
        var needPage = ShowLog || _all.Length <= 100;
        History();
        if (needPage) await FetchAsync(true).ConfigureAwait(true);
    }
    [RelayCommand] private Task ReloadAsync() => FetchAsync(false);
    [RelayCommand] private async Task OpenAsync(ActivityEntry? row)
    {
        if (_stopped || row is null || !Rows.Contains(row) || _owner != Scope(App.Me)) return;
        Archive = "";
        if (row.Op != "delete" && row.RowId.Length > 0 && navigate is not null && await navigate(row).ConfigureAwait(true)) return;
        if (_stopped || !Rows.Contains(row)) return;
        var heading = row.Op == "delete" ? "تفاصيل العملية المحذوفة" : "تفاصيل العملية";
        Archive = string.Join(Environment.NewLine, $"{heading}  #{row.Id}", row.Title, row.Detail, row.At);
    }

    private void DisplayRows()
    {
        var visible = ShowLog ? _all : _all.Take(100).ToArray();
        if (!Rows.SequenceEqual(visible)) Rows.ReplaceAll(visible);
        HasMore = _more || !ShowLog && _all.Length > 100;
    }

    public void IdentityChanged()
    {
        var key = Scope(App.Me);
        if (key == _owner || _stopped) return;
        _owner = key;
        _all = [];
        Archive = Status = "";
        _olderQueued = _more = ShowLog = false;
        DisplayRows();
        if (key.Length > 0) Warm();
    }

    public void Warm() => _ = FetchAsync(false);
    public async Task LoadAsync()
    {
        if (_polling) { Warm(); return; }
        _polling = true;
        try
        {
            while (IsActive && !_stopped)
            {
                await FetchAsync(false).ConfigureAwait(true);
                await Task.Delay(6000).ConfigureAwait(true);
            }
        }
        finally { _polling = false; }
    }

    public void Stop() => _stopped = true;
    protected override void Refresh() => IdentityChanged();

    private string _restored = "";
    private async Task FetchAsync(bool older)
    {
        if (_stopped || App.Me is null) return;
        if (older && !_more) return;
        if (_loading) { if (older) _olderQueued = true; else _again = true; return; }
        _loading = true;
        var key = Scope(App.Me);
        bool Current() => !_stopped && key == _owner && key == Scope(App.Me);
        try
        {
            if (_owner != key) IdentityChanged();
            if (_restored != key && _cache is not null)
            {
                _restored = key;
                try
                {
                    if (File.Exists(_cache))
                    {
                        var json = await File.ReadAllTextAsync(_cache).ConfigureAwait(true);
                        var saved = System.Text.Json.JsonSerializer.Deserialize<ActivityCache>(json);
                        if (Current() && saved?.Owner == key && saved.Rows is { Length: > 0 } && _all.Length == 0)
                        {
                            _all = saved.Rows;
                            _more = _all.Length == 100;
                            DisplayRows();
                        }
                    }
                }
                catch (Exception ex) when (ex is IOException or UnauthorizedAccessException or System.Text.Json.JsonException) { }
            }
            if (!Current()) return;
            long? before = older && long.TryParse(_all.LastOrDefault()?.Id, CultureInfo.InvariantCulture, out var id) ? id : null;
            var incoming = await cloud.ActivityFeedAsync(before).ConfigureAwait(true);
            if (!Current()) return;
            // Never jump over unseen events if more than one page arrived while offline.
            var keep = older || (incoming.Count >= 100 && _all.Length > 0 && incoming.Any(r => r.Id == _all[0].Id));
            var combined = (keep ? incoming.Concat(_all) : incoming).DistinctBy(r => r.Id).OrderByDescending(r =>
                long.TryParse(r.Id, CultureInfo.InvariantCulture, out var number) ? number : 0).ToArray();
            var changed = !_all.Take(100).SequenceEqual(combined.Take(100));
            if (older || !keep || _all.Length <= 100) _more = incoming.Count >= 100;
            _all = combined;
            DisplayRows();
            Status = Rows.Count == 0 ? "لا توجد عمليات مسجّلة" : "";
            if (!older && changed && _cache is not null)
            {
                try
                {
                    var text = System.Text.Json.JsonSerializer.Serialize(new ActivityCache(key, [.. _all.Take(100)]));
                    await File.WriteAllTextAsync(_cache + ".tmp", text).ConfigureAwait(true);
                    if (Current()) File.Move(_cache + ".tmp", _cache, true);
                }
                catch (Exception ex) when (ex is IOException or UnauthorizedAccessException) { }
            }
        }
        catch (Exception ex) when (ex is CloudException or NotSupportedException or IOException or System.Text.Json.JsonException or OperationCanceledException or ObjectDisposedException)
        { if (Current()) Status = "تعذّر التحديث الآن  تحقق من الاتصال"; }
        finally
        {
            _loading = false;
            if (_again) { _again = false; Warm(); }
            else if (_olderQueued) { _olderQueued = false; _ = FetchAsync(true); }
        }
    }
}

public sealed record ChatBubble(TeamMessage Message, bool IsMine)
{
    public string Body => Message.Body;
    public bool HasBooking => Message.BookingId.Length > 0;
    public string At => Message.At + (Message.Pending ? " · قيد الإرسال" : "");
    public string Name => IsMine ? "أنت" : Message.Name;
}

public sealed partial class ChatViewModel(AppModel app, ICloud cloud, TeamOutbox outbox, INavigator? nav = null) : PageViewModel(app)
{
    [RelayCommand] private void OpenBooking(ChatBubble? row) { if (row is { HasBooking: true }) nav?.OpenBooking(row.Message.BookingId); }
    public BulkObservableCollection<TeamMember> Members { get; } = [];
    public BulkObservableCollection<ChatBubble> Rows { get; } = [];
    [ObservableProperty] private TeamMember? _selected;
    [ObservableProperty] private string _draft = "";
    [ObservableProperty] private string _status = "";
    [ObservableProperty] private bool _sending;
    private string? _retryId;
    private bool _polling;
    private bool _stopped;
    private bool _loading;
    private bool _initializing;
    private string? _requestedPeer;
    public void OpenPeer(string? peer) { _requestedPeer = peer ?? ""; if (Members.FirstOrDefault(m => m.Id == _requestedPeer) is { } member) { Selected = member; _requestedPeer = null; } }
    private string? Peer => string.IsNullOrEmpty(Selected?.Id) ? null : Selected?.Id;
    public async Task DrainAsync()
    {
        if (App.Me?.UserId is not { } user) return;
        try { await outbox.FlushAsync(user,cloud,() => !_stopped && App.Me?.UserId == user).ConfigureAwait(true); }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException or System.Text.Json.JsonException) { Status = "تعذّر قراءة طابور الرسائل المحلي"; }
    }
    public async Task<ChatInbox?> PollInboxAsync()
    {
        if (_stopped || App.Me?.UserId is not { } user) return null;
        try
        {
            var inbox = await cloud.TeamInboxAsync(outbox.Cursor(user)).ConfigureAwait(true);
            if (_stopped || App.Me?.UserId != user) return null;
            outbox.SetCursor(user,inbox.Cursor);
            return inbox;
        }
        catch (Exception ex) when (ex is CloudException or NotSupportedException or IOException or UnauthorizedAccessException) { return null; }
    }
    private void MergeRows(IEnumerable<TeamMessage> messages)
    {
        IReadOnlyList<TeamMessage> pending = App.Me?.UserId is { } user ? outbox.Pending(user,Peer) : [];
        var merged = messages.Concat(pending).Concat(Rows.Select(r => r.Message).Where(r => !r.Pending)).DistinctBy(m => m.Id)
            .OrderBy(m => m.Cursor,StringComparer.Ordinal).Select(m => new ChatBubble(m,m.Sender==App.Me?.UserId)).ToArray();
        if (!Rows.SequenceEqual(merged)) Rows.ReplaceAll(merged);
    }
    partial void OnDraftChanged(string value) { if (!Sending) _retryId = null; }
    partial void OnSelectedChanged(TeamMember? value)
    {
        if (_initializing) return;
        Rows.Clear();
        if (!Sending) { Draft = ""; _retryId = null; }
        _ = FetchAsync(false);
    }
    public async Task LoadAsync()
    {
        if (_polling) return;
        _polling = true;
        try
        {
            while (IsActive && !_stopped)
            {
                await FetchAsync(false).ConfigureAwait(true);
                await Task.Delay(4000).ConfigureAwait(true);
            }
        }
        finally { _polling = false; }
    }

    public void Stop() => _stopped = true;
    protected override void Refresh() { }
    [RelayCommand] private Task ReloadAsync() => FetchAsync(false);
    [RelayCommand] private Task OlderAsync() => FetchAsync(true);
    private async Task FetchAsync(bool older)
    {
        if (_loading || _stopped || Sending) return;
        _loading = true;
        var target = _requestedPeer ?? Peer;
        try
        {
            if (!older)
            {
                var members = await cloud.TeamMembersAsync().ConfigureAwait(true);
                if (_stopped) return;
                var next = new[] { new TeamMember("", "الفريق", "") }.Concat(members).ToArray();
                if (!Members.SequenceEqual(next))
                {
                    _initializing = true;
                    Members.ReplaceAll(next);
                    Selected = Members.FirstOrDefault(m => m.Id == (target ?? "")) ?? Members[0];
                    if (Peer != target) Rows.Clear();
                    _requestedPeer = null;
                    _initializing = false;
                }
            }
            if (_requestedPeer is { } requested && Members.FirstOrDefault(m => m.Id == requested) is { } peerMember)
            {
                _initializing = true; Selected = peerMember; _initializing = false;
                Rows.Clear(); _requestedPeer = null;
            }
            target = Peer;
            var messages = await cloud.TeamMessagesAsync(target, older ? Rows.FirstOrDefault()?.Message.Cursor : null).ConfigureAwait(true);
            if (_stopped || target != Peer) return;
            MergeRows(messages);
            Status = Rows.Count == 0 ? "ابدأ المحادثة" : "";
        }
        catch (Exception ex) when (ex is CloudException or NotSupportedException)
        { MergeRows([]); Status = "غير متصل — ستُرسل الرسائل المعلّقة تلقائياً."; }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException or System.Text.Json.JsonException)
        { Status = "تعذّر قراءة طابور الرسائل المحلي"; }
        finally { _loading = false; }
    }
    [RelayCommand]
    private async Task SendAsync()
    {
        if (Sending || _stopped || string.IsNullOrWhiteSpace(Draft) || Draft.Length > 2000) return;
        var target = Peer;
        var text = Draft.Trim();
        _retryId ??= Guid.NewGuid().ToString();
        Sending = true;
        try
        {
            if (App.Me?.UserId is not { } user) return;
            outbox.Queue(user,new PendingChat(_retryId,target,text,DateTimeOffset.UtcNow.ToString("o",CultureInfo.InvariantCulture)));
            MergeRows([]);
            await DrainAsync().ConfigureAwait(true);
            Draft = "";
            _retryId = null;
            Status = "";
        }
        catch (Exception ex) when (ex is CloudException or NotSupportedException or IOException or UnauthorizedAccessException or System.Text.Json.JsonException)
        { Status = "تعذّر حفظ الرسالة. النص محفوظ في الحقل، أعد المحاولة."; }
        finally { Sending = false; }
        await FetchAsync(false).ConfigureAwait(true);
    }
}
