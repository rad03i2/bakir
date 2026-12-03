using Avalonia.Controls;
using Avalonia.Input;
using Avalonia.Interactivity;
using Avalonia.VisualTree;

namespace Makhzan.App;

public partial class MainWindow : Window
{
    public MainWindow()
    {
        InitializeComponent();

        // النقر على الخلفية المعتمة يلغي النافذة المفتوحة
        AddHandler(PointerPressedEvent, (_, e) =>
        {
            if (e.Source is Control c && c.Classes.Contains("scrim") && DataContext is MainViewModel vm)
            {
                vm.Dialogs.CancelCurrent();
            }
        }, RoutingStrategies.Tunnel);
    }

    protected override void OnKeyDown(KeyEventArgs e)
    {
        // Ctrl+F: ركّز على حقل البحث في الصفحة الحالية
        if (e.Key == Key.F && e.KeyModifiers == KeyModifiers.Control)
        {
            var box = this.GetVisualDescendants().OfType<TextBox>().FirstOrDefault(t => t.Classes.Contains("bare") && t.IsEffectivelyVisible);
            if (box is not null)
            {
                box.Focus();
                box.SelectAll();
                e.Handled = true;
                return;
            }
        }

        base.OnKeyDown(e);
    }
}
