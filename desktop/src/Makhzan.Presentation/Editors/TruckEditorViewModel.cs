using System.Text.RegularExpressions;
using CommunityToolkit.Mvvm.ComponentModel;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;

namespace Makhzan.Presentation.Editors;

/// <summary>شاحنة وصلت: رقمها ولوحتها والسائق والمورد ووقت الوصول وتكاليف النقل. بنودها تُضاف من تفاصيل الشاحنة.</summary>
public sealed partial class TruckEditorViewModel : EditorViewModel
{
    private readonly AppModel _app;
    private readonly Truck? _editing;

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
        if (editing is not null)
        {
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

    public override string Title => _editing is null ? "شاحنة جديدة" : "تعديل شاحنة";

    public string Currency => _app.Currency;

    /// <summary>تكاليف النقل تُدخَل وتُعرض لمن يملك finance.view فقط.</summary>
    public bool ShowFinance => _app.Access.CanSeeFinance;

    /// <summary>أسماء الموردين السابقين لاقتراحها.</summary>
    public IReadOnlyList<string> Suppliers { get; } = [];

    private static string Opt(decimal v) => v == 0 ? "" : Numbers.Plain(v);

    partial void OnTimeTextChanged(string value) => TimeError = null;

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

        var keepCosts = !ShowFinance && _editing is not null;
        var truck = (_editing ?? new Truck { Id = Guid.NewGuid().ToString() }) with
        {
            TruckNo = TruckNo.Trim(),
            Plate = Plate.Trim(),
            DriverName = DriverName.Trim(),
            DriverPhone = DriverPhone.Trim(),
            Supplier = Supplier.Trim(),
            ArrivedOn = DateOnly.FromDateTime(Date),
            ArrivedTime = time.Length == 0 ? null : time,
            FreightCost = keepCosts ? _editing!.FreightCost : Math.Max(0, Numbers.Parse(FreightText)),
            OtherCosts = keepCosts ? _editing!.OtherCosts : Math.Max(0, Numbers.Parse(OtherText)),
            Note = Note.Trim(),
            UpdatedAt = _app.Now,
        };
        await _app.CommitAsync(db => db with
        {
            Trucks = _editing is null ? [.. db.Trucks, truck] : [.. db.Trucks.Select(t => t.Id == truck.Id ? truck : t)],
        }).ConfigureAwait(true);
        Saved = truck;
        return true;
    }
}
