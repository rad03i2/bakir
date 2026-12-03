using System.Collections.ObjectModel;
using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Makhzan.Core.Model;

namespace Makhzan.Presentation.Pages;

/// <summary>عنصر قائمة الأصناف في المرشّح (الأول «كل الأصناف»).</summary>
public sealed record ProductFilterItem(string? Id, string Name);

public sealed partial class TransactionsViewModel : PageViewModel
{
    private readonly AppModel _app;
    private readonly Workflows _flows;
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

    public TransactionsViewModel(AppModel app, Workflows flows)
        : base(app)
    {
        _app = app;
        _flows = flows;
        Refresh();
    }

    public ObservableCollection<TransactionItem> Items { get; } = [];

    /// <summary>الحركات مجمّعة حسب اليوم (الأحدث أولاً).</summary>
    public ObservableCollection<TransactionGroup> Groups { get; } = [];

    /// <summary>قائمة مسطّحة للعرض المُفرَّغ (virtualized): رأس كل يوم (<see cref="TransactionGroup"/>) يتبعه حركاته (<see cref="TransactionItem"/>).</summary>
    public ObservableCollection<object> Flat { get; } = [];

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
    private void ClearSearch() => Search = "";

    [RelayCommand]
    private Task NewAsync() => _flows.NewTransactionAsync(TransactionType.Buy);

    [RelayCommand]
    private Task EditAsync(TransactionItem? item) => item is null ? Task.CompletedTask : _flows.EditTransactionAsync(item.Model);

    [RelayCommand]
    private Task DeleteAsync(TransactionItem? item) => item is null ? Task.CompletedTask : _flows.DeleteTransactionAsync(item.Model);

    [RelayCommand]
    private Task ReceiptAsync(TransactionItem? item) => item is null ? Task.CompletedTask : _flows.ShowSaleReceiptAsync(item.Model);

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

            var filter = new TransactionFilter(Type, Product?.Id, Search);
            var list = TransactionList.Filter(_app.Db, filter, _app.Access.CanSeeFinance);

            Items.Clear();
            foreach (var i in list)
            {
                Items.Add(i);
            }

            Groups.Clear();
            Flat.Clear();
            foreach (var g in TransactionList.Groups(_app.Db, filter, _app.Clock.Today, _app.Access.CanSeeFinance))
            {
                Groups.Add(g);
                Flat.Add(g);
                foreach (var item in g.Items)
                {
                    Flat.Add(item);
                }
            }

            HasItems = Items.Count > 0;
            Summary = TransactionList.Summary(list, App.Currency);
            OnPropertyChanged(nameof(Currency));
        }
        finally
        {
            _refreshing = false;
        }
    }
}
