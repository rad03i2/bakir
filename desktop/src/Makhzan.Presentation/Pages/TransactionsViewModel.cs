using System.Collections.ObjectModel;
using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Makhzan.Core.Model;

namespace Makhzan.Presentation.Pages;

public enum TypeFilter
{
    All,
    Buy,
    Sell,
}

/// <summary>عنصر قائمة الأصناف في المرشّح (الأول «كل الأصناف»).</summary>
public sealed record ProductFilterItem(string? Id, string Name);

public sealed partial class TransactionsViewModel : PageViewModel
{
    private readonly AppModel _app;
    private readonly Workflows _flows;
    private readonly DataActions _data;
    private bool _refreshing;

    [ObservableProperty]
    private TypeFilter _type = TypeFilter.All;

    [ObservableProperty]
    private ProductFilterItem? _product;

    [ObservableProperty]
    private string _search = "";

    [ObservableProperty]
    private string _summary = "";

    [ObservableProperty]
    private bool _hasItems;

    public TransactionsViewModel(AppModel app, Workflows flows, DataActions data)
        : base(app)
    {
        _app = app;
        _flows = flows;
        _data = data;
        Refresh();
    }

    public ObservableCollection<TransactionItem> Items { get; } = [];

    public ObservableCollection<ProductFilterItem> ProductFilters { get; } = [];

    public bool IsAll
    {
        get => Type == TypeFilter.All;
        set { if (value) { Type = TypeFilter.All; } }
    }

    public bool IsBuy
    {
        get => Type == TypeFilter.Buy;
        set { if (value) { Type = TypeFilter.Buy; } }
    }

    public bool IsSell
    {
        get => Type == TypeFilter.Sell;
        set { if (value) { Type = TypeFilter.Sell; } }
    }

    partial void OnTypeChanged(TypeFilter value)
    {
        OnPropertyChanged(nameof(IsAll));
        OnPropertyChanged(nameof(IsBuy));
        OnPropertyChanged(nameof(IsSell));
        Refresh();
    }

    partial void OnProductChanged(ProductFilterItem? value) => Refresh();

    partial void OnSearchChanged(string value) => Refresh();

    [RelayCommand]
    private Task NewAsync() => _flows.NewTransactionAsync(TransactionType.Buy);

    [RelayCommand]
    private Task EditAsync(TransactionItem? item) => item is null ? Task.CompletedTask : _flows.EditTransactionAsync(item.Model);

    [RelayCommand]
    private Task DeleteAsync(TransactionItem? item) => item is null ? Task.CompletedTask : _flows.DeleteTransactionAsync(item.Model);

    [RelayCommand]
    private Task ExportAsync() => _data.ExportTransactionsAsync();

    protected override void Refresh()
    {
        if (_refreshing)
        {
            return;
        }

        _refreshing = true;
        try
        {
            var selectedId = Product?.Id;
            ProductFilters.Clear();
            ProductFilters.Add(new ProductFilterItem(null, "كل الأصناف"));
            foreach (var p in _app.ActiveProducts)
            {
                ProductFilters.Add(new ProductFilterItem(p.Id, p.Name));
            }

            Product = ProductFilters.FirstOrDefault(f => f.Id == selectedId) ?? ProductFilters[0];

            var q = Search.Trim();
            var products = _app.Db.Products.ToDictionary(p => p.Id);
            var list = _app.Db.Transactions
                .Where(t => !t.Deleted)
                .Where(t => Type == TypeFilter.All || (Type == TypeFilter.Buy) == (t.Type == TransactionType.Buy))
                .Where(t => Product?.Id is null || t.ProductId == Product.Id)
                .Select(t => new TransactionItem(t, products.GetValueOrDefault(t.ProductId)))
                .Where(i => q.Length == 0 || $"{i.ProductName} {i.Party} {i.Note} {i.DateText}".Contains(q, StringComparison.CurrentCultureIgnoreCase))
                .OrderByDescending(i => i.Model.Date).ThenByDescending(i => i.Model.UpdatedAt)
                .ToList();

            Items.Clear();
            foreach (var i in list)
            {
                Items.Add(i);
            }

            HasItems = Items.Count > 0;
            Summary = $"{Display.Num(list.Count)} حركة · الإجمالي: {Display.Num(list.Sum(i => i.Model.Total))} {App.Currency}";
            OnPropertyChanged(nameof(Currency));
        }
        finally
        {
            _refreshing = false;
        }
    }
}
