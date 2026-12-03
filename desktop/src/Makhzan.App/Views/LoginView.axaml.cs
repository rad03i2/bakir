using Avalonia.Controls;
using Avalonia.Threading;

namespace Makhzan.App.Views;

public partial class LoginView : UserControl
{
    public LoginView()
    {
        InitializeComponent();
        AttachedToVisualTree += (_, _) => Dispatcher.UIThread.Post(() => LoginBox.Focus(), DispatcherPriority.Input);
    }
}
