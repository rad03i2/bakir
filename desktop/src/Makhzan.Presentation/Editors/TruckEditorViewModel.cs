using System.Text.RegularExpressions;
using CommunityToolkit.Mvvm.ComponentModel;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;

namespace Makhzan.Presentation.Editors;

/// <summary>
/// تريلة: رقمها ولوحتها والسائق والمورد وتواريخها (دخول وشراء وانتهاء اختياري) والإيجار والمصروفات.
/// منتجاتها تُضاف من تفاصيل التريلة، وتاريخ منتجاتها يتبع تاريخ الشراء.
/// </summary>
public sealed partial class TruckEditorViewModel : EditorViewModel
{
    private readonly AppModel _app;
    private readonly Truck? _editing;
    private bool _purchaseFollowsEntry = true;
    private bool _syncing;

    [ObservableProperty]
    private string _truckNo = "";

    [ObservableProperty]
    private string _plate = "";

    [ObservableProperty]
    private string _driverName = "";

    [ObservableProperty]
    private string _driverPhone = "";

    [ObservableProperty]
    private string _supplier = "";

    [ObservableProperty]
    private DateTime _date;

    [ObservableProperty]
    private string _timeText = "";

    /// <summary>تاريخ شراء التريلة (يتبع تاريخ الدخول ما لم يُغيَّر).</summary>
    [ObservableProperty]
    private DateTime _purchaseDate;

    /// <summary>تاريخ انتهاء التريلة يدوياً (اختياري). فارغ = يُحسب من نفاد الكمية.</summary>
    [ObservableProperty]
    private DateTime? _closedDate;

    [ObservableProperty]
    private string? _closedError;

    [ObservableProperty]
    private string _freightText = "";

    [ObservableProperty]
    private string _otherText = "";

    [ObservableProperty]
    private string _note = "";

    [ObservableProperty]
    private string? _timeError;

    public TruckEditorViewModel(AppModel app, Truck? editing)
    {
        _app = app;
        _editing = editing;
        _date = (editing?.ArrivedOn ?? app.Clock.Today).ToDateTime(TimeOnly.MinValue);
        _purchaseDate = (editing?.PurchaseDate ?? app.Clock.Today).ToDateTime(TimeOnly.MinValue);
        _purchaseFollowsEntry = _purchaseDate == _date;
        if (editing is not null)
        {
            _closedDate = editing.Extra.ClosedOn?.ToDateTime(TimeOnly.MinValue);
            _truckNo = editing.TruckNo;
            _plate = editing.Plate;
            _driverName = editing.DriverName;
            _driverPhone = editing.DriverPhone;
            _supplier = editing.Supplier;
            _timeText = editing.ArrivedTime ?? "";
            _freightText = Opt(editing.FreightCost);
            _otherText = Opt(editing.OtherCosts);
            _note = editing.Note;
        }
    }

    public Truck? Saved { get; private set; }

    public override string Title => _editing is null ? "تريلة جديدة" : "تعديل تريلة";

    public string Currency => _app.Currency;

    /// <summary>الإيجار والمصروفات تُدخَل وتُعرض لمن يملك finance.view فقط.</summary>
    public bool ShowFinance => _app.Access.CanSeeFinance;

    /// <summary>أسماء الموردين السابقين لاقتراحها.</summary>
    public IReadOnlyList<string> Suppliers { get; } = [];

    private static string Opt(decimal v) => v == 0 ? "" : Numbers.Plain(v);

    partial void OnTimeTextChanged(string value) => TimeError = null;

    partial void OnClosedDateChanged(DateTime? value) => ClosedError = null;

    /// <summary>تاريخ الشراء يتبع الدخول ما لم يغيّره المستخدم بنفسه.</summary>
    partial void OnDateChanged(DateTime value)
    {
        if (_purchaseFollowsEntry)
        {
            _syncing = true;
            PurchaseDate = value;
            _syncing = false;
        }
    }

    partial void OnPurchaseDateChanged(DateTime value)
    {
        if (!_syncing)
        {
            _purchaseFollowsEntry = value.Date == Date.Date;
        }
    }

    /// <summary>يمسح تاريخ الانتهاء اليدوي فيعود لحسابه من نفاد الكمية.</summary>
    [CommunityToolkit.Mvvm.Input.RelayCommand]
    private void ClearClosed() => ClosedDate = null;

    protected override async Task<bool> TrySaveAsync()
    {
        var time = TimeText.Trim();
        if (time.Length > 0 && !Regex.IsMatch(time, "^([01]?[0-9]|2[0-3]):[0-5][0-9]$"))
        {
            TimeError = "اكتب الوقت هكذا 08:30";
            return false;
        }

        if (time.Length > 0 && time.Length == 4)
        {
            time = "0" + time;
        }

        var entry = DateOnly.FromDateTime(Date);
        var purchase = DateOnly.FromDateTime(PurchaseDate);
        DateOnly? closed = ClosedDate is { } c ? DateOnly.FromDateTime(c) : null;
        if (closed is { } cd && cd < entry)
        {
            ClosedError = "تاريخ الانتهاء قبل تاريخ الدخول";
            return false;
        }

        var keepCosts = !ShowFinance && _editing is not null;
        var truck = (_editing ?? new Truck { Id = Guid.NewGuid().ToString() }) with
        {
            TruckNo = TruckNo.Trim(),
            Plate = Plate.Trim(),
            DriverName = DriverName.Trim(),
            DriverPhone = DriverPhone.Trim(),
            Supplier = Supplier.Trim(),
            ArrivedOn = entry,
            ArrivedTime = time.Length == 0 ? null : time,
            Extra = (_editing?.Extra ?? new TruckExtra()) with { PurchasedOn = purchase == entry ? null : purchase, ClosedOn = closed },
            FreightCost = keepCosts ? _editing!.FreightCost : Math.Max(0, Numbers.Parse(FreightText)),
            OtherCosts = _editing?.OtherCosts ?? (ShowFinance ? Math.Max(0, Numbers.Parse(OtherText)) : 0),
            Note = Note.Trim(),
            UpdatedAt = _app.Now,
        };
        // تاريخ منتجات التريلة (حركات الشراء) يتبع تاريخ شراء التريلة
        var moveItems = _editing is not null && _editing.PurchaseDate != truck.PurchaseDate;
        var now = _app.Now;
        await _app.CommitAsync(db => db with
        {
            Trucks = _editing is null ? [.. db.Trucks, truck] : [.. db.Trucks.Select(t => t.Id == truck.Id ? truck with
            {
                Extra = truck.Extra with { Expenses = t.Extra.Expenses }, OtherCosts = t.OtherCosts,
                UpdatedAt = Math.Max(truck.UpdatedAt, t.UpdatedAt + 1),
            } : t)],
            Transactions = !moveItems
                ? db.Transactions
                : [.. db.Transactions.Select(x => x.TruckId == truck.Id && !x.Deleted ? x with { Date = truck.PurchaseDate, UpdatedAt = now } : x)],
        }).ConfigureAwait(true);
        Saved = truck;
        return true;
    }
}
