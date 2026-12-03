using System.Collections.ObjectModel;
using Avalonia.Threading;
using Makhzan.Presentation.Services;

namespace Makhzan.App.Services;

public sealed record ToastItem(string Message, bool IsError)
{
    public string Kind => IsError ? "error" : "ok";
    public string Icon => IsError ? "warning-circle-fill" : "check-circle-fill";
}

/// <summary>إشعارات منبثقة قصيرة أسفل النافذة (تظهر بحركة وتختفي تلقائياً).</summary>
public sealed class ToastHost : INotificationService
{
    public ObservableCollection<ToastItem> Toasts { get; } = [];

    public void Show(string message, bool isError = false)
    {
        void Add()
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

        if (Dispatcher.UIThread.CheckAccess())
        {
            Add();
        }
        else
        {
            Dispatcher.UIThread.Post(Add);
        }
    }
}
