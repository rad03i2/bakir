using Makhzan.Core.Cloud;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;
using Makhzan.Presentation.Sync;
using Makhzan.Testing;

namespace Makhzan.Presentation.Tests;

/// <summary>جهازان (ويندوز وهاتف) يتزامنان لحظياً عبر خادم في الذاكرة وقناة وقت فعلي وهمية.</summary>
public sealed class LiveSyncTests
{
    private sealed class Device : IDisposable
    {
        public required AppModel App { get; init; }
        public required SyncCoordinator Sync { get; init; }
        public List<(IReadOnlyList<RecordChange> Changes, string? By)> Received { get; } = [];

        public void Dispose() => Sync.Dispose();
    }

    private static async Task<Device> MakeAsync(InMemoryCloud server, FakeHub hub, MeInfo me, string name)
    {
        var notes = new FakeNotifier();
        var app = await AppModel.LoadAsync(new InMemoryStore(), new FakeClock(), notes, new MemorySyncStateStore());
        app.SetMe(me);
        var engine = new SyncEngine(server.ClientFor(me), app, app.Sync, new MemorySyncStateStore(), new SyncOptions(name, "test", "0.5.0"));
        var sync = new SyncCoordinator(
            engine, app, notes, null, TimeSpan.FromMilliseconds(5), TimeSpan.FromSeconds(30),
            shop => new RealtimeClient(hub.NewSocket, new Uri("wss://x/realtime"), RealtimeClient.ChannelFor(shop), app.Db.DeviceId, TimeSpan.FromSeconds(5),
                [TimeSpan.FromMilliseconds(20)]),
            () => name);
        var d = new Device { App = app, Sync = sync };
        sync.ChangesReceived += (c, by) => d.Received.Add((c, by));
        return d;
    }

    private static async Task<bool> WaitAsync(Func<bool> cond, int ms = 4000)
    {
        var until = Environment.TickCount64 + ms;
        while (Environment.TickCount64 < until)
        {
            if (cond())
            {
                return true;
            }

            await Task.Delay(5);
        }

        return cond();
    }

    [Fact]
    public async Task An_edit_on_one_device_appears_on_the_other_almost_at_once_and_raises_a_change_notice()
    {
        var server = new InMemoryCloud();
        var hub = new FakeHub();
        using var a = await MakeAsync(server, hub, InMemoryCloud.Manager("a@x"), "ويندوز");
        using var b = await MakeAsync(server, hub, InMemoryCloud.Manager("b@x"), "الهاتف");
        a.Sync.Start();
        b.Sync.Start();
        Assert.True(await WaitAsync(() => a.Sync.IsLive && b.Sync.IsLive));

        var p = new Product { Id = "p1", Name = "ماء 500", UpdatedAt = a.App.Now };
        var started = Environment.TickCount64;
        await a.App.CommitAsync(db => db with { Products = [.. db.Products, p] });

        Assert.True(await WaitAsync(() => b.App.Db.Products.Any(x => x.Id == "p1")));
        Assert.True(Environment.TickCount64 - started < 2000, "يجب أن يصل خلال أقل من ثانيتين");
        Assert.Contains(b.Received, r => r.Changes.Any(c => c.Table == Tables.Products && c.Id == "p1" && c.IsNew));
        Assert.Equal("ويندوز", b.Received.First(r => r.Changes.Count > 0).By);
        Assert.Empty(a.Received); // لا إشعار بتغييرك أنت
    }

    [Fact]
    public async Task The_edit_goes_back_the_other_way_too()
    {
        var server = new InMemoryCloud();
        var hub = new FakeHub();
        using var a = await MakeAsync(server, hub, InMemoryCloud.Manager("a@x"), "ويندوز");
        using var b = await MakeAsync(server, hub, InMemoryCloud.Manager("b@x"), "الهاتف");
        a.Sync.Start();
        b.Sync.Start();
        Assert.True(await WaitAsync(() => a.Sync.IsLive && b.Sync.IsLive));

        await b.App.CommitAsync(db => db with { Customers = [.. db.Customers, new Customer { Id = "c1", Name = "زبون", UpdatedAt = b.App.Now }] });
        Assert.True(await WaitAsync(() => a.App.Db.Customers.Any(x => x.Id == "c1")));
        Assert.True(await WaitAsync(() => a.Received.Any(r => r.Changes.Any(c => c.Table == Tables.Customers))));
    }

    [Fact]
    public async Task A_burst_of_edits_is_pushed_together_and_status_returns_to_idle()
    {
        var server = new InMemoryCloud();
        var hub = new FakeHub();
        using var a = await MakeAsync(server, hub, InMemoryCloud.Manager("a@x"), "ويندوز");
        a.Sync.Start();
        Assert.True(await WaitAsync(() => a.Sync.IsLive));
        for (var i = 0; i < 20; i++)
        {
            var id = "p" + i;
            await a.App.CommitAsync(db => db with { Products = [.. db.Products, new Product { Id = id, Name = id, UpdatedAt = a.App.Now }] });
        }

        Assert.True(await WaitAsync(() => server.Snapshot().Products.Count == 20));
        Assert.True(await WaitAsync(() => a.Sync.Pending == 0 && a.Sync.Status == SyncStatus.Idle));
        Assert.Equal("متزامن لحظياً", a.Sync.StatusText);
    }

    [Fact]
    public async Task Without_realtime_the_periodic_pull_still_converges()
    {
        var server = new InMemoryCloud();
        var me = InMemoryCloud.Manager("a@x");
        var notes = new FakeNotifier();
        var app = await AppModel.LoadAsync(new InMemoryStore(), new FakeClock(), notes, new MemorySyncStateStore());
        app.SetMe(me);
        var engine = new SyncEngine(server.ClientFor(me), app, app.Sync, new MemorySyncStateStore(), new SyncOptions("x", "test", "0.5.0"));
        using var sync = new SyncCoordinator(engine, app, notes, null, TimeSpan.FromMilliseconds(5), TimeSpan.FromMilliseconds(100));
        sync.Start();
        await Task.Delay(100);
        server.Seed(Tables.Products, "px", new Product { Id = "px", Name = "من الخادم", UpdatedAt = 1 });
        Assert.True(await WaitAsync(() => app.Db.Products.Any(p => p.Id == "px")));
    }

    [Fact]
    public async Task A_change_from_someone_else_reaches_the_toast_and_the_system_notifier()
    {
        var system = new FakeSystemNotifier();
        var t = await TestApp.CreateAsync(system: system);
        await t.Sync.SyncNowAsync(); // أول مزامنة كاملة: لا إشعارات لما كان موجوداً
        Assert.Empty(system.Items);

        t.Server.Seed(Tables.Customers, "cx", new Customer { Id = "cx", Name = "زبون من الهاتف", UpdatedAt = 5 });
        await t.Sync.SyncNowAsync();

        Assert.Contains(system.Items, i => i.Title == "زبون جديد" && i.Body.Contains("زبون من الهاتف"));
        Assert.Contains(t.Notes.Messages, m => m.Message.Contains("زبون من الهاتف"));
    }
}
