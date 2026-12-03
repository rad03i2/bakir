using System.Text.Json;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;
using Makhzan.Core.Storage;
using Makhzan.Presentation.Editors;
using Makhzan.Presentation.Pages;
using Makhzan.Presentation.Services;

namespace Makhzan.Presentation.Tests;

public class DashboardTests
{
    [Fact]
    public async Task Empty_database_shows_onboarding_not_kpis()
    {
        var t = await TestApp.CreateAsync();
        var d = t.Page<DashboardViewModel>(PageId.Dashboard);
        Assert.False(d.HasProducts);
        Assert.Empty(d.Kpis);
    }

    [Fact]
    public async Task Demo_data_reproduces_the_excel_totals()
    {
        var t = await TestApp.CreateAsync(demo: true);
        var d = t.Page<DashboardViewModel>(PageId.Dashboard);
        Assert.Equal(6, d.Kpis.Count);
        Assert.Equal("5,160,720", d.Kpis.Single(k => k.Label == "إجمالي الشراء").Value);
        Assert.Equal("2,229,925", d.Kpis.Single(k => k.Label == "إجمالي المبيعات").Value);
        Assert.Equal("-2,930,795", d.Kpis.Single(k => k.Label == "الرصيد").Value);
        Assert.Equal("305,305", d.Kpis.Single(k => k.Label == "الربح الفعلي").Value);
        Assert.Equal("3,236,100", d.Kpis.Single(k => k.Label == "قيمة المخزون").Value);
        Assert.Contains(d.Alerts, a => a.Name == "كولا" && a.Status == StockStatus.Out);
        Assert.Equal(6, d.Recent.Count);
        Assert.Equal(1.0, d.StockBars[0].Ratio, 6); // أكبر صنف = 100%
    }

    [Fact]
    public async Task Loading_demo_navigates_to_inventory()
    {
        var t = await TestApp.CreateAsync();
        var d = t.Page<DashboardViewModel>(PageId.Dashboard);
        await d.LoadDemoCommand.ExecuteAsync(null);
        Assert.Equal(PageId.Inventory, t.Shell.Selected.Id);
    }
}

public class InventoryTests
{
    [Fact]
    public async Task Rows_show_corrected_420ml_values_and_totals()
    {
        var t = await TestApp.CreateAsync(demo: true);
        var inv = t.Page<InventoryViewModel>(PageId.Inventory);
        Assert.Equal(10, inv.Rows.Count);
        var r = inv.Rows.Single(x => x.Name == "بطل 420ml");
        Assert.Equal("2,845", r.Available);
        Assert.Equal("12.93", r.Pallets);
        Assert.Equal("-2,182,505", r.Balance);
        Assert.Equal(-1, r.BalanceSign);
        Assert.Equal("0.50", inv.Rows.Single(x => x.Name == "كاسة سولاف").Pallets);
        Assert.Equal("-", inv.Rows.Single(x => x.Name == "كولا").Pallets);
        Assert.Equal("-2,930,795", inv.Totals.Balance);
    }

    [Fact]
    public async Task Search_filters_rows()
    {
        var t = await TestApp.CreateAsync(demo: true);
        var inv = t.Page<InventoryViewModel>(PageId.Inventory);
        inv.Search = "كاسة";
        Assert.Equal(4, inv.Rows.Count);
        inv.Search = "zzz";
        Assert.False(inv.HasResults);
        Assert.True(inv.HasRows);
    }

    [Fact]
    public async Task Quick_sell_opens_the_editor_on_that_product()
    {
        var t = await TestApp.CreateAsync(demo: true);
        var inv = t.Page<InventoryViewModel>(PageId.Inventory);
        t.Dialogs.Script = _ => false; // إلغاء
        await inv.SellCommand.ExecuteAsync(inv.Rows.Single(x => x.Name == "كاسة الاين"));
        var ed = Assert.IsType<TransactionEditorViewModel>(t.Dialogs.LastEditor);
        Assert.False(ed.IsBuy);
        Assert.Equal("كاسة الاين", ed.SelectedProduct?.Name);
        Assert.Equal("1750", ed.PriceText); // آخر سعر بيع
        Assert.Equal("المتوفر حالياً: 325 قطعة", ed.AvailableText);
    }

    [Fact]
    public async Task Export_sends_csv_to_the_file_service()
    {
        var t = await TestApp.CreateAsync(demo: true);
        await t.Page<InventoryViewModel>(PageId.Inventory).ExportCommand.ExecuteAsync(null);
        var f = Assert.Single(t.Files.Saved);
        Assert.Equal(FileKind.Csv, f.Kind);
        Assert.Equal("المخزن-2026-12-02.csv", f.Name);
        Assert.StartsWith("المنتج,", f.Content);
        Assert.StartsWith("تم الحفظ في:", t.Notes.Last);
    }
}

public class TransactionEditorTests
{
    private static async Task<(TestApp T, Product P)> Setup()
    {
        var t = await TestApp.CreateAsync();
        await t.App.CommitAsync(db => db with { Products = [new Product { Id = "a", Name = "بطل", BuyPrice = 800, SellPrice = 900, Unit = "قطعة", UpdatedAt = 1 }] });
        return (t, t.App.Db.Products[0]);
    }

    [Fact]
    public async Task Buy_then_sell_updates_stock_and_remembers_the_last_price()
    {
        var (t, _) = await Setup();
        var flows = new Workflows(t.App, t.Dialogs, t.Notes);

        t.Dialogs.Script = e => { var x = (TransactionEditorViewModel)e; x.QtyText = "١٠٠"; x.PriceText = "٨٣٣"; x.Party = "مورد"; return true; };
        await flows.NewTransactionAsync(TransactionType.Buy, "a");
        Assert.Equal("تم تسجيل الشراء", t.Notes.Last);

        t.Dialogs.Script = e => { var x = (TransactionEditorViewModel)e; Assert.Equal("900", x.PriceText); x.QtyText = "40"; return true; };
        await flows.NewTransactionAsync(TransactionType.Sell, "a");
        Assert.Equal("تم تسجيل البيع", t.Notes.Last);

        var row = t.App.Report.Find("a")!;
        Assert.Equal(60m, row.Available);
        Assert.Equal(833m, row.AvgBuy);
        Assert.Equal(2, t.App.Db.Transactions.Count);
        Assert.Equal(t.App.Db, t.Store.Saved); // حُفظ فعلاً
    }

    [Fact]
    public async Task Selling_more_than_available_is_rejected_and_nothing_is_saved()
    {
        var (t, _) = await Setup();
        await t.App.CommitAsync(db => db with { Transactions = [new Transaction { Id = "b1", ProductId = "a", Type = TransactionType.Buy, Qty = 10, Price = 800 }] });
        var saves = t.Store.SaveCount;
        var flows = new Workflows(t.App, t.Dialogs, t.Notes);
        TransactionEditorViewModel? ed = null;
        t.Dialogs.Script = e => { ed = (TransactionEditorViewModel)e; ed.QtyText = "11"; return true; };
        await flows.NewTransactionAsync(TransactionType.Sell, "a");

        Assert.NotNull(ed);
        Assert.True(ed.IsOverdraw);
        Assert.Contains("10", ed.QtyError);
        Assert.Equal(saves, t.Store.SaveCount);
        Assert.Single(t.App.Db.Transactions);
    }

    [Fact]
    public async Task Validation_messages_and_type_switch()
    {
        var (t, _) = await Setup();
        var ed = new TransactionEditorViewModel(t.App, TransactionType.Buy, "a", null);
        Assert.Equal("المورد (اختياري)", ed.PartyLabel);
        Assert.Equal("800", ed.PriceText);
        ed.IsSell = true;
        Assert.Equal("الزبون (اختياري)", ed.PartyLabel);
        Assert.Equal("900", ed.PriceText);

        await ed.SaveCommand.ExecuteAsync(null);
        Assert.Equal("اكتب كمية أكبر من صفر", ed.QtyError);
        ed.QtyText = "1";
        ed.PriceText = "";
        await ed.SaveCommand.ExecuteAsync(null);
        Assert.Equal("اكتب السعر", ed.PriceError);
    }

    [Fact]
    public async Task Total_updates_live()
    {
        var (t, _) = await Setup();
        var ed = new TransactionEditorViewModel(t.App, TransactionType.Buy, "a", null);
        ed.QtyText = "1,000";
        ed.PriceText = "833";
        Assert.Equal("833,000", ed.TotalText);
    }

    [Fact]
    public async Task Editing_keeps_the_original_price_and_blocks_shrinking_below_sold()
    {
        var t = await TestApp.CreateAsync(demo: true);
        var flows = new Workflows(t.App, t.Dialogs, t.Notes);
        var cola = t.App.Db.Products.Single(p => p.Name == "كولا");
        var buy = t.App.Db.Transactions.Single(x => x.ProductId == cola.Id && x.Type == TransactionType.Buy);

        TransactionEditorViewModel? ed = null;
        t.Dialogs.Script = e => { ed = (TransactionEditorViewModel)e; Assert.Equal("8000", ed.PriceText); ed.QtyText = "10"; return true; };
        await flows.EditTransactionAsync(buy);
        Assert.NotNull(ed);
        Assert.NotNull(ed.ProductError); // 35 بِيعت بينما الشراء صار 10
        Assert.Equal(35m, t.App.Db.Transactions.Single(x => x.Id == buy.Id).Qty);

        t.Dialogs.Script = e => { ((TransactionEditorViewModel)e).QtyText = "50"; return true; };
        await flows.EditTransactionAsync(buy);
        Assert.Equal(50m, t.App.Db.Transactions.Single(x => x.Id == buy.Id).Qty);
        Assert.Equal(15m, t.App.Report.Find(cola.Id)!.Available);
    }

    [Fact]
    public async Task No_products_redirects_to_adding_one()
    {
        var t = await TestApp.CreateAsync();
        var flows = new Workflows(t.App, t.Dialogs, t.Notes);
        t.Dialogs.Script = _ => false;
        await flows.NewTransactionAsync(TransactionType.Buy);
        Assert.IsType<ProductEditorViewModel>(t.Dialogs.LastEditor);
        Assert.Contains(t.Notes.Messages, m => m.Message == "أضف صنفاً أولاً" && m.IsError);
    }
}

public class DeleteAndProductTests
{
    [Fact]
    public async Task Cannot_delete_a_product_that_has_transactions()
    {
        var t = await TestApp.CreateAsync(demo: true);
        var flows = new Workflows(t.App, t.Dialogs, t.Notes);
        await flows.DeleteProductAsync(t.App.Db.Products[0]);
        Assert.True(t.Notes.LastIsError);
        Assert.Empty(t.Dialogs.Confirms);
        Assert.Equal(10, t.App.Report.Rows.Count);
    }

    [Fact]
    public async Task Unused_product_can_be_deleted_after_confirmation()
    {
        var t = await TestApp.CreateAsync();
        var flows = new Workflows(t.App, t.Dialogs, t.Notes);
        t.Dialogs.Script = e => { ((ProductEditorViewModel)e).Name = "صنف مؤقت"; return true; };
        await flows.NewProductAsync();
        var p = t.App.Db.Products.Single();

        t.Dialogs.ConfirmAnswer = false;
        await flows.DeleteProductAsync(p);
        Assert.Single(t.App.Report.Rows);

        t.Dialogs.ConfirmAnswer = true;
        await flows.DeleteProductAsync(p);
        Assert.Empty(t.App.Report.Rows);
        Assert.True(t.App.Db.Products.Single().Deleted); // حذف ناعم يبقى للمزامنة
    }

    [Fact]
    public async Task Deleting_a_purchase_that_was_sold_is_blocked_but_a_sale_can_go()
    {
        var t = await TestApp.CreateAsync(demo: true);
        var flows = new Workflows(t.App, t.Dialogs, t.Notes);
        var cola = t.App.Db.Products.Single(p => p.Name == "كولا");
        var buy = t.App.Db.Transactions.Single(x => x.ProductId == cola.Id && x.Type == TransactionType.Buy);
        var sell = t.App.Db.Transactions.Single(x => x.ProductId == cola.Id && x.Type == TransactionType.Sell);

        await flows.DeleteTransactionAsync(sell);
        Assert.Equal(35m, t.App.Report.Find(cola.Id)!.Available);
        t.Dialogs.Confirms.Clear();

        await flows.DeleteTransactionAsync(buy); // لا مشكلة الآن: لا مبيعات
        Assert.Equal(0m, t.App.Report.Find(cola.Id)!.Available);
    }

    [Fact]
    public async Task Product_editor_validates_name_and_duplicates()
    {
        var t = await TestApp.CreateAsync(demo: true);
        var ed = new ProductEditorViewModel(t.App, null);
        await ed.SaveCommand.ExecuteAsync(null);
        Assert.Equal("اكتب اسم الصنف", ed.NameError);
        ed.Name = " كولا ";
        await ed.SaveCommand.ExecuteAsync(null);
        Assert.Equal("يوجد صنف بنفس الاسم", ed.NameError);
        ed.Name = "صنف جديد";
        ed.BuyPriceText = "١٬٢٥٠";
        await ed.SaveCommand.ExecuteAsync(null);
        Assert.Equal(1250m, t.App.Db.Products.Single(p => p.Name == "صنف جديد").BuyPrice);
    }
}

public class TransactionsPageTests
{
    [Fact]
    public async Task Filters_by_type_product_and_search()
    {
        var t = await TestApp.CreateAsync(demo: true);
        var page = t.Page<TransactionsViewModel>(PageId.Transactions);
        Assert.Equal(18, page.Items.Count);
        page.IsBuy = true;
        Assert.Equal(8, page.Items.Count);
        page.IsSell = true;
        Assert.Equal(10, page.Items.Count);
        page.IsAll = true;
        page.Product = page.ProductFilters.Single(f => f.Name == "بطل 420ml");
        Assert.Equal(4, page.Items.Count);
        page.Product = page.ProductFilters[0];
        page.Search = "زبون";
        Assert.Equal(10, page.Items.Count);
        Assert.Contains("10 حركة", page.Summary);
    }

    [Fact]
    public async Task Flat_list_interleaves_day_headers_with_their_items_and_search_can_be_cleared()
    {
        var t = await TestApp.CreateAsync(demo: true);
        var page = t.Page<TransactionsViewModel>(PageId.Transactions);

        Assert.Equal(page.Groups.Count + page.Items.Count, page.Flat.Count);
        Assert.IsType<TransactionGroup>(page.Flat[0]);
        var expected = page.Groups.SelectMany(g => new object[] { g }.Concat(g.Items)).ToList();
        Assert.Equal(expected, page.Flat.ToList());

        page.Search = "لا يوجد أبداً";
        Assert.Empty(page.Flat);
        Assert.False(page.HasItems);
        page.ClearSearchCommand.Execute(null);
        Assert.Equal("", page.Search);
        Assert.Equal(expected.Count, page.Flat.Count);
        Assert.True(page.HasItems);
    }

    [Fact]
    public async Task List_is_sorted_newest_first_and_refreshes_after_changes()
    {
        var t = await TestApp.CreateAsync(demo: true);
        var page = t.Page<TransactionsViewModel>(PageId.Transactions);
        var dates = page.Items.Select(i => i.DateText).ToList();
        Assert.Equal(dates.OrderByDescending(x => x, StringComparer.Ordinal), dates);
        var flows = new Workflows(t.App, t.Dialogs, t.Notes);
        await flows.DeleteTransactionAsync(page.Items[0].Model);
        Assert.Equal(17, page.Items.Count);
    }
}

public class MoreAndModelTests
{
    private static string BackupWith(Func<Database, Database> change, TestApp src) =>
        MakhzanJson.Serialize(change(src.App.Db));

    [Fact]
    public async Task Import_merge_adds_new_records_after_confirmation()
    {
        var local = await TestApp.CreateAsync(demo: true);
        var other = await TestApp.CreateAsync();
        await other.App.ReplaceAsync(local.App.Db with { DeviceId = "other" });
        var first = other.App.Db.Products[0];
        var json = BackupWith(db => db with
        {
            Products = [.. db.Products.Select(p => p.Id == first.Id ? p with { Name = "اسم معدّل", UpdatedAt = p.UpdatedAt + 5000 } : p)],
            Transactions = [.. db.Transactions, new Transaction { Id = "new", ProductId = first.Id, Type = TransactionType.Buy, Qty = 5, Price = 10, UpdatedAt = 9_999_999_999_999 }],
        }, other);

        var more = local.Page<MoreViewModel>(PageId.More);
        local.Files.ToPick = json;
        await more.ImportMergeCommand.ExecuteAsync(null);

        Assert.Contains("1 سجل جديد", local.Dialogs.Confirms[0]);
        Assert.Contains("1 سجل", local.Dialogs.Confirms[0]);
        Assert.Equal("اسم معدّل", local.App.Db.Products.Single(p => p.Id == first.Id).Name);
        Assert.Contains(local.App.Db.Transactions, x => x.Id == "new");
        Assert.StartsWith("تم الدمج", local.Notes.Last);
    }

    [Fact]
    public async Task Import_rejects_invalid_files_and_ignores_cancel()
    {
        var t = await TestApp.CreateAsync(demo: true);
        var more = t.Page<MoreViewModel>(PageId.More);
        var before = t.App.Db;

        t.Files.ToPick = null; // إلغاء
        await more.ImportMergeCommand.ExecuteAsync(null);
        t.Files.ToPick = "not json";
        await more.ImportMergeCommand.ExecuteAsync(null);
        Assert.True(t.Notes.LastIsError);
        t.Files.ToPick = "{\"hello\":1}";
        await more.ImportMergeCommand.ExecuteAsync(null);
        Assert.True(t.Notes.LastIsError);
        Assert.Equal(before, t.App.Db);

        t.Files.ToPick = MakhzanJson.Serialize(before); // نفس البيانات: لا جديد
        await more.ImportMergeCommand.ExecuteAsync(null);
        Assert.Contains("لا جديد", t.Notes.Last);
        Assert.Empty(t.Dialogs.Confirms);
    }

    [Fact]
    public async Task Settings_save_and_reset()
    {
        var t = await TestApp.CreateAsync(demo: true);
        var more = t.Page<MoreViewModel>(PageId.More);
        more.ShopName = "مخزن النور";
        more.CurrencyText = "USD";
        await more.SaveSettingsCommand.ExecuteAsync(null);
        Assert.Equal("مخزن النور", t.Shell.ShopName);
        Assert.Equal("USD", t.App.Currency);

        var device = t.App.Db.DeviceId;
        await more.ResetCommand.ExecuteAsync(null);
        Assert.Empty(t.App.Report.Rows);
        Assert.Equal(device, t.App.Db.DeviceId);
        Assert.True(more.IsEmpty);
    }

    [Fact]
    public async Task Backup_is_valid_json_in_the_shared_format()
    {
        var t = await TestApp.CreateAsync(demo: true);
        await t.Page<MoreViewModel>(PageId.More).BackupCommand.ExecuteAsync(null);
        var f = Assert.Single(t.Files.Saved);
        Assert.Equal(FileKind.Json, f.Kind);
        using var doc = JsonDocument.Parse(f.Content);
        Assert.Equal(10, doc.RootElement.GetProperty("products").GetArrayLength());
        Assert.Equal(18, doc.RootElement.GetProperty("transactions").GetArrayLength());
    }

    [Fact]
    public async Task Save_failure_keeps_memory_state_and_warns()
    {
        var t = await TestApp.CreateAsync();
        t.Store.FailOnSave = true;
        await t.App.CommitAsync(db => db with { Settings = db.Settings with { ShopName = "س" } });
        Assert.Equal("س", t.App.Db.Settings.ShopName);
        Assert.True(t.Notes.LastIsError);
        Assert.Contains("القرص ممتلئ", t.Notes.Last);
    }

    [Fact]
    public async Task Clock_timestamps_are_strictly_increasing()
    {
        var clock = new SystemClock();
        var a = clock.NowMs;
        var b = clock.NowMs;
        Assert.True(b > a);
    }

    [Fact]
    public async Task Navigation_selects_pages()
    {
        var t = await TestApp.CreateAsync();
        Assert.Equal(PageId.Dashboard, t.Shell.Selected.Id);
        t.Shell.GoTo(PageId.Products);
        Assert.IsType<ProductsViewModel>(t.Shell.CurrentPage);
        Assert.Equal("الأصناف", t.Shell.PageTitle);
        await t.Shell.NewBuyCommand.ExecuteAsync(null); // لا أصناف: يحوّل لإضافة صنف
        Assert.IsType<ProductEditorViewModel>(t.Dialogs.LastEditor);
    }
}
