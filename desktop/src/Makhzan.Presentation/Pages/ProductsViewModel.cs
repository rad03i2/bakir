using System.Collections.ObjectModel;
using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;

namespace Makhzan.Presentation.Pages;

public sealed partial class ProductsViewModel : PageViewModel
{
    private readonly AppModel _app;
    private readonly Workflows _flows;

    [ObservableProperty]
    private bool _hasItems;

    public ProductsViewModel(AppModel app, Workflows flows)
        : base(app)
    {
        _app = app;
        _flows = flows;
        Refresh();
    }

    public ObservableCollection<ProductItem> Items { get; } = [];

    [RelayCommand]
    private Task NewAsync() => _flows.NewProductAsync();

    [RelayCommand]
    private Task EditAsync(ProductItem? item) => item is null ? Task.CompletedTask : _flows.EditProductAsync(item.Model);

    [RelayCommand]
    private Task DeleteAsync(ProductItem? item) => item is null ? Task.CompletedTask : _flows.DeleteProductAsync(item.Model);

    protected override void Refresh()
    {
        Items.Clear();
        foreach (var r in _app.Report.Rows)
        {
            Items.Add(new ProductItem(r));
        }

        HasItems = Items.Count > 0;
    }
}
