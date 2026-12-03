using Avalonia.Controls;
using Avalonia.Threading;

namespace Makhzan.App.Views;

public partial class PaymentEditorView : UserControl
{
    public PaymentEditorView()
    {
        InitializeComponent();
        AttachedToVisualTree += (_, _) => Dispatcher.UIThread.Post(() => AmountBox.Focus(), DispatcherPriority.Input);
    }
}
