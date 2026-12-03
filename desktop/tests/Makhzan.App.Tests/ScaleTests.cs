using System.Diagnostics;
using Avalonia.Controls;
using Avalonia.Headless;
using Avalonia.Headless.XUnit;
using Avalonia.Threading;
using Avalonia.VisualTree;
using Makhzan.Presentation;
using Makhzan.Presentation.Pages;
using Makhzan.Presentation.Services;

namespace Makhzan.App.Tests;

/// <summary>سجل كبير (آلاف الحركات): القوائم تبقى افتراضية (لا يُنشأ إلا الظاهر) وتفتح الصفحات بسرعة معقولة.</summary>
public class ScaleTests
{
    private const int Count = 6000;

    private static double OpenMs(Harness h, PageId page)
    {
        var watch = Stopwatch.StartNew();
        h.Main.Shell!.GoTo(page);
        Dispatcher.UIThread.RunJobs();
        AvaloniaHeadlessPlatform.ForceRenderTimerTick();
        watch.Stop();
        return watch.Elapsed.TotalMilliseconds;
    }

    [AvaloniaFact]
    public async Task A_large_ledger_stays_virtualized_and_opens_quickly()
    {
        using var h = await Harness.OpenAsync(bulkTransactions: Count);

        var ms = OpenMs(h, PageId.Transactions);
        await h.SettleAsync();
        var rows = h.Window.GetVisualDescendants().OfType<Border>().Count(b => b.Classes.Contains("row"));
        var flat = Assert.IsType<TransactionsViewModel>(h.Main.Shell!.CurrentPage!).Flat.Count;
        await h.ShotAsync("win-transactions-large");

        Assert.True(flat > Count, $"القائمة المسطحة أقصر من المتوقع: {flat}");
        Assert.True(rows is > 0 and < 150, $"القائمة غير افتراضية: {rows} صفاً مُنشأً من {flat}");
        Assert.True(ms < 4000, $"فتح صفحة الحركات استغرق {ms:F0} مللي ثانية");

        var report = new List<string> { $"Transactions: {ms:F0} ms, rows realized {rows} of {flat}" };

        // الكتابة في خانة البحث تعيد بناء القائمة كلها عند كل حرف: يجب أن تبقى لحظية
        var page = (TransactionsViewModel)h.Main.Shell.CurrentPage!;
        var watch = Stopwatch.StartNew();
        page.Search = "زبون 1";
        Dispatcher.UIThread.RunJobs();
        AvaloniaHeadlessPlatform.ForceRenderTimerTick();
        watch.Stop();
        report.Add($"Search: {watch.ElapsedMilliseconds} ms, results {page.Flat.Count}");
        Assert.True(watch.ElapsedMilliseconds < 2000, $"البحث استغرق {watch.ElapsedMilliseconds} مللي ثانية");
        Assert.True(page.Flat.Count is > 0 and < 6449);
        page.Search = "";
        foreach (var pageId in new[] { PageId.Inventory, PageId.Dashboard, PageId.Products })
        {
            var t = OpenMs(h, pageId);
            await h.SettleAsync(200);
            report.Add($"{pageId}: {t:F0} ms");
            Assert.True(t < 4000, $"فتح {pageId} استغرق {t:F0} مللي ثانية");
        }

        await File.WriteAllLinesAsync(Path.Combine(Harness.ShotsDir, "scale.txt"), report);
    }
}
