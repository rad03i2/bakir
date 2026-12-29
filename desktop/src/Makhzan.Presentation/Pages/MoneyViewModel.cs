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
    [ObservableProperty] private string _search = "";
    [ObservableProperty] private string _heading = "";
    [ObservableProperty] private string _sum = "";
    [ObservableProperty] private bool _empty;
    partial void OnSearchChanged(string value) => Refresh();
    public void Open(bool sales) { _sales = sales; Search = ""; Refresh(); }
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
