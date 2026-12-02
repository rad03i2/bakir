using System.Collections.ObjectModel;
using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Makhzan.Core.Model;

namespace Makhzan.Presentation.Pages;

public sealed record InventoryTotalsView(string Bought, string Sold, string Balance, int BalanceSign, string Profit, int ProfitSign);

public sealed partial class InventoryViewModel : PageViewModel
{
    private readonly AppModel _app;
    private readonly Workflows _flows;
    private readonly DataActions _data;

    [ObservableProperty]
    private string _search = "";

    [ObservableProperty]
    private InventoryTotalsView _totals = new("0", "0", "0", 0, "0", 0);

    [ObservableProperty]
    private bool _hasRows;

    [ObservableProperty]
    private bool _hasResults;

    public InventoryViewModel(AppModel app, Workflows flows, DataActions data)
        : base(app)
    {
        _app = app;
        _flows = flows;
        _data = data;
        Refresh();
    }

    public ObservableCollection<InventoryRowItem> Rows { get; } = [];

    partial void OnSearchChanged(string value) => Refresh();

    [RelayCommand]
    private Task BuyAsync(InventoryRowItem? row) => _flows.NewTransactionAsync(TransactionType.Buy, row?.ProductId);

    [RelayCommand]
    private Task SellAsync(InventoryRowItem? row) => _flows.NewTransactionAsync(TransactionType.Sell, row?.ProductId);

    [RelayCommand]
    private Task NewProductAsync() => _flows.NewProductAsync();

    [RelayCommand]
    private Task ExportAsync() => _data.ExportInventoryAsync();

    protected override void Refresh()
    {
        var q = Search.Trim();
        var report = _app.Report;
        Rows.Clear();
        foreach (var r in report.Rows.Where(r => q.Length == 0 || r.Product.Name.Contains(q, StringComparison.CurrentCultureIgnoreCase)))
        {
            Rows.Add(new InventoryRowItem(r));
        }

        var t = report.Totals;
        Totals = new InventoryTotalsView(Display.Num(t.BoughtTotal), Display.Num(t.SoldTotal), Display.Num(t.Balance), Display.Sign(t.Balance), Display.Num(t.Profit), Display.Sign(t.Profit));
        HasRows = report.Rows.Count > 0;
        HasResults = Rows.Count > 0;
        OnPropertyChanged(nameof(Currency));
    }
}
