using System.Collections.ObjectModel;
using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;

namespace Makhzan.Presentation.Pages;

/// <summary>سجل التريلات: كل تريلة بحسابها المستقل (تواريخها وربحها) ومنتجاتها، وإضافة تريلة جديدة بسهولة.</summary>
public sealed partial class TrucksViewModel : PageViewModel
{
    private readonly AppModel _app;
    private readonly Workflows _flows;
    private bool _refreshing;

    [ObservableProperty]
    private string _search = "";

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(ShowList))]
    private TruckDetailViewModel? _detail;

    /// <summary>صفحة التفاصيل المُغلَقة تُلغى كي لا تبقى مشتركة في كل تغيير بعدها.</summary>
    partial void OnDetailChanged(TruckDetailViewModel? oldValue, TruckDetailViewModel? newValue) { oldValue?.Table.Dispose(); oldValue?.Dispose(); }

    [ObservableProperty]
    private bool _hasAny;

    [ObservableProperty]
    private bool _hasResults;

    [ObservableProperty]
    private bool _noMatches;

    [ObservableProperty]
    private string _summary = "";

    /// <summary>عدد التريلات المعروضة.</summary>
    [ObservableProperty]
    private string _countText = "0";

    /// <summary>عدد التريلات الجارية (لم تنتهِ كميتها ولم تُغلق).</summary>
    [ObservableProperty]
    private string _openCountText = "0";

    /// <summary>مجموع أرباح التريلات المعروضة (يُخفى عمّن لا يملك finance.view).</summary>
    [ObservableProperty]
    private string _totalProfitText = "";

    [ObservableProperty]
    private string _totalProfitTag = "";

    public bool ShowFinance => _app.Access.CanSeeFinance;

    public TrucksViewModel(AppModel app, Workflows flows)
        : base(app)
    {
        _app = app;
        _flows = flows;
        Refresh();
    }

    public BulkObservableCollection<TruckItem> Items { get; } = [];

    public bool ShowList => Detail is null;

    partial void OnSearchChanged(string value) => Refresh();

    [RelayCommand]
    private void ClearSearch() => Search = "";

    [RelayCommand]
    private Task NewAsync() => _flows.NewTruckAsync();

    [RelayCommand]
    private void Open(TruckItem? item)
    {
        if (item is not null)
        {
            OpenById(item.Id);
        }
    }

    [RelayCommand]
    private void Back() => Detail = null;

    public void OpenById(string truckId)
    {
        if (_app.FindTruck(truckId) is { } t)
        {
            Detail = new TruckDetailViewModel(_app, _flows, t, () => Detail = null);
        }
    }

    protected override void Refresh()
    {
        if (_refreshing)
        {
            return;
        }

        _refreshing = true;
        try
        {
            var rows = TruckList.Rows(_app.Db, Search, _app.Access.CanSeeFinance, _app.Clock.Today);
            Items.ReplaceAll(rows);

            HasAny = _app.Db.Trucks.Any(t => !t.Deleted);
            HasResults = Items.Count > 0;
            NoMatches = HasAny && !HasResults;
            Summary = $"{Display.Num(Items.Count)} تريلة";
            CountText = Display.Num(Items.Count);
            OpenCountText = Display.Num(rows.Count(r => r.IsOpen));
            var profit = rows.Sum(r => r.Report.Totals.Profit);
            TotalProfitText = ShowFinance ? Display.Num(profit) : "";
            TotalProfitTag = ShowFinance ? Display.SignKind(profit) : "";
            OnPropertyChanged(nameof(ShowFinance));
            OnPropertyChanged(nameof(Currency));
            if (Detail is not null && _app.FindTruck(Detail.Id) is null)
            {
                Detail = null;
            }
        }
        finally
        {
            _refreshing = false;
        }
    }
}

public sealed record ExpenseItem(string Description, string AmountText);

public sealed partial class TruckDetailViewModel : PageViewModel
{
    private readonly AppModel _app;
    private readonly Workflows _flows;
    private readonly Action _close;

    [ObservableProperty]
    private string _title = "";

    [ObservableProperty]
    private string _dateText = "";

    [ObservableProperty]
    private string _plateText = "";

    [ObservableProperty]
    private string _driverText = "";

    [ObservableProperty]
    private string _supplierText = "";

    [ObservableProperty]
    private string _note = "";

    [ObservableProperty]
    private string _itemsTotalText = "0";

    [ObservableProperty]
    private string _extraText = "0";

    [ObservableProperty]
    private string _grandText = "0";

    [ObservableProperty]
    private string _countText = "";

    [ObservableProperty]
    private bool _hasItems;

    /// <summary>الحساب المستقل لهذه التريلة: تواريخها وتكاليفها ومبيعاتها وربحها.</summary>
    [ObservableProperty]
    private TruckItem? _trailer;

    [ObservableProperty]
    private bool _hasLines;

    /// <summary>جارية (لم تنتهِ كميتها ولم تُغلق) فيمكن إنهاؤها يدوياً اليوم.</summary>
    [ObservableProperty]
    private bool _canClose;

    /// <summary>أُغلقت يدوياً فيمكن إعادة فتحها.</summary>
    [ObservableProperty]
    private bool _canReopen;

    public TruckDetailViewModel(AppModel app, Workflows flows, Truck truck, Action close)
        : base(app)
    {
        _app = app;
        _flows = flows;
        _close = close;
        Id = truck.Id;
        Table = new InventoryTableViewModel(app, Id);
        Refresh();
    }

    public InventoryTableViewModel Table { get; }
    [ObservableProperty] private bool _showTable;
    [RelayCommand] private void ToggleTable() => ShowTable = !ShowTable;
    public string Id { get; }

    public ObservableCollection<TruckItemRow> Items { get; } = [];

    /// <summary>أسطر المنتجات بشرائح أسعار البيع والمتوفر والباليتات والربح (كصفوف كتلة إكسل).</summary>
    public ObservableCollection<TrailerLineRow> Lines { get; } = [];

    public bool ShowFinance => _app.Access.CanSeeFinance;

    public ObservableCollection<ExpenseItem> Expenses { get; } = [];
    public bool CanEditExpenses => TruckExpenses.CanEdit(_app.Access);
    public bool CanManageExpenses => CanEditExpenses && Expenses.Count > 0;
    public bool NoExpenses => Expenses.Count == 0;

    [RelayCommand]
    private Task AddExpenseAsync() => Model is { } t ? _flows.EditExpensesAsync(t, true) : Task.CompletedTask;

    [RelayCommand]
    private Task ManageExpensesAsync() => Model is { } t ? _flows.EditExpensesAsync(t, false) : Task.CompletedTask;

    private Truck? Model => _app.FindTruck(Id);

    [RelayCommand]
    private void Back() => _close();

    [RelayCommand]
    private Task AddItemAsync() => Model is { } t ? _flows.AddTruckItemAsync(t) : Task.CompletedTask;

    [RelayCommand]
    private Task EditAsync() => Model is { } t ? _flows.EditTruckAsync(t) : Task.CompletedTask;

    /// <summary>إنهاء التريلة اليوم (تاريخ انتهاء يدوي).</summary>
    [RelayCommand]
    private Task CloseAsync() => Model is { } t ? _flows.SetTruckClosedAsync(t, close: true) : Task.CompletedTask;

    /// <summary>إلغاء الإغلاق اليدوي: يعود تاريخ الانتهاء ليُحسب من نفاد الكمية.</summary>
    [RelayCommand]
    private Task ReopenAsync() => Model is { } t ? _flows.SetTruckClosedAsync(t, close: false) : Task.CompletedTask;

    [RelayCommand]
    private async Task DeleteAsync()
    {
        if (Model is { } t && await _flows.DeleteTruckAsync(t).ConfigureAwait(true))
        {
            _close();
        }
    }

    [RelayCommand]
    private Task EditItemAsync(TruckItemRow? row) => row is null ? Task.CompletedTask : _flows.EditTransactionAsync(row.Model);

    [RelayCommand]
    private Task DeleteItemAsync(TruckItemRow? row) => row is null ? Task.CompletedTask : _flows.DeleteTransactionAsync(row.Model);

    protected override void Refresh()
    {
        if (Model is not { } t)
        {
            return;
        }

        var item = TruckList.One(_app.Db, t.Id, _app.Access.CanSeeFinance, _app.Clock.Today)!;
        Trailer = item;
        Title = item.Title;
        DateText = item.DateText;
        PlateText = t.Plate;
        DriverText = string.Join(" · ", new[] { t.DriverName, t.DriverPhone }.Where(s => s.Length > 0));
        SupplierText = t.Supplier;
        Note = t.Note;
        var s = item.Summary;
        ItemsTotalText = Display.Num(s.ItemsTotal);
        ExtraText = Display.Num(s.ExtraCosts);
        GrandText = Display.Num(s.GrandTotal);
        CountText = item.ItemsText;
        Items.Clear();
        foreach (var r in TruckList.Items(_app.Db, t, _app.Access.CanSeeFinance))
        {
            Items.Add(r);
        }

        HasItems = Items.Count > 0;
        Lines.Clear();
        foreach (var l in TruckList.Lines(_app.Db, item))
        {
            Lines.Add(l);
        }

        Expenses.Clear();
        if (ShowFinance)
        {
            foreach (var row in TruckExpenses.Visible(t))
                Expenses.Add(new ExpenseItem(row.Description, Display.Num(row.Amount)));
        }
        OnPropertyChanged(nameof(CanEditExpenses));
        OnPropertyChanged(nameof(CanManageExpenses));
        OnPropertyChanged(nameof(NoExpenses));
        HasLines = Lines.Count > 0;
        CanClose = item.IsOpen && _app.Access.CanEditTrucks;
        CanReopen = t.Extra.ClosedOn is not null && _app.Access.CanEditTrucks;
        OnPropertyChanged(nameof(ShowFinance));
        OnPropertyChanged(nameof(Currency));
    }
}
