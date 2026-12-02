using CommunityToolkit.Mvvm.ComponentModel;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;
using Makhzan.Core.Storage;
using Makhzan.Presentation.Services;

namespace Makhzan.Presentation;

/// <summary>
/// مصدر الحقيقة الوحيد للبيانات في التطبيق. كل تعديل يمر عبر <see cref="CommitAsync"/>:
/// يطبّق التغيير (على نسخة غير قابلة للتعديل)، يعيد الحساب، يحفظ في الملف، ثم يُعلم الواجهات.
/// </summary>
public sealed class AppModel : ObservableObject
{
    private readonly IDatabaseStore _store;
    private readonly INotificationService _notify;

    private AppModel(IDatabaseStore store, IClock clock, INotificationService notify, Database db)
    {
        _store = store;
        _notify = notify;
        Clock = clock;
        Db = db;
        Report = InventoryCalculator.Compute(db);
    }

    public IClock Clock { get; }

    public Database Db { get; private set; }

    public InventoryReport Report { get; private set; }

    public long Now => Clock.NowMs;

    public string Currency => Db.Settings.Currency;

    /// <summary>يُطلق بعد كل تغيير في البيانات.</summary>
    public event Action? Changed;

    /// <summary>يحمّل البيانات (أو يبدأ فارغاً). يرمي <see cref="DataCorruptedException"/> إن كان الملف تالفاً.</summary>
    public static async Task<AppModel> LoadAsync(IDatabaseStore store, IClock clock, INotificationService notify)
    {
        var db = await store.LoadAsync().ConfigureAwait(false) ?? Database.Empty();
        return new AppModel(store, clock, notify, db);
    }

    public Product? FindProduct(string id) => Db.Products.FirstOrDefault(p => p.Id == id && !p.Deleted);

    public IReadOnlyList<Product> ActiveProducts => [.. Db.Products.Where(p => !p.Deleted)];

    public async Task CommitAsync(Func<Database, Database> change)
    {
        ArgumentNullException.ThrowIfNull(change);
        await ReplaceAsync(change(Db)).ConfigureAwait(true);
    }

    public async Task ReplaceAsync(Database next)
    {
        Db = next;
        Report = InventoryCalculator.Compute(next);
        OnPropertyChanged(nameof(Db));
        OnPropertyChanged(nameof(Currency));
        Changed?.Invoke();
        try
        {
            await _store.SaveAsync(next).ConfigureAwait(true);
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
            _notify.Show("تعذّر حفظ البيانات: " + ex.Message, isError: true);
        }
    }
}
