using System.Globalization;
using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Makhzan.Core.Cloud;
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
/// يشغّل المزامنة تلقائياً: عند كل تعديل محلي (بتأخير قصير لتجميع التعديلات)، ودورياً كل 30 ثانية، وعند الطلب.
/// يحوّل أخطاء الشبكة إلى حالة «غير متصل» دون إزعاج المستخدم (التعديلات محفوظة وتُرفع لاحقاً)،
/// ويُطلق <see cref="AuthLost"/> عند انتهاء الجلسة أو تعطيل الحساب.
/// </summary>
public sealed partial class SyncCoordinator : ObservableObject, IDisposable
{
    private readonly SyncEngine _engine;
    private readonly AppModel _app;
    private readonly INotificationService _notify;
    private readonly SynchronizationContext? _ui;
    private readonly TimeSpan _debounce;
    private readonly TimeSpan _period;
    private CancellationTokenSource? _cts;
    private int _debouncing;

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(StatusText), nameof(IsSyncing), nameof(Icon))]
    private SyncStatus _status = SyncStatus.Idle;

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(StatusText))]
    private int _pending;

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(StatusText), nameof(LastSyncText))]
    private long _lastSyncMs;

    [ObservableProperty]
    private string? _lastError;

    public SyncCoordinator(SyncEngine engine, AppModel app, INotificationService notify, SynchronizationContext? ui = null, TimeSpan? debounce = null, TimeSpan? period = null)
    {
        _engine = engine;
        _app = app;
        _notify = notify;
        _ui = ui;
        _debounce = debounce ?? TimeSpan.FromMilliseconds(1500);
        _period = period ?? TimeSpan.FromSeconds(30);
        _lastSyncMs = app.Sync.LastSyncMs;
        _pending = app.Sync.PendingCount;
    }

    /// <summary>الجلسة انتهت أو عُطِّل الحساب: يجب العودة لشاشة الدخول.</summary>
    public event Action<CloudException>? AuthLost;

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
        SyncStatus.Offline => Pending > 0 ? $"غير متصل — {Display.Num(Pending)} تعديل سيُرفع عند عودة الاتصال" : "غير متصل — تعمل على نسخة هذا الجهاز",
        SyncStatus.Error => LastError ?? "تعذّرت المزامنة",
        _ => Pending > 0 ? $"{Display.Num(Pending)} تعديل بانتظار الرفع" : "متزامن مع السحابة",
    };

    public SyncEngine Engine => _engine;

    /// <summary>يبدأ المزامنة الدورية ويراقب التعديلات المحلية. يزامن فوراً أول مرة.</summary>
    public void Start()
    {
        Stop();
        _cts = new CancellationTokenSource();
        var token = _cts.Token;
        _app.Changed += OnAppChanged;
        _ = Task.Run(async () =>
        {
            await SyncNowAsync().ConfigureAwait(false);
            using var timer = new PeriodicTimer(_period);
            try
            {
                while (await timer.WaitForNextTickAsync(token).ConfigureAwait(false))
                {
                    await SyncNowAsync().ConfigureAwait(false);
                }
            }
            catch (OperationCanceledException)
            {
            }
        }, token);
    }

    public void Stop()
    {
        _app.Changed -= OnAppChanged;
        _cts?.Cancel();
        _cts?.Dispose();
        _cts = null;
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

    /// <summary>يجدول مزامنة بعد تأخير قصير (تتجمّع التعديلات المتتالية في مزامنة واحدة).</summary>
    public void RequestSoon()
    {
        if (Interlocked.Exchange(ref _debouncing, 1) == 1)
        {
            return;
        }

        _ = Task.Run(async () =>
        {
            await Task.Delay(_debounce).ConfigureAwait(false);
            Interlocked.Exchange(ref _debouncing, 0);
            await SyncNowAsync().ConfigureAwait(false);
        });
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

    [RelayCommand]
    private async Task SyncAsync() => await SyncNowAsync().ConfigureAwait(true);

    [RelayCommand]
    private async Task FullResyncAsync() => await SyncNowAsync(full: true).ConfigureAwait(true);

    /// <summary>مزامنة الآن. يُرجع التقرير أو null عند الفشل (الحالة والخطأ في الخصائص).</summary>
    public async Task<SyncReport?> SyncNowAsync(bool full = false)
    {
        Post(() => Status = SyncStatus.Syncing);
        try
        {
            var report = await _engine.SyncAsync(full).ConfigureAwait(false);
            Post(() =>
            {
                LastError = null;
                Status = SyncStatus.Idle;
                LastSyncMs = _app.Sync.LastSyncMs;
                Pending = _app.Sync.PendingCount;
            });
            if (report.Rejected.Count > 0)
            {
                Post(() => _notify.Show($"رفض الخادم {Display.Num(report.Rejected.Count)} تعديل (خارج صلاحياتك) وأُعيدت نسخة الخادم", isError: true));
            }

            return report;
        }
        catch (CloudException ex) when (ex.Kind == CloudErrorKind.Network)
        {
            Post(() =>
            {
                Status = SyncStatus.Offline;
                Pending = _app.Sync.PendingCount;
            });
        }
        catch (CloudException ex) when (ex.Kind is CloudErrorKind.Unauthorized or CloudErrorKind.AccountDisabled)
        {
            Post(() =>
            {
                Status = SyncStatus.Error;
                LastError = ex.UserMessage;
                AuthLost?.Invoke(ex);
            });
        }
        catch (CloudException ex)
        {
            Post(() =>
            {
                Status = SyncStatus.Error;
                LastError = ex.UserMessage;
            });
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException or InvalidOperationException or System.Text.Json.JsonException)
        {
            Post(() =>
            {
                Status = SyncStatus.Error;
                LastError = "خطأ غير متوقع في المزامنة: " + ex.Message;
            });
        }

        return null;
    }
}
