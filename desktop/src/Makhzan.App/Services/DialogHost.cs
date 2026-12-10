using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Makhzan.Presentation.Editors;
using Makhzan.Presentation.Services;

namespace Makhzan.App.Services;

/// <summary>نافذة تأكيد داخل التطبيق (متراكبة فوق المحتوى).</summary>
public sealed partial class ConfirmViewModel(string message, string okText, bool danger) : ObservableObject
{
    public string Message { get; } = message;

    public string OkText { get; } = okText;

    public bool IsDanger { get; } = danger;

    public bool IsPrimary => !IsDanger;

    public event Action<bool>? Closed;

    [RelayCommand]
    private void Ok() => Closed?.Invoke(true);

    [RelayCommand]
    private void Cancel() => Closed?.Invoke(false);

    public void Dismiss() => Closed?.Invoke(false);
}

/// <summary>
/// يعرض نماذج التحرير والتأكيد كنوافذ متراكبة داخل النافذة الرئيسية (بدل نوافذ نظام منفصلة):
/// أسرع وأنعم، وتدعم الحركة. <see cref="Current"/> هو نموذج العرض المفتوح حالياً أو null.
/// </summary>
public sealed partial class DialogHost : ObservableObject, IDialogService
{
    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(IsOpen))]
    private object? _current;

    public bool IsOpen => Current is not null;

    /// <summary>مشغّل الأصوات (يُحقن عند بدء التطبيق): فتح النافذة، إغلاقها، وتحذير تأكيد الحذف.</summary>
    public ISoundPlayer Sounds { get; set; } = NoSounds.Instance;

    /// <summary>لحظة آخر فتح نافذة (TickCount64): النقرة التي فتحتها لا تُصدر صوت نقرة فوق صوت الانبثاق.</summary>
    public long LastOpenedMs { get; private set; }

    partial void OnCurrentChanged(object? oldValue, object? newValue)
    {
        if (newValue is not null && oldValue is null)
        {
            LastOpenedMs = Environment.TickCount64;
            Sounds.Play(newValue is ConfirmViewModel { IsDanger: true } ? SoundCue.Warning : SoundCue.Open);
        }
        else if (newValue is null && oldValue is not null)
        {
            Sounds.Play(SoundCue.Close);
        }
    }

    public Task<bool> ShowEditorAsync(EditorViewModel editor)
    {
        if (Current is not null)
        {
            return Task.FromResult(false); // نافذة واحدة في كل مرة (يمنع تكدّس النوافذ باختصارات لوحة المفاتيح)
        }

        var tcs = new TaskCompletionSource<bool>();
        void Close(bool saved)
        {
            editor.CloseRequested -= Close;
            if (ReferenceEquals(Current, editor))
            {
                Current = null;
            }

            tcs.TrySetResult(saved);
        }

        editor.CloseRequested += Close;
        Current = editor;
        return tcs.Task;
    }

    public Task<bool> ConfirmAsync(string message, string okText, bool danger = false)
    {
        if (Current is not null)
        {
            return Task.FromResult(false);
        }

        var tcs = new TaskCompletionSource<bool>();
        var vm = new ConfirmViewModel(message, okText, danger);
        void Close(bool ok)
        {
            vm.Closed -= Close;
            if (ReferenceEquals(Current, vm))
            {
                Current = null;
            }

            tcs.TrySetResult(ok);
        }

        vm.Closed += Close;
        Current = vm;
        return tcs.Task;
    }

    /// <summary>زر Esc أو النقر على الخلفية: يلغي النافذة المفتوحة.</summary>
    [RelayCommand]
    public void CancelCurrent()
    {
        switch (Current)
        {
            case EditorViewModel e:
                e.CancelCommand.Execute(null);
                break;
            case ConfirmViewModel c:
                c.Dismiss();
                break;
        }
    }
}
