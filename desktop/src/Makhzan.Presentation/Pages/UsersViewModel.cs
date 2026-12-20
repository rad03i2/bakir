using System.Collections.ObjectModel;
using System.Globalization;
using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Makhzan.Core.Cloud;
using Makhzan.Presentation.Editors;
using Makhzan.Presentation.Services;

namespace Makhzan.Presentation.Pages;

public sealed class UserItem(CloudUser user, string selfId)
{
    public CloudUser Model { get; } = user;
    public bool IsSelf { get; } = user.Id == selfId;
    public string Name => Model.FullName.Length > 0 ? Model.FullName : Display.Login(Model.Email);
    public string Login => Display.Login(Model.Email);
    public string Initial => Display.Initial(Name);
    public bool IsManager => Model.IsManager;
    public string RoleText => Model.IsManager ? "مدير" : "مشرف";

    public string PresetText => Model.IsManager ? "كل الصلاحيات" : Model.Preset switch
    {
        "all" => "كل الصلاحيات",
        "accountant" => "محاسب",
        "cashier" => "كاشير",
        "warehouse" => "أمين مخزن",
        "viewer" => "عرض فقط",
        _ => $"{Display.Num(Model.Permissions.Count)} صلاحية",
    };

    public bool Active => Model.Active;
    public string StatusText => Model.Active ? "فعّال" : "معطَّل";
    public string StatusKind => Model.Active ? "ok" : "out";
    public string ToggleText => Model.Active ? "تعطيل" : "تفعيل";
    public bool CanToggle => !IsSelf;

    public string LastSeen => Model.LastSignInAt is { } s && DateTimeOffset.TryParse(s, CultureInfo.InvariantCulture, DateTimeStyles.None, out var t)
        ? "آخر دخول: " + Display.Ltr(t.LocalDateTime.ToString("yyyy-MM-dd HH:mm", CultureInfo.InvariantCulture))
        : "لم يدخل بعد";

    public string DevicesText => Model.Devices > 0 ? $"{Display.Num(Model.Devices)} جهاز" : "";
}

/// <summary>إدارة المستخدمين (للمدير فقط): إنشاء مدراء ومشرفين بصلاحيات، تعديل، تعطيل، وتغيير كلمة المرور.</summary>
public sealed partial class UsersViewModel : PageViewModel
{
    private readonly AppModel _app;
    private readonly ICloud _cloud;
    private readonly IDialogService _dialogs;
    private readonly INotificationService _notify;
    private PermissionCatalog? _catalog;

    [ObservableProperty]
    private bool _isBusy;

    [ObservableProperty]
    private string? _error;

    [ObservableProperty]
    private bool _loaded;

    public UsersViewModel(AppModel app, ICloud cloud, IDialogService dialogs, INotificationService notify)
        : base(app)
    {
        _app = app;
        _cloud = cloud;
        _dialogs = dialogs;
        _notify = notify;
    }

    public ObservableCollection<UserItem> Items { get; } = [];

    public bool HasError => !string.IsNullOrEmpty(Error);

    partial void OnErrorChanged(string? value) => OnPropertyChanged(nameof(HasError));

    [RelayCommand]
    public async Task LoadAsync()
    {
        IsBusy = true;
        Error = null;
        try
        {
            var users = await _cloud.ListUsersAsync().ConfigureAwait(true);
            Items.Clear();
            foreach (var u in users.OrderByDescending(u => u.IsManager).ThenBy(u => u.FullName, StringComparer.OrdinalIgnoreCase))
            {
                Items.Add(new UserItem(u, _app.Me?.UserId ?? ""));
            }

            Loaded = true;
        }
        catch (CloudException ex)
        {
            Error = ex.UserMessage;
        }
        finally
        {
            IsBusy = false;
        }
    }

    private async Task<PermissionCatalog?> CatalogAsync()
    {
        try
        {
            return _catalog ??= await _cloud.CatalogAsync().ConfigureAwait(true);
        }
        catch (CloudException ex)
        {
            _notify.Show(ex.UserMessage, isError: true, cue: ex.Kind == CloudErrorKind.Network ? SoundCue.Warning : null);
            return null;
        }
    }

    [RelayCommand]
    private async Task NewAsync()
    {
        if (await CatalogAsync().ConfigureAwait(true) is not { } cat)
        {
            return;
        }

        if (await _dialogs.ShowEditorAsync(new UserEditorViewModel(_cloud, cat, editing: null)).ConfigureAwait(true))
        {
            _notify.Show("تم إنشاء المستخدم", cue: SoundCue.Add);
            await LoadAsync().ConfigureAwait(true);
        }
    }

    [RelayCommand]
    private async Task EditAsync(UserItem? item)
    {
        if (item is null || await CatalogAsync().ConfigureAwait(true) is not { } cat)
        {
            return;
        }

        if (await _dialogs.ShowEditorAsync(new UserEditorViewModel(_cloud, cat, item.Model)).ConfigureAwait(true))
        {
            _notify.Show("تم تحديث المستخدم");
            await LoadAsync().ConfigureAwait(true);
        }
    }

    [RelayCommand]
    private async Task PasswordAsync(UserItem? item)
    {
        if (item is null)
        {
            return;
        }

        if (await _dialogs.ShowEditorAsync(new PasswordEditorViewModel(_cloud, item.Model)).ConfigureAwait(true))
        {
            _notify.Show("تم تغيير كلمة المرور");
        }
    }

    [RelayCommand]
    private async Task ToggleAsync(UserItem? item)
    {
        if (item is null || item.IsSelf)
        {
            return;
        }

        var on = !item.Active;
        if (!on && !await _dialogs.ConfirmAsync($"تعطيل «{item.Name}»؟ لن يستطيع الدخول أو المزامنة.", "تعطيل", danger: true).ConfigureAwait(true))
        {
            return;
        }

        try
        {
            await _cloud.UpdateUserAsync(item.Model.Id, new UserPatch(Active: on)).ConfigureAwait(true);
            _notify.Show(on ? "تم تفعيل الحساب" : "تم تعطيل الحساب");
            await LoadAsync().ConfigureAwait(true);
        }
        catch (CloudException ex)
        {
            _notify.Show(ex.UserMessage, isError: true, cue: ex.Kind == CloudErrorKind.Network ? SoundCue.Warning : null);
        }
    }

    protected override void Refresh()
    {
        OnPropertyChanged(nameof(Currency));
    }
}
