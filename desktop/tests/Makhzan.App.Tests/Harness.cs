using Avalonia;
using Avalonia.Controls;
using Avalonia.Headless;
using Avalonia.Styling;
using Avalonia.Threading;
using Makhzan.App;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;
using Makhzan.Core.Storage;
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

internal sealed class FakeFiles : IFileService
{
    public List<(string Name, string Content, FileKind Kind)> Saved { get; } = [];

    public Task<string?> SaveTextAsync(string suggestedName, string content, FileKind kind)
    {
        Saved.Add((suggestedName, content, kind));
        return Task.FromResult<string?>("C:\\Users\\test\\" + suggestedName);
    }

    public Task<string?> PickTextAsync() => Task.FromResult<string?>(null);
}

/// <summary>يفتح النافذة الحقيقية بكل واجهتها (headless + Skia) ويلتقط صوراً منها.</summary>
internal sealed class Harness : IDisposable
{
    private readonly string _dir = Path.Combine(Path.GetTempPath(), "makhzan-ui-" + Guid.NewGuid().ToString("N"));

    public MainViewModel Main { get; } = new();

    public MainWindow Window { get; private set; } = null!;

    public FakeFiles Files { get; } = new();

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

    public static async Task<Harness> OpenAsync(bool demo = true, bool dark = false, double width = 1320, double height = 820, string? corruptData = null, int bulkTransactions = 0)
    {
        var h = new Harness();
        if (corruptData is not null)
        {
            Directory.CreateDirectory(h._dir);
            await File.WriteAllTextAsync(h.DataFile, corruptData);
        }

        Application.Current!.RequestedThemeVariant = dark ? ThemeVariant.Dark : ThemeVariant.Light;
        var store = new FileDatabaseStore(h._dir);
        var clock = new FixedClock();
        await h.Main.InitializeAsync(store, h.Files, new AppInfo("0.3.0", store.DataPath, h._dir), clock,
            demo ? async m =>
            {
                await m.ReplaceAsync(DemoData.AddTo(m.Db, m.Now, clock.Today));
                if (bulkTransactions > 0)
                {
                    await m.ReplaceAsync(Bulk(m.Db, bulkTransactions, clock.Today, m.Now));
                }
            }
            : null);
        h.Window = new MainWindow { DataContext = h.Main, Width = width, Height = height };
        h.Window.Show();
        await h.SettleAsync();
        return h;
    }

    /// <summary>سجل ضخم للاختبار: لكل صنف شراء كبير ثم مبيعات صغيرة موزّعة على أكثر من سنة (لا كمية سالبة).</summary>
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
