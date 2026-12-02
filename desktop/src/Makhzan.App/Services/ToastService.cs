using System.Collections.ObjectModel;
using System.Windows.Threading;
using Makhzan.Presentation.Services;

namespace Makhzan.App.Services;

public sealed record ToastItem(string Message, bool IsError);

/// <summary>إشعارات منبثقة قصيرة أسفل النافذة.</summary>
public sealed class ToastService : INotificationService
{
    public ObservableCollection<ToastItem> Toasts { get; } = [];

    public void Show(string message, bool isError = false)
    {
        var item = new ToastItem(message, isError);
        Toasts.Add(item);
        var timer = new DispatcherTimer { Interval = TimeSpan.FromSeconds(isError ? 5.5 : 3.2) };
        timer.Tick += (_, _) =>
        {
            timer.Stop();
            Toasts.Remove(item);
        };
        timer.Start();
    }
}
