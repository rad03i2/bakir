using Avalonia.Controls;
using Avalonia.Threading;

namespace Makhzan.App.Views;

public partial class TransactionEditorView : UserControl
{
    public TransactionEditorView()
    {
        InitializeComponent();
        // المنتج غالباً مختار مسبقاً: ابدأ بالكمية مباشرة
        AttachedToVisualTree += (_, _) => Dispatcher.UIThread.Post(() => ProductBox.Focus(), DispatcherPriority.Input);
    }
}
