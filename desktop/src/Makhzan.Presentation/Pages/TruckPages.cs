using System.Collections.ObjectModel;
using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;

namespace Makhzan.Presentation.Pages;

/// <summary>سجل الشاحنات: كل شاحنة وصلت بتفاصيلها وبنودها، وإضافة شاحنة جديدة بسهولة.</summary>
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

    [ObservableProperty]
    private bool _hasAny;

    [ObservableProperty]
    private bool _hasResults;

    [ObservableProperty]
    private bool _noMatches;

    [ObservableProperty]
    private string _summary = "";

    public TrucksViewModel(AppModel app, Workflows flows)
        : base(app)
    {
        _app = app;
        _flows = flows;
        Refresh();
    }

    public ObservableCollection<TruckItem> Items { get; } = [];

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
            var rows = TruckList.Rows(_app.Db, Search, _app.Access.CanSeeFinance);
            Items.Clear();
            foreach (var r in rows)
            {
                Items.Add(r);
            }

            HasAny = _app.Db.Trucks.Any(t => !t.Deleted);
            HasResults = Items.Count > 0;
        NoMatches = HasAny && !HasResults;
            Summary = $"{Display.Num(Items.Count)} شاحنة";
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

    public TruckDetailViewModel(AppModel app, Workflows flows, Truck truck, Action close)
        : base(app)
    {
        _app = app;
        _flows = flows;
        _close = close;
        Id = truck.Id;
        Refresh();
    }

    public string Id { get; }

    public ObservableCollection<TruckItemRow> Items { get; } = [];

    public bool ShowFinance => _app.Access.CanSeeFinance;

    private Truck? Model => _app.FindTruck(Id);

    [RelayCommand]
    private void Back() => _close();

    [RelayCommand]
    private Task AddItemAsync() => Model is { } t ? _flows.AddTruckItemAsync(t) : Task.CompletedTask;

    [RelayCommand]
    private Task EditAsync() => Model is { } t ? _flows.EditTruckAsync(t) : Task.CompletedTask;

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

        var item = new TruckItem(t, TruckTotals.Compute(_app.Db, t), _app.Access.CanSeeFinance);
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
        OnPropertyChanged(nameof(ShowFinance));
        OnPropertyChanged(nameof(Currency));
    }
}
