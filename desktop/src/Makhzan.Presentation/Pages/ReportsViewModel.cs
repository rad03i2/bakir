using CommunityToolkit.Mvvm.ComponentModel;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;

namespace Makhzan.Presentation.Pages;

public sealed record PeriodResult(decimal Sales, decimal Purchases, decimal GrossProfit, decimal SoldUnits, int Operations, IReadOnlyList<ReportProduct> Products);
public sealed record ReportProduct(string Name, decimal Amount)
{
    public string Value => Display.Num(Amount) + " د.ع";
}
public static class PeriodReports
{
    public static PeriodResult Compute(Database db, DateOnly start, DateOnly end)
    {
        var history = db.Transactions.Where(t => !t.Deleted && t.Date <= end).ToArray();
        var cost = InventoryCalculator.Compute(db with { Transactions = history, Products = db.Products.Select(p => p with { Deleted = false }).ToArray() }).Rows.ToDictionary(r => r.Id, r => r.AvgBuy);
        var allocations = new Dictionary<string, (decimal Qty, decimal Cost)>(StringComparer.Ordinal);
        TrailerReports.Compute(db with { Transactions = history }, end, allocations);
        decimal CostOf(Transaction t)
        {
            var allocated = allocations.GetValueOrDefault(t.Id);
            return allocated.Cost + Math.Max(0,t.Qty-allocated.Qty)*cost.GetValueOrDefault(t.ProductId);
        }
        var rows = history.Where(t => t.Date >= start).ToArray();
        var sales = rows.Where(t => t.Type == TransactionType.Sell).ToArray();
        var names = db.Products.GroupBy(p => p.Id).ToDictionary(g => g.Key, g => g.First().Name);
        var products = sales.GroupBy(t => t.ProductId).Select(g => new ReportProduct(names.GetValueOrDefault(g.Key, "منتج"), g.Sum(t => t.Total))).OrderByDescending(p => p.Amount).ToArray();
        return new(sales.Sum(t => t.Total), rows.Where(t => t.Type == TransactionType.Buy).Sum(t => t.Total), sales.Sum(t => t.Total - CostOf(t)), sales.Sum(t => t.Qty), rows.Length, products);
    }
}
public sealed record ReportBar(string Label, double Ratio, string Value);
public sealed partial class ReportsViewModel : PageViewModel
{
    public ReportsViewModel(AppModel app) : base(app) { Refresh(); }
    public IReadOnlyList<string> Periods { get; } = ["آخر 7 أيام", "هذا الشهر", "الشهر السابق", "هذا العام"];
    [ObservableProperty] private int _selectedPeriod = 1;
    [ObservableProperty] private string _dates = "";
    [ObservableProperty] private string _sales = "0";
    [ObservableProperty] private string _purchases = "0";
    [ObservableProperty] private string _profit = "0";
    [ObservableProperty] private string _units = "0";
    [ObservableProperty] private string _previousProfit = "0";
    [ObservableProperty] private string _previousSales = "0";
    public BulkObservableCollection<ReportBar> Bars { get; } = [];
    partial void OnSelectedPeriodChanged(int value) => Refresh();
    protected override void Refresh()
    {
        if (!App.Access.CanSeeFinance || !App.Access.CanViewReports) return;
        var today = App.Clock.Today;
        var month = new DateOnly(today.Year,today.Month,1);
        var start = SelectedPeriod switch { 0 => today.AddDays(-6), 2 => month.AddMonths(-1), 3 => new DateOnly(today.Year,1,1), _ => month };
        var end = SelectedPeriod == 2 ? month.AddDays(-1) : today;
        var days = end.DayNumber - start.DayNumber + 1;
        var previous = PeriodReports.Compute(App.Db, start.AddDays(-days), start.AddDays(-1));
        var result = PeriodReports.Compute(App.Db,start,end);
        Dates = $"{Display.Date(start)} — {Display.Date(end)}";
        Sales = Display.Num(result.Sales) + " د.ع"; Purchases = Display.Num(result.Purchases) + " د.ع";
        Profit = Display.Num(result.GrossProfit) + " د.ع"; Units = Display.Num(result.SoldUnits);
        PreviousProfit = Display.Num(previous.GrossProfit) + " د.ع"; PreviousSales = Display.Num(previous.Sales) + " د.ع";
        var max = Math.Max(1,result.Products.Select(p => p.Amount).DefaultIfEmpty(0).Max());
        Bars.ReplaceAll(result.Products.Select(p => new ReportBar(p.Name,(double)(p.Amount/max),p.Value)));
    }
}
