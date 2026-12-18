using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;

namespace Makhzan.Presentation.Editors;

/// <summary>خيار في قائمة الزبائن داخل نموذج البيع (الأول «زبون نقدي» بلا حساب).</summary>
public sealed record CustomerChoice(string? Id, string Name);

/// <summary>
/// شراء أو بيع. في البيع يمكن اختيار زبون مسجَّل ودفع جزء من الإجمالي (الباقي دين عليه).
/// في وضع «منتج تريلة» يُسجَّل شراءً مرتبطاً بالتريلة (تاريخه ومورده منها) فيدخل المخزون تلقائياً.
/// </summary>
public sealed partial class TransactionEditorViewModel : EditorViewModel
{
    private readonly AppModel _app;
    private readonly Transaction? _editing;
    private readonly Truck? _truck;
    private readonly bool _initializing = true;
    private bool _syncingPaid;
    private readonly bool _strictSale;
    private bool? _saleDebt;
    [ObservableProperty] private string? _customerError;
    [ObservableProperty] private string? _modeError;
    public bool StrictSale => _strictSale;
    public string SaleDateText => Display.Date(_app.Clock.Today);
    public bool SaleCash { get => _saleDebt == false; set { if (value) SetSaleMode(false); } }
    public bool SaleDebt { get => _saleDebt == true; set { if (value) SetSaleMode(true); } }
    public bool ShowLegacyPaid => ShowPaid && !StrictSale;
    private void SetSaleMode(bool debt)
    {
        _saleDebt = debt;
        ModeError = null;
        PaidAuto = !debt;
        _syncingPaid = true;
        PaidText = debt ? "0" : "";
        _syncingPaid = false;
        OnPropertyChanged(nameof(SaleCash)); OnPropertyChanged(nameof(SaleDebt));
        Refresh();
    }

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(IsSell), nameof(PartyLabel), nameof(ShowCustomer), nameof(ShowPaid), nameof(ShowPrice))]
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
    [NotifyPropertyChangedFor(nameof(ShowPaid), nameof(PartyEnabled))]
    private CustomerChoice _selectedCustomer;

    [ObservableProperty]
    private string _paidText = "";

    [ObservableProperty]
    private string _remainingText = "";

    [ObservableProperty]
    private string? _creditWarning;

    [ObservableProperty]
    private string? _productError;

    [ObservableProperty]
    private string? _qtyError;

    [ObservableProperty]
    private string? _priceError;

    [ObservableProperty]
    private string? _paidError;

    public TransactionEditorViewModel(AppModel app, TransactionType type, string? productId, Transaction? editing, string? customerId = null, Truck? truck = null, bool strictSale = false)
    {
        _app = app;
        _editing = editing;
        _truck = truck;
        _strictSale = strictSale && editing is null && type == TransactionType.Sell;
        Products = app.ActiveProducts;
        Customers = [new CustomerChoice(null, _strictSale ? "اختر الزبون" : "زبون نقدي (بلا حساب)"), .. app.ActiveCustomers.OrderBy(c => c.Name, StringComparer.OrdinalIgnoreCase).Select(c => new CustomerChoice(c.Id, c.Name))];
        var cid = editing?.CustomerId ?? customerId;
        _selectedCustomer = Customers.FirstOrDefault(c => c.Id == cid) ?? Customers[0];
        _isBuy = truck is not null || type == TransactionType.Buy;
        _selectedProduct = Products.FirstOrDefault(p => p.Id == productId) ?? (Products.Count > 0 ? Products[0] : null);
        _date = (editing?.Date ?? truck?.PurchaseDate ?? app.Clock.Today).ToDateTime(TimeOnly.MinValue);
        if (editing is not null)
        {
            _qtyText = Numbers.Plain(editing.Qty);
            _priceText = Numbers.Plain(editing.Price);
            _party = editing.Party;
            _note = editing.Note;
            if (editing.PaidAmount is { } paid)
            {
                _paidText = Numbers.Plain(paid);
                PaidAuto = false;
            }
        }
        else
        {
            ApplyDefaultPrice();
        }

        _initializing = false;
        Refresh();
    }

    public IReadOnlyList<Product> Products { get; }

    public IReadOnlyList<CustomerChoice> Customers { get; }

    /// <summary>المبلغ المدفوع يتبع الإجمالي تلقائياً (دفع كامل) حتى يكتب المستخدم قيمة.</summary>
    public bool PaidAuto { get; private set; } = true;

    /// <summary>حُفظت الحركة (للانتقال إلى الوصل أو غيره).</summary>
    public Transaction? Saved { get; private set; }

    /// <summary>طُلب «حفظ وعرض الوصل».</summary>
    public bool OpenReceiptAfterSave { get; private set; }

    public bool IsTruckItem => _truck is not null;

    public override string Title => _truck is not null
        ? (_editing is null ? "إضافة منتج للتريلة" : "تعديل منتج")
        : _editing is null ? (IsBuy ? "تسجيل وارد" : "تسجيل بيع") : "تعديل حركة";

    public string Currency => _app.Currency;

    public bool IsSell
    {
        get => !IsBuy;
        set => IsBuy = !value;
    }

    public string PartyLabel => IsBuy ? "المورد (اختياري)" : "الزبون (اختياري)";

    /// <summary>الزبائن المسجَّلون: في البيع فقط ولمن يملك عرض الزبائن.</summary>
    public bool ShowCustomer => !IsBuy && (StrictSale || (_app.Access.CanViewCustomers && Customers.Count > 1));

    public bool ShowPaid => ShowCustomer && SelectedCustomer.Id is not null;

    public bool PartyEnabled => SelectedCustomer.Id is null;

    /// <summary>سعر الشراء يُدخَل لمن يملك finance.view فقط (غيره يسجّل الكمية بسعر صفر).</summary>
    public bool ShowPrice => !IsBuy || _app.Access.CanSeeFinance;

    public bool ShowTypeToggle => false;

    public bool ShowDateParty => _truck is null && !StrictSale;

    public bool CanSaveAndReceipt => ShowPaid;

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

    partial void OnSelectedCustomerChanged(CustomerChoice value) { CustomerError = null; OnPropertyChanged(nameof(ShowLegacyPaid)); OnPropertyChanged(nameof(CanSaveAndReceipt)); Refresh(); }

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

    partial void OnPaidTextChanged(string value)
    {
        PaidError = null;
        if (!_syncingPaid)
        {
            PaidAuto = string.IsNullOrWhiteSpace(value);
            Refresh();
        }
    }

    /// <summary>عند تغيير المنتج أو النوع: آخر سعر استُعمل لهذا المنتج/النوع، وإلا السعر الافتراضي للمنتج.</summary>
    private void ApplyDefaultPrice()
    {
        if (SelectedProduct is null || (_initializing && _editing is not null))
        {
            return; // عند تعديل حركة نحافظ على سعرها الأصلي
        }

        PriceText = Opt(DefaultPrice(SelectedProduct));
    }

    private decimal DefaultPrice(Product p) =>
        _app.Access.CanSeeFinance || !IsBuy ? (IsBuy ? (Ledger.LastPrice(_app.Db, p.Id, Type) ?? p.BuyPrice) : p.SellPrice) : 0;

    private static string Opt(decimal v) => v == 0 ? "" : Numbers.Plain(v);

    [RelayCommand]
    private async Task SaveAndReceiptAsync()
    {
        OpenReceiptAfterSave = true;
        await SaveCommand.ExecuteAsync(null).ConfigureAwait(true);
        if (Saved is null)
        {
            OpenReceiptAfterSave = false; // فشل التحقق: بقيت النافذة مفتوحة
        }
    }

    private void Refresh()
    {
        var qty = Numbers.Parse(QtyText);
        var price = Numbers.Parse(PriceText);
        var total = Numbers.R2(qty * price);
        TotalText = Display.Num(total);

        // المدفوع: يتبع الإجمالي حتى يكتب المستخدم قيمة
        if (PaidAuto)
        {
            _syncingPaid = true;
            PaidText = total == 0 ? "" : Numbers.Plain(total);
            _syncingPaid = false;
        }

        var paid = StrictSale ? (_saleDebt == true ? 0m : total) : PaidAuto ? total : Numbers.Parse(PaidText);
        RemainingText = ShowPaid ? Display.Num(Math.Max(0, total - paid)) : "";
        CreditWarning = null;
        if (ShowPaid && SelectedCustomer.Id is { } cid && _app.FindCustomer(cid) is { CreditLimit: > 0 } c)
        {
            var current = _app.AccountOf(cid).Balance - (_editing?.CustomerId == cid ? _editing.Remaining : 0);
            if (current + Math.Max(0, total - paid) > c.CreditLimit)
            {
                CreditWarning = $"يتجاوز حدّ الدين المسموح لهذا الزبون ({Display.Num(c.CreditLimit)} {Currency})";
            }
        }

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
        ProductError = QtyError = PriceError = PaidError = CustomerError = ModeError = null;
        if (StrictSale && (SelectedCustomer.Id is null || _app.FindCustomer(SelectedCustomer.Id) is null))
        {
            CustomerError = "اختر الزبون المسجّل";
            return false;
        }
        if (StrictSale && _saleDebt is null)
        {
            ModeError = "حدد نقدي أو دين";
            return false;
        }
        if (SelectedProduct is null)
        {
            ProductError = "اختر المنتج";
            return false;
        }

        var qty = Numbers.Parse(QtyText);
        var price = ShowPrice ? Numbers.Parse(PriceText) : 0;
        if (qty <= 0 || qty > 1_000_000_000m)
        {
            QtyError = "اكتب كمية أكبر من صفر";
            return false;
        }

        if (ShowPrice && (string.IsNullOrWhiteSpace(PriceText) || price < 0 || price > 1_000_000_000m))
        {
            PriceError = "اكتب السعر";
            return false;
        }

        var total = Numbers.R2(qty * price);
        string? customerId = !IsBuy ? SelectedCustomer.Id : null;
        decimal? paidAmount = null;
        if (StrictSale)
        {
            paidAmount = _saleDebt == true ? 0m : null;
        }
        else if (customerId is not null && !PaidAuto)
        {
            var paid = Numbers.Parse(PaidText);
            if (paid < 0 || paid > total)
            {
                PaidError = paid < 0 ? "المبلغ المدفوع لا يكون سالباً" : "المدفوع أكبر من إجمالي الفاتورة";
                return false;
            }

            paidAmount = paid == total ? null : paid;
        }

        var customerName = customerId is null ? null : Customers.First(c => c.Id == customerId).Name;
        var receipt = _editing?.ReceiptNo is { Length: > 0 } r ? r : !IsBuy ? _app.NextReceiptNo() : "";
        var tx = new Transaction
        {
            Id = _editing?.Id ?? Guid.NewGuid().ToString(),
            Type = Type,
            ProductId = SelectedProduct.Id,
            Qty = qty,
            Price = price,
            Date = _truck?.PurchaseDate ?? (StrictSale ? _app.Clock.Today : DateOnly.FromDateTime(Date)),
            Party = _truck is not null ? _truck.Supplier : customerName ?? Party.Trim(),
            Note = Note.Trim(),
            CustomerId = customerId,
            PaidAmount = paidAmount,
            TruckId = _truck?.Id ?? (_editing?.TruckId),
            ReceiptNo = receipt,
            DeviceId = _editing?.DeviceId,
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
        Saved = tx;
        return true;
    }
}
