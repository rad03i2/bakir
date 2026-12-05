using Avalonia.Threading;
using CommunityToolkit.Mvvm.ComponentModel;
using Makhzan.App.Services;
using Makhzan.Core.Cloud;
using Makhzan.Core.Storage;
using Makhzan.Presentation;
using Makhzan.Presentation.Services;
using Makhzan.Presentation.Sync;
using Makhzan.Presentation.Updates;

namespace Makhzan.App;

/// <summary>كل ما يحتاجه الجذر من الخارج (يُحقَن في الاختبارات بنسخ وهمية).</summary>
public sealed record HostServices(
    IDatabaseStore Store,
    ISyncStateStore SyncStore,
    ICloud Cloud,
    ICloudAuth Auth,
    ILauncher Launcher,
    IUpdateService Updates,
    AppInfo Info,
    IClock? Clock = null,
    TimeSpan? SyncDebounce = null,
    TimeSpan? SyncPeriod = null,
    bool AutoSync = true,
    Func<string, string, RealtimeClient?>? RealtimeFactory = null,
    ISystemNotifier? SystemNotifier = null,
    IStartupService? Startup = null,
    ISoundPlayer? Sounds = null);

/// <summary>
/// جذر الواجهة: يحمّل البيانات المحلية بعد إظهار النافذة، ثم إما يفتح التطبيق مباشرة (جلسة محفوظة، حتى دون اتصال)
/// أو يعرض شاشة الدخول. يملك النوافذ المتراكبة والإشعارات ودورة حياة المزامنة.
/// </summary>
public sealed partial class MainViewModel : ObservableObject, IDisposable
{
    private HostServices? _host;
    private AppModel? _model;
    private SyncCoordinator? _sync;

    public DialogHost Dialogs { get; } = new();

    public ToastHost Toasts { get; } = new();

    /// <summary>مشغّل أصوات الواجهة (صامت حتى يُحقن عند البدء).</summary>
    public ISoundPlayer Sounds { get; private set; } = NoSounds.Instance;

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(ShowShell))]
    private ShellViewModel? _shell;

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(ShowLogin))]
    private LoginViewModel? _login;

    [ObservableProperty]
    private bool _isLoading = true;

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(HasFatal))]
    private string? _fatalMessage;

    public bool ShowShell => Shell is not null;

    public bool ShowLogin => Login is not null;

    public bool HasFatal => FatalMessage is not null;

    public AppModel? Model => _model;

    public SyncCoordinator? Sync => _sync;

    public void Dispose()
    {
        Shell?.Dispose();
        _sync?.Dispose();
        _model?.Dispose();
    }

    /// <summary>يحمّل البيانات ثم يفتح الشاشة المناسبة. ملف تالف: رسالة واضحة ولا نكتب فوقه أبداً.</summary>
    public async Task InitializeAsync(HostServices host)
    {
        _host = host;
        Sounds = host.Sounds ?? NoSounds.Instance;
        Toasts.Sounds = Sounds;
        Dialogs.Sounds = Sounds;
        try
        {
            var ui = SynchronizationContext.Current;
            _model = await AppModel.LoadAsync(host.Store, host.Clock ?? new SystemClock(), Toasts, host.SyncStore, ui);
            if (host.Auth.HasSession && _model.Sync.Me is not null)
            {
                await Dispatcher.UIThread.InvokeAsync(EnterShell); // نعمل من المخزَّن حتى دون اتصال
            }
            else if (host.Auth.HasSession)
            {
                await ResumeWithoutCachedIdentityAsync();
            }
            else
            {
                await Dispatcher.UIThread.InvokeAsync(() => ShowLoginScreen(null));
            }
        }
        catch (DataCorruptedException ex)
        {
            await Dispatcher.UIThread.InvokeAsync(() =>
                FatalMessage = $"تعذّرت قراءة ملف البيانات، ولم يتم تعديل أي شيء:\n{Display.Ltr(ex.Path)}\n\nأغلق البرنامج واحتفظ بالملف، أو اتصل بالمدير لاسترجاع بياناتك من السحابة.");
        }
        finally
        {
            await Dispatcher.UIThread.InvokeAsync(() => IsLoading = false);
        }
    }

    private async Task ResumeWithoutCachedIdentityAsync()
    {
        try
        {
            var me = await _host!.Cloud.MeAsync();
            await Dispatcher.UIThread.InvokeAsync(async () => await AcceptLoginAsync(me, interactive: false));
        }
        catch (CloudException ex) when (ex.Kind == CloudErrorKind.Network)
        {
            await Dispatcher.UIThread.InvokeAsync(() => ShowLoginScreen("تعذّر الاتصال بالإنترنت. اتصل بالشبكة ثم سجّل الدخول."));
        }
        catch (CloudException ex)
        {
            await _host!.Auth.LogoutAsync();
            await Dispatcher.UIThread.InvokeAsync(() => ShowLoginScreen(ex.UserMessage));
        }
    }

    private void ShowLoginScreen(string? error)
    {
        var login = new LoginViewModel(_host!.Auth, _host.Cloud);
        login.LoggedIn += me => _ = AcceptLoginAsync(me, interactive: true);
        if (error is not null)
        {
            login.ShowError(error);
        }

        Shell?.Dispose();
        Shell = null;
        Login = login;
    }

    /// <summary>بعد دخول ناجح: حساب جديد = ننظّف بيانات المحل السابق؛ أول دخول مع بيانات قديمة على الجهاز = نسأل عن رفعها.</summary>
    private async Task AcceptLoginAsync(MeInfo me, bool interactive)
    {
        var model = _model!;
        if (model.Sync.Me is { } prev && prev.ShopId != me.ShopId)
        {
            await model.WipeAsync();
        }

        if (model.Sync.Me is null && model.HasLocalRecords)
        {
            var upload = await Dialogs.ConfirmAsync(
                "وُجدت بيانات على هذا الجهاز من قبل تسجيل الدخول. هل ترفعها إلى حساب المحل في السحابة؟ (إن اخترت «لا» تُمسح من هذا الجهاز)",
                "نعم، ارفعها");
            if (upload)
            {
                model.AdoptLocalData();
            }
            else
            {
                await model.WipeAsync();
            }
        }

        EnterShell();
        if (interactive)
        {
            Sounds.Play(SoundCue.Welcome); // دخول بكلمة المرور (لا استئناف الجلسة المحفوظة عند فتح البرنامج)
        }
    }

    private void EnterShell()
    {
        var host = _host!;
        var model = _model!;
        _sync?.Dispose();
        var engine = new SyncEngine(host.Cloud, model, model.Sync, host.SyncStore, new SyncOptions(host.Info.DeviceName, host.Info.Platform, host.Info.Version));
        var factory = host.RealtimeFactory;
        _sync = new SyncCoordinator(
            engine, model, Toasts, SynchronizationContext.Current, host.SyncDebounce, host.SyncPeriod,
            factory is null ? null : shop => factory(shop, model.Db.DeviceId));
        _sync.AuthLost += OnAuthLost;
        Login = null;
        Shell?.Dispose(); // الإطار السابق (بعد خروج ثم دخول) يتوقف عن متابعة تغييرات البيانات
        Shell = new ShellViewModel(model, Dialogs, Toasts, host.Info, host.Cloud, _sync, host.Launcher, host.Updates, LogoutAsync, host.SystemNotifier, host.Startup, host.Sounds);
        if (host.AutoSync)
        {
            _sync.Start();
        }
    }

    /// <summary>تسجيل الخروج: تُمسح بيانات المحل من الجهاز (آمنة في السحابة).</summary>
    public async Task LogoutAsync()
    {
        Sounds.Play(SoundCue.Logout);
        _sync?.Stop();
        await _host!.Auth.LogoutAsync();
        await _model!.WipeAsync();
        ShowLoginScreen(null);
    }

    /// <summary>الجلسة انتهت (نبقي البيانات والتعديلات المعلّقة)، أو عُطِّل الحساب (تُمسح البيانات).</summary>
    private void OnAuthLost(CloudException ex)
    {
        Dispatcher.UIThread.Post(async () =>
        {
            _sync?.Stop();
            if (ex.Kind == CloudErrorKind.AccountDisabled)
            {
                await _host!.Auth.LogoutAsync();
                await _model!.WipeAsync();
            }

            ShowLoginScreen(ex.UserMessage);
        });
    }
}
