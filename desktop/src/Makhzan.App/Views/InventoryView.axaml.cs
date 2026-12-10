using Avalonia.Controls;
using Avalonia.Input;
using Makhzan.Presentation;
using Makhzan.Presentation.Pages;

namespace Makhzan.App.Views;

public partial class InventoryView : UserControl
{
    public InventoryView() => InitializeComponent();

    /// <summary>نقرتان على سطر = تعديل المنتج.</summary>
    private void OnRowDoubleTapped(object? sender, TappedEventArgs e)
    {
        if (sender is Control { DataContext: InventoryRowItem row } && DataContext is InventoryViewModel vm)
        {
            vm.EditCommand.Execute(row);
        }
    }
}
