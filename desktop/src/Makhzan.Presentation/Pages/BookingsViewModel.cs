using System.Collections.ObjectModel;
using System.Globalization;
using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;
using Makhzan.Presentation.Services;

namespace Makhzan.Presentation.Pages;

public sealed record BookingDay(DateTime? Date, int Count, bool Selected)
{
    public string Label => Date?.Day.ToString(CultureInfo.InvariantCulture) ?? "";
    public string CountText => Count > 0 ? Count.ToString(CultureInfo.InvariantCulture) + " حجز" : "";
    public bool HasDate => Date.HasValue;
}

public sealed record BookingRow(Booking Model)
{
    public string Name => Model.Name;
    public string When => Model.Date + "  ·  " + Model.Time;
    public string TotalText => Display.Num(Model.Total) + " د.ع";
    public string Status => Model.StatusText;
    public string SyncText => Model.StockError.Length > 0 ? Model.StockError : Model.Pending ? "بانتظار المزامنة" : "محفوظ";
    public string DisplayPhone => Phone.Local(Model.Phone);
    public string PaymentText => Model.Payment == "debt" ? "دين" : "نقد";
    public string ReminderText => string.Join(" · ", Model.Reminders.OrderDescending().Select(m => m switch
    { 0 => "عند الموعد", 30 => "قبل نصف ساعة", 60 => "قبل ساعة", 120 => "قبل ساعتين", 1440 => "قبل يوم", 2880 => "قبل يومين", _ => $"قبل {m} دقيقة" }));
}

public sealed partial class BookingLineEditor(BookingsViewModel parent, IReadOnlyList<Product> products) : ObservableObject
{
    public IReadOnlyList<Product> Products { get; } = products;
    [ObservableProperty] private Product? _product;
    [ObservableProperty] private string _quantity = "";
    [ObservableProperty] private string _price = "";
    partial void OnProductChanged(Product? value) { if (value is not null) Price = Display.Num(value.SellPrice); parent.UpdateTotal(); }
    partial void OnQuantityChanged(string value) => parent.UpdateTotal();
    partial void OnPriceChanged(string value) => parent.UpdateTotal();
    [ObservableProperty] private string _stockText = "";
    public BookingLine? Line => Product is { } p && Numbers.Parse(Quantity) is > 0 and <= 1_000_000_000 && Numbers.Parse(Price) is > 0 and <= 1_000_000_000
        ? new BookingLine(p.Id, p.Name, Numbers.Parse(Quantity), Numbers.Parse(Price)) : null;
    [RelayCommand] private void Remove() => parent.RemoveLine(this);
}

public sealed partial class BookingsViewModel : PageViewModel
{
    private readonly IDialogService _dialogs;
    private readonly INotificationService _notify;
    private readonly Workflows _flows;
    private DateTime _month;
    private string? _editingId;
    private string? _focusId;
    public BookingsViewModel(AppModel app, IDialogService dialogs, INotificationService notify, Workflows flows) : base(app)
    {
        _dialogs = dialogs; _notify = notify; _flows = flows;
        _month = app.Clock.Today.ToDateTime(TimeOnly.MinValue).AddDays(1 - app.Clock.Today.Day);
        Refresh();
    }
    public BulkObservableCollection<BookingDay> Days { get; } = [];
    public BulkObservableCollection<BookingRow> Rows { get; } = [];
    public ObservableCollection<BookingLineEditor> Lines { get; } = [];
    public IReadOnlyList<Customer> Customers => App.ActiveCustomers.OrderBy(c => c.Name, StringComparer.CurrentCulture).ToArray();
    public string[] StatusFilters { get; } = ["الكل", "مؤكد", "تم التسليم", "ملغى"];
    public string[] CustomerModes { get; } = ["زبون موجود", "زبون جديد"];
    public string[] PaymentModes { get; } = ["نقد", "دين"];
    [ObservableProperty] private string _monthText = "";
    [ObservableProperty] private DateTime? _selectedDay;
    [ObservableProperty] private string _search = "";
    [ObservableProperty] private int _statusFilter = 1;
    [ObservableProperty] private string _summary = "";
    [ObservableProperty] private bool _hasRows;
    [ObservableProperty] private BookingRow? _detail;
    [ObservableProperty] private bool _isEditing;
    [ObservableProperty] private int _customerMode;
    [ObservableProperty] private string _customerSearch = "";
    [ObservableProperty] private Customer? _selectedCustomer;
    [ObservableProperty] private string _name = "";
    private string _phone = "";
    public string Phone
    {
        get => _phone;
        set { if (SetProperty(ref _phone, Makhzan.Core.Logic.Phone.Local(value))) OnPropertyChanged(nameof(HasPhone)); }
    }
    public bool HasPhone => Phone.Length > 0;
    [RelayCommand] private void ClearPhone() => Phone = "";
    [ObservableProperty, NotifyPropertyChangedFor(nameof(CanSave))] private string _stockError = "";
    public bool CanSave => !Saving && StockError.Length == 0;
    [ObservableProperty] private string _location = "";
    [ObservableProperty] private DateTime? _date;
    [ObservableProperty] private string _time = "";
    [ObservableProperty] private int _paymentMode = -1;
    [ObservableProperty] private bool _atTime = true;
    [ObservableProperty] private bool _before30;
    [ObservableProperty] private bool _before60 = true;
    [ObservableProperty] private bool _before120;
    [ObservableProperty] private bool _beforeDay;
    [ObservableProperty] private bool _beforeTwoDays;
    [ObservableProperty] private string _total = "0 د.ع";
    [ObservableProperty] private string _error = "";
    [ObservableProperty, NotifyPropertyChangedFor(nameof(CanSave))] private bool _saving;
    public IReadOnlyList<Customer> MatchingCustomers => Customers.Where(c => CustomerList.Matches(c, CustomerSearch)).ToArray();
    public bool Existing => CustomerMode == 0;
    public bool IsList => !IsEditing && Detail is null;
    public bool IsDetails => !IsEditing && Detail is not null;
    public bool CanRecordSale => Access.CanSell && Detail?.Model.Status == "confirmed";
    public bool CanChange => Access.CanEditBookings && Detail?.Model.Status == "confirmed";
    public bool CanEdit => Detail?.Model.Status == "conflict" ? Access.CanCreateBookings : CanChange;
    public string EditorTitle => _editingId is null ? "حجز جديد" : "تعديل الحجز";
    partial void OnSelectedDayChanged(DateTime? value) => Refresh();
    partial void OnSearchChanged(string value) => Refresh();
    partial void OnStatusFilterChanged(int value) => Refresh();
    partial void OnDetailChanged(BookingRow? value) => UpdateMode();
    partial void OnIsEditingChanged(bool value) => UpdateMode();
    private void UpdateMode() { OnPropertyChanged(nameof(IsList)); OnPropertyChanged(nameof(IsDetails)); OnPropertyChanged(nameof(CanEdit)); OnPropertyChanged(nameof(CanChange)); OnPropertyChanged(nameof(CanRecordSale)); }
    partial void OnCustomerModeChanged(int value) { OnPropertyChanged(nameof(Existing)); if (value == 1) { SelectedCustomer = null; Name = ""; Phone = ""; Location = ""; } }
    partial void OnCustomerSearchChanged(string value) => OnPropertyChanged(nameof(MatchingCustomers));
    partial void OnSelectedCustomerChanged(Customer? value) { if (value is not null) { Name = value.Name; Phone = value.Phone; Location = value.Address; } }
    [RelayCommand] private void PreviousMonth() { _month = _month.AddMonths(-1); SelectedDay = null; Refresh(); }
    [RelayCommand] private void NextMonth() { _month = _month.AddMonths(1); SelectedDay = null; Refresh(); }
    [RelayCommand] private void AllDays() { SelectedDay = null; Refresh(); }
    [RelayCommand] private void SelectDay(BookingDay? day) { if (day?.Date is { } d) SelectedDay = d == SelectedDay ? null : d; }
    [RelayCommand] private void OpenRow(BookingRow? row) { if (row is not null) Open(row.Model.Id); }
    public void Open(string id) { _focusId = id; IsEditing = false; Detail = null; Refresh(); if (Detail is null) _notify.Show("سيظهر الحجز عند اكتمال المزامنة"); }
    [RelayCommand] private void Back() { _focusId = null; IsEditing = false; Detail = null; Error = ""; Refresh(); }
    protected override void Refresh()
    {
        if (!Access.CanViewBookings) { Rows.Clear(); Days.Clear(); Detail = null; IsEditing = false; return; }
        var all = App.Db.Bookings;
        if (IsEditing) UpdateTotal();
        if (_focusId is not null && all.FirstOrDefault(b => b.Id == _focusId) is { } current && !IsEditing)
            Detail = new BookingRow(current);
        MonthText = _month.ToString("MMMM yyyy", CultureInfo.GetCultureInfo("ar-IQ"));
        var monthPrefix = _month.ToString("yyyy-MM", CultureInfo.InvariantCulture);
        var monthRows = all.Where(b => b.Date.StartsWith(monthPrefix, StringComparison.Ordinal)).ToArray();
        var days = new List<BookingDay>();
        for (var i = 0; i < ((int)_month.DayOfWeek + 1) % 7; i++) days.Add(new BookingDay(null, 0, false));
        for (var i = 0; i < DateTime.DaysInMonth(_month.Year, _month.Month); i++)
        {
            var date = _month.AddDays(i);
            days.Add(new BookingDay(date, monthRows.Count(b => b.Date == date.ToString("yyyy-MM-dd", CultureInfo.InvariantCulture) && b.Status == "confirmed"), date == SelectedDay));
        }
        Days.ReplaceAll(days);
        var filtered = monthRows.Where(b => (!SelectedDay.HasValue || b.Date == SelectedDay.Value.ToString("yyyy-MM-dd", CultureInfo.InvariantCulture)) &&
            (StatusFilter switch { 1 => b.Status == "confirmed", 2 => b.Status == "delivered", 3 => b.Status == "cancelled", _ => true }) &&
            (b.Name.Contains(Search, StringComparison.CurrentCultureIgnoreCase) || b.Phone.Contains(Search, StringComparison.Ordinal) || b.Location.Contains(Search, StringComparison.CurrentCultureIgnoreCase)));
        Rows.ReplaceAll(filtered.OrderBy(b => b.Date, StringComparer.Ordinal).ThenBy(b => b.Time, StringComparer.Ordinal).Select(b => new BookingRow(b)));
        HasRows = Rows.Count > 0;
        Summary = $"{monthRows.Count(b => b.Status == "confirmed")} حجز مؤكد  ·  {monthRows.Count(b => b.Status == "delivered")} تم التسليم";
        if (!IsEditing) { OnPropertyChanged(nameof(Customers)); OnPropertyChanged(nameof(MatchingCustomers)); }
        UpdateMode();
    }
    [RelayCommand] private void NewBooking() { if (Access.CanCreateBookings) StartEditor(null); }
    [RelayCommand] private void Edit() { if (CanEdit) StartEditor(Detail?.Model); }
    private void StartEditor(Booking? b)
    {
        _editingId = b?.Id; IsEditing = true; Error = ""; CustomerSearch = "";
        CustomerMode = 0; SelectedCustomer = b?.CustomerId is { } id ? App.FindCustomer(id) : null;
        Name = b?.Name ?? ""; Phone = b?.Phone ?? ""; Location = b?.Location ?? "";
        Date = b?.Arrival?.Date ?? SelectedDay;
        Time = b?.Time ?? ""; PaymentMode = b is null ? -1 : b.Payment == "debt" ? 1 : 0;
        AtTime = b?.Reminders.Contains(0) ?? true; Before30 = b?.Reminders.Contains(30) ?? false;
        Before60 = b?.Reminders.Contains(60) ?? true; Before120 = b?.Reminders.Contains(120) ?? false;
        BeforeDay = b?.Reminders.Contains(1440) ?? false; BeforeTwoDays = b?.Reminders.Contains(2880) ?? false;
        Lines.Clear();
        if (b is not null) foreach (var l in b.Lines)
        {
            var line = new BookingLineEditor(this, App.ActiveProducts) { Product = App.FindProduct(l.ProductId), Quantity = Display.Num(l.Qty), Price = Display.Num(l.Price) };
            Lines.Add(line);
        }
        if (Lines.Count == 0) AddLine();
        UpdateTotal(); OnPropertyChanged(nameof(EditorTitle)); OnPropertyChanged(nameof(MatchingCustomers));
    }
    [RelayCommand] private void AddLine() { if (Lines.Count < 40) Lines.Add(new BookingLineEditor(this, App.ActiveProducts.OrderBy(p => p.Name, StringComparer.CurrentCulture).ToArray())); }
    public void RemoveLine(BookingLineEditor line) { if (Lines.Count > 1) { Lines.Remove(line); UpdateTotal(); } }
    public void UpdateTotal()
    {
        Total = Display.Num(Lines.Sum(l => l.Line?.Total ?? 0)) + " د.ع";
        var free = BookingRules.Available(App.Report, App.Db.Bookings, _editingId);
        var order = Lines.Where(l => l.Product != null).Select(l => new BookingLine(l.Product!.Id, l.Product!.Name,
            Math.Clamp(Numbers.Parse(l.Quantity), 0, 1_000_000_001m), 0)).ToArray();
        StockError = BookingRules.Shortage(free, order) ?? "";
        foreach (var line in Lines)
            line.StockText = line.Product is { } p ? "المتاح للحجز " + Display.Num(free.GetValueOrDefault(p.Id)) +
                "   ·   مجموع المطلوب " + Display.Num(order.Where(l => l.ProductId == p.Id).Sum(l => l.Qty)) : "";
    }
    [RelayCommand] private async Task SaveAsync()
    {
        if (!CanSave || (_editingId is null || Detail?.Model.Status == "conflict" ? !Access.CanCreateBookings : !Access.CanEditBookings)) return;
        Error = "";
        var phone = Makhzan.Core.Logic.Phone.Normalize(Phone);
        var customer = SelectedCustomer;
        var stamp = App.Now;
        Customer? newCustomer = null;
        if (!Existing)
        {
            if (!Access.CanCreateCustomers) { Error = "لا توجد صلاحية لإضافة زبون"; return; }
            if (phone.Length > 0 && App.ActiveCustomers.Any(c => Makhzan.Core.Logic.Phone.Normalize(c.Phone) == phone || Makhzan.Core.Logic.Phone.Normalize(c.Phone2) == phone)) { Error = "الرقم مسجل؛ اختر الزبون الموجود"; return; }
            newCustomer = new Customer { Id = Guid.NewGuid().ToString(), Name = Name.Trim(), Phone = Phone.Trim(), Address = Location.Trim(), Category = "حجوزات", UpdatedAt = stamp };
            customer = newCustomer;
        }
        if (customer is null || (Existing && App.FindCustomer(customer.Id) is null)) { Error = "اختر الزبون أو أضف زبوناً جديداً"; return; }
        if (Lines.Any(l => l.Line is not { } line || App.FindProduct(line.ProductId) is null)) { Error = "أكمل المنتج والعدد والسعر لكل بند"; return; }
        var reminders = new List<int>();
        if (AtTime) reminders.Add(0); if (Before30) reminders.Add(30); if (Before60) reminders.Add(60);
        if (Before120) reminders.Add(120); if (BeforeDay) reminders.Add(1440); if (BeforeTwoDays) reminders.Add(2880);
        var booking = new Booking
        {
            Id = _editingId ?? Guid.NewGuid().ToString(), CustomerId = customer.Id, Name = Name.Trim(), Phone = Phone.Trim(),
            Location = Location.Trim(), Date = Date?.ToString("yyyy-MM-dd", CultureInfo.InvariantCulture) ?? "", Time = Time.Trim(),
            Payment = PaymentMode switch { 0 => "cash", 1 => "debt", _ => "" }, Status = "confirmed", Lines = Lines.Select(l => l.Line!).ToArray(),
            Reminders = reminders, Actor = App.Me?.FullName ?? "", UpdatedAt = stamp, Pending = true,
        };
        Error = BookingRules.Validate(booking) ?? "";
        if (Error.Length > 0) return;
        Saving = true;
        try
        {
            string? shortage = null;
            await App.CommitAsync(db =>
            {
                var free = BookingRules.Available(App.Report, db.Bookings, booking.Id);
                shortage = BookingRules.Shortage(free, booking.Lines);
                return shortage is not null ? db : db with { Bookings = [.. db.Bookings.Where(b => b.Id != booking.Id), booking],
                    Customers = newCustomer is null ? db.Customers : [.. db.Customers, newCustomer] };
            }).ConfigureAwait(true);
            if (shortage is not null) { StockError = shortage; return; }
            _focusId = booking.Id; IsEditing = false; _month = booking.Arrival.GetValueOrDefault().Date.AddDays(1 - booking.Arrival.GetValueOrDefault().Day);
            SelectedDay = null; Refresh(); _notify.Show("تم حفظ الحجز");
        }
        finally { Saving = false; }
    }
    [RelayCommand] private Task RecordSaleAsync() => CanRecordSale && Detail?.Model is { } booking
        ? _flows.NewTransactionAsync(TransactionType.Sell, booking.Lines.Count > 0 ? booking.Lines[0].ProductId : null, booking.CustomerId, booking)
        : Task.CompletedTask;
    [RelayCommand] private async Task ChangeStatusAsync(string? status)
    {
        if (!CanChange || Detail?.Model is not { } b || status is not ("delivered" or "cancelled")) return;
        var prompt = status == "delivered" ? "هل تم تسليم الطلب وتسجيل البيع؟ لا يُخصم المخزون ولا يُسجّل الدين من الحجز نفسه." : "إلغاء هذا الحجز وإيقاف تذكيراته؟ سيبقى في السجل.";
        if (!await _dialogs.ConfirmAsync(prompt, status == "delivered" ? "تم التسليم" : "إلغاء الحجز", status == "cancelled").ConfigureAwait(true)) return;
        await App.CommitAsync(db => db with { Bookings = db.Bookings.Select(x => x.Id == b.Id ? x with { Status = status, StockError = "", RejectedAt = 0, Actor = App.Me?.FullName ?? "", UpdatedAt = App.Now, Pending = true } : x).ToArray() }).ConfigureAwait(true);
        _notify.Show("تم تحديث الحجز");
    }
}
