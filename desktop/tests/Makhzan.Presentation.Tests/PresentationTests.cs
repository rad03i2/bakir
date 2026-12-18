using System.Text.Json;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;
using Makhzan.Core.Storage;
using Makhzan.Testing;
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
        Assert.Equal(1.0, d.StockBars[0].Ratio, 6); // أكبر منتج = 100%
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
        Assert.Equal(Numbers.Plain(ed.SelectedProduct!.SellPrice), ed.PriceText); // السعر المحدد للمنتج
        Assert.Equal("المتوفر حالياً: 325 قطعة", ed.AvailableText);
    }
}

public class TransactionEditorTests
{
    private static async Task<(TestApp T, Product P)> Setup()
    {
        var t = await TestApp.CreateAsync();
        await t.App.CommitAsync(db => db with { Products = [new Product { Id = "a", Name = "بطل", BuyPrice = 800, SellPrice = 900, Unit = "قطعة", UpdatedAt = 1 }], Customers = [new Customer { Id = "c", Name = "زبون" }] });
        return (t, t.App.Db.Products[0]);
    }

    [Fact]
    public async Task Buy_then_sell_updates_stock_and_remembers_the_last_price()
    {
        var (t, _) = await Setup();
        var flows = t.Flows;

        t.Dialogs.Script = e => { var x = (TransactionEditorViewModel)e; x.QtyText = "١٠٠"; x.PriceText = "٨٣٣"; x.Party = "مورد"; return true; };
        await flows.NewTransactionAsync(TransactionType.Buy, "a");
        Assert.Equal("تم تسجيل الشراء", t.Notes.Last);

        t.Dialogs.Script = e => { var x = (TransactionEditorViewModel)e; Assert.Equal("900", x.PriceText); x.SelectedCustomer = x.Customers.Single(c => c.Id == "c"); x.SaleCash = true; x.QtyText = "40"; return true; };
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
        var flows = t.Flows;
        TransactionEditorViewModel? ed = null;
        t.Dialogs.Script = e => { ed = (TransactionEditorViewModel)e; ed.SelectedCustomer = ed.Customers.Single(c => c.Id == "c"); ed.SaleCash = true; ed.QtyText = "11"; return true; };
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
        var flows = t.Flows;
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
    public async Task No_products_directs_user_to_truck_intake()
    {
        var t = await TestApp.CreateAsync();
        var flows = t.Flows;
        t.Dialogs.Script = _ => false;
        await flows.NewTransactionAsync(TransactionType.Buy);
        Assert.Null(t.Dialogs.LastEditor);
        Assert.Contains(t.Notes.Messages, m => m.Message == "أضف البضاعة من التريلات أولاً" && m.IsError);
    }
}

public class DeleteAndProductTests
{
    [Fact]
    public async Task Cannot_delete_a_product_that_has_transactions()
    {
        var t = await TestApp.CreateAsync(demo: true);
        var flows = t.Flows;
        await flows.DeleteProductAsync(t.App.Db.Products[0]);
        Assert.True(t.Notes.LastIsError);
        Assert.Empty(t.Dialogs.Confirms);
        Assert.Equal(10, t.App.Report.Rows.Count);
    }

    [Fact]
    public async Task Unused_product_can_be_deleted_after_confirmation()
    {
        var t = await TestApp.CreateAsync();
        var flows = t.Flows;
        t.Dialogs.Script = e => { ((ProductEditorViewModel)e).Name = "منتج مؤقت"; return true; };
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
        var flows = t.Flows;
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
        Assert.Equal("اكتب اسم المنتج", ed.NameError);
        ed.Name = " كولا ";
        await ed.SaveCommand.ExecuteAsync(null);
        Assert.Equal("يوجد منتج بنفس الاسم", ed.NameError);
        ed.Name = "منتج جديد";
        ed.BuyPriceText = "١٬٢٥٠";
        await ed.SaveCommand.ExecuteAsync(null);
        Assert.Equal(1250m, t.App.Db.Products.Single(p => p.Name == "منتج جديد").BuyPrice);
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
        var flows = t.Flows;
        await flows.DeleteTransactionAsync(page.Items[0].Model);
        Assert.Equal(17, page.Items.Count);
    }
}

public class MoreAndModelTests
{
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
        Assert.Equal(PageId.Dashboard, t.Shell.Selected!.Id);
        t.Shell.GoTo(PageId.Products);
        Assert.IsType<ProductsViewModel>(t.Shell.CurrentPage);
        Assert.Equal("المنتجات", t.Shell.PageTitle);
        await t.Shell.NewSellCommand.ExecuteAsync(null); // لا منتجات: الوارد من التريلات
        Assert.Null(t.Dialogs.LastEditor);
    }
}
