using System.Collections.ObjectModel;
using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Makhzan.Core.Cloud;
using Makhzan.Core.Model;
using Makhzan.Core.Updates;
using Makhzan.Presentation.Pages;
using Makhzan.Presentation.Services;
using Makhzan.Presentation.Sync;
using Makhzan.Presentation.Updates;

namespace Makhzan.Presentation;

/// <summary>عنصر قائمة التنقل: <see cref="Icon"/> اسم أيقونة Phosphor، و<see cref="Hint"/> اختصار لوحة المفاتيح.</summary>
public sealed record NavItem(PageId Id, string Title, string Icon, string Hint);

/// <summary>الإطار العام: التنقل بين الصفحات (حسب الصلاحيات) والأزرار السريعة للشراء والبيع والتريلات.</summary>
public sealed partial class ShellViewModel : ObservableObject, INavigator, IDisposable
{
    private readonly AppModel _app;
    private readonly ISoundPlayer _sounds;
    private readonly ICloud _bookingCloud;
    private readonly BookingReminderTracker _bookingReminders;
    private readonly INotificationService _chatNotify;
    private readonly ISystemNotifier? _chatSystem;
    private bool _navReady;
    private readonly Workflows _flows;
    private readonly Dictionary<PageId, object> _pages;
    private readonly CustomersViewModel _customers;
    private readonly TrucksViewModel _trucks;
    private readonly UsersViewModel _users;

    [ObservableProperty]
    private NavItem? _selected;

    [ObservableProperty]
    private object? _currentPage;

    public ShellViewModel(
        AppModel app, IDialogService dialogs, INotificationService notify, AppInfo info, ICloud cloud, SyncCoordinator sync,
        ILauncher launcher, IUpdateService updates, ISystemNotifier? systemNotifier = null, IStartupService? startup = null,
        ISoundPlayer? sounds = null)
    {
        _app = app;
        _bookingCloud = cloud;
        _bookingReminders = new BookingReminderTracker(info.DataPath);
        _chatNotify = notify;
        _chatSystem = systemNotifier;
        _sounds = sounds ?? NoSounds.Instance;
        Sync = sync;
        // التحديث اليدوي (F5 أو السحب اللمسي): مزامنة الآن بمؤشر؛ المزامنة اللحظية تبقى تلقائية
        Refresh = new RefreshController(sync.RefreshAsync, SynchronizationContext.Current);
        Refresh.Completed += r =>
        {
            if (r is not RefreshResult.Offline) _sounds.Play(r.IsError ? SoundCue.Error : SoundCue.Synced);
            if (r.IsError)
            {
                notify.Show(r.Text, isError: true, cue: r is RefreshResult.Offline ? SoundCue.Warning : null);
            }
        };
        var messaging = new Messaging(app, launcher);
        _flows = new Workflows(app, dialogs, notify, messaging, launcher, this);
        Update = new UpdateViewModel(updates);
        _customers = new CustomersViewModel(app, _flows, notify, cloud, () => sync.SyncNowAsync());
        _trucks = new TrucksViewModel(app, _flows);
        _users = new UsersViewModel(app, cloud, dialogs, notify);
        _pages = new Dictionary<PageId, object>
        {
            [PageId.Dashboard] = new DashboardViewModel(app, _flows, this),
            [PageId.Inventory] = new InventoryViewModel(app, _flows, this),
            [PageId.Transactions] = new TransactionsViewModel(app, _flows),
            [PageId.Products] = new ProductsViewModel(app, _flows),
            [PageId.Customers] = _customers,
            [PageId.Trucks] = _trucks,
            [PageId.Users] = _users,
            [PageId.More] = new MoreViewModel(app, sync, Update, dialogs, info, startup, sounds, cloud),
            [PageId.Reports] = new ReportsViewModel(app),
            [PageId.FollowUp] = new FollowUpViewModel(app, _flows, this),
            [PageId.InventoryTable] = new InventoryTableViewModel(app),
            [PageId.Activity] = new ActivityViewModel(app, cloud, info.DataPath, OpenActivityAsync),
            [PageId.Chat] = new ChatViewModel(app, cloud, new TeamOutbox(info.DataPath), this),
            [PageId.Bookings] = new BookingsViewModel(app, dialogs, notify, _flows),
            [PageId.Money] = new MoneyViewModel(app, _flows),
        };
        // الصفحات المخفية لا تعيد بناء نفسها مع كل تعديل؛ الحالية فقط (RebuildNav يفعّلها)
        foreach (var page in _pages.Values.OfType<PageViewModel>())
        {
            page.IsActive = false;
        }

        RebuildNav();
        _navReady = true;
        Journal.IdentityChanged();
        sync.ActivityChanged += Journal.Warm;
        _ = DrainChatAsync();
        _ = DrainBookingsAsync();
        _ = TickBookingsAsync();
        app.Changed += OnAppChanged;
        sync.ChangesReceived += (changes, by) =>
        {
            foreach (var n in ChangeNotifier.Describe(app, changes, by))
            {
                notify.Show(n.OneLine, cue: SoundCue.Notify);
                systemNotifier?.Notify(n.Title, n.Body, n.Target);
            }
        };
    }

    public SyncCoordinator Sync { get; }

    /// <summary>التحديث اليدوي (مؤشر السحب وF5).</summary>
    public RefreshController Refresh { get; }

    public UpdateViewModel Update { get; }

    public ObservableCollection<NavItem> Items { get; } = [];

    public string ShopName => _app.ShopName;

    private NavItem? _secondary;
    public string PageTitle => _secondary?.Title ?? Selected?.Title ?? "";

    public string DateLine => ArabicDates.DateLine(_app.Clock.Today);

    public Access Access => _app.Access;

    /// <summary>الصفحة الحالية مختارة (لتلوين عنصر القائمة).</summary>
    public PageId CurrentId => _secondary?.Id ?? Selected?.Id ?? PageId.Dashboard;

    /// <summary>هذه النسخة أقدم من الحد الأدنى المسموح به من الخادم: يلزم التحديث.</summary>
    public bool UpdateRequired =>
        _app.Me is { } me && UpdateChecker.IsNewer(Update.CurrentVersion, me.MinClientVersion);

    private bool _disposed;
    private async Task DrainChatAsync()
    {
        while (!_disposed)
        {
            var chat = (ChatViewModel)_pages[PageId.Chat];
            await chat.DrainAsync().ConfigureAwait(true);
            var inbox = await chat.PollInboxAsync().ConfigureAwait(true);
            if (!_disposed && inbox is not null)
            {
                if (inbox.Stock is { } limit && _app.Me?.UserId is { } user)
                    await ((MoreViewModel)_pages[PageId.More]).ApplyLimitAsync(limit, user).ConfigureAwait(true);
                if (inbox.Items.Any(m => m.StockProductId.Length > 0 || m.BookingKind.StartsWith("reminder:", StringComparison.Ordinal))) Journal.Warm();
                foreach (var message in inbox.Items)
                {
                    if (message.StockProductId.Length > 0)
                    {
                        if (_app.Access.CanViewProducts)
                        {
                            _chatNotify.Show(message.Name + " · " + message.Summary, cue: SoundCue.Notify);
                            _chatSystem?.Notify(message.Name, message.Summary, new NoticeTarget("product", message.StockProductId).Key);
                        }
                        continue;
                    }
                    if (message.BookingId.Length > 0)
                    {
                        if (!message.BookingKind.StartsWith("reminder:", StringComparison.Ordinal))
                        {
                            _chatNotify.Show(message.Summary, cue: SoundCue.Notify);
                            _chatSystem?.Notify("الحجوزات", message.Summary, new NoticeTarget("booking",message.BookingId).Key);
                        }
                        continue;
                    }
                    var title = "رسالة من " + message.Name;
                    var detail = message.Group ? "محادثة الفريق" : "رسالة خاصة";
                    _chatNotify.Show(title, cue: SoundCue.Notify);
                    _chatSystem?.Notify(title, detail, new NoticeTarget("chat",message.Group ? "" : message.Sender).Key);
                }
            }
            await Task.Delay(5000).ConfigureAwait(true);
        }
    }

    private async Task DrainBookingsAsync()
    {
        while (!_disposed)
        {
            if (_app.Access.CanViewBookings && _app.Me?.UserId is { } user)
            {
                try
                {
                    var pending = _app.Db.Bookings.Where(b => b.Pending).Take(100).ToArray();
                    var remote = await _bookingCloud.SyncBookingsAsync(pending).ConfigureAwait(true);
                    if (!_disposed && _app.Me?.UserId == user && _app.Access.CanViewBookings &&
                        BookingRules.Changed(_app.Db.Bookings, BookingRules.Merge(_app.Db.Bookings, remote)))
                    {
                        await _app.ApplyRemoteAsync(db => db with { Bookings = BookingRules.Merge(db.Bookings, remote) }).ConfigureAwait(true);
                        foreach (var rejected in remote.Where(b => b.RejectedAt > 0 && _app.Db.Bookings.Any(x => x.Id == b.Id && x.RejectedAt == b.RejectedAt)))
                        {
                            _chatNotify.Show(rejected.StockError, cue: SoundCue.Notify);
                            _chatSystem?.Notify("راجع حجز " + rejected.Name, rejected.StockError, new NoticeTarget("booking", rejected.Id).Key);
                        }
                        Journal.Warm();
                    }
                }
                catch (Exception ex) when (ex is CloudException or NotSupportedException or IOException or UnauthorizedAccessException or System.Text.Json.JsonException or ObjectDisposedException) { }
            }
            await Task.Delay(5000).ConfigureAwait(true);
        }
    }

    private async Task TickBookingsAsync()
    {
        while (!_disposed)
        {
            if (_app.Access.CanViewBookings && _app.Me?.UserId is { } user)
            {
                var now = DateTimeOffset.UtcNow;
                foreach (var booking in _app.Db.Bookings.Where(b => b.Status == "confirmed" && b.Arrival.HasValue))
                {
                    foreach (var offset in booking.Reminders)
                    {
                        var due = booking.Arrival.GetValueOrDefault().AddMinutes(-offset);
                        if (due > now || due < now.AddHours(-24) || due < DateTimeOffset.FromUnixTimeMilliseconds(booking.UpdatedAt).AddMinutes(-1)) continue;
                        if (!_bookingReminders.TryMark(user, booking.Id, booking.UpdatedAt, offset)) continue;
                        var title = (_app.Me?.ShopName is { Length: > 0 } shop ? shop : _app.ShopName) + " · " + (offset == 0 ? "حان موعد تسليم الحجز" : $"تذكير الحجز قبل {offset} دقيقة");
                        var summary = $"{booking.Name} · {booking.Date} {booking.Time} · {booking.Location}";
                        _chatNotify.Show(title + ": " + summary, cue: SoundCue.Notify);
                        _chatSystem?.Notify(title, summary, new NoticeTarget("booking",booking.Id).Key);
                    }
                }
            }
            await Task.Delay(5000).ConfigureAwait(true);
        }
    }

    private void OnAppChanged()
    {
        Journal.IdentityChanged();
        OnPropertyChanged(nameof(ShopName));
        OnPropertyChanged(nameof(Access));
        OnPropertyChanged(nameof(UpdateRequired));
        RebuildNav();
    }

    private static readonly (PageId Id, string Title, string Icon)[] AllNav =
    [
        (PageId.Dashboard, "الرئيسية", "house"),
        (PageId.Inventory, "المخزن", "package"),
        (PageId.Transactions, "الحركات", "arrows-left-right"),
        (PageId.Customers, "الزبائن", "users"),
        (PageId.Trucks, "التريلات", "truck-trailer"),
        (PageId.Users, "المستخدمون", "user-gear"),
        (PageId.FollowUp, "المتابعة", "calendar-blank"),
        (PageId.Reports, "التقارير", "chart-line-up"),
        (PageId.More, "المزيد", "gear-six"),
    ];

    private bool Visible(PageId id) => id switch
    {
        PageId.Inventory or PageId.Products or PageId.InventoryTable => _app.Access.CanViewProducts,
        PageId.Transactions => _app.Access.CanViewTransactions && _app.Access.CanViewProducts,
        PageId.Customers => _app.Access.CanViewCustomers,
        PageId.Money => (_app.Access.CanViewCustomers && _app.Access.CanViewPayments) || (_app.Access.Can(Perm.SalesView) && _app.Access.CanViewProducts),
        PageId.Bookings => _app.Access.CanViewBookings,
        PageId.FollowUp => _app.Access.CanFollowUp,
        PageId.Reports => _app.Access.CanSeeFinance && _app.Access.CanViewReports,
        PageId.Trucks => _app.Access.CanViewTrucks,
        PageId.Users => _app.Access.CanManageUsers,
        _ => true,
    };

    /// <summary>القائمة حسب صلاحيات المستخدم؛ تتغير عند تغيّر صلاحياته.</summary>
    private void RebuildNav()
    {
        var wanted = AllNav.Where(n => Visible(n.Id)).Select((n, i) => new NavItem(n.Id, n.Title, n.Icon, i < 8 ? $"Ctrl+{i + 1}" : "")).ToList();
        if (Items.Select(i => i.Id).SequenceEqual(wanted.Select(w => w.Id)))
        {
            return;
        }

        var keep = Selected?.Id ?? PageId.Dashboard;
        Items.Clear();
        foreach (var w in wanted)
        {
            Items.Add(w);
        }

        Selected = Items.FirstOrDefault(i => i.Id == keep) ?? Items[0];
    }

    partial void OnSelectedChanged(NavItem? value)
    {
        if (value is null)
        {
            return;
        }

        _secondary = Items.Contains(value) ? null : value;
        // الصفحة السابقة تُخفى (لا تعيد البناء مع التعديلات) والجديدة تُفعَّل فتُحدَّث إن تغيّرت بياناتها وهي مخفية، قبل ظهورها
        var next = _pages[value.Id];
        if (CurrentPage is PageViewModel previous && !ReferenceEquals(previous, next))
        {
            previous.IsActive = false;
        }

        if (next is PageViewModel nextPage)
        {
            nextPage.IsActive = true;
        }

        CurrentPage = next;
        if (next is FollowUpViewModel followUp) followUp.Activate();
        if (next is ActivityViewModel activity) _ = activity.LoadAsync();
        if (next is ChatViewModel chat) _ = chat.LoadAsync();
        if (_navReady)
        {
            _sounds.Play(SoundCue.Tab);
        }

        if (value.Id == PageId.Users && !_users.Loaded)
        {
            _ = _users.LoadAsync();
        }

        OnPropertyChanged(nameof(PageTitle));
        OnPropertyChanged(nameof(CurrentId));
    }

    public void OpenCash()
    {
        var page = (MoneyViewModel)_pages[PageId.Money];
        if (!page.CanCash) return;
        page.OpenCash();
        GoTo(PageId.Money);
    }

    public void OpenMoney(bool sales)
    {
        var page = (MoneyViewModel)_pages[PageId.Money];
        if (sales ? !page.CanSales : !page.CanPayments) { _chatNotify.Show("لا توجد صلاحية لعرض هذه التفاصيل"); return; }
        page.Open(sales);
        GoTo(PageId.Money);
    }

    public void GoTo(PageId page)
    {
        if (Items.FirstOrDefault(i => i.Id == page) is { } item)
        {
            if (Selected == item && _secondary is not null) OnSelectedChanged(item);
            else Selected = item;
        }
        else if (_pages.ContainsKey(page) && Visible(page))
        {
            var title = page switch { PageId.InventoryTable => "جدول المنتجات", PageId.Activity => "الإشعارات", PageId.Chat => "الرسائل", PageId.Money => "المقبوض والمبيعات", PageId.Bookings => "الحجوزات", PageId.Products => "المنتجات", _ => "" };
            if (title.Length > 0) { Selected = null; OnSelectedChanged(new NavItem(page, title, "", "")); }
        }
    }

    private ActivityViewModel Journal => (ActivityViewModel)_pages[PageId.Activity];

    private async Task<bool> OpenActivityAsync(ActivityEntry entry)
    {
        var id = entry.RowId;
        var access = _app.Access;
        switch (entry.Table)
        {
            case "transactions":
                var tx = _app.Db.Transactions.FirstOrDefault(t => t.Id == id && !t.Deleted);
                if (tx is null) return false;
                if (tx.Type == TransactionType.Sell && access.Can(Perm.SalesView) && access.CanViewProducts &&
                    (tx.CustomerId is null || access.CanViewCustomers && access.CanViewPayments))
                {
                    await _flows.ShowSaleReceiptAsync(tx).ConfigureAwait(true);
                    return true;
                }
                if (tx.Type == TransactionType.Buy && access.CanViewTrucks &&
                    _app.FindTruck(tx.TruckId ?? entry.TruckId) is { } truck)
                {
                    OpenTruck(truck.Id);
                    return true;
                }
                return false;
            case "payments" when access.CanViewPayments && access.CanViewCustomers:
                var payment = _app.Db.Payments.FirstOrDefault(p => p.Id == id && !p.Deleted);
                if (payment is null || _app.FindCustomer(payment.CustomerId) is null) return false;
                await _flows.ShowPaymentReceiptAsync(payment).ConfigureAwait(true);
                return true;
            case "customers" when access.CanViewCustomers && _app.FindCustomer(id) is not null:
                OpenCustomer(id);
                return true;
            case "outbound_messages" when access.CanSendReminders && access.CanViewCustomers && _app.FindCustomer(entry.CustomerId) is not null:
                OpenCustomer(entry.CustomerId);
                return true;
            case "trucks" when access.CanViewTrucks && _app.FindTruck(id) is not null:
                OpenTruck(id);
                return true;
            case "bookings" when access.CanViewBookings && _app.Db.Bookings.Any(b => b.Id == id):
                OpenBooking(id);
                return true;
            case "products" when access.CanViewProducts && _app.FindProduct(id) is { } product:
                var inventory = (InventoryViewModel)_pages[PageId.Inventory];
                inventory.SelectedTruck = null;
                inventory.IsAll = true;
                inventory.Search = product.Name;
                GoTo(PageId.Inventory);
                return true;
            default:
                return false;
        }
    }

    public void OpenCustomer(string customerId)
    {
        GoTo(PageId.Customers);
        _customers.OpenById(customerId);
    }

    public void OpenBooking(string bookingId)
    {
        if (!_app.Access.CanViewBookings) return;
        GoTo(PageId.Bookings);
        ((BookingsViewModel)_pages[PageId.Bookings]).Open(bookingId);
    }

    public void OpenTruck(string truckId)
    {
        GoTo(PageId.Trucks);
        _trucks.OpenById(truckId);
    }

    /// <summary>نقر إشعار: يفتح الصفحة المعنية (إن كانت مسموحة لهذا المستخدم وما زال السجل موجوداً).</summary>
    public void OpenNotice(string? key)
    {
        if (NoticeTarget.Parse(key) is not { } t)
        {
            return;
        }

        switch (t.Kind)
        {
            case "product" when _app.Access.CanViewProducts:
                var inventory = (InventoryViewModel)_pages[PageId.Inventory];
                inventory.SelectedTruck = null;
                inventory.IsAll = true;
                inventory.Search = _app.FindProduct(t.Id)?.Name ?? "";
                GoTo(PageId.Inventory);
                break;
            case "booking":
                OpenBooking(t.Id);
                break;
            case "chat":
                GoTo(PageId.Chat);
                ((ChatViewModel)_pages[PageId.Chat]).OpenPeer(t.Id);
                break;
            case NoticeTarget.CustomerKind when _app.Access.CanViewCustomers && _app.FindCustomer(t.Id) is not null:
                OpenCustomer(t.Id);
                break;
            case NoticeTarget.TruckKind when _app.Access.CanViewTrucks && _app.FindTruck(t.Id) is not null:
                OpenTruck(t.Id);
                break;
            case NoticeTarget.TransactionsKind:
                GoTo(PageId.Transactions);
                break;
            case NoticeTarget.InventoryKind:
                GoTo(PageId.Inventory);
                break;
            case NoticeTarget.CustomersKind:
                GoTo(PageId.Customers);
                break;
            case NoticeTarget.TrucksKind:
                GoTo(PageId.Trucks);
                break;
        }
    }

    /// <summary>تحديث الآن (F5 / Ctrl+R / السحب اللمسي): مزامنة واحدة بمؤشر وصوت.</summary>
    [RelayCommand]
    private void RefreshNow()
    {
        if (Refresh.Refresh())
        {
            _sounds.Play(SoundCue.Refresh);
        }
    }

    /// <summary>يوقف اشتراك الصفحات في تغييرات البيانات (عند تسجيل الخروج واستبدال الإطار).</summary>
    public void Dispose()
    {
        _disposed = true;
        _app.Changed -= OnAppChanged;
        Sync.ActivityChanged -= Journal.Warm;
        ((ActivityViewModel)_pages[PageId.Activity]).Stop();
        ((ChatViewModel)_pages[PageId.Chat]).Stop();
        foreach (var page in _pages.Values.OfType<IDisposable>())
        {
            page.Dispose();
        }
    }

    /// <summary>اختصار لوحة المفاتيح Ctrl+رقم: الصفحة رقم n في القائمة الحالية.</summary>
    [RelayCommand]
    private void GoToIndex(string? index)
    {
        if (int.TryParse(index, out var i) && i >= 1 && i <= Items.Count)
        {
            Selected = Items[i - 1];
        }
    }

    [RelayCommand]
    private void GoToPage(PageId page) => GoTo(page);

    [RelayCommand]
    private Task NewProductAsync() => _flows.NewProductAsync();

    [RelayCommand]
    private Task NewBuyAsync() => _flows.NewTransactionAsync(TransactionType.Buy);

    [RelayCommand]
    private Task NewSellAsync() => _flows.NewTransactionAsync(TransactionType.Sell);

    [RelayCommand]
    private Task NewTruckAsync() => _flows.NewTruckAsync();

    [RelayCommand]
    private Task NewPaymentAsync() => _flows.NewPaymentAsync();

    [RelayCommand]
    private Task NewCustomerAsync() => _flows.NewCustomerAsync(openAfter: true);
}
