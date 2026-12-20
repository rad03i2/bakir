using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Makhzan.Core.Cloud;
using Makhzan.Presentation.Services;
using System.Globalization;

namespace Makhzan.Presentation.Pages;

public sealed partial class ActivityViewModel(AppModel app, ICloud cloud) : PageViewModel(app)
{
    public BulkObservableCollection<ActivityEntry> Rows { get; } = [];
    [ObservableProperty] private string _status = "";
    [ObservableProperty] private bool _showLog;
    private bool _loading;
    private bool _polling;
    private bool _stopped;
    [RelayCommand] private void Notifications() => ShowLog = false;
    [RelayCommand] private void History() => ShowLog = true;
    [RelayCommand] private Task OlderAsync() => FetchAsync(true);
    [RelayCommand] private Task ReloadAsync() => FetchAsync(false);

    public async Task LoadAsync()
    {
        if (_polling) return;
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
    protected override void Refresh() { }
    private async Task FetchAsync(bool older)
    {
        if (_loading || _stopped) return;
        _loading = true;
        try
        {
            long? before = older && long.TryParse(Rows.LastOrDefault()?.Id, out var id) ? id : null;
            var incoming = await cloud.ActivityFeedAsync(before).ConfigureAwait(true);
            if (_stopped) return;
            Rows.ReplaceAll(incoming.Concat(Rows).DistinctBy(r => r.Id).OrderByDescending(r => long.Parse(r.Id, CultureInfo.InvariantCulture)).ToArray());
            Status = Rows.Count == 0 ? "لا توجد عمليات مسجّلة" : "";
        }
        catch (Exception ex) when (ex is CloudException or NotSupportedException)
        { Status = "تعذّر تحديث السجل. تحقق من الاتصال وتحديث الخادم."; }
        finally { _loading = false; }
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
