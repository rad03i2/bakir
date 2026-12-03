using Avalonia.Controls;
using Avalonia.Threading;

namespace Makhzan.App.Views;

public partial class ProductEditorView : UserControl
{
    public ProductEditorView()
    {
        InitializeComponent();
        // التركيز على أول حقل فور الفتح لتبدأ الكتابة مباشرة
        AttachedToVisualTree += (_, _) => Dispatcher.UIThread.Post(() => NameBox.Focus(), DispatcherPriority.Input);
    }
}
