using Avalonia;
using Avalonia.Controls;
using Avalonia.Headless;
using Avalonia.Styling;
using Avalonia.Threading;
using Makhzan.App;
using Makhzan.Core.Cloud;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;
using Makhzan.Core.Storage;
using Makhzan.Core.Updates;
using Makhzan.Presentation.Updates;
using Makhzan.Testing;
using Makhzan.Presentation;
using Makhzan.Presentation.Editors;
using Makhzan.Presentation.Services;

[assembly: AvaloniaTestApplication(typeof(Makhzan.App.Tests.TestAppBuilder))]

namespace Makhzan.App.Tests;

public static class TestAppBuilder
{
    public static AppBuilder BuildAvaloniaApp()
    {
        Makhzan.App.Services.UiCulture.Apply();
        return AppBuilder.Configure<App>().UseSkia().UseHeadless(new AvaloniaHeadlessPlatformOptions { UseHeadlessDrawing = false });
    }
}

/// <summary>ساعة ثابتة: 2026-12-02 (نفس تاريخ لقطات أندرويد) كي تتطابق اللقطات والاختبارات.</summary>
internal sealed class FixedClock : IClock
{
    private long _n = new DateTimeOffset(2026, 12, 2, 12, 0, 0, TimeSpan.Zero).ToUnixTimeMilliseconds();

    public long NowMs => ++_n;

    public DateOnly Today => new(2026, 12, 2);
}

internal sealed class FakeAuth(bool signedIn) : ICloudAuth
{
    public bool HasSession { get; private set; } = signedIn;

    public string? CurrentEmail => HasSession ? "m@x" : null;

    public Task<SessionInfo> LoginAsync(string login, string password, CancellationToken ct = default)
    {
        if (password != "correct-password")
        {
            throw new CloudException(CloudErrorKind.BadCredentials, "اسم المستخدم أو كلمة المرور غير صحيحة");
        }

        HasSession = true;
        return Task.FromResult(new SessionInfo("a", "r", long.MaxValue, "u-m@x", "m@x"));
    }

    public Task LogoutAsync()
    {
        HasSession = false;
        return Task.CompletedTask;
    }
}

internal sealed class FakeLauncher : ILauncher
{
    public List<string> Urls { get; } = [];

    public List<string> Copied { get; } = [];

    public List<ReceiptCard> Images { get; } = [];

    public Task<bool> OpenUrlAsync(string url)
    {
        Urls.Add(url);
        return Task.FromResult(true);
    }

    public Task<bool> CopyImageAsync(ReceiptCard card)
    {
        Images.Add(card);
        return Task.FromResult(true);
    }

    public Task CopyTextAsync(string text)
    {
        Copied.Add(text);
        return Task.CompletedTask;
    }
}

internal sealed class FakeUpdates : IUpdateService
{
    public string CurrentVersion => "0.4.0";

    public ReleaseInfo? Latest { get; set; }

    public Task<UpdateCheck> CheckAsync(CancellationToken ct = default) =>
        Task.FromResult(new UpdateCheck(Latest is not null && UpdateChecker.IsNewer(CurrentVersion, Latest.Version), Latest, CurrentVersion));

    public Task DownloadAndInstallAsync(ReleaseInfo release, IProgress<double> progress, CancellationToken ct = default)
    {
        progress.Report(1);
        return Task.CompletedTask;
    }
}

/// <summary>مشغّل أصوات وهمي يسجّل ما شُغّل (ليتحقق الاختبار من أصوات النقر والنوافذ والتحديث).</summary>
internal sealed class RecordingSounds : ISoundPlayer
{
    public bool Enabled { get; set; } = true;

    public List<SoundCue> Played { get; } = [];

    public void Play(SoundCue cue) => Played.Add(cue);
}

/// <summary>يفتح النافذة الحقيقية بكل واجهتها (headless + Skia) ويلتقط صوراً منها.</summary>
internal sealed class Harness : IDisposable
{
    private readonly string _dir = Path.Combine(Path.GetTempPath(), "makhzan-ui-" + Guid.NewGuid().ToString("N"));

    public MainViewModel Main { get; } = new();

    public MainWindow Window { get; private set; } = null!;

    public FakeLauncher Launcher { get; } = new();

    public FakeUpdates Updates { get; } = new();

    public InMemoryCloud Cloud { get; } = new();

    public RecordingSounds Sounds { get; } = new();

    public static string ShotsDir
    {
        get
        {
            var dir = Environment.GetEnvironmentVariable("MAKHZAN_SHOTS") ?? Path.Combine(AppContext.BaseDirectory, "screenshots");
            Directory.CreateDirectory(dir);
            return dir;
        }
    }

    public string DataFile => Path.Combine(_dir, "data.json");

    /// <param name="demo">بيانات عيّنة (منتجات وحركات وزبائن وتريلات).</param>
    /// <param name="me">هوية المستخدم المسجَّل (الافتراضي: مدير بكل الصلاحيات).</param>
    /// <param name="signedIn">false = تبدأ الشاشة بنموذج الدخول.</param>
    public static async Task<Harness> OpenAsync(bool demo = true, bool dark = false, double width = 1320, double height = 820, string? corruptData = null, int bulkTransactions = 0, MeInfo? me = null, bool signedIn = true)
    {
        var h = new Harness();
        Directory.CreateDirectory(h._dir);
        if (corruptData is not null)
        {
            await File.WriteAllTextAsync(h.DataFile, corruptData);
        }

        Application.Current!.RequestedThemeVariant = dark ? ThemeVariant.Dark : ThemeVariant.Light;
        var store = new FileDatabaseStore(h._dir);
        var clock = new FixedClock();
        var identity = me ?? InMemoryCloud.Manager();
        if (demo && corruptData is null)
        {
            var now = clock.NowMs;
            var db = SampleData.AddCustomersAndTrucks(SampleData.AddTo(Database.Empty(), now, clock.Today), now, clock.Today);
            if (bulkTransactions > 0)
            {
                db = Bulk(db, bulkTransactions, clock.Today, now);
            }

            await store.SaveAsync(db);
        }

        var syncStore = new MemorySyncStateStore();
        if (signedIn)
        {
            syncStore.Save(new SyncState { Me = identity, DeviceCode = "A", LastSyncMs = new DateTimeOffset(2026, 12, 2, 11, 30, 0, TimeSpan.Zero).ToUnixTimeMilliseconds() });
        }

        var host = new HostServices(store, syncStore, h.Cloud.ClientFor(identity), new FakeAuth(signedIn), h.Launcher, h.Updates,
            new AppInfo("0.4.0", store.DataPath, "windows", "ويندوز اختبار"), clock, AutoSync: false, Sounds: h.Sounds);
        await h.Main.InitializeAsync(host);
        h.Window = new MainWindow { DataContext = h.Main, Width = width, Height = height };
        h.Window.Show();
        await h.SettleAsync();
        return h;
    }

    /// <summary>سجل ضخم للاختبار: لكل منتج شراء كبير ثم مبيعات صغيرة موزّعة على أكثر من سنة (لا كمية سالبة).</summary>
    private static Database Bulk(Database db, int count, DateOnly today, long now)
    {
        var products = db.Products.Where(p => !p.Deleted).ToList();
        var list = db.Transactions.ToList();
        var random = new Random(7);
        foreach (var p in products)
        {
            list.Add(new Transaction { Id = Guid.NewGuid().ToString(), Type = TransactionType.Buy, ProductId = p.Id, Qty = 10_000_000, Price = p.BuyPrice, Date = today.AddDays(-500), UpdatedAt = now });
        }

        for (var i = 0; i < count; i++)
        {
            var p = products[i % products.Count];
            list.Add(new Transaction
            {
                Id = Guid.NewGuid().ToString(),
                Type = TransactionType.Sell,
                ProductId = p.Id,
                Qty = random.Next(1, 40),
                Price = p.SellPrice,
                Date = today.AddDays(-random.Next(0, 420)),
                Party = "زبون " + (i % 37),
                UpdatedAt = now,
            });
        }

        return db with { Transactions = list };
    }

    /// <summary>يترك الحركات تكتمل (تدرّج الظهور 0.3 ثانية) ثم يعيد الرسم.</summary>
    public async Task SettleAsync(int ms = 600)
    {
        for (var elapsed = 0; elapsed < ms; elapsed += 30)
        {
            AvaloniaHeadlessPlatform.ForceRenderTimerTick();
            Dispatcher.UIThread.RunJobs();
            await Task.Delay(30);
        }

        AvaloniaHeadlessPlatform.ForceRenderTimerTick();
        Dispatcher.UIThread.RunJobs();
    }

    public async Task GoAsync(PageId page)
    {
        Main.Shell!.GoTo(page);
        await SettleAsync();
    }

    public async Task<string> ShotAsync(string name)
    {
        await SettleAsync(60);
        var path = Path.Combine(ShotsDir, name + ".png");
        var frame = Window.CaptureRenderedFrame() ?? throw new InvalidOperationException("لا يوجد إطار مرسوم");
        frame.Save(path);
        return path;
    }

    public void Dispose()
    {
        Window?.Close();
        try
        {
            Directory.Delete(_dir, recursive: true);
        }
        catch (IOException)
        {
        }
    }
}
