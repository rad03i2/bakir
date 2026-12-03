using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Makhzan.Core.Cloud;

namespace Makhzan.Presentation.Sync;

/// <summary>شاشة الدخول: اسم المستخدم (أو البريد) وكلمة المرور. الحسابات يُنشئها المدير فقط.</summary>
public sealed partial class LoginViewModel(ICloudAuth auth, ICloud cloud) : ObservableObject
{
    [ObservableProperty]
    private string _login = "";

    [ObservableProperty]
    private string _password = "";

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(HasError))]
    private string? _error;

    [ObservableProperty]
    [NotifyCanExecuteChangedFor(nameof(SignInCommand))]
    private bool _isBusy;

    public bool HasError => !string.IsNullOrEmpty(Error);

    /// <summary>نجح الدخول وتأكدنا أن الحساب عضو فعّال في المحل.</summary>
    public event Action<MeInfo>? LoggedIn;

    /// <summary>يعرض رسالة (مثلاً: انتهت الجلسة) فوق النموذج.</summary>
    public void ShowError(string message) => Error = message;

    partial void OnLoginChanged(string value) => Error = null;

    partial void OnPasswordChanged(string value) => Error = null;

    [RelayCommand(CanExecute = nameof(CanSignIn))]
    private async Task SignInAsync()
    {
        if (string.IsNullOrWhiteSpace(Login) || Password.Length == 0)
        {
            Error = "اكتب اسم المستخدم وكلمة المرور";
            return;
        }

        IsBusy = true;
        Error = null;
        try
        {
            await auth.LoginAsync(Login.Trim(), Password).ConfigureAwait(true);
            var me = await cloud.MeAsync().ConfigureAwait(true); // يتأكد أنه عضو فعّال (وإلا AccountDisabled)
            Password = "";
            LoggedIn?.Invoke(me);
        }
        catch (CloudException ex)
        {
            await auth.LogoutAsync().ConfigureAwait(true);
            Error = ex.UserMessage;
        }
        finally
        {
            IsBusy = false;
        }
    }

    private bool CanSignIn() => !IsBusy;
}
