using Makhzan.Core.Cloud;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;
using Makhzan.Presentation.Editors;
using Makhzan.Presentation.Pages;
using Makhzan.Presentation.Services;
using Makhzan.Testing;

namespace Makhzan.Presentation.Tests;

/// <summary>حساب كل تريلة بوحدها: تواريخها (دخول وشراء وانتهاء الكمية والانتهاء) وإيجارها ومصروفاتها وربحها.</summary>
public class TrailerTests
{
    private static string L(string date) => Display.Ltr(date);

    /// <summary>
    /// ماء (10 في الباليتة). التريلة A دخلت 11-28 واشتُريت 11-26: 100 × 10 بإيجار 100 ومصروفات 50؛ بيع منها 60 × 15 يوم 11-30 و40 × 14 يوم 12-01 فنفدت.
    /// التريلة B دخلت 12-01: 50 × 12 ولم يُبع منها شيء. اليوم 12-02.
    /// </summary>
    private static async Task<TestApp> SeedAsync(MeInfo? me = null)
    {
        var t = await TestApp.CreateAsync(me: me);
        var now = t.App.Now;
        Transaction Buy(string id, string truck, int qty, int price, string date) =>
            new() { Id = id, Type = TransactionType.Buy, ProductId = "p1", Qty = qty, Price = price, Date = DateOnly.ParseExact(date, "yyyy-MM-dd", System.Globalization.CultureInfo.InvariantCulture), TruckId = truck, UpdatedAt = now };
        Transaction Sell(string id, int qty, int price, string date) =>
            new() { Id = id, Type = TransactionType.Sell, ProductId = "p1", Qty = qty, Price = price, Date = DateOnly.ParseExact(date, "yyyy-MM-dd", System.Globalization.CultureInfo.InvariantCulture), UpdatedAt = now };
        await t.App.ReplaceAsync(Database.Empty() with
        {
            Products = [new Product { Id = "p1", Name = "ماء", Unit = "كرتون", PerPallet = 10, UpdatedAt = now }],
            Trucks =
            [
                new Truck { Id = "A", TruckNo = "A1", Supplier = "مورد", ArrivedOn = new DateOnly(2026, 11, 28), FreightCost = 100, OtherCosts = 50, Extra = new TruckExtra { PurchasedOn = new DateOnly(2026, 11, 26) }, UpdatedAt = now },
                new Truck { Id = "B", TruckNo = "B2", ArrivedOn = new DateOnly(2026, 12, 1), UpdatedAt = now },
            ],
            Transactions = [Buy("ba", "A", 100, 10, "2026-11-26"), Buy("bb", "B", 50, 12, "2026-12-01"), Sell("s1", 60, 15, "2026-11-30"), Sell("s2", 40, 14, "2026-12-01")],
        });
        return t;
    }

    [Fact]
    public async Task Journal_is_warm_while_offline_and_scoped_to_permissions()
    {
        var server = new InMemoryCloud { Activity = [new("1","باكر","2026-12-23","payments","insert","تسديد","p")] };
        var test = await TestApp.CreateAsync(server: server);
        server.Online = false;
        var page = test.Page<ActivityViewModel>(PageId.Activity);
        Assert.Equal("1", Assert.Single(page.Rows).Id);
        test.App.SetMe(test.App.Me! with { Role = "supervisor", EffectivePermissions = [] });
        Assert.Empty(page.Rows);
        test.Shell.Dispose();
    }

    [Fact]
    public async Task Journal_opens_exact_sale_and_keeps_the_older_cursor_contiguous()
    {
        var test = await SeedAsync();
        var sale = test.App.Db.Transactions.First(t => t.Type == TransactionType.Sell);
        var page = test.Page<ActivityViewModel>(PageId.Activity);
        var sample = new ActivityEntry("1","باكر","2026-12-23","transactions","insert","بيع",sale.Id);
        test.Server.Activity = [sample];
        await page.ReloadCommand.ExecuteAsync(null);
        await page.OpenCommand.ExecuteAsync(Assert.Single(page.Rows));
        Assert.IsType<ReceiptViewModel>(test.Dialogs.LastEditor);
        test.Server.Activity = [.. Enumerable.Range(1,220).Reverse().Select(i => sample with { Id = i.ToString(System.Globalization.CultureInfo.InvariantCulture) })];
        await page.ReloadCommand.ExecuteAsync(null);
        await page.OlderCommand.ExecuteAsync(null);
        Assert.Equal("21",page.Rows[^1].Id);
        Assert.Equal(200,page.Rows.Count);
        test.Shell.Dispose();
    }

    [Fact]
    public async Task Itemized_expenses_preserve_legacy_total_and_change_only_one_trailer()
    {
        var app = (await SeedAsync()).App;
        var db = app.Db;
        var truck = db.Trucks[0];
        ExpenseDraft[] drafts = [new("legacy", "مصروفات سابقة", "50"), new(null, "صيانة", "٦٠"), new(null, "تفويل سيارة", "20")];
        Assert.Null(TruckExpenses.Apply(db, Access.None, truck, drafts, app.Now).Database);
        foreach (var bad in new[] { "", "0", "-9", "12x", "3.222", "1,2" })
            Assert.Null(TruckExpenses.Apply(db, app.Access, truck, [drafts[0], drafts[1], drafts[2] with { Amount = bad }], app.Now).Database);
        Assert.Null(TruckExpenses.Apply(db, app.Access, truck, [drafts[0], new(null, " ", "1")], app.Now).Database);
        Assert.Equal(25000.25m, TruckExpenses.ParseAmount("٢٥٬٠٠٠٫٢٥"));
        var next = Assert.IsType<Database>(TruckExpenses.Apply(db, app.Access, truck, drafts, app.Now).Database);
        var saved = next.Trucks[0];
        Assert.Equal(130m, saved.OtherCosts);
        Assert.Equal(truck.PurchaseDate, saved.PurchaseDate);
        Assert.Same(db.Trucks[1], next.Trucks[1]);
        Assert.Same(db.Transactions, next.Transactions);
        Assert.Equal(1230m, TruckTotals.Compute(next, saved).GrandTotal);
        Assert.Equal(230m, TrailerReports.For(next, truck.Id, app.Clock.Today)!.Totals.Profit);
        Assert.Null(TruckExpenses.Apply(next, app.Access, truck, drafts, app.Now).Database);
        var wire = System.Text.Json.JsonSerializer.Serialize(saved, CloudJson.Options);
        Assert.Contains("updated_at", wire);
        var copy = System.Text.Json.JsonSerializer.Deserialize<Truck>(wire, CloudJson.Options)!;
        Assert.Equal(TruckExpenses.Visible(saved), TruckExpenses.Visible(copy));
        await app.ReplaceAsync(next);
        var ed = new TruckExpensesViewModel(app, saved, false);
        ed.Rows[1].Amount = "30";
        ed.Rows[2].RemoveCommand.Execute(null);
        await ed.SaveCommand.ExecuteAsync(null);
        Assert.Equal(80m, app.Db.Trucks[0].OtherCosts);
        Assert.Equal(2, TruckExpenses.Visible(app.Db.Trucks[0]).Count);
        var editor = new TruckEditorViewModel(app, app.Db.Trucks[0]) { Supplier = "مورد جديد" };
        await editor.SaveCommand.ExecuteAsync(null);
        Assert.Equal(2, TruckExpenses.Visible(app.Db.Trucks[0]).Count);
    }

    [Fact]
    public async Task Explicit_sale_uses_named_trailer_and_does_not_consume_fifo_lot()
    {
        var t=await SeedAsync();
        var db=t.App.Db with { Transactions=t.App.Db.Transactions.Where(x=>x.Type==TransactionType.Buy).ToArray() };
        var sale=new Transaction {Id="explicit",Type=TransactionType.Sell,ProductId="p1",TruckId="B",Qty=20,Price=18,Date=new DateOnly(2026,12,2),UpdatedAt=1};
        Assert.True(Ledger.TrailerReservationValid(db,sale));
        var next=db with {Transactions=db.Transactions.Append(sale).ToArray()};
        var reports=TrailerReports.Compute(next,new DateOnly(2026,12,2));
        Assert.Equal(100m,reports.First(x=>x.TruckId=="A").Lines.Single().AvailableQty);
        Assert.Equal(30m,reports.First(x=>x.TruckId=="B").Lines.Single().AvailableQty);
        Assert.Equal(120m,reports.First(x=>x.TruckId=="B").Lines.Single().Profit);
        Assert.Equal(120m,PeriodReports.Compute(next,sale.Date,sale.Date).GrossProfit);
        Assert.False(Ledger.TrailerReservationValid(next,sale with { Id="more",Qty=31 }));
        Assert.False(Ledger.TrailerReservationValid(next,next.Transactions.Single(x=>x.Id=="bb") with { Deleted=true }));
    }

    [Fact]
    public async Task List_shows_each_trailer_with_status_dates_and_its_own_profit()
    {
        var t = await SeedAsync();
        var page = t.Page<TrucksViewModel>(PageId.Trucks);
        Assert.Equal(["B2", "A1"], page.Items.Select(i => i.Model.TruckNo));
        var (b, a) = (page.Items[0], page.Items[1]);

        // A: منتهية (نفدت كميتها يوم 12-01) وربحها وحدها
        Assert.Equal("منتهية", a.StatusText);
        Assert.Equal("none", a.StatusKind);
        Assert.Equal($"من {L("2026-11-28")} إلى {L("2026-12-01")} · 3 أيام", a.PeriodText);
        Assert.Equal(L("2026-11-26"), a.PurchaseText);
        Assert.Equal(L("2026-12-01"), a.QuantityEndText);
        Assert.Equal(L("2026-12-01"), a.EndText);
        Assert.Equal(L("2026-11-30"), a.FirstSaleText);
        Assert.Equal("1,000", a.PurchasesText);
        Assert.Equal("1,460", a.SalesText);
        Assert.Equal("100", a.RentText);
        Assert.Equal("50", a.ExpensesText);
        Assert.Equal("1,150", a.CostText);
        Assert.Equal("310", a.NetText);
        Assert.Equal("310", a.ProfitText);
        Assert.Equal("pos", a.ProfitTag);

        // B: جارية منذ يوم، لم يُبع منها شيء
        Assert.Equal("جارية", b.StatusText);
        Assert.Equal("buy", b.StatusKind);
        Assert.Equal($"من {L("2026-12-01")} · جارية منذ يوم واحد", b.PeriodText);
        Assert.Equal("لم تنتهِ", b.QuantityEndText);
        Assert.Equal("لم يبدأ البيع", b.FirstSaleText);
        Assert.Equal("جارية", b.EndText);
        Assert.Equal("-600", b.NetText);
        Assert.Equal("0", b.ProfitText);

        Assert.Equal("2", page.CountText);
        Assert.Equal("1", page.OpenCountText);
        Assert.Equal("310", page.TotalProfitText);
    }

    [Fact]
    public async Task Detail_lists_the_trailer_products_with_price_tiers_pallets_and_profit()
    {
        var t = await SeedAsync();
        var page = t.Page<TrucksViewModel>(PageId.Trucks);
        page.OpenById("A");
        var d = page.Detail!;
        Assert.Equal("منتهية", d.Trailer!.StatusText);
        Assert.True(d.HasLines);
        var l = Assert.Single(d.Lines);
        Assert.Equal("ماء", l.ProductName);
        Assert.Equal("100", l.PurchasedText);
        Assert.Equal("10", l.AvgBuyText);
        Assert.Equal("100", l.SoldText);
        Assert.Equal(["60 × 15", "40 × 14"], l.TierTexts);
        Assert.Equal("1,460", l.SalesTotalText);
        Assert.Equal("0", l.AvailableText);
        Assert.True(l.IsSoldOut);
        Assert.Equal("0.00", l.PalletsText);
        Assert.Equal("460", l.ProfitText); // ربح المنتج قبل الإيجار والمصروفات
        Assert.Equal("1,150", d.GrandText); // الإجمالي الكلي كما كان: منتجات + إيجار + مصروفات

        // B: لم يُبع منها شيء، 5 باليتات متوفرة
        page.OpenById("B");
        var bl = Assert.Single(page.Detail!.Lines);
        Assert.Equal("50", bl.AvailableText);
        Assert.Equal("5.00", bl.PalletsText);
        Assert.Empty(bl.TierTexts);
        Assert.Equal("-600", bl.NetText);
    }

    [Fact]
    public async Task Without_finance_view_the_trailer_shows_quantities_and_dates_only()
    {
        var t = await SeedAsync(InMemoryCloud.Supervisor("s@x", "products.view", "purchases.view", "sales.view", "trucks.view"));
        var page = t.Page<TrucksViewModel>(PageId.Trucks);
        Assert.False(page.ShowFinance);
        Assert.Equal("", page.TotalProfitText);
        var a = page.Items.Single(i => i.Model.Id == "A");
        Assert.Equal("منتهية", a.StatusText);
        Assert.Equal(L("2026-11-26"), a.PurchaseText);
        Assert.All(new[] { a.PurchasesText, a.SalesText, a.RentText, a.ExpensesText, a.CostText, a.NetText, a.ProfitText, a.ProfitTag, a.AvailableCostText }, s => Assert.Equal("", s));

        page.OpenById("A");
        var l = page.Detail!.Lines[0];
        Assert.Equal("100", l.SoldText);
        Assert.Equal("0", l.AvailableText);
        Assert.All(new[] { l.AvgBuyText, l.PurchaseTotalText, l.SalesTotalText, l.ProfitText, l.NetText, l.TiersText }, s => Assert.Equal("", s));
        Assert.Empty(l.TierTexts);
        Assert.False(page.Detail.CanClose); // الإنهاء يحتاج trucks.edit
        Assert.False(page.Detail.CanReopen);
    }

    [Fact]
    public async Task An_auto_ended_trailer_cannot_be_closed_again_but_an_open_one_can()
    {
        var t = await SeedAsync();
        var page = t.Page<TrucksViewModel>(PageId.Trucks);
        page.OpenById("A"); // نفدت كميتها تلقائياً
        Assert.False(page.Detail!.CanClose);
        Assert.False(page.Detail.CanReopen); // لا إغلاق يدوي لتُعاد فتحه
        page.OpenById("B");
        Assert.True(page.Detail!.CanClose);
    }

    [Fact]
    public async Task Editor_keeps_purchase_date_following_entry_and_moves_the_items()
    {
        var t = await SeedAsync();
        var page = t.Page<TrucksViewModel>(PageId.Trucks);
        page.OpenById("B");

        // يتبع تاريخ الشراء تاريخ الدخول ما لم يُغيَّر: تأخّر الدخول إلى 12-03 فتأخّر الشراء معه وتبعته المنتجات
        t.Dialogs.Script = e =>
        {
            var ed = (TruckEditorViewModel)e;
            Assert.Equal(new DateTime(2026, 12, 1), ed.PurchaseDate);
            ed.Date = new DateTime(2026, 12, 3);
            Assert.Equal(new DateTime(2026, 12, 3), ed.PurchaseDate);
            return true;
        };
        await page.Detail!.EditCommand.ExecuteAsync(null);
        var b = t.App.Db.Trucks.Single(x => x.Id == "B");
        Assert.Equal(new DateOnly(2026, 12, 3), b.ArrivedOn);
        Assert.Null(b.Extra.PurchasedOn); // مساوٍ للدخول فلا يُخزَّن
        Assert.Equal(new DateOnly(2026, 12, 3), t.App.Db.Transactions.Single(x => x.Id == "bb").Date);

        // تاريخ شراء مستقل يسبق الدخول، وتاريخ انتهاء يدوي يغلب انتهاء الكمية
        page.OpenById("A");
        t.Dialogs.Script = e =>
        {
            var ed = (TruckEditorViewModel)e;
            Assert.Equal(new DateTime(2026, 11, 26), ed.PurchaseDate);
            ed.PurchaseDate = new DateTime(2026, 11, 25);
            ed.ClosedDate = new DateTime(2026, 12, 5);
            return true;
        };
        await page.Detail!.EditCommand.ExecuteAsync(null);
        var a = t.App.Db.Trucks.Single(x => x.Id == "A");
        Assert.Equal(new DateOnly(2026, 11, 25), a.Extra.PurchasedOn);
        Assert.Equal(new DateOnly(2026, 12, 5), a.Extra.ClosedOn);
        Assert.Equal(new DateOnly(2026, 11, 25), t.App.Db.Transactions.Single(x => x.Id == "ba").Date);
        Assert.Equal(new DateOnly(2026, 12, 3), t.App.Db.Transactions.Single(x => x.Id == "bb").Date); // منتجات غيرها لا تتأثر
        var item = page.Detail!.Trailer!;
        Assert.Equal(L("2026-12-05") + " (يدوي)", item.EndText);
        Assert.Equal(L("2026-12-01"), item.QuantityEndText); // تاريخ نفاد الكمية يبقى محسوباً
        Assert.True(page.Detail.CanReopen);
        Assert.False(page.Detail.CanClose);
    }

    [Fact]
    public async Task Editor_rejects_an_end_date_before_the_entry_date()
    {
        var t = await SeedAsync();
        var page = t.Page<TrucksViewModel>(PageId.Trucks);
        page.OpenById("A");
        t.Dialogs.Script = e =>
        {
            ((TruckEditorViewModel)e).ClosedDate = new DateTime(2026, 11, 20);
            return true;
        };
        await page.Detail!.EditCommand.ExecuteAsync(null);
        Assert.Equal("تاريخ الانتهاء قبل تاريخ الدخول", ((TruckEditorViewModel)t.Dialogs.LastEditor!).ClosedError);
        Assert.Null(t.App.Db.Trucks.Single(x => x.Id == "A").Extra.ClosedOn);
    }

    [Fact]
    public async Task Close_and_reopen_set_and_clear_the_manual_end_date()
    {
        var t = await SeedAsync();
        var page = t.Page<TrucksViewModel>(PageId.Trucks);
        page.OpenById("B");
        var d = page.Detail!;
        Assert.True(d.CanClose);
        Assert.False(d.CanReopen);

        await d.CloseCommand.ExecuteAsync(null);
        Assert.Equal(new DateOnly(2026, 12, 2), t.App.Db.Trucks.Single(x => x.Id == "B").Extra.ClosedOn); // اليوم
        Assert.Equal("منتهية", d.Trailer!.StatusText);
        Assert.Equal(L("2026-12-02") + " (يدوي)", d.Trailer.EndText);
        Assert.False(d.CanClose);
        Assert.True(d.CanReopen);

        await d.ReopenCommand.ExecuteAsync(null);
        Assert.Null(t.App.Db.Trucks.Single(x => x.Id == "B").Extra.ClosedOn);
        Assert.Equal("جارية", d.Trailer.StatusText);
    }

    [Fact]
    public async Task New_trailer_items_take_the_trailers_purchase_date()
    {
        var t = await SeedAsync();
        var page = t.Page<TrucksViewModel>(PageId.Trucks);
        page.OpenById("A"); // تاريخ شرائها 11-26 وتاريخ دخولها 11-28
        t.Dialogs.Script = e =>
        {
            var it = Assert.IsType<TruckIntakeViewModel>(e);
            Assert.Contains("2026-11-26", it.Subtitle);
            it.Rows[0].Name = "منتج اختبار";
            it.Rows[0].Quantity = "10";
            it.Rows[0].BuyPrice = "11";
            it.Rows[0].SellPrice = "15";
            return true;
        };
        await page.Detail!.AddItemCommand.ExecuteAsync(null);
        Assert.Equal(new DateOnly(2026, 11, 26), t.App.Db.Transactions.Last(x => x.TruckId == "A").Date);
    }

    [Fact]
    public async Task Trailer_extra_survives_cloud_json_and_the_local_file()
    {
        var truck = new Truck { Id = "x", TruckNo = "9", ArrivedOn = new DateOnly(2026, 12, 1), Extra = new TruckExtra { PurchasedOn = new DateOnly(2026, 11, 29), ClosedOn = new DateOnly(2026, 12, 4) }, UpdatedAt = 5 };

        // الخادم: snake_case داخل عمود extra
        var wire = System.Text.Json.JsonSerializer.Serialize(truck, CloudJson.Options);
        Assert.Contains("\"extra\":{\"purchased_on\":\"2026-11-29\",\"closed_on\":\"2026-12-04\"}", wire);
        Assert.DoesNotContain("purchase_date", wire);
        Assert.Equal(truck.Extra, System.Text.Json.JsonSerializer.Deserialize<Truck>(wire, CloudJson.Options)!.Extra);

        // خادم قديم أو سجل بلا extra أو extra فارغ أو null: قيم فارغة لا استثناء
        foreach (var raw in new[] { "{\"id\":\"y\"}", "{\"id\":\"y\",\"extra\":{}}", "{\"id\":\"y\",\"extra\":null}" })
        {
            var parsed = System.Text.Json.JsonSerializer.Deserialize<Truck>(raw, CloudJson.Options)!;
            Assert.Null(parsed.Extra.PurchasedOn);
            Assert.Null(parsed.Extra.ClosedOn);
        }

        // الملف المحلي: camelCase
        var t = await TestApp.CreateAsync();
        await t.App.CommitAsync(db => db with { Trucks = [truck] });
        var json = Makhzan.Core.Storage.MakhzanJson.Serialize(t.App.Db);
        Assert.Contains("\"extra\":{\"purchasedOn\":\"2026-11-29\",\"closedOn\":\"2026-12-04\"}", json);
        Assert.Equal(truck.Extra, Makhzan.Core.Storage.MakhzanJson.Deserialize(json).Trucks[0].Extra);
    }
}
