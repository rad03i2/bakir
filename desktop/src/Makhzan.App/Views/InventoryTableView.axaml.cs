using Avalonia.Controls;
using Avalonia.Input;
using Makhzan.Presentation.Pages;
namespace Makhzan.App.Views;
public partial class InventoryTableView : UserControl
{
    public InventoryTableView() => InitializeComponent();
    private void ZoomWheel(object? sender, PointerWheelEventArgs e)
    {
        if (DataContext is InventoryTableViewModel vm && e.KeyModifiers.HasFlag(KeyModifiers.Control))
        {
            vm.Zoom = Math.Clamp(vm.Zoom + (e.Delta.Y > 0 ? .1 : -.1), .65, 2);
            e.Handled = true;
        }
    }
}
