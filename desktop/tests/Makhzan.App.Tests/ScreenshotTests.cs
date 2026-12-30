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
    public async Task Booking_calendar_editor_and_details()
    {
        using var h = await Harness.OpenAsync();
        await h.GoAsync(PageId.Bookings);
        var page = Assert.IsType<BookingsViewModel>(h.Main.Shell!.CurrentPage);
        Assert.NotEmpty(page.Days);
        AssertDrawn(await h.ShotAsync("win-booking-calendar"));
        page.NewBookingCommand.Execute(null);
        page.CustomerMode = 1;
        page.Name = "حجز حفل زفاف";
        page.Phone = "07701234567";
        page.Location = "قاعة الزفاف";
        page.Date = new DateTime(2026, 12, 20);
        page.Time = "17:30";
        page.PaymentMode = 1;
        page.Lines[0].Product = page.Lines[0].Products.Single(p => p.Name == "كولا");
        page.Lines[0].Quantity = "10";
        page.Lines[0].Price = "1500";
        page.AddLineCommand.Execute(null);
        Assert.False(page.CanSave);
        Assert.Contains("المتاح", page.StockError, StringComparison.Ordinal);
        page.Lines[0].Product = page.Lines[0].Products.Single(p => p.Name == "بطل 500ml");
        page.Lines[0].Price = "1500";
        page.Lines[1].Product = page.Lines[1].Products.Single(p => p.Name == "بطل 420ml");
        page.Lines[1].Quantity = "5";
        page.Lines[1].Price = "1000";
        await h.SettleAsync();
        AssertDrawn(await h.ShotAsync("win-booking-editor"));
        Assert.True(page.CanSave);
        // Existing phone must be rejected, then a unique synthetic customer can be saved.
        await page.SaveCommand.ExecuteAsync(null);
        Assert.Contains("الرقم مسجل", page.Error, StringComparison.Ordinal);
        page.Phone = "07709983124";
        await page.SaveCommand.ExecuteAsync(null);
        Assert.Equal("", page.Error);
        var row = Assert.IsType<BookingRow>(page.Detail);
        Assert.Equal(20000m, row.Model.Total);
        h.Main.Shell!.OpenNotice("booking:" + row.Model.Id);
        Assert.Equal(row.Model.Id, page.Detail?.Model.Id);
        await h.SettleAsync();
        AssertDrawn(await h.ShotAsync("win-booking-details"));
    }

    [AvaloniaFact]
    public async Task Cash_receipts_include_paid_portions_and_settlements_only()
    {
        using var h = await Harness.OpenAsync();
        await h.GoAsync(PageId.Dashboard);
        var home = Assert.IsType<DashboardViewModel>(h.Main.Shell!.CurrentPage);
        home.OpenCashCommand.Execute(null);
        var page = Assert.IsType<MoneyViewModel>(h.Main.Shell.CurrentPage);
        Assert.True(page.Cash);
        page.Period = 6;
        await h.SettleAsync();
        AssertDrawn(await h.ShotAsync("win-cash-receipts"));
        page.Kind = 2;
        Assert.Equal(220000m,page.Rows.Sum(x=>x.Amount));
        page.Kind = 1;
        page.Search = "A-0001";
        Assert.Equal(10000m,Assert.Single(page.Rows).Amount);
        page.Search = "A-0002";
        Assert.Empty(page.Rows);
        page.Search = "";
        page.Kind = 2;
        page.Period = 7;
        page.From = new DateTime(2026,11,30);
        page.To = page.From;
        Assert.Equal(20000m,Assert.Single(page.Rows).Amount);
        page.From = new DateTime(2026,12,1);
        Assert.Empty(page.Rows);
    }

    [Fact]
    public void Cash_history_uses_latest_source_revision()
    {
        var p = new Makhzan.Core.Model.Payment { Id="p", Amount=300000, UpdatedAt=1 };
        var t = new Makhzan.Core.Model.Transaction { Id="s", Type=Makhzan.Core.Model.TransactionType.Sell, Qty=1, Price=200000 };
        var db = new Makhzan.Core.Model.Database {
            Customers=[new Makhzan.Core.Model.Customer { Id="c", OpeningBalance=1000000 }],
            Transactions=[t,t,t with { Id="credit", PaidAmount=0 }, t with { Id="part", PaidAmount=50000 },
                t with { Id="buy", Type=Makhzan.Core.Model.TransactionType.Buy }, t with { Id="void", Deleted=true }],
            Payments=[p,p with { UpdatedAt=2, Amount=200000 },p with {Id="discount", Kind=Makhzan.Core.Model.PaymentKind.Discount},
                p with {Id="charge", Kind=Makhzan.Core.Model.PaymentKind.Charge}]
        };
        Assert.Equal(450000m,MoneyViewModel.CashEntries(db).Sum(x=>x.Amount));
        var next = db with { Payments=[.. db.Payments,p with {UpdatedAt=3,Deleted=true}] };
        Assert.Equal(250000m,MoneyViewModel.CashEntries(next).Sum(x=>x.Amount));
    }

    [AvaloniaFact]
    public async Task Money_pages_open_filter_and_match_totals()
    {
        using var h = await Harness.OpenAsync();
        await h.GoAsync(PageId.Dashboard);
        var home = Assert.IsType<DashboardViewModel>(h.Main.Shell!.CurrentPage);
        home.OpenSalesCommand.Execute(null);
        var page = Assert.IsType<MoneyViewModel>(h.Main.Shell.CurrentPage);
        Assert.Equal(home.SoldText + " د.ع", page.Sum);
        await h.SettleAsync();
        AssertDrawn(await h.ShotAsync("win-money"));
        page.Search = "A-0001";
        Assert.Equal("مطعم الرافدين", Assert.Single(page.Rows).Name);
        page.PaymentsCommand.Execute(null);
        Assert.Equal(home.CollectedText + " د.ع", page.Sum);
        await h.GoAsync(PageId.Customers);
        var customers = Assert.IsType<CustomersViewModel>(h.Main.Shell.CurrentPage);
        customers.OpenCollectionsCommand.Execute(null);
        Assert.Same(page, h.Main.Shell.CurrentPage);
        Assert.Equal(customers.CollectedText + " د.ع", page.Sum);
    }

    [AvaloniaFact]
    public async Task Follow_up_and_full_inventory_table()
    {
        using var h = await Harness.OpenAsync();
        await h.GoAsync(PageId.FollowUp);
        var follow = Assert.IsType<FollowUpViewModel>(h.Main.Shell!.CurrentPage);
        Assert.NotEmpty(follow.Rows);
        AssertDrawn(await h.ShotAsync("win-follow-up"));
        await h.GoAsync(PageId.InventoryTable);
        var table = Assert.IsType<InventoryTableViewModel>(h.Main.Shell!.CurrentPage);
        Assert.True(table.Rows.Count > 1);
        AssertDrawn(await h.ShotAsync("win-inventory-table"));
        table.ZoomInCommand.Execute(null);
        Assert.True(table.Zoom > 1);
        await h.SettleAsync();
        AssertDrawn(await h.ShotAsync("win-inventory-table-zoom"));
    }

    [AvaloniaFact]
    public async Task Inventory_filter_out_and_search()
    {
        using var h = await Harness.OpenAsync();
        await h.GoAsync(PageId.Inventory);
        var inv = (InventoryViewModel)h.Main.Shell!.CurrentPage!;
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
    public async Task Team_notifications_open_a_historical_entry()
    {
        using var h = await Harness.OpenAsync();
        h.Cloud.Activity = [
            new("13", "باكر", "2026-12-23 19:52:04", "payments", "insert", "تسديد", "p", Headline: "سجّل باكر تسديداً من أحمد علي", Detail: "75,000 د.ع  ·  نقداً  ·  وصل 104"),
            new("12", "باكر", "2026-12-23 18:25:04", "transactions", "delete", "بيع", "s", Headline: "حذف باكر عملية بيع لأحمد علي", Detail: "20 كرتون من ماء 500 مل  ·  100,000 د.ع"),
            new("11", "باكر", "2026-12-23 17:10:02", "trucks", "update", "12", "t", Headline: "عدّل باكر مصروفات التريلة 12", Detail: "تفويل سيارة  ·  25,000 د.ع"),
        ];
        await h.GoAsync(PageId.Activity);
        var page = (ActivityViewModel)h.Main.Shell!.CurrentPage!;
        Assert.Equal(3, page.Rows.Count);
        Assert.Empty(page.Status);
        AssertDrawn(await h.ShotAsync("win-activity"));
        await page.OpenCommand.ExecuteAsync(page.Rows[1]);
        Assert.Contains("العملية المحذوفة", page.Archive);
        Assert.Contains("100,000", page.Archive);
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
    public async Task More_with_available_update()
    {
        using var h = await Harness.OpenAsync();
        h.Updates.Latest = new Makhzan.Core.Updates.ReleaseInfo("0.5.0", "v0.5.0", "- تحسينات وإصلاحات", "https://x/Makhzan-0.5.0-windows-x64.exe", null, null, "https://x");
        await h.GoAsync(PageId.More);
        var more = (MoreViewModel)h.Main.Shell!.CurrentPage!;
        await more.Update.CheckCommand.ExecuteAsync(null);
        await h.SettleAsync();
        AssertDrawn(await h.ShotAsync("win-more-update"));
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
        var tx = (TransactionsViewModel)h.Main.Shell!.CurrentPage!;
        h.Main.Toasts.Show("تم تسجيل البيع");
        h.Main.Toasts.Show("تعذّر حفظ البيانات", isError: true);
        tx.DeleteCommand.Execute(tx.Items.First(i => !i.IsBuy)); // حذف بيع مسموح دائماً (حذف شراء قد يجعل المتوفر سالباً)
        await h.SettleAsync();
        AssertDrawn(await h.ShotAsync("win-confirm"));
    }

    [AvaloniaTheory]
    [InlineData(false)]
    [InlineData(true)]
    public async Task Customers_list_and_detail(bool dark)
    {
        using var h = await Harness.OpenAsync(dark: dark);
        await h.GoAsync(PageId.Customers);
        var sfx = dark ? "-dark" : "";
        AssertDrawn(await h.ShotAsync("win-customers" + sfx));
        var page = (CustomersViewModel)h.Main.Shell!.CurrentPage!;
        page.OpenById("c-rafidain");
        await h.SettleAsync();
        AssertDrawn(await h.ShotAsync("win-customer-detail" + sfx));
    }

    [AvaloniaFact]
    public async Task Customers_ranking_and_reminders()
    {
        using var h = await Harness.OpenAsync();
        await h.GoAsync(PageId.Customers);
        var page = (CustomersViewModel)h.Main.Shell!.CurrentPage!;
        page.Sort = page.SortOptions.First(o => o.Sort == Makhzan.Presentation.CustomerSort.Overdue);
        await h.SettleAsync();
        AssertDrawn(await h.ShotAsync("win-customers-ranking"));
        page.IsRemindersTab = true;
        await h.SettleAsync();
        AssertDrawn(await h.ShotAsync("win-reminders"));
    }

    [AvaloniaFact]
    public async Task Customer_payment_and_receipt_dialogs()
    {
        using var h = await Harness.OpenAsync();
        await h.GoAsync(PageId.Customers);
        var page = (CustomersViewModel)h.Main.Shell!.CurrentPage!;
        page.OpenById("c-rafidain");
        await h.SettleAsync();
        var detail = Assert.IsType<CustomerDetailViewModel>(page.Detail);
        detail.PayCommand.Execute(null);
        await h.SettleAsync();
        Assert.IsType<PaymentEditorViewModel>(h.Main.Dialogs.Current);
        AssertDrawn(await h.ShotAsync("win-payment-editor"));
        h.Main.Dialogs.CancelCurrent();
        h.Main.Shell.NewCustomerCommand.Execute(null);
        await h.SettleAsync();
        AssertDrawn(await h.ShotAsync("win-customer-editor"));
    }

    [AvaloniaFact]
    public async Task Statement_dialog_previews_the_receipt_image_and_exports_a_png()
    {
        using var h = await Harness.OpenAsync();
        await h.GoAsync(PageId.Customers);
        var page = (CustomersViewModel)h.Main.Shell!.CurrentPage!;
        page.OpenById("c-rafidain");
        await h.SettleAsync();
        var detail = Assert.IsType<CustomerDetailViewModel>(page.Detail);
        detail.StatementCommand.Execute(null);
        await h.SettleAsync();
        var rv = Assert.IsType<ReceiptViewModel>(h.Main.Dialogs.Current);
        Assert.NotNull(rv.Card);
        AssertDrawn(await h.ShotAsync("win-receipt-statement"));

        // الإرسال: نسخ الصورة ثم فتح واتساب
        await rv.SaveCommand.ExecuteAsync(null);
        Assert.Single(h.Launcher.Images);
        Assert.Single(h.Launcher.Urls);

        var dir = Environment.GetEnvironmentVariable("MAKHZAN_SHOTS") ?? Path.Combine(AppContext.BaseDirectory, "screenshots");
        Directory.CreateDirectory(dir);
        var path = Makhzan.App.Services.ReceiptImageRenderer.SavePng(rv.Card!, "win-receipt-image");
        var bytes = File.ReadAllBytes(path);
        Assert.True(bytes.Length > 8_000 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G', "ملف PNG صالح");
        File.Copy(path, Path.Combine(dir, "win-receipt-image.png"), true);
    }

    [AvaloniaTheory]
    [InlineData(false)]
    [InlineData(true)]
    public async Task Trucks_list_and_detail(bool dark)
    {
        using var h = await Harness.OpenAsync(dark: dark);
        await h.GoAsync(PageId.Trucks);
        var sfx = dark ? "-dark" : "";
        AssertDrawn(await h.ShotAsync("win-trucks" + sfx));
        ((TrucksViewModel)h.Main.Shell!.CurrentPage!).OpenById("t-1");
        await h.SettleAsync();
        AssertDrawn(await h.ShotAsync("win-truck-detail" + sfx));
        var page = (TrucksViewModel)h.Main.Shell.CurrentPage!;
        page.Detail!.AddExpenseCommand.Execute(null);
        await h.SettleAsync();
        var editor = Assert.IsType<TruckExpensesViewModel>(h.Main.Dialogs.Current);
        editor.Rows[0].Description = "تفويل سيارة";
        editor.Rows[0].Amount = "25000";
        await h.SettleAsync();
        AssertDrawn(await h.ShotAsync("win-truck-expenses" + sfx));
    }

    [AvaloniaFact]
    public async Task Finished_truck_detail_and_edit_dialog()
    {
        using var h = await Harness.OpenAsync();
        await h.GoAsync(PageId.Trucks);
        var page = (TrucksViewModel)h.Main.Shell!.CurrentPage!;
        page.OpenById("t-0"); // بِيعت كلها: منتهية بتاريخ نفاد كميتها، بتاريخ شراء يسبق دخولها
        await h.SettleAsync();
        Assert.Equal("منتهية", page.Detail!.Trailer!.StatusText);
        Assert.False(page.Detail.CanClose);
        AssertDrawn(await h.ShotAsync("win-truck-detail-finished"));

        page.Detail.EditCommand.Execute(null);
        await h.SettleAsync();
        var editor = Assert.IsType<TruckEditorViewModel>(h.Main.Dialogs.Current);
        Assert.NotEqual(editor.Date, editor.PurchaseDate);
        AssertDrawn(await h.ShotAsync("win-truck-editor-edit"));
    }

    [AvaloniaFact]
    public async Task Truck_editor_and_item_editor()
    {
        using var h = await Harness.OpenAsync();
        h.Main.Shell!.NewTruckCommand.Execute(null);
        await h.SettleAsync();
        Assert.IsType<TruckEditorViewModel>(h.Main.Dialogs.Current);
        AssertDrawn(await h.ShotAsync("win-truck-editor"));
    }

    [AvaloniaFact]
    public async Task Users_page_and_user_editor()
    {
        using var h = await Harness.OpenAsync();
        await h.GoAsync(PageId.Users);
        await h.SettleAsync(300);
        AssertDrawn(await h.ShotAsync("win-users"));
        var page = (UsersViewModel)h.Main.Shell!.CurrentPage!;
        page.NewCommand.Execute(null);
        await h.SettleAsync(300);
        Assert.IsType<UserEditorViewModel>(h.Main.Dialogs.Current);
        AssertDrawn(await h.ShotAsync("win-user-editor"));
    }

    [AvaloniaFact]
    public async Task Login_screen_with_error()
    {
        using var h = await Harness.OpenAsync(demo: false, signedIn: false);
        Assert.True(h.Main.ShowLogin);
        AssertDrawn(await h.ShotAsync("win-login"));
        h.Main.Login!.Login = "ahmed";
        h.Main.Login.Password = "bad";
        await h.Main.Login.SignInCommand.ExecuteAsync(null);
        await h.SettleAsync();
        Assert.True(h.Main.Login.HasError);
        AssertDrawn(await h.ShotAsync("win-login-error"));
    }

    [AvaloniaFact]
    public async Task Supervisor_sees_a_limited_app()
    {
        var me = Makhzan.Testing.InMemoryCloud.Supervisor("s@x", "products.view", "sales.view", "sales.create", "customers.view", "customers.create", "payments.view", "payments.create", "trucks.view", "trucks.create");
        using var h = await Harness.OpenAsync(me: me);
        Assert.DoesNotContain(h.Main.Shell!.Items, i => i.Id == PageId.Users);
        AssertDrawn(await h.ShotAsync("win-supervisor-dashboard"));
        await h.GoAsync(PageId.Trucks);
        ((TrucksViewModel)h.Main.Shell.CurrentPage!).OpenById("t-1");
        await h.SettleAsync();
        AssertDrawn(await h.ShotAsync("win-supervisor-truck"));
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
