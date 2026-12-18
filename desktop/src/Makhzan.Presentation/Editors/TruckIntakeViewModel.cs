using System.Collections.ObjectModel;
using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;

namespace Makhzan.Presentation.Editors;

public sealed partial class IntakeRowViewModel : ObservableObject
{
    private readonly TruckIntakeViewModel _parent;
    [ObservableProperty] private string _name = "";
    [ObservableProperty] private string _quantity = "";
    [ObservableProperty] private string _buyPrice = "";
    [ObservableProperty] private string _sellPrice = "";
    [ObservableProperty] private string _perPallet = "";
    [ObservableProperty] private string? _selectedSuggestion;

    public IntakeRowViewModel(TruckIntakeViewModel parent) => _parent = parent;
    public IReadOnlyList<string> Suggestions => _parent.Suggestions;
    public bool ShowFinance => _parent.ShowFinance;
    public decimal BuyTotal => SafeTotal(Quantity, BuyPrice);
    public decimal SellTotal => SafeTotal(Quantity, SellPrice);
    public string Summary => (ShowFinance ? $"الشراء: {Display.Num(BuyTotal)} د.ع   ·   " : "") + $"البيع المتوقع: {Display.Num(SellTotal)} د.ع";
    public IntakeLine Line => new(Name, Quantity, BuyPrice, SellPrice, PerPallet);
    private static decimal SafeTotal(string qty, string price)
    {
        var q = Numbers.Parse(qty);
        var p = Numbers.Parse(price);
        return q is > 0 and <= 1_000_000_000m && p is > 0 and <= 1_000_000_000m ? q * p : 0;
    }
    partial void OnSelectedSuggestionChanged(string? value) { if (value is not null) Name = value; }
    partial void OnNameChanged(string value)
    {
        var p = _parent.FindProduct(value);
        var s = ProductCatalog.Suggestions.FirstOrDefault(x => string.Equals(x.Name, value.Trim(), StringComparison.OrdinalIgnoreCase));
        if (p is not null)
        {
            BuyPrice = ShowFinance && p.BuyPrice > 0 ? Numbers.Plain(p.BuyPrice) : "";
            SellPrice = p.SellPrice > 0 ? Numbers.Plain(p.SellPrice) : "";
            PerPallet = p.PerPallet > 0 ? Numbers.Plain(p.PerPallet) : "";
        }
        else if (s is not null) PerPallet = s.PerPalletText;
        _parent.Changed();
    }
    partial void OnQuantityChanged(string value) => Changed();
    partial void OnBuyPriceChanged(string value) => Changed();
    partial void OnSellPriceChanged(string value) => Changed();
    partial void OnPerPalletChanged(string value) => _parent.Changed();
    private void Changed() { OnPropertyChanged(nameof(Summary)); _parent.Changed(); }
    [RelayCommand] private void Remove() => _parent.Remove(this);
}

public sealed partial class TruckIntakeViewModel : EditorViewModel
{
    private readonly AppModel _app;
    private readonly Truck _truck;
    [ObservableProperty] private string? _error;
    public TruckIntakeViewModel(AppModel app, Truck truck)
    {
        _app = app;
        _truck = truck;
        Suggestions = [.. app.ActiveProducts.Select(p => p.Name).Concat(ProductCatalog.Suggestions.Select(s => s.Name)).Distinct(StringComparer.OrdinalIgnoreCase).OrderBy(x => x)];
        AddRow();
    }
    public override string Title => "إضافة منتجات التريلة";
    public string Subtitle => $"تريلة {_truck.TruckNo} — {Display.Date(_truck.PurchaseDate)}";
    public bool ShowFinance => _app.Access.CanSeeFinance;
    public IReadOnlyList<string> Suggestions { get; }
    public ObservableCollection<IntakeRowViewModel> Rows { get; } = [];
    public string Totals => (ShowFinance ? $"إجمالي الشراء: {Display.Num(Rows.Sum(x => x.BuyTotal))} د.ع   |   " : "") + $"إجمالي البيع المتوقع: {Display.Num(Rows.Sum(x => x.SellTotal))} د.ع";
    internal Product? FindProduct(string name) => _app.ActiveProducts.FirstOrDefault(x => string.Equals(x.Name.Trim(), name.Trim(), StringComparison.OrdinalIgnoreCase));
    internal void Changed() { Error = null; OnPropertyChanged(nameof(Totals)); }
    [RelayCommand] private void AddRow() { Rows.Add(new IntakeRowViewModel(this)); Changed(); }
    internal void Remove(IntakeRowViewModel row) { if (Rows.Count > 1) { Rows.Remove(row); Changed(); } }
    protected override async Task<bool> TrySaveAsync()
    {
        var lines = Rows.Select(x => x.Line).ToArray();
        // التحقق والحفظ على نفس لقطة البيانات، دون إنشاء منتجات يتيمة إذا كانت أي خانة غير صحيحة.
        var preview = TruckIntake.Apply(_app.Db, _app.Access, _truck.Id, lines, () => 0, () => Guid.NewGuid().ToString());
        if (preview.Error is not null) { Error = preview.Error; return false; }
        IntakeResult? result = null;
        await _app.CommitAsync(db =>
        {
            result = TruckIntake.Apply(db, _app.Access, _truck.Id, lines, () => _app.Now, () => Guid.NewGuid().ToString());
            return result.Database ?? db;
        }).ConfigureAwait(true);
        Error = result?.Error;
        return result?.Database is not null;
    }
}
