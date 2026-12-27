using Makhzan.Core.Cloud;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;
using Makhzan.Testing;

namespace Makhzan.Core.Tests;

/// <summary>جهاز تجريبي: نسخة محلية + حالة مزامنة + محرك، يتصل بخادم في الذاكرة.</summary>
internal sealed class Device : ISyncHost, IDisposable
{
    private static long s_last;

    public Device(InMemoryCloud server, MeInfo me, string? id = null)
    {
        Db = Database.Empty(id ?? Guid.NewGuid().ToString());
        State = new SyncState();
        Cloud = server.ClientFor(me);
        Engine = new SyncEngine(Cloud, this, State, new MemorySyncStateStore(), new SyncOptions("اختبار", "windows", "0.4.0"));
    }

    public Database Db { get; private set; }

    public SyncState State { get; }

    public ICloud Cloud { get; }

    public SyncEngine Engine { get; }

    public MeInfo? Me { get; private set; }

    public long Offset { get; private set; }

    /// <summary>ساعة متزايدة دائماً عبر الأجهزة كلها (كما في الواقع: توقيت حقيقي + فرق ساعة الخادم).</summary>
    public long Now()
    {
        var v = Math.Max(DateTimeOffset.UtcNow.ToUnixTimeMilliseconds() + Offset, Interlocked.Read(ref s_last) + 1);
        Interlocked.Exchange(ref s_last, v);
        return v;
    }

    public void Commit(Func<Database, Database> change)
    {
        var before = Db;
        Db = change(Db);
        State.MarkDiff(before, Db);
    }

    public Task ApplyRemoteAsync(Func<Database, Database> change)
    {
        Db = change(Db);
        return Task.CompletedTask;
    }

    public void SetClockOffset(long offsetMs) => Offset = offsetMs;

    public void SetMe(MeInfo identity) => Me = identity;

    public Task<SyncReport> SyncAsync(bool full = false) => Engine.SyncAsync(full);

    public void Dispose() => Engine.Dispose();

    public Product AddProduct(string id, string name, decimal buy = 0, decimal sell = 0)
    {
        var p = new Product { Id = id, Name = name, BuyPrice = buy, SellPrice = sell, UpdatedAt = Now() };
        Commit(d => d with { Products = [.. d.Products, p] });
        return p;
    }

    public Customer AddCustomer(string id, string name, decimal opening = 0)
    {
        var c = new Customer { Id = id, Name = name, OpeningBalance = opening, OpeningDate = opening > 0 ? new DateOnly(2026, 11, 1) : null, UpdatedAt = Now() };
        Commit(d => d with { Customers = [.. d.Customers, c] });
        return c;
    }

    public Transaction AddTx(string id, TransactionType type, string productId, decimal qty, decimal price, string? customerId = null, decimal? paid = null, string? truckId = null)
    {
        var t = new Transaction { Id = id, Type = type, ProductId = productId, Qty = qty, Price = price, Date = new DateOnly(2026, 12, 1), CustomerId = customerId, PaidAmount = paid, TruckId = truckId, UpdatedAt = Now() };
        Commit(d => d with { Transactions = [.. d.Transactions, t] });
        return t;
    }
}

public class SyncTests
{
    [Fact]
    public async Task Device_refreshes_only_when_Baghdad_day_changes()
    {
        var server = new InMemoryCloud();
        using var device = new Device(server, InMemoryCloud.Manager());
        server.ServerOffsetMs = 74_400_000L - DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
        await device.SyncAsync();
        server.DeviceCodes[device.Db.DeviceId] = "Z";
        await device.SyncAsync();
        Assert.NotEqual("Z", device.State.DeviceCode);
        server.ServerOffsetMs += 2_400_000L;
        await device.SyncAsync();
        Assert.Equal("Z", device.State.DeviceCode);
        Assert.Equal(0, device.State.PendingCount);
    }

    private static InMemoryCloud NewServer() => new();

    [Fact]
    public async Task Two_devices_converge_and_checksums_match()
    {
        var server = NewServer();
        var mgr = InMemoryCloud.Manager();
        using var a = new Device(server, mgr);
        using var b = new Device(server, mgr);
        a.AddProduct("p1", "ماء", 500, 1000);
        a.AddCustomer("c1", "زبون", 5000);
        a.AddTx("t1", TransactionType.Sell, "p1", 10, 1000, "c1", 4000);
        var ra = await a.SyncAsync();
        Assert.Equal(3, ra.Pushed);
        Assert.Equal(0, a.State.PendingCount);
        Assert.Empty(ra.ChecksumMismatch);

        var rb = await b.SyncAsync();
        Assert.Equal("p1", Assert.Single(b.Db.Products).Id);
        Assert.Equal("زبون", Assert.Single(b.Db.Customers).Name);
        Assert.Equal(4000, b.Db.Transactions[0].PaidAmount);
        Assert.Empty(rb.ChecksumMismatch);
        Assert.Equal(0, b.State.PendingCount);
        Assert.NotEqual(a.State.DeviceCode, b.State.DeviceCode); // رمزا جهازين مختلفان

        // تعديل على B يصل إلى A
        b.Commit(d => d with { Products = [.. d.Products.Select(p => p with { SellPrice = 1200, UpdatedAt = b.Now() })] });
        await b.SyncAsync();
        await a.SyncAsync();
        Assert.Equal(1200, a.Db.Products[0].SellPrice);
    }

    [Fact]
    public async Task Newest_edit_wins_on_every_device()
    {
        var server = NewServer();
        var mgr = InMemoryCloud.Manager();
        using var a = new Device(server, mgr);
        using var b = new Device(server, mgr);
        a.AddProduct("p1", "ماء", 500, 1000);
        await a.SyncAsync();
        await b.SyncAsync();

        a.Commit(d => d with { Products = [.. d.Products.Select(p => p with { Name = "من A", UpdatedAt = a.Now() })] });
        b.Commit(d => d with { Products = [.. d.Products.Select(p => p with { Name = "من B", UpdatedAt = b.Now() + 10_000 })] });
        await a.SyncAsync();
        await b.SyncAsync();
        await a.SyncAsync();
        Assert.Equal("من B", a.Db.Products[0].Name);
        Assert.Equal("من B", b.Db.Products[0].Name);
    }

    [Fact]
    public async Task Offline_edits_queue_then_upload_when_back_online()
    {
        var server = NewServer();
        using var a = new Device(server, InMemoryCloud.Manager());
        a.AddProduct("p1", "ماء");
        await a.SyncAsync();

        server.Online = false;
        a.AddProduct("p2", "كاسات");
        var ex = await Assert.ThrowsAsync<CloudException>(() => a.SyncAsync());
        Assert.Equal(CloudErrorKind.Network, ex.Kind);
        Assert.Equal(1, a.State.PendingCount);
        Assert.Equal(2, a.Db.Products.Count); // البيانات المحلية سليمة

        server.Online = true;
        var r = await a.SyncAsync();
        Assert.Equal(1, r.Pushed);
        Assert.Equal(0, a.State.PendingCount);
        Assert.Equal(2, server.Tables[Tables.Products].Count);
    }

    [Fact]
    public async Task Rejected_edit_is_reverted_to_the_server_version()
    {
        var server = NewServer();
        using var mgr = new Device(server, InMemoryCloud.Manager());
        mgr.AddProduct("p1", "ماء", 500, 1000);
        await mgr.SyncAsync();

        using var cashier = new Device(server, InMemoryCloud.Supervisor("c@x", "products.view", "sales.view", "sales.create", "customers.view"));
        await cashier.SyncAsync();
        Assert.Equal("ماء", cashier.Db.Products[0].Name);

        // الكاشير لا يملك products.edit
        cashier.Commit(d => d with { Products = [.. d.Products.Select(p => p with { Name = "تخريب", UpdatedAt = cashier.Now() })] });
        var r = await cashier.SyncAsync();
        var rej = Assert.Single(r.Rejected);
        Assert.Equal("permission_denied", rej.Code);
        Assert.Equal("ماء", cashier.Db.Products[0].Name);
        Assert.Equal(0, cashier.State.PendingCount);
        Assert.Single(cashier.State.Rejections);
        Assert.Equal("ماء", server.Snapshot().Products[0].Name);
    }

    [Fact]
    public async Task Rejected_new_record_is_removed_locally()
    {
        var server = NewServer();
        using var cashier = new Device(server, InMemoryCloud.Supervisor("c@x", "products.view", "sales.view", "sales.create"));
        cashier.AddProduct("p-bad", "لا أملك صلاحية");
        var r = await cashier.SyncAsync();
        Assert.Single(r.Rejected);
        Assert.Empty(cashier.Db.Products);
        Assert.Equal(0, cashier.State.PendingCount);
    }

    [Fact]
    public async Task Hidden_tables_are_wiped_and_buy_prices_are_masked()
    {
        var server = NewServer();
        using var mgr = new Device(server, InMemoryCloud.Manager());
        mgr.AddProduct("p1", "ماء", 500, 1000);
        mgr.AddCustomer("c1", "زبون", 100);
        mgr.AddTx("b1", TransactionType.Buy, "p1", 100, 500);
        await mgr.SyncAsync();

        var viewerMe = InMemoryCloud.Supervisor("v@x", "products.view", "sales.view");
        using var viewer = new Device(server, viewerMe);
        await viewer.SyncAsync();
        Assert.Empty(viewer.Db.Customers);                 // لا customers.view
        Assert.Equal(0, viewer.Db.Products[0].BuyPrice);   // لا finance.view
        Assert.Equal(0, viewer.Db.Transactions[0].Price);
        Assert.Equal(1000, viewer.Db.Products[0].SellPrice);
        Assert.False(viewer.Me!.Can("customers.view"));

        // منح عرض الزبائن لاحقاً يعيد سحباً كاملاً (تغيّرت الصلاحيات)
        server.Users["v@x"] = viewerMe with { EffectivePermissions = [.. viewerMe.EffectivePermissions, "customers.view"] };
        await viewer.SyncAsync();
        Assert.Single(viewer.Db.Customers);

        // سحب الصلاحية يمسح النسخة المحلية للجدول
        server.Users["v@x"] = viewerMe;
        await viewer.SyncAsync();
        Assert.Empty(viewer.Db.Customers);
    }

    [Fact]
    public async Task First_sync_uploads_existing_local_data_and_keeps_server_data()
    {
        var server = NewServer();
        using var other = new Device(server, InMemoryCloud.Manager());
        other.AddProduct("srv", "على الخادم");
        await other.SyncAsync();

        using var fresh = new Device(server, InMemoryCloud.Manager());
        // بيانات محلية قديمة بلا وسم «معلَّق» (كما بعد التحديث من الإصدار السابق)
        await fresh.ApplyRemoteAsync(d => d with { Products = [new Product { Id = "loc", Name = "محلي قديم", UpdatedAt = 5 }] });
        Assert.Equal(0, fresh.State.PendingCount);

        await fresh.SyncAsync();
        Assert.Equal(2, fresh.Db.Products.Count);
        Assert.Equal(2, server.Tables[Tables.Products].Count);
        Assert.Contains(server.Snapshot().Products, p => p.Id == "loc");
    }

    [Fact]
    public async Task Paging_pulls_everything_in_chunks()
    {
        var server = NewServer();
        for (var i = 0; i < 550; i++)
        {
            server.Seed(Tables.Products, $"p{i:D4}", new Product { Id = $"p{i:D4}", Name = $"منتج {i}", UpdatedAt = i + 1 });
        }

        for (var i = 0; i < 230; i++)
        {
            server.Seed(Tables.Customers, $"c{i:D4}", new Customer { Id = $"c{i:D4}", Name = $"زبون {i}", UpdatedAt = i + 1 });
        }

        var me = InMemoryCloud.Manager();
        var db = Database.Empty();
        var host = new Device(server, me, db.DeviceId);
        var engine = new SyncEngine(host.Cloud, host, host.State, new MemorySyncStateStore(), new SyncOptions("t", "windows", "0", PageSize: 100));
        var r = await engine.SyncAsync();
        Assert.Equal(550, host.Db.Products.Count);
        Assert.Equal(230, host.Db.Customers.Count);
        Assert.Empty(r.ChecksumMismatch);
        Assert.True(server.PullCalls >= 6);
        engine.Dispose();
        host.Dispose();
    }

    [Fact]
    public async Task Checksum_mismatch_heals_with_a_full_resync()
    {
        var server = NewServer();
        using var a = new Device(server, InMemoryCloud.Manager());
        a.AddProduct("p1", "ماء");
        a.AddProduct("p2", "كاسات");
        await a.SyncAsync();

        // تعديل محلي أحدث بلا وسم «معلَّق» (مثل انقطاع بين حفظ البيانات وحفظ حالة المزامنة)
        await a.ApplyRemoteAsync(d => d with { Products = [.. d.Products.Select(p => p.Id == "p2" ? p with { Name = "معدّل", UpdatedAt = a.Now() } : p)] });
        Assert.Equal(0, a.State.PendingCount);
        var r = await a.SyncAsync();
        Assert.True(r.Full);
        Assert.Empty(r.ChecksumMismatch);
        Assert.Equal("معدّل", server.Snapshot().Products.Single(p => p.Id == "p2").Name);
    }

    [Fact]
    public async Task Server_clock_offset_is_applied_to_stamps()
    {
        var server = new InMemoryCloud { ServerOffsetMs = 5 * 60_000 };
        using var a = new Device(server, InMemoryCloud.Manager());
        await a.SyncAsync();
        Assert.InRange(a.Offset, 4 * 60_000, 6 * 60_000);
    }

    [Fact]
    public async Task Edit_made_during_push_stays_pending()
    {
        var server = NewServer();
        using var a = new Device(server, InMemoryCloud.Manager());
        a.AddProduct("p1", "ماء");
        await a.SyncAsync();
        a.Commit(d => d with { Products = [.. d.Products.Select(p => p with { Name = "جديد", UpdatedAt = a.Now() })] });
        Assert.Equal(1, a.State.PendingCount);
        await a.SyncAsync();
        Assert.Equal(0, a.State.PendingCount);
        Assert.Equal("جديد", server.Snapshot().Products[0].Name);
    }

    [Fact]
    public async Task Missing_parent_is_retried_then_given_up()
    {
        var server = NewServer();
        using var a = new Device(server, InMemoryCloud.Manager());
        a.AddTx("t1", TransactionType.Sell, "ghost", 1, 1);
        var r1 = await a.SyncAsync();
        Assert.Empty(r1.Rejected);
        Assert.Equal(1, a.State.PendingCount); // ما زال معلّقاً (قد يصل الأب)
        Assert.Single(a.Db.Transactions);
        var all = new List<Rejection>();
        for (var i = 0; i < 4 && a.State.PendingCount > 0; i++)
        {
            all.AddRange((await a.SyncAsync()).Rejected);
        }

        Assert.Equal(0, a.State.PendingCount);
        Assert.Contains(all, x => x.Code == "missing_reference");
        Assert.Empty(a.Db.Transactions);
    }

    [Fact]
    public async Task Receipt_numbers_are_unique_per_device_and_resume_after_reinstall()
    {
        var server = NewServer();
        using var a = new Device(server, InMemoryCloud.Manager());
        using var b = new Device(server, InMemoryCloud.Manager());
        await a.SyncAsync();
        await b.SyncAsync();
        var n1 = ReceiptNumbers.Next(a.Db, a.State);
        var n2 = ReceiptNumbers.Next(a.Db, a.State);
        var m1 = ReceiptNumbers.Next(b.Db, b.State);
        Assert.Equal($"{a.State.DeviceCode}-0001", n1);
        Assert.Equal($"{a.State.DeviceCode}-0002", n2);
        Assert.StartsWith($"{b.State.DeviceCode}-", m1);
        Assert.NotEqual(n1[..1], m1[..1]);

        // إعادة التثبيت: العدّاد صفر لكن السجلات تحمل أرقاماً سابقة
        var db = a.Db with { Payments = [new Payment { Id = "y", CustomerId = "c", Amount = 1, Date = new DateOnly(2026, 12, 1), ReceiptNo = $"{a.State.DeviceCode}-0007", UpdatedAt = 1 }] };
        var fresh = new SyncState { DeviceCode = a.State.DeviceCode };
        Assert.Equal($"{a.State.DeviceCode}-0008", ReceiptNumbers.Next(db, fresh));
    }

    [Fact]
    public void Checksum_matches_the_server_formula()
    {
        // md5("") و md5 لسطرين مرتبين بالمعرّف
        Assert.Equal("d41d8cd98f00b204e9800998ecf8427e", Checksums.Of([]));
        var a = Checksums.Of([("b", 2, false), ("a", 1, true)]);
        var b = Checksums.Of([("a", 1, true), ("b", 2, false)]);
        Assert.Equal(a, b);
#pragma warning disable CA5351
        Assert.Equal(Convert.ToHexStringLower(System.Security.Cryptography.MD5.HashData("a:1:t,b:2:f"u8)), a);
#pragma warning restore CA5351
    }

    [Fact]
    public async Task State_survives_a_restart_through_the_file_store()
    {
        var dir = Path.Combine(Path.GetTempPath(), "mk-sync-" + Guid.NewGuid().ToString("N"));
        try
        {
            var store = new FileSyncStateStore(dir);
            var s = new SyncState { Cursor = "2026-12-01T00:00:00.000001+00:00", DeviceCode = "B", ReceiptSeq = 7, Me = InMemoryCloud.Manager() };
            s.MarkDirty(Tables.Products, "p1");
            store.Save(s);
            var back = store.Load();
            Assert.Equal("B", back.DeviceCode);
            Assert.Equal(7, back.ReceiptSeq);
            Assert.Equal(["p1"], back.Dirty[Tables.Products]);
            Assert.True(back.Me!.IsManager);
            Assert.Equal(30, back.Me.EffectivePermissions.Count);

            await File.WriteAllTextAsync(store.Path, "{ not json");
            Assert.True(store.Load().NeedFull); // ملف تالف ← مزامنة كاملة بدل انهيار
        }
        finally
        {
            if (Directory.Exists(dir))
            {
                Directory.Delete(dir, recursive: true);
            }
        }
    }
}
