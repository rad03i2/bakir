using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;

namespace Makhzan.Presentation.Editors;

/// <summary>أساس نوافذ التحرير: عنوان، حفظ، إلغاء، وطلب إغلاق للنافذة.</summary>
public abstract partial class EditorViewModel : ObservableObject
{
    public abstract string Title { get; }

    /// <summary>true = حُفظ التعديل، false = أُلغي.</summary>
    public event Action<bool>? CloseRequested;

    /// <summary>يتحقق ثم يحفظ. يُرجع false إن فشل التحقق (تبقى النافذة مفتوحة وتظهر الأخطاء).</summary>
    protected abstract Task<bool> TrySaveAsync();

    [RelayCommand]
    private async Task SaveAsync()
    {
        if (await TrySaveAsync().ConfigureAwait(true))
        {
            CloseRequested?.Invoke(true);
        }
    }

    [RelayCommand]
    private void Cancel() => CloseRequested?.Invoke(false);
}
