using CommunityToolkit.Mvvm.ComponentModel;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;

namespace Makhzan.Presentation.Editors;

public sealed partial class TransactionEditorViewModel : EditorViewModel
{
    private readonly AppModel _app;
    private readonly Transaction? _editing;
    private readonly bool _initializing = true;

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(IsSell), nameof(PartyLabel))]
    private bool _isBuy;

    [ObservableProperty]
    private Product? _selectedProduct;

    [ObservableProperty]
    private string _qtyText = "";

    [ObservableProperty]
    private string _priceText = "";

    [ObservableProperty]
    private DateTime _date;

    [ObservableProperty]
    private string _party = "";

    [ObservableProperty]
    private string _note = "";

    [ObservableProperty]
    private string _totalText = "0";

    [ObservableProperty]
    private string _availableText = "";

    [ObservableProperty]
    private bool _isOverdraw;

    [ObservableProperty]
    private string? _productError;

    [ObservableProperty]
    private string? _qtyError;

    [ObservableProperty]
    private string? _priceError;

    public TransactionEditorViewModel(AppModel app, TransactionType type, string? productId, Transaction? editing)
    {
        _app = app;
        _editing = editing;
        Products = app.ActiveProducts;
        _isBuy = type == TransactionType.Buy;
        _selectedProduct = Products.FirstOrDefault(p => p.Id == productId) ?? (Products.Count > 0 ? Products[0] : null);
        _date = (editing?.Date ?? app.Clock.Today).ToDateTime(TimeOnly.MinValue);
        if (editing is not null)
        {
            _qtyText = Numbers.Plain(editing.Qty);
            _priceText = Numbers.Plain(editing.Price);
            _party = editing.Party;
            _note = editing.Note;
        }
        else
        {
            ApplyDefaultPrice();
        }

        _initializing = false;
        Refresh();
    }

    public IReadOnlyList<Product> Products { get; }

    public override string Title => _editing is null ? "حركة جديدة" : "تعديل حركة";

    public string Currency => _app.Currency;

    public bool IsSell
    {
        get => !IsBuy;
        set => IsBuy = !value;
    }

    public string PartyLabel => IsBuy ? "المورد (اختياري)" : "الزبون (اختياري)";

    private TransactionType Type => IsBuy ? TransactionType.Buy : TransactionType.Sell;

    partial void OnIsBuyChanged(bool value)
    {
        ApplyDefaultPrice();
        Refresh();
    }

    partial void OnSelectedProductChanged(Product? value)
    {
        ApplyDefaultPrice();
        ProductError = null;
        Refresh();
    }

    partial void OnQtyTextChanged(string value)
    {
        QtyError = null;
        Refresh();
    }

    partial void OnPriceTextChanged(string value)
    {
        PriceError = null;
        Refresh();
    }

    /// <summary>عند تغيير الصنف أو النوع: آخر سعر استُعمل لهذا الصنف/النوع، وإلا السعر الافتراضي للصنف.</summary>
    private void ApplyDefaultPrice()
    {
        if (SelectedProduct is null || (_initializing && _editing is not null))
        {
            return; // عند تعديل حركة نحافظ على سعرها الأصلي
        }

        PriceText = Opt(DefaultPrice(SelectedProduct));
    }

    private decimal DefaultPrice(Product p) =>
        Ledger.LastPrice(_app.Db, p.Id, Type) ?? (IsBuy ? p.BuyPrice : p.SellPrice);

    private static string Opt(decimal v) => v == 0 ? "" : Numbers.Plain(v);

    private void Refresh()
    {
        var qty = Numbers.Parse(QtyText);
        var price = Numbers.Parse(PriceText);
        TotalText = Display.Num(qty * price);
        if (SelectedProduct is null)
        {
            AvailableText = "";
            IsOverdraw = false;
            return;
        }

        var available = Ledger.AvailableFor(_app.Db, SelectedProduct.Id, _editing?.Id);
        AvailableText = $"المتوفر حالياً: {Display.Num(available)} {SelectedProduct.Unit}";
        IsOverdraw = !IsBuy && qty > available;
    }

    protected override async Task<bool> TrySaveAsync()
    {
        ProductError = QtyError = PriceError = null;
        if (SelectedProduct is null)
        {
            ProductError = "اختر الصنف";
            return false;
        }

        var qty = Numbers.Parse(QtyText);
        var price = Numbers.Parse(PriceText);
        if (qty <= 0)
        {
            QtyError = "اكتب كمية أكبر من صفر";
            return false;
        }

        if (string.IsNullOrWhiteSpace(PriceText) || price < 0)
        {
            PriceError = "اكتب السعر";
            return false;
        }

        var tx = new Transaction
        {
            Id = _editing?.Id ?? Guid.NewGuid().ToString(),
            Type = Type,
            ProductId = SelectedProduct.Id,
            Qty = qty,
            Price = price,
            Date = DateOnly.FromDateTime(Date),
            Party = Party.Trim(),
            Note = Note.Trim(),
            UpdatedAt = _app.Now,
        };

        if (Ledger.ProductGoingNegative(_app.Db, tx, _editing?.ProductId) is { } pid)
        {
            var p = _app.FindProduct(pid);
            var available = Ledger.AvailableFor(_app.Db, pid, _editing?.Id);
            if (tx.Type == TransactionType.Sell)
            {
                QtyError = $"الكمية المتوفرة من «{p?.Name}» هي {Display.Num(available)} فقط";
            }
            else
            {
                ProductError = $"هذا التعديل يجعل متوفر «{p?.Name}» سالباً (بيع أكثر مما اشتريت)";
            }

            return false;
        }

        await _app.CommitAsync(db => db with
        {
            Transactions = _editing is null
                ? [.. db.Transactions, tx]
                : [.. db.Transactions.Select(t => t.Id == tx.Id ? tx : t)],
        }).ConfigureAwait(true);
        return true;
    }
}
