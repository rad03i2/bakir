using System.Collections.ObjectModel;
using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Makhzan.Core.Model;
using Makhzan.Core.Logic;

namespace Makhzan.Presentation.Pages;

public sealed record InventoryTotalsView(string Bought, string Sold, string Balance, string BalanceKind, string Profit, string ProfitKind, string StockValue);

public sealed partial class InventoryViewModel : PageViewModel
{
    private readonly AppModel _app;
    private readonly Workflows _flows;
    private readonly Services.INavigator? _nav;

    public sealed record TruckFilter(string? Id, string Name) { public override string ToString() => Name; }
    public BulkObservableCollection<TruckFilter> TruckFilters { get; } = [];
    [ObservableProperty] private TruckFilter? _selectedTruck;
    partial void OnSelectedTruckChanged(TruckFilter? value) => Refresh();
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

    public InventoryViewModel(AppModel app, Workflows flows, Services.INavigator? nav = null)
        : base(app)
    {
        _app = app;
        _flows = flows;
        _nav = nav;
        Refresh();
    }

    public BulkObservableCollection<InventoryRowItem> Rows { get; } = [];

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

    [RelayCommand] private void OpenTable() => _nav?.GoTo(Services.PageId.InventoryTable);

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

    protected override void Refresh()
    {
        var report = _app.Report;
        var options = new[] { new TruckFilter(null,"كل التريلات") }.Concat(_app.Db.Trucks.Where(t=>!t.Deleted).Select(t=>new TruckFilter(t.Id,string.IsNullOrWhiteSpace(t.TruckNo)?Display.Date(t.ArrivedOn):t.TruckNo))).ToArray();
        if (!TruckFilters.SequenceEqual(options)) TruckFilters.ReplaceAll(options);
        if (SelectedTruck?.Id is { } id && _app.FindTruck(id) is not null)
        {
            var trailer = TrailerReports.Compute(_app.Db,_app.Clock.Today).FirstOrDefault(t=>t.TruckId==id);
            var rows = (trailer?.Lines ?? []).Select(l=>
            {
                var p = _app.FindProduct(l.ProductId);
                if(p is null) return null;
                var buy = l.PurchasedQty>0?l.PurchaseTotal/l.PurchasedQty:p.BuyPrice;
                var sell = l.SoldQty>0?l.SalesTotal/l.SoldQty:p.SellPrice;
                var status=l.AvailableQty<0?StockStatus.Negative:l.AvailableQty==0?StockStatus.Out:l.AvailableQty<=_app.Db.Settings.StockAlertLimit?StockStatus.Low:StockStatus.Ok;
                return new InventoryRow(p,l.PurchasedQty,l.PurchaseTotal,l.SoldQty,l.SalesTotal,buy,sell,l.AvailableQty,l.Pallets,l.Balance,l.Profit,l.PurchaseTotal-l.SoldCost,status);
            }).OfType<InventoryRow>().ToArray();
            report=new InventoryReport(rows,new InventoryTotals(rows.Sum(r=>r.BoughtTotal),rows.Sum(r=>r.SoldTotal),rows.Sum(r=>r.Balance),rows.Sum(r=>r.Profit),rows.Sum(r=>r.StockValue),rows.Length,rows.Count(r=>r.Status==StockStatus.Low),rows.Count(r=>r.Status==StockStatus.Out)));
        }
        Rows.ReplaceAll(InventoryList.Rows(report, Search, Filter).Select(r => new InventoryRowItem(r)));

        var t = report.Totals;
        Totals = new InventoryTotalsView(
            Display.Num(t.BoughtTotal), Display.Num(t.SoldTotal), Display.Num(t.Balance), Display.SignKind(t.Balance),
            Display.Num(t.Profit), Display.SignKind(t.Profit), Display.Num(t.StockValue));
        Counts = InventoryList.Counts(report);
        HasRows = report.Rows.Count > 0;
        HasResults = Rows.Count > 0;
        Subtitle = $"{Display.Num(report.Rows.Count)} منتج · قيمة المخزون {Display.Num(t.StockValue)} {App.Currency}";
        OnPropertyChanged(nameof(Currency));
    }
}
