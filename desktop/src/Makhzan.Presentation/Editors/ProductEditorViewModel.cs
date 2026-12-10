using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;

namespace Makhzan.Presentation.Editors;

public sealed partial class ProductEditorViewModel : EditorViewModel
{
    public static IReadOnlyList<string> Palette { get; } =
        ["#38bdf8", "#3b82f6", "#8b5cf6", "#ec4899", "#ef4444", "#fb923c", "#facc15", "#86efac", "#22c55e", "#14b8a6", "#94a3b8", "#78716c"];

    public static IReadOnlyList<string> Units { get; } = ["قطعة", "كرتون", "باليتة", "كغم", "لتر"];

    private readonly AppModel _app;
    private readonly Product? _editing;

    [ObservableProperty]
    private string _name = "";

    [ObservableProperty]
    private string _unit = "قطعة";

    [ObservableProperty]
    private string _perPalletText = "";

    [ObservableProperty]
    private string _buyPriceText = "";

    [ObservableProperty]
    private string _sellPriceText = "";

    [ObservableProperty]
    private string _minStockText = "";

    [ObservableProperty]
    private string _color;

    [ObservableProperty]
    private string? _nameError;

    public ProductEditorViewModel(AppModel app, Product? editing)
    {
        _app = app;
        _editing = editing;
        _color = editing?.Color ?? Palette[app.Db.Products.Count % Palette.Count];
        if (editing is not null)
        {
            Name = editing.Name;
            Unit = editing.Unit;
            PerPalletText = Opt(editing.PerPallet);
            BuyPriceText = Opt(editing.BuyPrice);
            SellPriceText = Opt(editing.SellPrice);
            MinStockText = Opt(editing.MinStock);
        }
    }

    public override string Title => _editing is null ? "منتج جديد" : "تعديل منتج";

    /// <summary>سعر الشراء يُدخَل لمن يملك finance.view فقط.</summary>
    public bool ShowBuyPrice => _app.Access.CanSeeFinance;

    /// <summary>عمود سعر البيع: الأول عند إخفاء سعر الشراء.</summary>
    public int SellColumn => ShowBuyPrice ? 1 : 0;

    public string Currency => _app.Currency;

    /// <summary>اقتراحات جاهزة (عند إضافة منتج جديد فقط): الأسماء التي ليس لها منتج بعد.</summary>
    public IReadOnlyList<ProductSuggestion> Suggestions => _editing is null ? ProductCatalog.Available(_app.Db.Products) : [];

    public bool HasSuggestions => Suggestions.Count > 0;

    [RelayCommand]
    private void ApplySuggestion(ProductSuggestion? s)
    {
        if (s is null)
        {
            return;
        }

        Name = s.Name;
        Unit = s.Unit;
        PerPalletText = s.PerPalletText;
    }

    private static string Opt(decimal v) => v == 0 ? "" : Numbers.Plain(v);

    partial void OnNameChanged(string value) => NameError = null;

    protected override async Task<bool> TrySaveAsync()
    {
        var name = Name.Trim();
        if (name.Length == 0)
        {
            NameError = "اكتب اسم المنتج";
            return false;
        }

        if (_app.Db.Products.Any(p => !p.Deleted && p.Id != _editing?.Id && p.Name.Trim() == name))
        {
            NameError = "يوجد منتج بنفس الاسم";
            return false;
        }

        var unit = string.IsNullOrWhiteSpace(Unit) ? "قطعة" : Unit.Trim();
        var perPallet = Numbers.Parse(PerPalletText);
        var buy = ShowBuyPrice ? Numbers.Parse(BuyPriceText) : _editing?.BuyPrice ?? 0;
        var sell = Numbers.Parse(SellPriceText);
        var min = Numbers.Parse(MinStockText);

        await _app.CommitAsync(db =>
        {
            if (_editing is null)
            {
                var created = new Product
                {
                    Id = Guid.NewGuid().ToString(), Name = name, Unit = unit, PerPallet = perPallet, BuyPrice = buy,
                    SellPrice = sell, MinStock = min, Color = Color, UpdatedAt = _app.Now,
                };
                return db with { Products = [.. db.Products, created] };
            }

            return db with
            {
                Products = [.. db.Products.Select(p => p.Id == _editing.Id
                    ? p with { Name = name, Unit = unit, PerPallet = perPallet, BuyPrice = buy, SellPrice = sell, MinStock = min, Color = Color, UpdatedAt = _app.Now }
                    : p)],
            };
        }).ConfigureAwait(true);
        return true;
    }
}
