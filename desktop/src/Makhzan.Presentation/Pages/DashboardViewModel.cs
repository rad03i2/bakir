using System.Collections.ObjectModel;
using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;
using Makhzan.Presentation.Services;

namespace Makhzan.Presentation.Pages;

public sealed record Kpi(string Label, string Value, string Hint, string Accent, int Sign);

public sealed record AlertItem(string Name, string Color, string AvailableText, string StatusText, StockStatus Status);

public sealed record BarItem(string Name, string Color, string ValueText, double Ratio);

public sealed partial class DashboardViewModel : PageViewModel
{
    private readonly Workflows _flows;
    private readonly AppModel _app;
    private readonly DataActions _data;

    [ObservableProperty]
    private bool _hasProducts;

    public DashboardViewModel(AppModel app, Workflows flows, DataActions data)
        : base(app)
    {
        _app = app;
        _flows = flows;
        _data = data;
        Refresh();
    }

    public ObservableCollection<Kpi> Kpis { get; } = [];

    public ObservableCollection<AlertItem> Alerts { get; } = [];

    public ObservableCollection<BarItem> StockBars { get; } = [];

    public ObservableCollection<TransactionItem> Recent { get; } = [];

    public bool HasAlerts => Alerts.Count > 0;

    [RelayCommand]
    private Task NewProductAsync() => _flows.NewProductAsync();

    [RelayCommand]
    private Task LoadDemoAsync() => _data.LoadDemoAsync();

    protected override void Refresh()
    {
        var report = _app.Report;
        HasProducts = report.Rows.Count > 0;
        OnPropertyChanged(nameof(Currency));

        var t = report.Totals;
        Kpis.Clear();
        if (HasProducts)
        {
            Kpis.Add(new Kpi("إجمالي الشراء", Display.Num(t.BoughtTotal), "رأس المال المصروف", "#0ea5e9", 0));
            Kpis.Add(new Kpi("إجمالي المبيعات", Display.Num(t.SoldTotal), "المقبوض من البيع", "#f59e0b", 0));
            Kpis.Add(new Kpi("الرصيد", Display.Num(t.Balance), "المبيعات − الشراء", t.Balance >= 0 ? "#16a34a" : "#dc2626", Display.Sign(t.Balance)));
            Kpis.Add(new Kpi("الربح الفعلي", Display.Num(t.Profit), "على ما بِعتَه فقط", t.Profit >= 0 ? "#16a34a" : "#dc2626", Display.Sign(t.Profit)));
            Kpis.Add(new Kpi("قيمة المخزون", Display.Num(t.StockValue), "المتوفر بسعر الشراء", "#8b5cf6", 0));
            var attention = t.LowCount + t.OutCount;
            Kpis.Add(new Kpi("الأصناف", Display.Num(t.ProductCount), attention > 0 ? $"{attention} تحتاج انتباه" : "كلها بحالة جيدة", "#64748b", 0));
        }

        Alerts.Clear();
        foreach (var r in report.Rows.Where(r => r.Status is StockStatus.Low or StockStatus.Out or StockStatus.Negative))
        {
            Alerts.Add(new AlertItem(r.Product.Name, r.Product.Color, $"المتوفر: {Display.Num(r.Available)} {r.Product.Unit}", Display.StatusText(r.Status), r.Status));
        }

        OnPropertyChanged(nameof(HasAlerts));

        StockBars.Clear();
        var top = report.Rows.Where(r => r.StockValue > 0).OrderByDescending(r => r.StockValue).Take(7).ToList();
        var max = top.Count > 0 ? top[0].StockValue : 1m;
        foreach (var r in top)
        {
            StockBars.Add(new BarItem(r.Product.Name, r.Product.Color, Display.Num(r.StockValue), Math.Max(0.02, (double)(r.StockValue / max))));
        }

        Recent.Clear();
        var products = _app.Db.Products.ToDictionary(p => p.Id);
        foreach (var tx in _app.Db.Transactions.Where(x => !x.Deleted).OrderByDescending(x => x.Date).ThenByDescending(x => x.UpdatedAt).Take(6))
        {
            Recent.Add(new TransactionItem(tx, products.GetValueOrDefault(tx.ProductId)));
        }
    }
}
