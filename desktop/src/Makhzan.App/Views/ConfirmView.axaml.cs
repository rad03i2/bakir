using Avalonia.Controls;
using Avalonia.Threading;

namespace Makhzan.App.Views;

public partial class ConfirmView : UserControl
{
    public ConfirmView()
    {
        InitializeComponent();
        AttachedToVisualTree += (_, _) => Dispatcher.UIThread.Post(() => OkButton.Focus(), DispatcherPriority.Input);
    }
}
