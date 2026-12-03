using Avalonia.Headless.XUnit;
using Makhzan.Presentation;
using Makhzan.Presentation.Editors;
using Makhzan.Presentation.Pages;
using Makhzan.Presentation.Services;

namespace Makhzan.App.Tests;

/// <summary>يرسم كل صفحة بالتصميم الحقيقي ويحفظ صورة (للمراجعة البصرية وللتأكد أن الرسم لا ينهار).</summary>
public class ScreenshotTests
{
    private static void AssertDrawn(string path) => Assert.True(new FileInfo(path).Length > 15_000, $"الصورة فارغة تقريباً: {path}");

    [AvaloniaTheory]
    [InlineData(false)]
    [InlineData(true)]
    public async Task Dashboard(bool dark)
    {
        using var h = await Harness.OpenAsync(dark: dark);
        AssertDrawn(await h.ShotAsync(dark ? "win-dashboard-dark" : "win-dashboard"));
    }

    [AvaloniaFact]
    public async Task Dashboard_full_page()
    {
        using var h = await Harness.OpenAsync(width: 1320, height: 1560);
        AssertDrawn(await h.ShotAsync("win-dashboard-full"));
    }

    [AvaloniaFact]
    public async Task Dashboard_empty()
    {
        using var h = await Harness.OpenAsync(demo: false);
        AssertDrawn(await h.ShotAsync("win-dashboard-empty"));
    }

    [AvaloniaTheory]
    [InlineData(false)]
    [InlineData(true)]
    public async Task Inventory(bool dark)
    {
        using var h = await Harness.OpenAsync(dark: dark);
        await h.GoAsync(PageId.Inventory);
        AssertDrawn(await h.ShotAsync(dark ? "win-inventory-dark" : "win-inventory"));
    }

    [AvaloniaFact]
    public async Task Inventory_filter_out_and_search()
    {
        using var h = await Harness.OpenAsync();
        await h.GoAsync(PageId.Inventory);
        var inv = (InventoryViewModel)h.Main.Shell!.CurrentPage;
        inv.IsOut = true;
        await h.SettleAsync();
        AssertDrawn(await h.ShotAsync("win-inventory-out"));
        inv.IsAll = true;
        inv.Search = "zzz";
        await h.SettleAsync();
        AssertDrawn(await h.ShotAsync("win-inventory-noresults"));
    }

    [AvaloniaTheory]
    [InlineData(false)]
    [InlineData(true)]
    public async Task Transactions(bool dark)
    {
        using var h = await Harness.OpenAsync(dark: dark);
        await h.GoAsync(PageId.Transactions);
        AssertDrawn(await h.ShotAsync(dark ? "win-transactions-dark" : "win-transactions"));
    }

    [AvaloniaFact]
    public async Task Products_and_more()
    {
        using var h = await Harness.OpenAsync();
        await h.GoAsync(PageId.Products);
        AssertDrawn(await h.ShotAsync("win-products"));
        await h.GoAsync(PageId.More);
        AssertDrawn(await h.ShotAsync("win-more"));
    }

    [AvaloniaFact]
    public async Task Product_editor_with_error()
    {
        using var h = await Harness.OpenAsync();
        h.Main.Shell!.NewProductCommand.Execute(null);
        await h.SettleAsync();
        var ed = Assert.IsType<ProductEditorViewModel>(h.Main.Dialogs.Current);
        ed.SaveCommand.Execute(null);
        await h.SettleAsync();
        Assert.NotNull(ed.NameError);
        AssertDrawn(await h.ShotAsync("win-product-editor-error"));
    }

    [AvaloniaTheory]
    [InlineData(true)]
    [InlineData(false)]
    public async Task Transaction_editor(bool buy)
    {
        using var h = await Harness.OpenAsync();
        if (buy)
        {
            h.Main.Shell!.NewBuyCommand.Execute(null);
        }
        else
        {
            h.Main.Shell!.NewSellCommand.Execute(null);
        }

        await h.SettleAsync();
        var ed = Assert.IsType<TransactionEditorViewModel>(h.Main.Dialogs.Current);
        ed.QtyText = "25";
        await h.SettleAsync();
        AssertDrawn(await h.ShotAsync(buy ? "win-tx-editor-buy" : "win-tx-editor-sell"));
    }

    [AvaloniaFact]
    public async Task Confirm_dialog_and_toast()
    {
        using var h = await Harness.OpenAsync();
        await h.GoAsync(PageId.Transactions);
        var tx = (TransactionsViewModel)h.Main.Shell!.CurrentPage;
        h.Main.Toasts.Show("تم تسجيل البيع");
        h.Main.Toasts.Show("تعذّر حفظ البيانات", isError: true);
        tx.DeleteCommand.Execute(tx.Items.First(i => !i.IsBuy)); // حذف بيع مسموح دائماً (حذف شراء قد يجعل المتوفر سالباً)
        await h.SettleAsync();
        AssertDrawn(await h.ShotAsync("win-confirm"));
    }

    [AvaloniaFact]
    public async Task Small_laptop_1100()
    {
        using var h = await Harness.OpenAsync(width: 1100, height: 680);
        AssertDrawn(await h.ShotAsync("win-dashboard-1100"));
        await h.GoAsync(PageId.Inventory);
        AssertDrawn(await h.ShotAsync("win-inventory-1100"));
    }
}
