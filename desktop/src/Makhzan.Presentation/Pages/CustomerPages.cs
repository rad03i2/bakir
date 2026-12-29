using System.Collections.ObjectModel;
using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Makhzan.Core.Cloud;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;
using Makhzan.Presentation.Services;

namespace Makhzan.Presentation.Pages;

public sealed record SortOption(CustomerSort Sort, string Label);

public enum CustomersTab
{
    Customers,
    Reminders,
}

/// <summary>صفحة الزبائن: إحصاءات الديون، بحث وفرز وترتيب، وتفاصيل كل زبون وتذكيراته.</summary>
public sealed partial class CustomersViewModel : PageViewModel
{
    private readonly AppModel _app;
    private readonly Workflows _flows;
    private readonly INotificationService _notify;
    private readonly ICloud _cloud;
    private readonly Func<Task> _resync;
    [RelayCommand] private void OpenCollections() => _flows.OpenCollections();
    private bool _refreshing;

    [ObservableProperty]
    private string _search = "";

    [ObservableProperty]
    private CustomerFilter _filter = CustomerFilter.All;

    [ObservableProperty]
    private SortOption _sort;

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(ShowList), nameof(ShowReminders), nameof(ShowTabs))]
    private CustomerDetailViewModel? _detail;

    /// <summary>صفحة التفاصيل المُغلَقة تُلغى كي لا تبقى مشتركة في كل تغيير بعدها.</summary>
    partial void OnDetailChanged(CustomerDetailViewModel? oldValue, CustomerDetailViewModel? newValue) => oldValue?.Dispose();

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(IsCustomersTab), nameof(IsRemindersTab), nameof(ShowList), nameof(ShowReminders))]
    private CustomersTab _tab = CustomersTab.Customers;

    [ObservableProperty]
    private bool _hasAny;

    [ObservableProperty]
    private bool _hasResults;

    [ObservableProperty]
    private bool _noMatches;

    [ObservableProperty]
    private string _receivableText = "0";

    [ObservableProperty]
    private string _debtorsText = "0";

    [ObservableProperty]
    private string _overdueText = "0";

    [ObservableProperty]
    private string _collectedText = "0";

    [ObservableProperty]
    private string _summary = "";

    public CustomersViewModel(AppModel app, Workflows flows, INotificationService notify, ICloud cloud, Func<Task> resync)
        : base(app)
    {
        _app = app;
        _flows = flows;
        _notify = notify;
        _cloud = cloud;
        _resync = resync;
        SortOptions =
        [
            new SortOption(CustomerSort.Balance, "الأكثر ديناً"),
            new SortOption(CustomerSort.Overdue, "الأكثر تأخراً"),
            new SortOption(CustomerSort.LastPayment, "الأقدم تسديداً"),
            new SortOption(CustomerSort.Sales, "الأكثر مشتريات"),
            new SortOption(CustomerSort.Recent, "الأحدث شراءً"),
            new SortOption(CustomerSort.Name, "أبجدياً"),
        ];
        _sort = SortOptions[0];
        Reminders = new RemindersViewModel(app, flows, notify, cloud, resync);
        Refresh();
    }

    public IReadOnlyList<SortOption> SortOptions { get; }

    public BulkObservableCollection<CustomerItem> Items { get; } = [];

    public RemindersViewModel Reminders { get; }

    public bool ShowTabs => Detail is null;

    public bool ShowList => Tab == CustomersTab.Customers && Detail is null;

    public bool ShowReminders => Tab == CustomersTab.Reminders && Detail is null;

    public bool IsCustomersTab
    {
        get => Tab == CustomersTab.Customers;
        set { if (value) { Tab = CustomersTab.Customers; } }
    }

    public bool IsRemindersTab
    {
        get => Tab == CustomersTab.Reminders;
        set { if (value) { Tab = CustomersTab.Reminders; } }
    }

    public bool IsAll
    {
        get => Filter == CustomerFilter.All;
        set { if (value) { Filter = CustomerFilter.All; } }
    }

    public bool IsDebt
    {
        get => Filter == CustomerFilter.Debt;
        set { if (value) { Filter = CustomerFilter.Debt; } }
    }

    public bool IsOverdue
    {
        get => Filter == CustomerFilter.Overdue;
        set { if (value) { Filter = CustomerFilter.Overdue; } }
    }

    public bool IsClear
    {
        get => Filter == CustomerFilter.Clear;
        set { if (value) { Filter = CustomerFilter.Clear; } }
    }

    partial void OnSearchChanged(string value) => Refresh();

    partial void OnSortChanged(SortOption value) => Refresh();

    partial void OnFilterChanged(CustomerFilter value)
    {
        OnPropertyChanged(nameof(IsAll));
        OnPropertyChanged(nameof(IsDebt));
        OnPropertyChanged(nameof(IsOverdue));
        OnPropertyChanged(nameof(IsClear));
        Refresh();
    }

    [RelayCommand]
    private void ClearSearch() => Search = "";

    [RelayCommand]
    private Task NewAsync() => _flows.NewCustomerAsync(openAfter: true);

    [RelayCommand]
    private void Open(CustomerItem? item)
    {
        if (item is not null)
        {
            OpenById(item.Id);
        }
    }

    [RelayCommand]
    private void Back() => Detail = null;

    [RelayCommand]
    private Task RemindAsync(CustomerItem? item) => item is null ? Task.CompletedTask : _flows.ShowReminderAsync(item.Model);

    [RelayCommand]
    private Task PayAsync(CustomerItem? item) => item is null ? Task.CompletedTask : _flows.NewPaymentAsync(item.Model);

    /// <summary>يفتح تفاصيل زبون (من أي صفحة).</summary>
    public void OpenById(string customerId)
    {
        if (_app.FindCustomer(customerId) is not { } c)
        {
            return;
        }

        Tab = CustomersTab.Customers;
        Detail = new CustomerDetailViewModel(_app, _flows, c, () => Detail = null);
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
            var accounts = _app.Accounts;
            var rows = CustomerList.Rows(_app.Db, accounts, Search, Sort.Sort, Filter);
            Items.ReplaceAll(rows);

            var stats = CustomerList.Stats(_app.Db, accounts, _app.Clock.Today);
            HasAny = stats.Total > 0;
            HasResults = Items.Count > 0;
        NoMatches = HasAny && !HasResults;
            ReceivableText = Display.Num(stats.Receivable);
            DebtorsText = Display.Num(stats.WithDebt);
            OverdueText = Display.Num(stats.Overdue);
            CollectedText = Display.Num(stats.CollectedThisMonth);
            Summary = $"{Display.Num(Items.Count)} زبون";
            OnPropertyChanged(nameof(Currency));
            if (Detail is not null && _app.FindCustomer(Detail.Id) is null)
            {
                Detail = null; // حُذف الزبون (من جهاز آخر مثلاً)
            }
        }
        finally
        {
            _refreshing = false;
        }
    }
}

/// <summary>تفاصيل زبون: ملخص حسابه وكشف الحساب (دين سابق، مبيعات، تسديدات) وأوامر التسديد والتذكير والوصل.</summary>
public sealed partial class CustomerDetailViewModel : PageViewModel
{
    private readonly AppModel _app;
    private readonly Workflows _flows;
    private readonly Action _close;

    [ObservableProperty]
    private string _name = "";

    [ObservableProperty]
    private string _phoneText = "";

    [ObservableProperty]
    private string _subText = "";

    [ObservableProperty]
    private string _notes = "";

    [ObservableProperty]
    private string _balanceText = "0";

    [ObservableProperty]
    private string _balanceKind = "zero";

    [ObservableProperty]
    private string _balanceTag = "zero";

    [ObservableProperty]
    private string _balanceCaption = "";

    [ObservableProperty]
    private string _salesText = "0";

    [ObservableProperty]
    private string _paidText = "0";

    [ObservableProperty]
    private string _lastPaymentText = "-";

    [ObservableProperty]
    private string _dueText = "";

    [ObservableProperty]
    private string _dueKind = "clear";

    [ObservableProperty]
    private string _limitText = "";

    [ObservableProperty]
    private bool _hasStatement;

    [ObservableProperty]
    private bool _canWhatsApp;

    public CustomerDetailViewModel(AppModel app, Workflows flows, Customer customer, Action close)
        : base(app)
    {
        _app = app;
        _flows = flows;
        _close = close;
        Id = customer.Id;
        Refresh();
    }

    public string Id { get; }

    public ObservableCollection<StatementItem> Statement { get; } = [];

    private Customer? Model => _app.FindCustomer(Id);

    [RelayCommand]
    private void Back() => _close();

    [RelayCommand]
    private Task EditAsync() => Model is { } c ? _flows.EditCustomerAsync(c) : Task.CompletedTask;

    [RelayCommand]
    private async Task DeleteAsync()
    {
        if (Model is { } c && await _flows.DeleteCustomerAsync(c).ConfigureAwait(true))
        {
            _close();
        }
    }

    [RelayCommand]
    private Task PayAsync() => Model is { } c ? _flows.NewPaymentAsync(c, PaymentKind.Payment) : Task.CompletedTask;

    [RelayCommand]
    private Task ChargeAsync() => Model is { } c ? _flows.NewPaymentAsync(c, PaymentKind.Charge) : Task.CompletedTask;

    [RelayCommand]
    private Task SellAsync() => Model is { } c ? _flows.NewTransactionAsync(TransactionType.Sell, null, c.Id) : Task.CompletedTask;

    [RelayCommand]
    private Task RemindAsync() => Model is { } c ? _flows.ShowReminderAsync(c) : Task.CompletedTask;

    [RelayCommand]
    private Task StatementAsync() => Model is { } c ? _flows.ShowStatementAsync(c) : Task.CompletedTask;

    [RelayCommand]
    private Task EditEntryAsync(StatementItem? item)
    {
        if (item?.Sale is { } t)
        {
            return _flows.EditTransactionAsync(t);
        }

        return item?.Payment is { } p ? _flows.EditPaymentAsync(p) : Task.CompletedTask;
    }

    [RelayCommand]
    private Task DeleteEntryAsync(StatementItem? item)
    {
        if (item?.Sale is { } t)
        {
            return _flows.DeleteTransactionAsync(t);
        }

        return item?.Payment is { } p ? _flows.DeletePaymentAsync(p) : Task.CompletedTask;
    }

    [RelayCommand]
    private Task ReceiptAsync(StatementItem? item)
    {
        if (item?.Sale is { } t)
        {
            return _flows.ShowSaleReceiptAsync(t);
        }

        return item?.Payment is { } p ? _flows.ShowPaymentReceiptAsync(p) : Task.CompletedTask;
    }

    protected override void Refresh()
    {
        if (Model is not { } c)
        {
            return;
        }

        var a = _app.AccountOf(c.Id);
        Name = c.Name;
        PhoneText = c.Phone.Length > 0 ? Display.Ltr(c.Phone) : "بلا رقم هاتف";
        CanWhatsApp = Core.Logic.Phone.Normalize(c.Phone).Length > 0 || Core.Logic.Phone.Normalize(c.Phone2).Length > 0;
        SubText = string.Join(" · ", new[] { c.Area, c.Category, c.Address }.Where(s => s.Length > 0));
        Notes = c.Notes;
        BalanceText = Display.Num(a.Balance);
        BalanceKind = a.Balance > 0 ? "debt" : a.Balance < 0 ? "credit" : "zero";
        BalanceTag = a.Balance > 0 ? "neg" : a.Balance < 0 ? "pos" : "zero";
        BalanceCaption = a.Balance > 0 ? "دين على الزبون" : a.Balance < 0 ? "رصيد للزبون عندنا" : "الحساب مسدَّد";
        SalesText = Display.Num(a.TotalSales);
        PaidText = Display.Num(a.TotalPaid);
        LastPaymentText = a.LastPaymentDate is { } d ? Display.Ltr(Display.Date(d)) : "-";
        DueKind = a.OverdueDays > 0 ? "overdue" : a.Balance > 0 ? "due" : "clear";
        DueText = a.OverdueDays > 0 ? $"متأخر {Display.Num(a.OverdueDays)} يوماً" : a.Balance > 0 ? "ضمن المهلة" : "";
        LimitText = c.CreditLimit > 0 ? $"حدّ الدين {Display.Num(c.CreditLimit)}" : "";
        OnPropertyChanged(nameof(Currency));

        var sales = _app.Db.Transactions.Where(t => !t.Deleted).ToDictionary(t => t.Id);
        var pays = _app.Db.Payments.Where(p => !p.Deleted).ToDictionary(p => p.Id);
        var products = _app.Db.Products.ToDictionary(p => p.Id);
        Statement.Clear();
        foreach (var r in CustomerAccounts.Statement(_app.Db, c).Reverse()) // الأحدث أولاً
        {
            var sale = r.Kind == "sale" ? sales.GetValueOrDefault(r.Id) : null;
            var pay = r.Kind is "payment" or "discount" or "charge" ? pays.GetValueOrDefault(r.Id) : null;
            var productName = sale is not null && products.TryGetValue(sale.ProductId, out var p) ? p.Name : "";
            Statement.Add(new StatementItem(r, sale, pay, productName));
        }

        HasStatement = Statement.Count > 0;
    }
}

public sealed record ReminderItem(OutboundMessage Message, string CustomerName, string Phone)
{
    public string AmountText => Message.BalanceSnapshot is { } b ? Display.Num(b) : "";
    public string Preview => Message.Body.Replace('\n', ' ');
    public bool CanSend => Core.Logic.Phone.Normalize(Message.PhoneWa).Length > 0;
    public string Initial => Display.Initial(CustomerName);
    public string ModeText => Message.Mode == "auto" ? "تلقائي" : "يدوي";
}

/// <summary>طابور التذكيرات: يولّده الخادم يومياً (أو بالطلب)، وتُرسل بنقرة واحدة عبر واتساب. وإعدادات التذكير للمدير.</summary>
public sealed partial class RemindersViewModel : PageViewModel
{
    private readonly AppModel _app;
    private readonly Workflows _flows;
    private readonly INotificationService _notify;
    private readonly ICloud _cloud;
    private readonly Func<Task> _resync;

    [ObservableProperty]
    private bool _hasQueue;

    [ObservableProperty]
    private bool _hasRecent;

    [ObservableProperty]
    private string _queueText = "";

    [ObservableProperty]
    private bool _isBusy;

    [ObservableProperty]
    private bool _enabled;

    [ObservableProperty]
    private bool _autoSend;

    [ObservableProperty]
    private string _minBalanceText = "1";

    [ObservableProperty]
    private string _minDaysText = "7";

    [ObservableProperty]
    private string _repeatText = "7";

    [ObservableProperty]
    private string _hourText = "9";

    [ObservableProperty]
    private string _template = "";

    public RemindersViewModel(AppModel app, Workflows flows, INotificationService notify, ICloud cloud, Func<Task> resync)
        : base(app)
    {
        _app = app;
        _flows = flows;
        _notify = notify;
        _cloud = cloud;
        _resync = resync;
        Refresh();
    }

    public ObservableCollection<ReminderItem> Queue { get; } = [];

    public ObservableCollection<ReminderItem> Recent { get; } = [];

    public bool CanManage => _app.Access.Can(Perm.RemindersManage);

    [RelayCommand]
    private Task SendAsync(ReminderItem? item) =>
        item is null ? Task.CompletedTask : _flows.ShowMessageAsync(
            new ComposedMessage(OutboundMessage.Reminder, "تذكير بالدين", item.Message.Body, item.Message.PhoneWa, item.Message.CustomerId, null, null, item.Message.BalanceSnapshot), item.Message);

    [RelayCommand]
    private async Task SkipAsync(ReminderItem? item)
    {
        if (item is null)
        {
            return;
        }

        await _app.CommitAsync(db => db with
        {
            Messages = [.. db.Messages.Select(m => m.Id == item.Message.Id ? m with { Status = "skipped", UpdatedAt = _app.Now } : m)],
        }).ConfigureAwait(true);
    }

    /// <summary>«حدّث التذكيرات»: يولّد الطابور الآن في الخادم ثم يسحبه.</summary>
    [RelayCommand]
    private async Task GenerateAsync()
    {
        IsBusy = true;
        try
        {
            var n = await _cloud.GenerateRemindersAsync(false).ConfigureAwait(true);
            await _resync().ConfigureAwait(true);
            _notify.Show(n == 0 ? "لا تذكيرات جديدة الآن" : $"أُنشئ {Display.Num(n)} تذكير جديد");
        }
        catch (CloudException ex)
        {
            _notify.Show(ex.UserMessage, isError: true, cue: ex.Kind == CloudErrorKind.Network ? SoundCue.Warning : null);
        }
        finally
        {
            IsBusy = false;
        }
    }

    [RelayCommand]
    private async Task SaveSettingsAsync()
    {
        IsBusy = true;
        try
        {
            var cfg = new ReminderSettings(
                Enabled, AutoSend, Math.Max(0, Numbers.Parse(MinBalanceText)), (int)Math.Clamp(Numbers.Parse(MinDaysText), 0, 365),
                (int)Math.Clamp(Numbers.Parse(RepeatText), 1, 90), (int)Math.Clamp(Numbers.Parse(HourText), 0, 23),
                string.IsNullOrWhiteSpace(Template) ? Messaging.DefaultTemplate : Template.Trim());
            await _cloud.UpdateShopAsync(new ShopPatch(Reminders: cfg with { StatementTemplate = _app.Me?.Reminders.StatementTemplate ?? "", DaysTemplate = _app.Me?.Reminders.DaysTemplate ?? "" })).ConfigureAwait(true);
            await _resync().ConfigureAwait(true);
            _notify.Show("تم حفظ إعدادات التذكير");
        }
        catch (CloudException ex)
        {
            _notify.Show(ex.UserMessage, isError: true, cue: ex.Kind == CloudErrorKind.Network ? SoundCue.Warning : null);
        }
        finally
        {
            IsBusy = false;
        }
    }

    protected override void Refresh()
    {
        var customers = _app.Db.Customers.ToDictionary(c => c.Id);
        ReminderItem Make(OutboundMessage m) =>
            new(m, m.CustomerId is { } id && customers.TryGetValue(id, out var c) ? c.Name : "؟", m.PhoneWa);
        var rems = _app.Db.Messages.Where(m => !m.Deleted && m.Kind == OutboundMessage.Reminder).ToList();
        Queue.Clear();
        foreach (var m in rems.Where(m => m.Status == "queued").OrderByDescending(m => m.BalanceSnapshot ?? 0))
        {
            Queue.Add(Make(m));
        }

        Recent.Clear();
        foreach (var m in rems.Where(m => m.Status is "sent" or "failed").OrderByDescending(m => m.UpdatedAt).Take(15))
        {
            Recent.Add(Make(m));
        }

        HasQueue = Queue.Count > 0;
        HasRecent = Recent.Count > 0;
        QueueText = Queue.Count == 0 ? "لا توجد تذكيرات بانتظار الإرسال" : $"{Display.Num(Queue.Count)} تذكير بانتظار الإرسال";
        OnPropertyChanged(nameof(CanManage));
        if (_app.Me?.Reminders is { } r)
        {
            Enabled = r.Enabled;
            AutoSend = r.AutoSend;
            MinBalanceText = Numbers.Plain(r.MinBalance);
            MinDaysText = r.MinDays.ToString(System.Globalization.CultureInfo.InvariantCulture);
            RepeatText = r.RepeatEveryDays.ToString(System.Globalization.CultureInfo.InvariantCulture);
            HourText = r.HourLocal.ToString(System.Globalization.CultureInfo.InvariantCulture);
            Template = r.Template;
        }
    }
}
