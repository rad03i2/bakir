using Avalonia.Controls;
using Avalonia.Threading;

namespace Makhzan.App.Views;

public partial class CustomerEditorView : UserControl
{
    public CustomerEditorView()
    {
        InitializeComponent();
        AttachedToVisualTree += (_, _) => Dispatcher.UIThread.Post(() => NameBox.Focus(), DispatcherPriority.Input);
    }
}
