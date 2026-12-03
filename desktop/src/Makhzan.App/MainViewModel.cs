using Avalonia.Threading;
using CommunityToolkit.Mvvm.ComponentModel;
using Makhzan.App.Services;
using Makhzan.Core.Storage;
using Makhzan.Presentation;
using Makhzan.Presentation.Services;

namespace Makhzan.App;

/// <summary>جذر الواجهة: يحمّل البيانات بعد إظهار النافذة، ويملك خدمات النوافذ المتراكبة والإشعارات.</summary>
public sealed partial class MainViewModel : ObservableObject
{
    public DialogHost Dialogs { get; } = new();

    public ToastHost Toasts { get; } = new();

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(ShowShell))]
    private ShellViewModel? _shell;

    [ObservableProperty]
    private bool _isLoading = true;

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(HasFatal))]
    private string? _fatalMessage;

    public bool ShowShell => Shell is not null;

    public bool HasFatal => FatalMessage is not null;

    /// <summary>يحمّل البيانات ثم يُنشئ الشاشة. ملف تالف: رسالة واضحة ولا نكتب فوقه أبداً.</summary>
    public async Task InitializeAsync(IDatabaseStore store, IFileService files, AppInfo info, IClock? clock = null, Func<AppModel, Task>? seed = null)
    {
        try
        {
            var model = await AppModel.LoadAsync(store, clock ?? new SystemClock(), Toasts);
            if (seed is not null)
            {
                await seed(model);
            }

            await Dispatcher.UIThread.InvokeAsync(() => Shell = new ShellViewModel(model, Dialogs, files, Toasts, info));
        }
        catch (DataCorruptedException ex)
        {
            await Dispatcher.UIThread.InvokeAsync(() =>
                FatalMessage = $"تعذّرت قراءة ملف البيانات، ولم يتم تعديل أي شيء:\n{Display.Ltr(ex.Path)}\n\nأغلق البرنامج واحتفظ بالملف، أو استرجع نسخة من مجلد {Display.Ltr("backups")}.");
        }
        finally
        {
            await Dispatcher.UIThread.InvokeAsync(() => IsLoading = false);
        }
    }
}
