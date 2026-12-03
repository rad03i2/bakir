using Avalonia.Controls;
using Avalonia.Threading;

namespace Makhzan.App.Views;

public partial class PasswordEditorView : UserControl
{
    public PasswordEditorView()
    {
        InitializeComponent();
        AttachedToVisualTree += (_, _) => Dispatcher.UIThread.Post(() => PwdBox.Focus(), DispatcherPriority.Input);
    }
}
