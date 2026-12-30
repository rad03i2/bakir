using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Makhzan.Core.Cloud;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;
using Makhzan.Presentation.Services;

namespace Makhzan.Presentation.Pages;

public sealed record MoneyRow(string Name, string Detail, DateOnly Date, long Stamp, decimal Amount, Transaction? Sale, Payment? Payment, bool CanOpen)
{
    public string AmountText => Display.Num(Amount) + " د.ع";
    public string DateText => Date.ToString("yyyy-MM-dd", System.Globalization.CultureInfo.InvariantCulture);
}

public sealed partial class MoneyViewModel(AppModel app, Workflows flows) : PageViewModel(app)
{
    public BulkObservableCollection<MoneyRow> Rows { get; } = [];
    public bool CanSales => Access.Can(Perm.SalesView) && Access.CanViewProducts;
    public bool CanPayments => Access.CanViewCustomers && Access.CanViewPayments;
    private bool _sales;
    public bool CanCash => CanSales && CanPayments && Access.CanSeeFinance;
    [ObservableProperty] private bool _cash;
    [ObservableProperty] private string _breakdown = "";
    [ObservableProperty] private int _period = 3;
    [ObservableProperty] private int _kind;
    [ObservableProperty] private DateTime? _from;
    [ObservableProperty] private DateTime? _to;
    public string[] Periods { get; } = ["اليوم","أمس","هذا الأسبوع","هذا الشهر","الشهر السابق","هذه السنة","كل الفترات","فترة مخصصة"];
    public string[] Kinds { get; } = ["الكل","من البيع","تسديد الديون"];
    public bool Custom => Period == 7;
    partial void OnPeriodChanged(int value) { OnPropertyChanged(nameof(Custom)); Refresh(); }
    partial void OnKindChanged(int value) => Refresh();
    partial void OnFromChanged(DateTime? value) => Refresh();
    partial void OnToChanged(DateTime? value) => Refresh();

    [RelayCommand]
    public void OpenCash()
    {
        if (!CanCash) return;
        var today = BaghdadToday();
        From = today.AddDays(1-today.Day).ToDateTime(TimeOnly.MinValue);
        To = today.ToDateTime(TimeOnly.MinValue);
        Kind = 0; Period = 3; Cash = true; Search = ""; Refresh();
    }

    private static DateOnly BaghdadToday() => DateOnly.FromDateTime(
        TimeZoneInfo.ConvertTimeBySystemTimeZoneId(DateTimeOffset.UtcNow, "Asia/Baghdad").DateTime);

    private void RefreshCash()
    {
        var today = BaghdadToday();
        var month = today.AddDays(1-today.Day);
        var (start,end) = Period switch
        {
            0 => (today,today),
            1 => (today.AddDays(-1),today.AddDays(-1)),
            2 => (today.AddDays(-(((int)today.DayOfWeek+1)%7)),today),
            3 => (month,today),
            4 => (month.AddMonths(-1),month.AddDays(-1)),
            5 => (today.AddDays(1-today.DayOfYear),today),
            6 => (DateOnly.MinValue,DateOnly.MaxValue),
            _ => (From.HasValue ? DateOnly.FromDateTime(From.Value) : DateOnly.MaxValue,
                  To.HasValue ? DateOnly.FromDateTime(To.Value) : DateOnly.MinValue)
        };
        var invalid = start > end || (Custom && (From is null || To is null));
        Rows.Clear();
        if (CanCash && !invalid)
        {
            var q = Search.Trim();
            Rows.ReplaceAll(CashEntries(App.Db).Where(x => x.Date >= start && x.Date <= end &&
                (Kind != 1 || x.Sale != null) && (Kind != 2 || x.Payment != null) &&
                (x.Name.Contains(q,StringComparison.CurrentCultureIgnoreCase) || x.Detail.Contains(q,StringComparison.CurrentCultureIgnoreCase))));
        }
        var sold = Rows.Where(x => x.Sale != null).Sum(x => x.Amount);
        var received = Rows.Where(x => x.Payment != null).Sum(x => x.Amount);
        Heading = !CanCash ? "لا توجد صلاحية" : invalid ? "راجع تاريخ البداية والنهاية" : $"إجمالي المقبوضات   ·   {Rows.Count} حركة";
        Breakdown = $"من البيع   {Display.Num(sold)} د.ع      •      تسديد الديون   {Display.Num(received)} د.ع";
        Sum = Display.Num(Numbers.R2(sold+received)) + " د.ع";
        Empty = Rows.Count == 0;
    }

    public static IEnumerable<MoneyRow> CashEntries(Database db)
    {
        var names = db.Customers.ToDictionary(x => x.Id,x => x.Name,StringComparer.Ordinal);
        var products = db.Products.ToDictionary(x => x.Id,x => x.Name,StringComparer.Ordinal);
        var rows = new List<MoneyRow>();
        static string Detail(params string[] parts) => string.Join(" · ", parts.Where(x => !string.IsNullOrWhiteSpace(x)));
        static string Number(string n) => string.IsNullOrWhiteSpace(n) ? "" : "وصل " + n;
        foreach (var t in db.Transactions.GroupBy(x => x.Id).Select(g => g.MaxBy(x => x.UpdatedAt)!))
        {
            if (t.Deleted || t.Type != TransactionType.Sell || t.Paid <= 0) continue;
            var name = names.GetValueOrDefault(t.CustomerId ?? "") ?? (t.Party.Length > 0 ? t.Party : t.CustomerId is null ? "بيع نقدي" : "زبون سابق");
            var source = t.Paid < t.RoundedTotal ? "دفعة عند البيع" : "بيع مدفوع";
            rows.Add(new(name, Detail(source,products.GetValueOrDefault(t.ProductId,""),Number(t.ReceiptNo),t.Note), t.Date,t.UpdatedAt,t.Paid,t,null,true));
        }
        foreach (var p in db.Payments.GroupBy(x => x.Id).Select(g => g.MaxBy(x => x.UpdatedAt)!))
        {
            if (p.Deleted || p.Kind != PaymentKind.Payment || p.Amount <= 0) continue;
            var method = p.Method switch { PaymentMethod.Cash => "نقداً", PaymentMethod.Transfer => "تحويل", PaymentMethod.Check => "صك", _ => "أخرى" };
            rows.Add(new(names.GetValueOrDefault(p.CustomerId,"زبون سابق"), Detail("تسديد دين",method,Number(p.ReceiptNo),p.Note),p.Date,p.UpdatedAt,p.Amount,null,p,true));
        }
        return rows.OrderByDescending(x => x.Date).ThenByDescending(x => x.Stamp);
    }
    [ObservableProperty] private string _search = "";
    [ObservableProperty] private string _heading = "";
    [ObservableProperty] private string _sum = "";
    [ObservableProperty] private bool _empty;
    partial void OnSearchChanged(string value) => Refresh();
    public void Open(bool sales) { Cash = false; _sales = sales; Search = ""; Refresh(); }
    [RelayCommand] private void Sales() => Open(true);
    [RelayCommand] private void Payments() => Open(false);

    [RelayCommand]
    private async Task ReceiptAsync(MoneyRow? row)
    {
        if (row?.Sale is { } sale && CanSales && (sale.CustomerId is null || CanPayments))
            await flows.ShowSaleReceiptAsync(sale).ConfigureAwait(true);
        else if (row?.Payment is { } payment && CanPayments)
            await flows.ShowPaymentReceiptAsync(payment).ConfigureAwait(true);
    }

    protected override void Refresh()
    {
        OnPropertyChanged(nameof(CanSales));
        OnPropertyChanged(nameof(CanPayments));
        OnPropertyChanged(nameof(CanCash));
        if (Cash) { RefreshCash(); return; }
        var today = App.Clock.Today;
        var names = App.ActiveCustomers.ToDictionary(c => c.Id, c => c.Name, StringComparer.Ordinal);
        var entries = new List<MoneyRow>();
        if (_sales && CanSales)
        {
            var products = App.ActiveProducts.ToDictionary(p => p.Id, p => p.Name, StringComparer.Ordinal);
            foreach (var tx in App.Db.Transactions)
            {
                if (tx.Deleted || tx.Type != TransactionType.Sell || !products.TryGetValue(tx.ProductId, out var product)) continue;
                var name = tx.CustomerId is not null && !Access.CanViewCustomers ? "بيع آجل" :
                    names.GetValueOrDefault(tx.CustomerId ?? "") ?? (tx.Party.Length > 0 ? tx.Party : tx.CustomerId is null ? "بيع نقدي" : "زبون سابق");
                var detail = product + " × " + Display.Num(tx.Qty) + " · " + Display.Num(tx.Price) + " د.ع" +
                    (tx.ReceiptNo.Length > 0 ? " · وصل " + tx.ReceiptNo : "");
                entries.Add(new(name, detail, tx.Date, tx.UpdatedAt, tx.Total, tx, null, tx.CustomerId is null || CanPayments));
            }
        }
        else if (!_sales && CanPayments)
        {
            foreach (var p in App.Db.Payments)
            {
                if (p.Deleted || p.Kind != PaymentKind.Payment || p.Date.Year != today.Year || p.Date.Month != today.Month ||
                    !names.TryGetValue(p.CustomerId, out var name)) continue;
                entries.Add(new(name, p.ReceiptNo.Length > 0 ? "وصل " + p.ReceiptNo : "تسديد", p.Date, p.UpdatedAt, p.Amount, null, p, true));
            }
        }
        var q = Search.Trim();
        Rows.ReplaceAll(entries.Where(x => x.Name.Contains(q, StringComparison.CurrentCultureIgnoreCase) ||
            x.Detail.Contains(q, StringComparison.CurrentCultureIgnoreCase)).OrderByDescending(x => x.Date).ThenByDescending(x => x.Stamp));
        Heading = (_sales ? "مبيعات كل الفترات" : $"تسديدات {today.Month} / {today.Year}") + $"   ·   {Rows.Count} حركة";
        Sum = Display.Num(Numbers.R2(Rows.Sum(x => x.Amount))) + " د.ع";
        Empty = Rows.Count == 0;
    }
}
