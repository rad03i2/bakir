using CommunityToolkit.Mvvm.ComponentModel;
using Makhzan.Core.Cloud;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;
using Makhzan.Core.Storage;
using Makhzan.Presentation.Services;

namespace Makhzan.Presentation;

/// <summary>
/// مصدر الحقيقة الوحيد للبيانات في التطبيق. كل تعديل من المستخدم يمر عبر <see cref="CommitAsync"/>:
/// يطبّق التغيير (على نسخة غير قابلة للتعديل)، يعلّم السجلات المتغيّرة «معلَّقة للرفع»، يعيد الحساب، يحفظ، ثم يُعلم الواجهات.
/// التعديلات القادمة من السحابة تمر عبر <see cref="ISyncHost"/> (بلا وسم للرفع).
/// </summary>
public sealed class AppModel : ObservableObject, ISyncHost, IDisposable
{
    private readonly IDatabaseStore _store;
    private readonly INotificationService _notify;
    private readonly ISyncStateStore? _syncStore;
    private readonly SynchronizationContext? _ui;
    private readonly object _gate = new();

    // قفل خفيف لطوابع الوقت وحدها: الواجهة تطلب Now عند كل حفظ نموذج فلا ينبغي أن تنتظر مزامنة تدمج وتحسب وتُسلسل في الخلفية
    private readonly object _stampGate = new();
    private readonly SemaphoreSlim _saveGate = new(1, 1);
    private long _offset;
    private long _lastStamp;
    private Dictionary<string, CustomerAccount>? _accounts;
    private DateOnly _accountsDay;

    private AppModel(IDatabaseStore store, IClock clock, INotificationService notify, Database db, SyncState sync, ISyncStateStore? syncStore, SynchronizationContext? ui)
    {
        _store = store;
        _notify = notify;
        _syncStore = syncStore;
        _ui = ui;
        Clock = clock;
        Db = db;
        Sync = sync;
        Access = new Access(sync.Me);
        Report = InventoryCalculator.Compute(db);
    }

    public void Dispose() => _saveGate.Dispose();

    public IClock Clock { get; }

    public Database Db { get; private set; }

    public InventoryReport Report { get; private set; }

    public SyncState Sync { get; }

    /// <summary>صلاحيات المستخدم الحالي (من آخر مزامنة، وتُحفظ للعمل دون اتصال).</summary>
    public Access Access { get; private set; }

    public MeInfo? Me => Access.Me;

    /// <summary>طابع تعديل جديد: وقت الجهاز + فرق ساعة الخادم، ويزداد دائماً.</summary>
    public long Now
    {
        get
        {
            lock (_stampGate)
            {
                _lastStamp = Math.Max(Clock.NowMs + _offset, _lastStamp + 1);
                return _lastStamp;
            }
        }
    }

    /// <summary>العملة ثابتة: دينار عراقي.</summary>
    public string Currency => Money.Symbol;

    public string ShopName => Db.Settings.ShopName;

    /// <summary>يُطلق بعد كل تغيير في البيانات (على مجرى الواجهة).</summary>
    public event Action? Changed;

    /// <summary>حسابات الزبائن (تُحسب عند أول طلب بعد كل تغيير لأنها أثقل من تقرير المخزن).</summary>
    public IReadOnlyDictionary<string, CustomerAccount> Accounts
    {
        get
        {
            var today = Clock.Today;
            lock (_gate)
            {
                if (_accounts is null || _accountsDay != today)
                {
                    _accounts = CustomerAccounts.ComputeAll(Db, today).ToDictionary(a => a.CustomerId, StringComparer.Ordinal);
                    _accountsDay = today;
                }

                return _accounts;
            }
        }
    }

    public CustomerAccount AccountOf(string customerId) =>
        Accounts.TryGetValue(customerId, out var a) ? a : new CustomerAccount(customerId, 0, 0, 0, 0, null, null, null, 0);

    /// <summary>يحمّل البيانات (أو يبدأ فارغاً). يرمي <see cref="DataCorruptedException"/> إن كان الملف تالفاً.</summary>
    public static async Task<AppModel> LoadAsync(IDatabaseStore store, IClock clock, INotificationService notify, ISyncStateStore? syncStore = null, SynchronizationContext? ui = null)
    {
        var db = await store.LoadAsync().ConfigureAwait(false) ?? Database.Empty();
        var sync = syncStore?.Load() ?? new SyncState();
        return new AppModel(store, clock, notify, db, sync, syncStore, ui);
    }

    public Product? FindProduct(string id) => Db.Products.FirstOrDefault(p => p.Id == id && !p.Deleted);

    public Customer? FindCustomer(string id) => Db.Customers.FirstOrDefault(c => c.Id == id && !c.Deleted);

    public Truck? FindTruck(string id) => Db.Trucks.FirstOrDefault(t => t.Id == id && !t.Deleted);

    public IReadOnlyList<Product> ActiveProducts => [.. Db.Products.Where(p => !p.Deleted)];

    public IReadOnlyList<Customer> ActiveCustomers => [.. Db.Customers.Where(c => !c.Deleted)];

    /// <summary>رقم وصل جديد «رمز-الجهاز-0001».</summary>
    public string NextReceiptNo() => ReceiptNumbers.Next(Db, Sync);

    /// <summary>يطبّق تغييراً من المستخدم.</summary>
    public async Task CommitAsync(Func<Database, Database> change)
    {
        ArgumentNullException.ThrowIfNull(change);
        lock (_gate)
        {
            var before = Db;
            var next = change(before);
            Sync.MarkDiff(before, next);
            _syncStore?.Save(Sync); // حالة المزامنة أولاً ثم البيانات: انقطاع بينهما لا يُضيع التعديل
            Assign(next);
        }

        await PersistAsync().ConfigureAwait(true);
    }

    /// <summary>يستبدل البيانات بلا وسم للرفع (استرجاع أو تعديل قادم من الخادم).</summary>
    public async Task ReplaceAsync(Database next)
    {
        lock (_gate)
        {
            Assign(next);
        }

        await PersistAsync().ConfigureAwait(true);
    }

    private void Assign(Database next)
    {
        Db = next;
        Report = InventoryCalculator.Compute(next);
        _accounts = null;
        RaiseChanged();
    }

    private void RaiseChanged()
    {
        void Fire()
        {
            OnPropertyChanged(nameof(Db));
            OnPropertyChanged(nameof(ShopName));
            Changed?.Invoke();
        }

        if (_ui is null || SynchronizationContext.Current == _ui)
        {
            Fire();
        }
        else
        {
            _ui.Post(_ => Fire(), null);
        }
    }

    // على مجرى الخلفية: تسلسل JSON وكتابة الملف والنسخة اليومية كانت تبدأ على خيط الواجهة (قبل أول انتظار حقيقي) فتتقطع
    private Task PersistAsync() => Task.Run(async () =>
    {
        await _saveGate.WaitAsync().ConfigureAwait(false);
        try
        {
            await _store.SaveAsync(Db).ConfigureAwait(false); // دائماً آخر نسخة، فلا تُكتب نسخة أقدم فوق أحدث
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
            _notify.Show("تعذّر حفظ البيانات: " + ex.Message, isError: true);
        }
        finally
        {
            _saveGate.Release();
        }
    });

    // ------------------------------------------------------------------------------------------ ISyncHost
    public async Task ApplyRemoteAsync(Func<Database, Database> change)
    {
        lock (_gate)
        {
            Assign(change(Db));
        }

        await PersistAsync().ConfigureAwait(false);
    }

    public void SetClockOffset(long offsetMs)
    {
        lock (_stampGate)
        {
            _offset = offsetMs;
        }
    }

    public void SetMe(MeInfo identity)
    {
        lock (_gate)
        {
            Access = new Access(identity);
            if (Db.Settings.ShopName != identity.ShopName)
            {
                Db = Db with { Settings = Db.Settings with { ShopName = identity.ShopName } };
            }
        }

        RaiseChanged();
    }

    /// <summary>بيانات محلية قديمة (قبل الحسابات): يعلّم كل سجل فيها للرفع إلى السحابة عند أول دخول.</summary>
    public bool HasLocalRecords =>
        Db.Products.Count + Db.Customers.Count + Db.Trucks.Count + Db.Transactions.Count + Db.Payments.Count > 0;

    public void AdoptLocalData()
    {
        lock (_gate)
        {
            Sync.MarkDiff(Database.Empty(Db.DeviceId), Db);
            _syncStore?.Save(Sync);
        }

    }

    /// <summary>يمسح كل بيانات المحل من هذا الجهاز (عند الخروج من الحساب).</summary>
    public async Task WipeAsync()
    {
        lock (_gate)
        {
            Sync.Reset();
            _syncStore?.Save(Sync);
            Access = Access.None;
            Assign(Database.Empty(Db.DeviceId));
        }

        await PersistAsync().ConfigureAwait(false);
    }
}
