using Avalonia.Controls;
using Avalonia.Threading;

namespace Makhzan.App.Views;

public partial class UserEditorView : UserControl
{
    public UserEditorView()
    {
        InitializeComponent();
        AttachedToVisualTree += (_, _) => Dispatcher.UIThread.Post(() => UNameBox.Focus(), DispatcherPriority.Input);
    }
}
