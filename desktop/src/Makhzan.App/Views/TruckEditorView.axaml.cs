using Avalonia.Controls;
using Avalonia.Threading;

namespace Makhzan.App.Views;

public partial class TruckEditorView : UserControl
{
    public TruckEditorView()
    {
        InitializeComponent();
        AttachedToVisualTree += (_, _) => Dispatcher.UIThread.Post(() => NoBox.Focus(), DispatcherPriority.Input);
    }
}
