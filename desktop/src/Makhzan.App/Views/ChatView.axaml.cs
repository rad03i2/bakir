using System.Collections.Specialized;
using Avalonia.Controls;
using Avalonia.Threading;
using Makhzan.Presentation.Pages;

namespace Makhzan.App.Views;
public partial class ChatView : UserControl
{
    private ChatViewModel? _model;
    private string? _newest;
    public ChatView()
    {
        InitializeComponent();
        DataContextChanged += (_, _) => Connect();
        DetachedFromVisualTree += (_, _) => Disconnect();
        AttachedToVisualTree += (_, _) => Connect();
    }

    private void Connect()
    {
        Disconnect();
        _model = DataContext as ChatViewModel;
        if (_model is null) return;
        _model.Rows.CollectionChanged += RowsChanged;
        ScrollToLatest();
    }
    private void Disconnect()
    {
        if (_model is not null) _model.Rows.CollectionChanged -= RowsChanged;
        _model = null;
        _newest = null;
    }
    private void RowsChanged(object? sender, NotifyCollectionChangedEventArgs e) => ScrollToLatest();
    private void ScrollToLatest()
    {
        if (_model?.Rows.LastOrDefault() is not { } latest || latest.Message.Id == _newest) return;
        _newest = latest.Message.Id;
        Dispatcher.UIThread.Post(() =>
        {
            if (_model?.Rows.LastOrDefault()?.Message.Id == latest.Message.Id)
                MessagesList.ScrollIntoView(latest);
        }, DispatcherPriority.Background);
    }
}
