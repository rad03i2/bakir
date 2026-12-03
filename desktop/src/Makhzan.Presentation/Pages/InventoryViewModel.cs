using System.Collections.ObjectModel;
using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Makhzan.Core.Model;

namespace Makhzan.Presentation.Pages;

public sealed record InventoryTotalsView(string Bought, string Sold, string Balance, string BalanceKind, string Profit, string ProfitKind, string StockValue);

public sealed partial class InventoryViewModel : PageViewModel
{
    private readonly AppModel _app;
    private readonly Workflows _flows;
    private readonly DataActions _data;

    [ObservableProperty]
    private string _search = "";

    [ObservableProperty]
    private StockFilter _filter = StockFilter.All;

    [ObservableProperty]
    private InventoryTotalsView _totals = new("0", "0", "0", "zero", "0", "zero", "0");

    [ObservableProperty]
    private StockCounts _counts = new(0, 0, 0, 0);

    [ObservableProperty]
    private bool _hasRows;

    [ObservableProperty]
    private bool _hasResults;

    [ObservableProperty]
    private string _subtitle = "";

    public InventoryViewModel(AppModel app, Workflows flows, DataActions data)
        : base(app)
    {
        _app = app;
        _flows = flows;
        _data = data;
        Refresh();
    }

    public ObservableCollection<InventoryRowItem> Rows { get; } = [];

    public bool IsAll
    {
        get => Filter == StockFilter.All;
        set { if (value) { Filter = StockFilter.All; } }
    }

    public bool IsAvailable
    {
        get => Filter == StockFilter.Available;
        set { if (value) { Filter = StockFilter.Available; } }
    }

    public bool IsLow
    {
        get => Filter == StockFilter.Low;
        set { if (value) { Filter = StockFilter.Low; } }
    }

    public bool IsOut
    {
        get => Filter == StockFilter.Out;
        set { if (value) { Filter = StockFilter.Out; } }
    }

    partial void OnSearchChanged(string value) => Refresh();

    partial void OnFilterChanged(StockFilter value)
    {
        OnPropertyChanged(nameof(IsAll));
        OnPropertyChanged(nameof(IsAvailable));
        OnPropertyChanged(nameof(IsLow));
        OnPropertyChanged(nameof(IsOut));
        Refresh();
    }

    [RelayCommand]
    private void ClearSearch() => Search = "";

    [RelayCommand]
    private Task BuyAsync(InventoryRowItem? row) => _flows.NewTransactionAsync(TransactionType.Buy, row?.ProductId);

    [RelayCommand]
    private Task SellAsync(InventoryRowItem? row) => _flows.NewTransactionAsync(TransactionType.Sell, row?.ProductId);

    [RelayCommand]
    private Task EditAsync(InventoryRowItem? row) => row is null ? Task.CompletedTask : _flows.EditProductAsync(row.Row.Product);

    [RelayCommand]
    private Task NewProductAsync() => _flows.NewProductAsync();

    [RelayCommand]
    private Task ExportAsync() => _data.ExportInventoryAsync();

    protected override void Refresh()
    {
        var report = _app.Report;
        Rows.Clear();
        foreach (var r in InventoryList.Rows(report, Search, Filter))
        {
            Rows.Add(new InventoryRowItem(r));
        }

        var t = report.Totals;
        Totals = new InventoryTotalsView(
            Display.Num(t.BoughtTotal), Display.Num(t.SoldTotal), Display.Num(t.Balance), Display.SignKind(t.Balance),
            Display.Num(t.Profit), Display.SignKind(t.Profit), Display.Num(t.StockValue));
        Counts = InventoryList.Counts(report);
        HasRows = report.Rows.Count > 0;
        HasResults = Rows.Count > 0;
        Subtitle = $"{Display.Num(report.Rows.Count)} صنف · قيمة المخزون {Display.Num(t.StockValue)} {App.Currency}";
        OnPropertyChanged(nameof(Currency));
    }
}
