using System.Globalization;
using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Makhzan.Core.Cloud;
using Makhzan.Core.Logic;
using Makhzan.Presentation.Services;

namespace Makhzan.Presentation.Sync;

public enum SyncStatus
{
    Idle,
    Syncing,
    Offline,
    Error,
}

/// <summary>
/// يشغّل المزامنة بشكل لحظي: كل تعديل محلي يُرفع فوراً (بعد ~30 مللي ثانية لتجميع التعديلات المتتالية) ثم يُرسَل «إشارة» عبر قناة الوقت الفعلي،
/// وكل إشارة من جهاز آخر تُشغّل سحباً فورياً؛ ودورياً (كل 20 ثانية، وكل 5 ثوانٍ إن انقطع الوقت الفعلي) سحبٌ احتياطي.
/// يحوّل أخطاء الشبكة إلى حالة «غير متصل» دون إزعاج (التعديلات محفوظة وتُرفع لاحقاً)، ويُطلق <see cref="AuthLost"/> عند انتهاء الجلسة أو تعطيل الحساب،
/// و<see cref="ChangesReceived"/> بما وصل من الآخرين (للإشعارات).
/// </summary>
public sealed partial class SyncCoordinator : ObservableObject, IDisposable
{
    private readonly SyncEngine _engine;
    private readonly AppModel _app;
    private readonly INotificationService _notify;
    private readonly SynchronizationContext? _ui;
    private readonly TimeSpan _debounce;
    private readonly TimeSpan _period;
    private readonly Func<string, RealtimeClient?>? _realtimeFactory;
    private readonly Func<string> _userName;
    private readonly object _gate = new();
    private CancellationTokenSource? _cts;
    private RealtimeClient? _realtime;
    private bool _wantPush;
    private bool _wantPull;
    private bool _pumping;
    private string? _lastBy;
    private long _lastByAt;
    private (SyncStatus Status, string? Error) _lastFailure = (SyncStatus.Idle, null);

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(StatusText), nameof(IsSyncing), nameof(Icon), nameof(IsDisconnected))]
    private SyncStatus _status = SyncStatus.Idle;

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(StatusText))]
    private int _pending;

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(StatusText), nameof(LastSyncText))]
    private long _lastSyncMs;

    [ObservableProperty]
    private string? _lastError;

    [ObservableProperty]
    private bool _isLive;

    public SyncCoordinator(
        SyncEngine engine, AppModel app, INotificationService notify, SynchronizationContext? ui = null, TimeSpan? debounce = null, TimeSpan? period = null,
        Func<string, RealtimeClient?>? realtimeFactory = null, Func<string>? userName = null)
    {
        _engine = engine;
        _app = app;
        _notify = notify;
        _ui = ui;
        _debounce = debounce ?? TimeSpan.FromMilliseconds(30);
        _period = period ?? TimeSpan.FromSeconds(20);
        _realtimeFactory = realtimeFactory;
        _userName = userName ?? (() => app.Me?.FullName ?? "");
        _lastSyncMs = app.Sync.LastSyncMs;
        _pending = app.Sync.PendingCount;
    }

    /// <summary>الجلسة انتهت أو عُطِّل الحساب: يجب العودة لشاشة الدخول.</summary>
    public event Action<CloudException>? AuthLost;

    /// <summary>وصل من الآخرين سجلات جديدة/معدَّلة (ومن غيّرها إن عُرف) — تُحوَّل إلى إشعارات.</summary>
    public event Action? ActivityChanged;
    public event Action<IReadOnlyList<RecordChange>, string?>? ChangesReceived;

    public bool IsDisconnected => Status is SyncStatus.Offline or SyncStatus.Error;

    public bool IsSyncing => Status == SyncStatus.Syncing;

    public string Icon => Status switch
    {
        SyncStatus.Syncing => "arrows-clockwise",
        SyncStatus.Offline => "cloud-slash",
        SyncStatus.Error => "warning-circle",
        _ => Pending > 0 ? "cloud-arrow-up" : "cloud-check",
    };

    public string LastSyncText => LastSyncMs == 0
        ? "لم تتم مزامنة بعد"
        : DateTimeOffset.FromUnixTimeMilliseconds(LastSyncMs).LocalDateTime.ToString("yyyy-MM-dd HH:mm", CultureInfo.InvariantCulture);

    public string StatusText => Status switch
    {
        SyncStatus.Syncing => "جارٍ المزامنة…",
        SyncStatus.Offline => Pending > 0 ? $"غير متصل — {Display.Num(Pending)} تعديل سيُرفع عند عودة الاتصال" : "تعذّر الاتصال بالسحابة — البيانات محفوظة محلياً",
        SyncStatus.Error => LastError ?? "تعذّرت المزامنة",
        _ => Pending > 0 ? $"{Display.Num(Pending)} تعديل بانتظار الرفع" : IsLive ? "متزامن لحظياً" : "متزامن مع السحابة",
    };

    partial void OnIsLiveChanged(bool value) => OnPropertyChanged(nameof(StatusText));

    public SyncEngine Engine => _engine;

    /// <summary>يبدأ: مزامنة كاملة أولى (هوية وصلاحيات)، ثم الاتصال بقناة الوقت الفعلي، ثم الدورة اللحظية.</summary>
    public void Start()
    {
        Stop();
        _cts = new CancellationTokenSource();
        var token = _cts.Token;
        _app.Changed += OnAppChanged;
        _ = Task.Run(async () =>
        {
            await SyncNowAsync().ConfigureAwait(false);
            ConnectRealtime();
            while (!token.IsCancellationRequested)
            {
                try
                {
                    await Task.Delay(_realtime?.IsConnected == true && Status != SyncStatus.Offline ? _period : TimeSpan.FromSeconds(Math.Min(5, _period.TotalSeconds)), token).ConfigureAwait(false);
                }
                catch (OperationCanceledException)
                {
                    break;
                }

                if (_realtime is null)
                {
                    ConnectRealtime();
                }

                Request(push: false, pull: true);
            }
        }, token);
    }

    /// <summary>يتصل بقناة المحل عند معرفة معرّفه (من هوية محفوظة أو بعد أول مزامنة).</summary>
    private void ConnectRealtime()
    {
        if (_realtime is not null || _realtimeFactory is null || _app.Me?.ShopId is not { Length: > 0 } shop)
        {
            return;
        }

        var rt = _realtimeFactory(shop);
        if (rt is null)
        {
            return;
        }

        _realtime = rt;
        rt.Signal += OnSignal;
        rt.ConnectionChanged += live =>
        {
            Post(() => IsLive = live);
            if (live)
            {
                Request(push: false, pull: true); // اللحاق بما فات أثناء الانقطاع
            }
        };
        rt.Start();
    }

    private void OnSignal(RealtimeSignal signal)
    {
        lock (_gate)
        {
            _lastBy = signal.By.Length > 0 ? signal.By : null;
            _lastByAt = Environment.TickCount64;
        }

        Request(push: false, pull: true);
    }

    public void Stop()
    {
        _app.Changed -= OnAppChanged;
        _cts?.Cancel();
        _cts?.Dispose();
        _cts = null;
        var rt = _realtime;
        _realtime = null;
        if (rt is not null)
        {
            rt.Signal -= OnSignal;
            _ = rt.StopAsync();
            Post(() => IsLive = false);
        }
    }

    public void Dispose()
    {
        Stop();
        _engine.Dispose();
    }

    private void OnAppChanged()
    {
        var p = _app.Sync.PendingCount;
        Post(() => Pending = p);
        if (p > 0)
        {
            RequestSoon();
        }
    }

    /// <summary>يجدول رفعاً بعد تأخير قصير جداً (تتجمّع التعديلات المتتالية في دورة واحدة).</summary>
    public void RequestSoon()
    {
        _ = Task.Run(async () =>
        {
            if (_debounce > TimeSpan.Zero)
            {
                await Task.Delay(_debounce).ConfigureAwait(false);
            }

            Request(push: true, pull: false);
        });
    }

    /// <summary>يطلب دورة سريعة. الطلبات المتزامنة تُدمج في تشغيل واحد متسلسل.</summary>
    private void Request(bool push, bool pull)
    {
        lock (_gate)
        {
            _wantPush |= push;
            _wantPull |= pull;
            if (_pumping)
            {
                return;
            }

            _pumping = true;
        }

        _ = Task.Run(PumpAsync);
    }

    private async Task PumpAsync()
    {
        while (true)
        {
            bool push, pull;
            lock (_gate)
            {
                push = _wantPush;
                pull = _wantPull;
                _wantPush = _wantPull = false;
                if (!push && !pull)
                {
                    _pumping = false;
                    return;
                }
            }

            await RunCycleAsync(full: false, fast: true, pull: pull).ConfigureAwait(false);
        }
    }

    private void Post(Action a)
    {
        if (_ui is null || SynchronizationContext.Current == _ui)
        {
            a();
        }
        else
        {
            _ui.Post(_ => a(), null);
        }
    }

    /// <summary>سحب فوري سريع (عند العودة للنافذة مثلاً).</summary>
    public void PullNow() => Request(push: false, pull: true);

    [RelayCommand]
    private async Task SyncAsync() => await SyncNowAsync().ConfigureAwait(true);

    [RelayCommand]
    private async Task FullResyncAsync() => await SyncNowAsync(full: true).ConfigureAwait(true);

    /// <summary>مزامنة كاملة الآن (هوية وصلاحيات وبصمة). يُرجع التقرير أو null عند الفشل (الحالة والخطأ في الخصائص).</summary>
    public Task<SyncReport?> SyncNowAsync(bool full = false) => RunCycleAsync(full, fast: false, pull: true);

    /// <summary>
    /// تحديث يدوي (F5/السحب): مزامنة الآن ونتيجتها للمستخدم. سبب الفشل يُلتقط في مجرى المزامنة نفسه
    /// (خصائص الحالة تُحدَّث على مجرى الواجهة لاحقاً فلا يُعتمد عليها هنا).
    /// </summary>
    public async Task<RefreshResult> RefreshAsync()
    {
        var report = await SyncNowAsync().ConfigureAwait(false);
        return RefreshResult.From(report, _lastFailure.Status, _lastFailure.Error);
    }

    private async Task<SyncReport?> RunCycleAsync(bool full, bool fast, bool pull)
    {
        var showBusy = !fast || _app.Sync.PendingCount > 0;
        if (showBusy)
        {
            Post(() => Status = SyncStatus.Syncing);
        }

        try
        {
            var report = fast ? await _engine.SyncFastAsync(pull).ConfigureAwait(false) : await _engine.SyncAsync(full).ConfigureAwait(false);
            Post(() =>
            {
                LastError = null;
                Status = SyncStatus.Idle;
                LastSyncMs = _app.Sync.LastSyncMs;
                if (report.Pushed > 0 || report.Incoming.Count > 0) ActivityChanged?.Invoke();
                Pending = _app.Sync.PendingCount;
            });
            if (report.Pushed > 0 && _realtime is { } rt)
            {
                _ = rt.BroadcastAsync(_userName(), report.Pushed); // أعلِم الأجهزة الأخرى فوراً
            }

            if (!fast)
            {
                ConnectRealtime();
            }

            if (report.Incoming.Count > 0)
            {
                string? by;
                lock (_gate)
                {
                    by = Environment.TickCount64 - _lastByAt < 60_000 ? _lastBy : null;
                }

                Post(() => ChangesReceived?.Invoke(report.Incoming, by));
            }

            if (report.Rejected.Count > 0)
            {
                Post(() => _notify.Show($"رفض الخادم {Display.Num(report.Rejected.Count)} تعديل (خارج صلاحياتك) وأُعيدت نسخة الخادم", isError: true));
            }

            return report;
        }
        catch (CloudException ex) when (ex.Kind == CloudErrorKind.Network)
        {
            _lastFailure = (SyncStatus.Offline, null);
            Post(() =>
            {
                Status = SyncStatus.Offline;
                Pending = _app.Sync.PendingCount;
            });
        }
        catch (CloudException ex) when (ex.Kind is CloudErrorKind.Unauthorized or CloudErrorKind.AccountDisabled)
        {
            _lastFailure = (SyncStatus.Error, ex.UserMessage);
            Post(() =>
            {
                Status = SyncStatus.Error;
                LastError = ex.UserMessage;
                AuthLost?.Invoke(ex);
            });
        }
        catch (CloudException ex)
        {
            _lastFailure = (SyncStatus.Error, ex.UserMessage);
            Post(() =>
            {
                Status = SyncStatus.Error;
                LastError = ex.UserMessage;
            });
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException or InvalidOperationException or System.Text.Json.JsonException)
        {
            _lastFailure = (SyncStatus.Error, "خطأ غير متوقع في المزامنة: " + ex.Message);
            Post(() =>
            {
                Status = SyncStatus.Error;
                LastError = "خطأ غير متوقع في المزامنة: " + ex.Message;
            });
        }

        return null;
    }
}
