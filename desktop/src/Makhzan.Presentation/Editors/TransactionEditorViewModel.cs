using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;

namespace Makhzan.Presentation.Editors;

/// <summary>خيار في قائمة الزبائن داخل نموذج البيع (الأول «زبون نقدي» بلا حساب).</summary>
public sealed record CustomerChoice(string? Id, string Name, string Phone = "", string Phone2 = "", bool WalkIn = false)
{
    public string Phones => string.Join("   ", new[] { Phone, Phone2 }.Where(p => !string.IsNullOrWhiteSpace(p)));
}
public sealed record TrailerChoice(string Id,string Name,bool Available) { public override string ToString()=>Name; }

public sealed partial class AdditionalSaleLine : ObservableObject
{
    private readonly TransactionEditorViewModel _parent;
    public AdditionalSaleLine(TransactionEditorViewModel parent) => _parent=parent;
    public IReadOnlyList<Product> Products=>_parent.Products;
    public bool TrailerMode=>_parent.TrailerMode;
    public BulkObservableCollection<TrailerChoice> Trailers { get; }=[];
    [ObservableProperty] private Product? _product;
    [ObservableProperty] private TrailerChoice? _trailer;
    [ObservableProperty] private string _quantity="";
    [ObservableProperty] private string _price="";
    public decimal Total=>Numbers.R2(Numbers.Parse(Quantity)*Numbers.Parse(Price));
    partial void OnProductChanged(Product? value) { Price=value is null?"":Numbers.Plain(value.SellPrice); Trailer=null; Trailers.ReplaceAll(_parent.ChoicesFor(value)); _parent.LinesChanged(); }
    partial void OnQuantityChanged(string value)=>_parent.LinesChanged();
    partial void OnPriceChanged(string value)=>_parent.LinesChanged();
    [RelayCommand] private void Remove()=>_parent.RemoveLine(this);
}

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
    public BulkObservableCollection<TrailerChoice> TrailerChoices { get; } = [];
    [ObservableProperty] private TrailerChoice? _selectedTrailer;
    public bool TrailerMode => !IsBuy && ((_editing is null && _app.Db.Settings.SellFromTrailers)||_editing?.TruckId is not null);
    partial void OnSelectedTrailerChanged(TrailerChoice? value) => Refresh();
    private void RefreshTrailers()
    {
        if(!TrailerMode || SelectedProduct is null) return;
        var prev=SelectedTrailer?.Id??_editing?.TruckId;
        var reports=TrailerReports.Compute(_app.Db with { Transactions=_app.Db.Transactions.Where(t=>t.Id!=_editing?.Id).ToArray() },_app.Clock.Today);
        var list=_app.Db.Trucks.Where(t=>!t.Deleted).Select(t=>{
            var qty=reports.FirstOrDefault(r=>r.TruckId==t.Id)?.Lines.FirstOrDefault(l=>l.ProductId==SelectedProduct.Id)?.AvailableQty??0;
            return new TrailerChoice(t.Id,(string.IsNullOrWhiteSpace(t.TruckNo)?Display.Date(t.ArrivedOn):t.TruckNo)+" — "+Display.Num(qty),qty>0);
        }).ToArray();
        TrailerChoices.ReplaceAll(list);
        SelectedTrailer=list.FirstOrDefault(t=>t.Id==prev && t.Available);
    }
    private bool? _saleDebt;
    [ObservableProperty] private string? _customerError;
    [ObservableProperty] private string? _modeError;
    public System.Collections.ObjectModel.ObservableCollection<AdditionalSaleLine> AdditionalLines { get; }=[];
    [RelayCommand] private void AddLine() { AdditionalLines.Add(new AdditionalSaleLine(this)); LinesChanged(); }
    internal void RemoveLine(AdditionalSaleLine line) { AdditionalLines.Remove(line); LinesChanged(); }
    internal void LinesChanged()=>Refresh();
    internal IReadOnlyList<TrailerChoice> ChoicesFor(Product? product)
    {
        if(!TrailerMode||product is null) return [];
        var reports=TrailerReports.Compute(_app.Db,_app.Clock.Today);
        return _app.Db.Trucks.Where(t=>!t.Deleted).Select(t=>{
            var qty=reports.FirstOrDefault(r=>r.TruckId==t.Id)?.Lines.FirstOrDefault(l=>l.ProductId==product.Id)?.AvailableQty??0;
            return new TrailerChoice(t.Id,(string.IsNullOrWhiteSpace(t.TruckNo)?Display.Date(t.ArrivedOn):t.TruckNo)+" — "+Display.Num(qty),qty>0);
        }).ToArray();
    }
    public IReadOnlyList<Transaction> SavedLines {get;private set;}=[];
    public bool StrictSale => _strictSale;
    public string SaleDateText => Display.Date(_app.Clock.Today);
    public bool SaleCash { get => _saleDebt == false; set { if (value) SetSaleMode(false); } }
    public bool SaleDebt { get => _saleDebt == true; set { if (value) SetSaleMode(true); } }
    public bool ShowLegacyPaid => ShowPaid && !StrictSale;
    private void SetSaleMode(bool debt)
    {
        if (debt && IsWalkIn) return;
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
        Customers = [new CustomerChoice(null, _strictSale ? "اختر الزبون" : "بدون زبون", WalkIn: !_strictSale), .. app.ActiveCustomers.OrderBy(c => c.Name, StringComparer.OrdinalIgnoreCase).Select(c => new CustomerChoice(c.Id, c.Name, c.Phone, c.Phone2))];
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
        RefreshTrailers();
        Refresh();
    }

    /// <summary>ينقل تفاصيل الحجز إلى نموذج البيع العادي، دون تسجيل أي حركة قبل تأكيد المستخدم.</summary>
    internal void PrefillBooking(Booking booking)
    {
        if (booking.Lines.Count == 0 || !_strictSale) return;
        var first = booking.Lines[0];
        SelectedCustomer = Customers.FirstOrDefault(c => c.Id == booking.CustomerId) ?? Customers[0];
        SelectedProduct = Products.FirstOrDefault(p => p.Id == first.ProductId);
        QtyText = Numbers.Plain(first.Qty);
        PriceText = Numbers.Plain(first.Price);
        Note = $"حجز {booking.Name} · {booking.Date} {booking.Time}";
        SetSaleMode(booking.Payment == "debt");
        AdditionalLines.Clear();
        foreach (var line in booking.Lines.Skip(1))
            AdditionalLines.Add(new AdditionalSaleLine(this)
            {
                Product = Products.FirstOrDefault(p => p.Id == line.ProductId),
                Quantity = Numbers.Plain(line.Qty),
                Price = Numbers.Plain(line.Price),
            });
        Refresh();
    }
    public IReadOnlyList<Product> Products { get; }

    public bool IsWalkIn => SelectedCustomer.WalkIn;
    [ObservableProperty] private bool _pickerOpen;
    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(Matches))]
    private string _customerSearch = "";
    public IReadOnlyList<CustomerChoice> Matches
    {
        get
        {
            static string Digits(string s) => string.Concat(s.Where(char.IsDigit).Select(c => (int)char.GetNumericValue(c)));
            var q = CustomerSearch?.Trim() ?? "";
            var digits = Digits(q);
            return Customers.Where(c => c.Id != null && (c.Name.Contains(q, StringComparison.OrdinalIgnoreCase)
                || (digits.Length > 0 && (Digits(c.Phone).Contains(digits, StringComparison.Ordinal)
                    || Digits(c.Phone2).Contains(digits, StringComparison.Ordinal))))).ToArray();
        }
    }
    [RelayCommand] private async Task SubmitSaleAsync()
    {
        if (!PickerOpen) await SaveCommand.ExecuteAsync(null).ConfigureAwait(true);
        else if (Matches.Count == 1) PickedMatch = Matches[0];
    }
    [RelayCommand] private void TogglePicker()
    {
        CustomerError = null;
        CustomerSearch = "";
        PickerOpen = !PickerOpen;
    }
    [RelayCommand] private void ChooseWalkIn()
    {
        SelectedCustomer = new CustomerChoice(null, "بدون زبون", WalkIn: true);
        PickerOpen = false;
    }
    public CustomerChoice? PickedMatch
    {
        get => null;
        set
        {
            if (value?.Id == null) return;
            SelectedCustomer = value;
            PickerOpen = false;
            OnPropertyChanged();
        }
    }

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
        RefreshTrailers();
        Refresh();
    }

    partial void OnSelectedCustomerChanged(CustomerChoice value)
    {
        OnPropertyChanged(nameof(IsWalkIn));
        if (value.WalkIn)
        {
            Party = "";
            SetSaleMode(false);
        }
        CustomerError = null; OnPropertyChanged(nameof(ShowLegacyPaid)); OnPropertyChanged(nameof(CanSaveAndReceipt)); Refresh(); }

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
        var total = Numbers.R2(qty * price) + AdditionalLines.Sum(l=>l.Total);
        TotalText = Display.Num(total);

        // المدفوع: يتبع الإجمالي حتى يكتب المستخدم قيمة
        if (PaidAuto)
        {
            _syncingPaid = true;
            PaidText = total == 0 ? "" : Numbers.Plain(total);
            _syncingPaid = false;
        }

        var paid = StrictSale ? (_saleDebt == true ? 0m : total) : PaidAuto ? total : Numbers.Parse(PaidText);
        RemainingText = IsWalkIn ? "0" : ShowPaid ? Display.Num(Math.Max(0, total - paid)) : "";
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

        var available = TrailerMode && SelectedTrailer is { } tr ? Ledger.TrailerAvailable(_app.Db,tr.Id,SelectedProduct.Id,_editing?.Id) : Ledger.AvailableFor(_app.Db, SelectedProduct.Id, _editing?.Id);
        AvailableText = $"المتوفر حالياً: {Display.Num(available)} {SelectedProduct.Unit}";
        IsOverdraw = !IsBuy && qty > available;
    }

    protected override async Task<bool> TrySaveAsync()
    {
        ProductError = QtyError = PriceError = PaidError = CustomerError = ModeError = null;
        if (PickerOpen) { CustomerError = "اختر الزبون أو أغلق القائمة أولاً"; return false; }
        if (StrictSale && !IsWalkIn && (SelectedCustomer.Id is null || _app.FindCustomer(SelectedCustomer.Id) is null))
        {
            CustomerError = "اختر زبون أو حدد بدون زبون";
            return false;
        }
        if (StrictSale && (_saleDebt is null || (IsWalkIn && _saleDebt == true)))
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
            TruckId = IsBuy ? _truck?.Id ?? _editing?.TruckId : SelectedTrailer?.Id,
            ReceiptNo = receipt,
            DeviceId = _editing?.DeviceId,
            UpdatedAt = _app.Now,
        };

        if(TrailerMode && (SelectedTrailer is not { Available:true } selected || qty>Ledger.TrailerAvailable(_app.Db,selected.Id,SelectedProduct.Id,_editing?.Id)))
        { QtyError="اختر تريلة فيها كمية كافية"; return false; }
        if(!Ledger.TrailerReservationValid(_app.Db,tx)) { QtyError="التعديل يتجاوز الكمية المحجوزة للتريلة"; return false; }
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

        var batch = new List<Transaction>{tx};
        var staged = _app.Db with { Transactions = _app.Db.Transactions.Where(t=>t.Id!=tx.Id).Append(tx).ToArray() };
        foreach(var row in AdditionalLines)
        {
            var q=Numbers.Parse(row.Quantity);var p=Numbers.Parse(row.Price);
            if(!StrictSale||row.Product is null||q<=0||q>1_000_000_000||string.IsNullOrWhiteSpace(row.Price)||p<0||p>1_000_000_000)
            { ProductError="تحقق من بيانات المنتجات الإضافية"; return false; }
            if(TrailerMode && (row.Trailer is not { Available:true } tr || q>Ledger.TrailerAvailable(staged,tr.Id,row.Product.Id)))
            { ProductError="اختر تريلة فيها كمية كافية لكل منتج"; return false; }
            var additional=tx with { Id=Guid.NewGuid().ToString(),ProductId=row.Product.Id,Qty=q,Price=p,TruckId=TrailerMode?row.Trailer?.Id:null,ReceiptNo=_app.NextReceiptNo(),UpdatedAt=_app.Now };
            if(Ledger.ProductGoingNegative(staged,additional)!=null || !Ledger.TrailerReservationValid(staged,additional))
            { ProductError="الكمية المطلوبة للمنتجات أكبر من المتوفر"; return false; }
            staged=staged with { Transactions=staged.Transactions.Append(additional).ToArray() };batch.Add(additional);
        }
        bool accepted=false;
        await _app.CommitAsync(db=>{
            var next=db;
            foreach(var row in batch)
            {
                if(Ledger.ProductGoingNegative(next,row,_editing?.ProductId)!=null || !Ledger.TrailerReservationValid(next,row)) return db;
                if(row.Type==TransactionType.Sell && row.TruckId is { } tid && row.Qty>Ledger.TrailerAvailable(next,tid,row.ProductId,row.Id)) return db;
                next=next with { Transactions=next.Transactions.Where(t=>t.Id!=row.Id).Append(row).ToArray() };
            }
            accepted=true; return next;
        }).ConfigureAwait(true);
        if(!accepted) { ProductError="تغيّر المخزون، أعد المحاولة"; return false; }
        Saved=tx;SavedLines=batch;
        return true;
    }
}
