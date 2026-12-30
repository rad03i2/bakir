using System.Collections.ObjectModel;
using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;
using Makhzan.Presentation.Services;

namespace Makhzan.Presentation.Pages;

public sealed record Kpi(string Label, string Value, string Hint, string Accent, int Sign);

public sealed record AlertItem(string Name, string Color, string AvailableText, string StatusText, StockStatus Status)
{
    public string Kind => Display.StatusKind(Status);
    public string Initial => Display.Initial(Name);
    public string? IconKey => ProductCatalog.IconKey(Name);
    public bool HasIcon => IconKey is not null;
    public bool NoIcon => IconKey is null;
}

public sealed record BarItem(string Name, string Color, string ValueText, double Ratio);

/// <summary>يوم في رسم النشاط: نسبتا البيع والشراء (0..1) من أكبر عمود.</summary>
public sealed record DayBarItem(string Label, double SalesRatio, double PurchaseRatio, bool IsToday, string SalesText, string PurchasesText);

public sealed partial class DashboardViewModel : PageViewModel
{
    private readonly Workflows _flows;
    private readonly AppModel _app;
    private readonly INavigator _nav;

    [ObservableProperty]
    private bool _hasProducts;

    [ObservableProperty]
    private string _heroValue = "0";

    [ObservableProperty]
    private string _boughtText = "0";

    [ObservableProperty]
    private string _soldText = "0";

    /// <summary>نسبة ما استُرجع من رأس المال (0..1، وقد تتجاوز 1 عند الربح).</summary>
    [ObservableProperty]
    private double _recovery;

    [ObservableProperty]
    private int _recoveryPercent;

    [ObservableProperty]
    private string _balanceText = "0";

    [ObservableProperty]
    private string _balanceKind = "zero";

    [ObservableProperty]
    private string _profitText = "0";

    [ObservableProperty]
    private string _profitKind = "zero";

    [ObservableProperty]
    private string _profitIcon = "trend-up";

    [ObservableProperty]
    private string _productCountText = "0";

    [ObservableProperty]
    private string _weekSalesText = "0";

    [ObservableProperty]
    private string _weekPurchasesText = "0";

    [ObservableProperty]
    private bool _weekHasActivity;

    public DashboardViewModel(AppModel app, Workflows flows, INavigator nav)
        : base(app)
    {
        _app = app;
        _flows = flows;
        _nav = nav;
        Refresh();
    }

    public string ShopName => _app.ShopName;

    public string DateLine => ArabicDates.DateLine(_app.Clock.Today);

    public ObservableCollection<Kpi> Kpis { get; } = [];

    public ObservableCollection<AlertItem> Alerts { get; } = [];

    public ObservableCollection<BarItem> StockBars { get; } = [];

    public ObservableCollection<StockSlice> Slices { get; } = [];

    public ObservableCollection<DayBarItem> WeekDays { get; } = [];

    public ObservableCollection<TransactionItem> Recent { get; } = [];

    public bool HasAlerts => Alerts.Count > 0;

    [RelayCommand]
    private Task NewProductAsync() => _flows.NewProductAsync();

    [RelayCommand]
    private Task NewBuyAsync() => _flows.NewTransactionAsync(TransactionType.Buy);

    [RelayCommand]
    private Task NewSellAsync() => _flows.NewTransactionAsync(TransactionType.Sell);

    [RelayCommand]
    private Task NewTruckAsync() => _flows.NewTruckAsync();

    [RelayCommand]
    private Task NewCustomerAsync() => _flows.NewCustomerAsync(openAfter: true);

    [RelayCommand]
    private void OpenCustomers() => _nav.GoTo(PageId.Customers);

    [RelayCommand]
    private void OpenTrucks() => _nav.GoTo(PageId.Trucks);
    public bool CanCash => Access.CanSeeFinance && Access.CanViewPayments && Access.CanViewBookings;
    [RelayCommand] private void OpenCash() => _nav.OpenCash();
    [RelayCommand] private void OpenSales() => _nav.OpenMoney(true);
    [RelayCommand] private void OpenCollections() => _nav.OpenMoney(false);
    [ObservableProperty] private string _collectedText = "0";
    [RelayCommand] private void OpenBookings() => _nav.GoTo(PageId.Bookings);
    [RelayCommand] private void OpenFollowUp() => _nav.GoTo(PageId.FollowUp);
    [RelayCommand] private void OpenInventory() => _nav.GoTo(PageId.Reports);
    [RelayCommand] private void OpenTransactions() => _nav.GoTo(PageId.Transactions);
    [RelayCommand] private Task NewPaymentAsync() => _flows.NewPaymentAsync();

    /// <summary>ملخص الديون (لمن يملك عرض الزبائن).</summary>
    [ObservableProperty]
    private bool _hasDebts;

    [ObservableProperty]
    private string _receivableText = "0";

    [ObservableProperty]
    private string _debtorsText = "";

    [ObservableProperty]
    private bool _hasOverdue;

    [ObservableProperty]
    private string _overdueText = "";

    protected override void Refresh()
    {
        var report = _app.Report;
        HasProducts = report.Rows.Count > 0;
        OnPropertyChanged(nameof(Currency));
        OnPropertyChanged(nameof(ShopName));
        RefreshDebts();
        OnPropertyChanged(nameof(CanCash));
        OnPropertyChanged(nameof(DateLine));

        var t = report.Totals;
        HeroValue = Display.Num(t.StockValue);
        BoughtText = Display.Num(t.BoughtTotal);
        SoldText = Display.Num(t.SoldTotal);
        Recovery = DistributionBuilder.Recovery(report);
        RecoveryPercent = (int)(Recovery * 100);
        BalanceText = Display.Num(t.Balance);
        BalanceKind = Display.SignKind(t.Balance);
        ProfitText = Display.Num(t.Profit);
        ProfitKind = Display.SignKind(t.Profit);
        ProfitIcon = t.Profit >= 0 ? "trend-up" : "trend-down";
        ProductCountText = Display.Num(t.ProductCount);

        Kpis.Clear();
        if (HasProducts)
        {
            Kpis.Add(new Kpi("إجمالي الشراء", Display.Num(t.BoughtTotal), "رأس المال المصروف", "#0ea5e9", 0));
            Kpis.Add(new Kpi("إجمالي المبيعات", Display.Num(t.SoldTotal), "المقبوض من البيع", "#f59e0b", 0));
            Kpis.Add(new Kpi("الرصيد", Display.Num(t.Balance), "المبيعات − الشراء", t.Balance >= 0 ? "#16a34a" : "#dc2626", Display.Sign(t.Balance)));
            Kpis.Add(new Kpi("الربح الفعلي", Display.Num(t.Profit), "على ما بِعتَه فقط", t.Profit >= 0 ? "#16a34a" : "#dc2626", Display.Sign(t.Profit)));
            Kpis.Add(new Kpi("قيمة المخزون", Display.Num(t.StockValue), "المتوفر بسعر الشراء", "#8b5cf6", 0));
            var attention = t.LowCount + t.OutCount;
            Kpis.Add(new Kpi("المنتجات", Display.Num(t.ProductCount), attention > 0 ? $"{attention} تحتاج انتباه" : "كلها بحالة جيدة", "#64748b", 0));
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

        Slices.Clear();
        foreach (var s in DistributionBuilder.Slices(report))
        {
            Slices.Add(s);
        }

        var week = ActivityBuilder.Week(_app.Db, _app.Clock.Today);
        WeekHasActivity = week.HasActivity;
        WeekSalesText = Display.Num(week.SalesTotal);
        WeekPurchasesText = Display.Num(week.PurchasesTotal);
        WeekDays.Clear();
        for (var i = 0; i < week.Days.Count; i++)
        {
            var d = week.Days[i];
            WeekDays.Add(new DayBarItem(d.Label, week.Ratio(d.Sales), week.Ratio(d.Purchases), i == week.Days.Count - 1, Display.Num(d.Sales), Display.Num(d.Purchases)));
        }

        Recent.Clear();
        var products = _app.Db.Products.ToDictionary(p => p.Id);
        var customers = _app.Db.Customers.ToDictionary(c => c.Id);
        foreach (var tx in _app.Db.Transactions.Where(x => !x.Deleted).OrderByDescending(x => x.Date).ThenByDescending(x => x.UpdatedAt).Take(6))
        {
            Recent.Add(new TransactionItem(tx, products.GetValueOrDefault(tx.ProductId),
                tx.CustomerId is { } cid && customers.TryGetValue(cid, out var c) ? c.Name : "", _app.Access.CanSeeFinance));
        }
    }

    private void RefreshDebts()
    {
        if (!_app.Access.CanViewCustomers)
        {
            HasDebts = false;
            return;
        }

        var s = CustomerList.Stats(_app.Db, _app.Accounts, _app.Clock.Today);
        HasDebts = s.Total > 0;
        CollectedText = Display.Num(s.CollectedThisMonth);
        ReceivableText = Display.Num(s.Receivable);
        DebtorsText = s.WithDebt == 0 ? "لا ديون مستحقة" : $"{Display.Num(s.WithDebt)} زبون مدين";
        HasOverdue = s.Overdue > 0;
        OverdueText = $"{Display.Num(s.Overdue)} متأخر عن السداد";
    }
}
