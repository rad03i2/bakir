using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Makhzan.Presentation.Services;
using Makhzan.Presentation.Sync;
using Makhzan.Presentation.Updates;

namespace Makhzan.Presentation.Pages;

/// <summary>المزيد: الحساب، حالة المزامنة، تحديث التطبيق، وتسجيل الخروج. (لا بيانات محل ولا تصدير ولا نسخ يدوي: كل شيء سحابي.)</summary>
public sealed partial class MoreViewModel : PageViewModel
{
    private readonly AppModel _app;
    private readonly IDialogService _dialogs;
    private readonly Func<Task> _logout;
    private readonly IStartupService? _startup;
    private readonly ISoundPlayer? _sounds;

    /// <summary>التشغيل مع ويندوز (يبقى البرنامج في الشريط لتصل الإشعارات).</summary>
    [ObservableProperty]
    private bool _runAtStartup;

    [ObservableProperty]
    private string _accountName = "";

    [ObservableProperty]
    private string _accountSub = "";

    [ObservableProperty]
    private string _shopName = "";

    public MoreViewModel(AppModel app, SyncCoordinator sync, UpdateViewModel update, IDialogService dialogs, AppInfo info, Func<Task> logout, IStartupService? startup = null, ISoundPlayer? sounds = null)
        : base(app)
    {
        _sounds = sounds;
        _app = app;
        _dialogs = dialogs;
        _logout = logout;
        _startup = startup;
        _runAtStartup = startup?.IsEnabled ?? false;
        Sync = sync;
        Update = update;
        Info = info;
        Refresh();
    }

    public bool ShowStartup => _startup?.IsSupported == true;

    /// <summary>أصوات التطبيق (نقرات ونجاح وإضافة وإشعارات): تُحفظ بين التشغيلات. تُخفى إن لم يتوفر مشغّل صوت.</summary>
    public bool ShowSounds => _sounds is not null;

    public bool SoundsEnabled
    {
        get => _sounds?.Enabled ?? false;
        set
        {
            if (_sounds is null || _sounds.Enabled == value)
            {
                return;
            }

            _sounds.Enabled = value;
            OnPropertyChanged();
            _sounds.Play(value ? SoundCue.On : SoundCue.Off);
        }
    }

    partial void OnRunAtStartupChanged(bool value) => _startup?.Set(value);

    public SyncCoordinator Sync { get; }

    public UpdateViewModel Update { get; }

    public AppInfo Info { get; }

    public string DeviceCode => _app.Sync.DeviceCode.Length > 0 ? _app.Sync.DeviceCode : "-";

    public int RejectionCount => _app.Sync.Rejections.Count;

    [RelayCommand]
    private async Task LogoutAsync()
    {
        var pending = _app.Sync.PendingCount;
        var msg = pending > 0
            ? $"هناك {Display.Num(pending)} تعديل لم يُرفع بعد وسيُفقد عند الخروج. هل تريد الخروج؟"
            : "تسجيل الخروج؟ تُمسح بيانات المحل من هذا الجهاز ويمكنك الدخول مجدداً في أي وقت.";
        if (await _dialogs.ConfirmAsync(msg, "تسجيل الخروج", danger: true).ConfigureAwait(true))
        {
            await _logout().ConfigureAwait(true);
        }
    }

    protected override void Refresh()
    {
        var me = _app.Me;
        AccountName = me?.FullName is { Length: > 0 } n ? n : "المستخدم";
        AccountSub = me is null ? "" : $"{(me.IsManager ? "مدير" : "مشرف")} · {Display.Login(me.Email)}";
        ShopName = _app.ShopName;
        OnPropertyChanged(nameof(DeviceCode));
        OnPropertyChanged(nameof(RejectionCount));
    }
}
