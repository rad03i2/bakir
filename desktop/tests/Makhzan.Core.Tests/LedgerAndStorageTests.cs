using System.Text.Json;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;
using Makhzan.Core.Storage;

namespace Makhzan.Core.Tests;

public class LedgerTests
{
    private static Transaction Tx(string id, TransactionType type, string pid, decimal qty, bool deleted = false) =>
        new() { Id = id, Type = type, ProductId = pid, Qty = qty, Price = 1, Date = new DateOnly(2026, 1, 1), Deleted = deleted };

    private static Database Db(params Transaction[] tx) =>
        new() { Products = [new Product { Id = "a", Name = "A" }, new Product { Id = "b", Name = "B" }], Transactions = tx };

    [Fact]
    public void Selling_more_than_available_goes_negative()
    {
        var db = Db(Tx("1", TransactionType.Buy, "a", 10));
        Assert.Null(Ledger.ProductGoingNegative(db, Tx("2", TransactionType.Sell, "a", 10)));
        Assert.Equal("a", Ledger.ProductGoingNegative(db, Tx("2", TransactionType.Sell, "a", 11)));
    }

    [Fact]
    public void Deleting_or_shrinking_a_purchase_that_was_sold_is_blocked()
    {
        var db = Db(Tx("1", TransactionType.Buy, "a", 10), Tx("2", TransactionType.Sell, "a", 6));
        Assert.Equal("a", Ledger.ProductGoingNegative(db, Tx("1", TransactionType.Buy, "a", 10, deleted: true)));
        Assert.Equal("a", Ledger.ProductGoingNegative(db, Tx("1", TransactionType.Buy, "a", 5)));
        Assert.Null(Ledger.ProductGoingNegative(db, Tx("1", TransactionType.Buy, "a", 6)));
    }

    [Fact]
    public void Moving_a_purchase_to_another_product_checks_the_old_product()
    {
        var db = Db(Tx("1", TransactionType.Buy, "a", 10), Tx("2", TransactionType.Sell, "a", 6));
        Assert.Equal("a", Ledger.ProductGoingNegative(db, Tx("1", TransactionType.Buy, "b", 10), oldProductId: "a"));
    }

    [Fact]
    public void Editing_a_sale_excludes_itself_from_availability()
    {
        var db = Db(Tx("1", TransactionType.Buy, "a", 10), Tx("2", TransactionType.Sell, "a", 6));
        Assert.Equal(4m, Ledger.AvailableFor(db, "a"));
        Assert.Equal(10m, Ledger.AvailableFor(db, "a", "2"));
        Assert.Null(Ledger.ProductGoingNegative(db, Tx("2", TransactionType.Sell, "a", 10)));
    }
}

public class NormalizerTests
{
    [Fact]
    public void Bad_input_is_cleaned_not_thrown()
    {
        var db = MakhzanJson.Deserialize("""
            {"products":[{"id":"p","name":"  ","buyPrice":"5","perPallet":-3},{"name":"no id"}],
             "transactions":[{"id":"t"},{"id":"t2","productId":"p","qty":-4,"price":"١٢","date":"garbage","type":"sell"}]}
            """);
        var p = Assert.Single(db.Products);
        Assert.Equal("بدون اسم", p.Name);
        Assert.Equal(5m, p.BuyPrice);
        Assert.Equal(0m, p.PerPallet);
        var t = Assert.Single(db.Transactions);
        Assert.Equal(0m, t.Qty);
        Assert.Equal(12m, t.Price);
        Assert.Equal(TransactionType.Sell, t.Type);
    }

    [Fact]
    public void Dates_accept_iso_timestamps()
    {
        var db = MakhzanJson.Deserialize("""{"transactions":[{"id":"t","productId":"p","date":"2026-12-02T10:00:00.000Z"}]}""");
        Assert.Equal(new DateOnly(2026, 12, 2), db.Transactions[0].Date);
    }
}

public class JsonCompatTests
{
    [Fact]
    public void Roundtrip_keeps_the_exact_backup_format()
    {
        var db = Vectors.Named("demo");
        var json = MakhzanJson.Serialize(db);
        using var doc = JsonDocument.Parse(json);
        var t0 = doc.RootElement.GetProperty("transactions")[0];
        Assert.Equal("buy", t0.GetProperty("type").GetString());
        Assert.Equal(JsonValueKind.Number, t0.GetProperty("qty").ValueKind);
        Assert.Equal("2026-11-01", t0.GetProperty("date").GetString());
        Assert.Equal(db, MakhzanJson.Deserialize(json), new DbComparer());
    }

    private sealed class DbComparer : IEqualityComparer<Database>
    {
        public bool Equals(Database? x, Database? y) =>
            x is not null && y is not null && x.DeviceId == y.DeviceId && x.Settings == y.Settings &&
            x.Products.SequenceEqual(y.Products) && x.Transactions.SequenceEqual(y.Transactions);

        public int GetHashCode(Database obj) => obj.DeviceId.GetHashCode(StringComparison.Ordinal);
    }
}

public sealed class FileDatabaseStoreTests : IDisposable
{
    private readonly string _dir = Path.Combine(Path.GetTempPath(), "makhzan-tests-" + Guid.NewGuid().ToString("N"));

    public void Dispose()
    {
        if (Directory.Exists(_dir))
        {
            Directory.Delete(_dir, recursive: true);
        }
    }

    [Fact]
    public async Task First_run_returns_null_then_roundtrips()
    {
        using var store = new FileDatabaseStore(_dir);
        Assert.Null(await store.LoadAsync());
        var db = Vectors.Named("demo");
        await store.SaveAsync(db);
        var loaded = await store.LoadAsync();
        Assert.NotNull(loaded);
        Assert.Equal(db.Products.Count, loaded.Products.Count);
        Assert.Equal(db.Transactions.Count, loaded.Transactions.Count);
        Assert.Empty(Directory.GetFiles(_dir, "*.tmp"));
    }

    [Fact]
    public async Task Daily_backup_holds_the_previous_state_once_per_day()
    {
        var day = new DateTime(2026, 12, 2, 9, 0, 0);
        using var store = new FileDatabaseStore(_dir, () => day);
        await store.SaveAsync(Database.Empty("d") with { Settings = new Settings { ShopName = "v1" } });
        await store.SaveAsync(Database.Empty("d") with { Settings = new Settings { ShopName = "v2" } });
        await store.SaveAsync(Database.Empty("d") with { Settings = new Settings { ShopName = "v3" } });

        var backup = Path.Combine(store.BackupsDirectory, "data-2026-12-02.json");
        Assert.Contains("v1", await File.ReadAllTextAsync(backup)); // الحالة قبل أول كتابة بهذا اليوم... v1
        Assert.Single(Directory.GetFiles(store.BackupsDirectory));
        Assert.Equal("v3", (await store.LoadAsync())!.Settings.ShopName);
    }

    [Fact]
    public async Task Old_backups_are_pruned()
    {
        var day = new DateTime(2026, 1, 1);
        using var store = new FileDatabaseStore(_dir, () => day);
        for (var i = 0; i < FileDatabaseStore.KeepBackups + 5; i++)
        {
            day = new DateTime(2026, 1, 1).AddDays(i);
            await store.SaveAsync(Database.Empty("d"));
        }

        Assert.Equal(FileDatabaseStore.KeepBackups, Directory.GetFiles(store.BackupsDirectory).Length);
    }

    [Fact]
    public async Task Corrupt_file_throws_and_is_never_overwritten()
    {
        Directory.CreateDirectory(_dir);
        var path = Path.Combine(_dir, "data.json");
        await File.WriteAllTextAsync(path, "{ this is not json");
        using var store = new FileDatabaseStore(_dir);
        var ex = await Assert.ThrowsAsync<DataCorruptedException>(() => store.LoadAsync());
        Assert.Equal(path, ex.Path);
        Assert.Equal("{ this is not json", await File.ReadAllTextAsync(path));
    }
}
