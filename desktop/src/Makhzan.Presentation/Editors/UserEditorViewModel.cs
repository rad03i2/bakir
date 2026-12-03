using System.Collections.ObjectModel;
using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Makhzan.Core.Cloud;
using Makhzan.Presentation.Services;

namespace Makhzan.Presentation.Editors;

/// <summary>صلاحية واحدة في نموذج المستخدم (مربع اختيار).</summary>
public sealed partial class PermissionToggle(string key, string label) : ObservableObject
{
    public string Key { get; } = key;
    public string Label { get; } = label;

    [ObservableProperty]
    private bool _isOn;
}

public sealed class PermissionGroupVm(string label, IReadOnlyList<PermissionToggle> items)
{
    public string Label { get; } = label;
    public IReadOnlyList<PermissionToggle> Items { get; } = items;
}

/// <summary>
/// إنشاء مستخدم (مدير أو مشرف بصلاحيات) أو تعديله. المدير بكل الصلاحيات؛ المشرف بما يحدده المدير،
/// ويمكن البدء من قالب جاهز (كاشير، محاسب...). التنفيذ عبر دالة Edge (admin-users) بتوكن المدير.
/// </summary>
public sealed partial class UserEditorViewModel : EditorViewModel
{
    private readonly ICloud _cloud;
    private readonly CloudUser? _editing;
    private readonly bool _initializing = true;

    [ObservableProperty]
    private string _login = "";

    [ObservableProperty]
    private string _password = "";

    [ObservableProperty]
    private string _fullName = "";

    [ObservableProperty]
    private string _phone = "";

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(IsSupervisor), nameof(ShowPermissions))]
    private bool _isManagerRole;

    [ObservableProperty]
    private bool _active = true;

    [ObservableProperty]
    private PermissionPreset? _selectedPreset;

    [ObservableProperty]
    private string? _loginError;

    [ObservableProperty]
    private string? _passwordError;

    [ObservableProperty]
    private string? _nameError;

    [ObservableProperty]
    private string? _serverError;

    public UserEditorViewModel(ICloud cloud, PermissionCatalog catalog, CloudUser? editing)
    {
        _cloud = cloud;
        _editing = editing;
        Presets = catalog.Presets;
        Groups = [.. catalog.Groups.Select(g => new PermissionGroupVm(g.Label,
            [.. g.Permissions.Where(p => p.Key != Perm.UsersManage).Select(p => new PermissionToggle(p.Key, p.Label))]))];
        if (editing is not null)
        {
            _login = Display.Login(editing.Email);
            _fullName = editing.FullName;
            _phone = editing.Phone;
            _isManagerRole = editing.IsManager;
            _active = editing.Active;
            Apply(editing.Permissions);
        }

        _initializing = false;
    }

    public IReadOnlyList<PermissionPreset> Presets { get; }

    public IReadOnlyList<PermissionGroupVm> Groups { get; }

    public CloudUser? Saved { get; private set; }

    public bool IsEdit => _editing is not null;

    public override string Title => _editing is null ? "مستخدم جديد" : "تعديل مستخدم";

    public bool IsSupervisor
    {
        get => !IsManagerRole;
        set => IsManagerRole = !value;
    }

    public bool ShowPermissions => !IsManagerRole;

    public string LoginHint => "اسم المستخدم (حروف لاتينية وأرقام) أو بريد إلكتروني";

    private void Apply(IEnumerable<string> keys)
    {
        var set = keys.ToHashSet(StringComparer.Ordinal);
        foreach (var t in Groups.SelectMany(g => g.Items))
        {
            t.IsOn = set.Contains(t.Key);
        }
    }

    partial void OnSelectedPresetChanged(PermissionPreset? value)
    {
        if (!_initializing && value is not null)
        {
            Apply(value.Permissions);
        }
    }

    partial void OnLoginChanged(string value) => LoginError = null;

    partial void OnPasswordChanged(string value) => PasswordError = null;

    partial void OnFullNameChanged(string value) => NameError = null;

    [RelayCommand]
    private void SelectAll()
    {
        foreach (var t in Groups.SelectMany(g => g.Items))
        {
            t.IsOn = true;
        }
    }

    [RelayCommand]
    private void SelectNone()
    {
        foreach (var t in Groups.SelectMany(g => g.Items))
        {
            t.IsOn = false;
        }
    }

    public IReadOnlyList<string> SelectedPermissions => [.. Groups.SelectMany(g => g.Items).Where(t => t.IsOn).Select(t => t.Key)];

    protected override async Task<bool> TrySaveAsync()
    {
        ServerError = null;
        if (FullName.Trim().Length == 0)
        {
            NameError = "اكتب اسم المستخدم الظاهر";
            return false;
        }

        if (_editing is null)
        {
            var l = Login.Trim();
            var plain = l.Contains('@', StringComparison.Ordinal);
            if (l.Length < 3 || (!plain && !System.Text.RegularExpressions.Regex.IsMatch(l.ToLowerInvariant(), "^[a-z0-9][a-z0-9._-]{2,29}$")))
            {
                LoginError = "اسم الدخول: 3–30 حرفاً لاتينياً أو رقماً (يسمح بـ . _ -) أو بريد إلكتروني";
                return false;
            }

            if (Password.Length is < 8 or > 72)
            {
                PasswordError = "كلمة المرور من 8 إلى 72 حرفاً";
                return false;
            }
        }

        try
        {
            var role = IsManagerRole ? "manager" : "supervisor";
            var perms = IsManagerRole ? [] : SelectedPermissions;
            var preset = SelectedPreset is { } p && p.Permissions.Order(StringComparer.Ordinal).SequenceEqual(perms.Order(StringComparer.Ordinal)) ? p.Key : "custom";
            Saved = _editing is null
                ? await _cloud.CreateUserAsync(new NewUser(Login.Trim(), Password, FullName.Trim(), role, perms, Phone.Trim(), preset)).ConfigureAwait(true)
                : await _cloud.UpdateUserAsync(_editing.Id, new UserPatch(FullName.Trim(), Phone.Trim(), role, perms, preset, Active)).ConfigureAwait(true);
            return true;
        }
        catch (CloudException ex)
        {
            ServerError = ex.Kind == CloudErrorKind.Conflict ? "اسم الدخول هذا مستعمل مسبقاً" : ex.UserMessage;
            return false;
        }
    }
}

/// <summary>تعيين كلمة مرور جديدة لمستخدم (يتولاه المدير؛ لا بريد استرجاع).</summary>
public sealed partial class PasswordEditorViewModel(ICloud cloud, CloudUser user) : EditorViewModel
{
    [ObservableProperty]
    private string _password = "";

    [ObservableProperty]
    private string? _error;

    public override string Title => "كلمة مرور جديدة";

    public string UserName => user.FullName;

    partial void OnPasswordChanged(string value) => Error = null;

    protected override async Task<bool> TrySaveAsync()
    {
        if (Password.Length is < 8 or > 72)
        {
            Error = "كلمة المرور من 8 إلى 72 حرفاً";
            return false;
        }

        try
        {
            await cloud.SetPasswordAsync(user.Id, Password).ConfigureAwait(true);
            return true;
        }
        catch (CloudException ex)
        {
            Error = ex.UserMessage;
            return false;
        }
    }
}
