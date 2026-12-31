using Makhzan.Core.Cloud;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;
using Makhzan.Presentation.Editors;
using Makhzan.Presentation.Pages;
using Makhzan.Presentation.Services;
using Makhzan.Presentation.Sync;
using Makhzan.Presentation.Updates;
using Makhzan.Testing;

namespace Makhzan.Presentation.Tests;

/// <summary>أدوات مشتركة: إضافة منتج وزبون بسرعة.</summary>
internal static class Seed
{
    public static async Task<(Product P, Customer C)> ProductAndCustomerAsync(TestApp t, decimal opening = 0, string phone = "0770 123 4567")
    {
        var p = new Product { Id = "p1", Name = "ماء 0.5", Unit = "كرتون", BuyPrice = 500, SellPrice = 1000, UpdatedAt = t.App.Now };
        var c = new Customer { Id = "c1", Name = "زبون أ", Phone = phone, OpeningBalance = opening, OpeningDate = opening > 0 ? new DateOnly(2026, 11, 2) : null, UpdatedAt = t.App.Now };
        var buy = new Transaction { Id = "b1", Type = TransactionType.Buy, ProductId = "p1", Qty = 1000, Price = 500, Date = new DateOnly(2026, 11, 1), UpdatedAt = t.App.Now };
        await t.App.CommitAsync(db => db with { Products = [p], Customers = [c], Transactions = [buy] });
        return (p, c);
    }
}

public class CustomerFlowTests
{
    [Fact]
    public async Task New_customer_editor_validates_and_saves_and_opens_details()
    {
        var t = await TestApp.CreateAsync();
        var page = t.Page<CustomersViewModel>(PageId.Customers);
        t.Dialogs.Script = e =>
        {
            var c = (CustomerEditorViewModel)e;
            c.Name = "";
            return true; // فشل التحقق: تبقى النافذة وتظهر رسالة
        };
        await t.Flows.NewCustomerAsync();
        var ed = (CustomerEditorViewModel)t.Dialogs.LastEditor!;
        Assert.Equal("اكتب اسم الزبون", ed.NameError);
        Assert.Empty(t.App.Db.Customers);

        t.Dialogs.Script = e =>
        {
            var c = (CustomerEditorViewModel)e;
            c.Name = "أبو علي";
            c.Phone = "0770 123 4567";
            c.OpeningBalanceText = "١٥٬٠٠٠";
            c.TermDaysText = "10";
            c.Notes = "زبون قديم";
            return true;
        };
        await t.Flows.NewCustomerAsync(openAfter: true);
        var cust = Assert.Single(t.App.Db.Customers);
        Assert.Equal(15000, cust.OpeningBalance);
        Assert.Equal(new DateOnly(2026, 12, 2), cust.OpeningDate); // افتراضي: اليوم
        Assert.Equal(10, cust.PaymentTermDays);
        Assert.Equal(1, t.App.Sync.PendingCount); // معلَّق للرفع
        Assert.NotNull(page.Detail);
        Assert.Equal("أبو علي", page.Detail!.Name);
        Assert.Equal("15,000", page.Detail.BalanceText);
        Assert.Equal("debt", page.Detail.BalanceKind);

        // اسم مكرر ورقم هاتف غير صالح
        t.Dialogs.Script = e =>
        {
            var c = (CustomerEditorViewModel)e;
            c.Name = "أبو علي";
            return true;
        };
        await t.Flows.NewCustomerAsync();
        Assert.Equal("يوجد زبون بنفس الاسم", ((CustomerEditorViewModel)t.Dialogs.LastEditor!).NameError);
        t.Dialogs.Script = e =>
        {
            var c = (CustomerEditorViewModel)e;
            c.Name = "آخر";
            c.Phone = "12";
            return true;
        };
        await t.Flows.NewCustomerAsync();
        Assert.NotNull(((CustomerEditorViewModel)t.Dialogs.LastEditor!).PhoneError);
        Assert.Single(t.App.Db.Customers);
    }

    [Fact]
    public async Task Explicit_walk_in_clears_debt_for_every_line()
    {
        var t = await TestApp.CreateAsync();
        await Seed.ProductAndCustomerAsync(t, opening: 5000);
        t.Dialogs.Script = e =>
        {
            var s = (TransactionEditorViewModel)e;
            Assert.False(s.IsWalkIn);
            s.CustomerSearch = "٧٧٠١٢";
            s.PickedMatch = Assert.Single(s.Matches);
            Assert.Equal("c1", s.SelectedCustomer.Id);
            s.SaleDebt = true;
            s.ChooseWalkInCommand.Execute(null);
            s.SaleDebt = true;
            Assert.True(s.SaleCash);
            Assert.False(s.SaleDebt);
            s.QtyText = "2";
            s.AddLineCommand.Execute(null);
            var line = Assert.Single(s.AdditionalLines);
            line.Product = s.Products[0];
            line.Quantity = "3";
            return true;
        };
        await t.Flows.NewTransactionAsync(TransactionType.Sell);
        var sales = t.App.Db.Transactions.Where(x => x.Type == TransactionType.Sell).ToArray();
        Assert.Equal(2, sales.Length);
        Assert.All(sales, x => { Assert.Null(x.CustomerId); Assert.Equal(0m, x.Remaining); });
        Assert.Equal(5000m, sales.Sum(x => x.Paid));
        Assert.Equal(5000m, t.App.AccountOf("c1").Balance);
        Assert.Single(t.App.Db.Customers);
    }

    [Fact]
    public async Task Credit_sale_creates_debt_and_receipt_number_and_payment_reduces_it()
    {
        var t = await TestApp.CreateAsync();
        await t.Server.ClientFor(InMemoryCloud.Manager()).RegisterDeviceAsync(t.App.Db.DeviceId, "x", "windows", "0");
        t.App.Sync.DeviceCode = "A";
        await Seed.ProductAndCustomerAsync(t, opening: 5000);

        t.Dialogs.Script = e =>
        {
            var s = (TransactionEditorViewModel)e;
            s.IsBuy = false;
            s.SelectedProduct = s.Products[0];
            s.SelectedCustomer = s.Customers.Single(c => c.Id == "c1");
            s.QtyText = "10";
            s.PriceText = "1000";
            Assert.True(s.ShowPaid);
            Assert.Equal("10000", s.PaidText); // الدفع الكامل افتراضياً
            s.SaleDebt = true;
            Assert.Equal("10,000", s.RemainingText);
            return true;
        };
        await t.Flows.NewTransactionAsync(TransactionType.Sell);
        var sale = t.App.Db.Transactions.Single(x => x.Type == TransactionType.Sell);
        Assert.Equal("c1", sale.CustomerId);
        Assert.Equal(0, sale.PaidAmount);
        Assert.Equal("زبون أ", sale.Party);
        Assert.Equal("A-0001", sale.ReceiptNo);
        Assert.Equal(15000, t.App.AccountOf("c1").Balance); // 5000 + 10000

        t.Dialogs.Script = e =>
        {
            if (e is not PaymentEditorViewModel p)
            {
                return false; // الوصل بعد التسديد: إلغاء
            }

            Assert.Equal("15000", p.AmountText); // الأشيع: تسديد كامل الدين
            p.AmountText = "2500";
            p.Method = PaymentMethod.Transfer;
            return true;
        };
        await t.Flows.NewPaymentAsync(t.App.FindCustomer("c1")!);
        var pay = Assert.Single(t.App.Db.Payments);
        Assert.Equal("A-0002", pay.ReceiptNo);
        Assert.Equal(12500, t.App.AccountOf("c1").Balance);
        // بعد التسديد يُعرض وصل القبض (للزبون رقم ولمن يرسل التذكيرات)
        Assert.IsType<ReceiptViewModel>(t.Dialogs.LastEditor);
    }

    [Fact]
    public async Task Quantity_validation_and_credit_limit_warning()
    {
        var t = await TestApp.CreateAsync();
        await Seed.ProductAndCustomerAsync(t);
        await t.App.CommitAsync(db => db with { Customers = [.. db.Customers.Select(c => c with { CreditLimit = 3000, UpdatedAt = t.App.Now })] });

        t.Dialogs.Script = e =>
        {
            var s = (TransactionEditorViewModel)e;
            s.IsBuy = false;
            s.SelectedProduct = s.Products[0];
            s.SelectedCustomer = s.Customers.Single(c => c.Id == "c1");
            s.QtyText = "5";
            s.PriceText = "1000";
            s.SaleDebt = true;
            Assert.Contains("يتجاوز حدّ الدين", s.CreditWarning);
            s.QtyText = "0"; // كمية غير صحيحة
            return true;
        };
        await t.Flows.NewTransactionAsync(TransactionType.Sell);
        var ed = (TransactionEditorViewModel)t.Dialogs.LastEditor!;
        Assert.Equal("اكتب كمية أكبر من صفر", ed.QtyError);
        Assert.Single(t.App.Db.Transactions); // الشراء الأولي فقط
    }

    [Fact]
    public async Task Customer_list_sorts_filters_ranks_and_counts()
    {
        var t = await TestApp.CreateAsync();
        var d = new DateOnly(2026, 12, 2);
        await t.App.CommitAsync(db => db with
        {
            Products = [new Product { Id = "p", Name = "ماء", UpdatedAt = 1 }],
            Customers =
            [
                new Customer { Id = "a", Name = "أحمد", OpeningBalance = 9000, OpeningDate = d.AddDays(-40), PaymentTermDays = 10, UpdatedAt = 1 },
                new Customer { Id = "b", Name = "باسم", OpeningBalance = 3000, OpeningDate = d.AddDays(-5), PaymentTermDays = 30, UpdatedAt = 1 },
                new Customer { Id = "c", Name = "جاسم", UpdatedAt = 1 },
                new Customer { Id = "x", Name = "محذوف", Deleted = true, UpdatedAt = 1 },
            ],
            Payments = [new Payment { Id = "y", CustomerId = "b", Amount = 500, Kind = PaymentKind.Payment, Date = new DateOnly(2026, 12, 1), UpdatedAt = 1 }],
            Transactions = [new Transaction { Id = "s", Type = TransactionType.Sell, ProductId = "p", Qty = 1, Price = 100, CustomerId = "c", Date = d, UpdatedAt = 1 }],
        });
        var page = t.Page<CustomersViewModel>(PageId.Customers);
        Assert.Equal(["أحمد", "باسم", "جاسم"], page.Items.Select(i => i.Name));
        Assert.Equal([1, 2, 0], page.Items.Select(i => i.Rank)); // الترتيب بين المدينين بالرصيد
        Assert.Equal("11,500", page.ReceivableText);
        Assert.Equal("2", page.DebtorsText);
        Assert.Equal("1", page.OverdueText); // أحمد فقط (40 − 10 = 30 يوماً)
        Assert.Equal("500", page.CollectedText);
        Assert.Equal("متأخر 30 يوماً", page.Items[0].OverdueText);
        Assert.Equal("overdue", page.Items[0].DueKind);
        Assert.Equal("due", page.Items[1].DueKind);
        Assert.Equal("clear", page.Items[2].DueKind);
        Assert.Equal("لم يسدّد بعد", page.Items[0].LastPaymentText);
        Assert.StartsWith("آخر تسديد:", page.Items[1].LastPaymentText);

        page.IsOverdue = true;
        Assert.Equal(["أحمد"], page.Items.Select(i => i.Name));
        page.IsClear = true;
        Assert.Equal(["جاسم"], page.Items.Select(i => i.Name));
        page.IsAll = true;
        page.Sort = page.SortOptions.Single(o => o.Sort == CustomerSort.Name);
        Assert.Equal(["أحمد", "باسم", "جاسم"], page.Items.Select(i => i.Name));
        page.Sort = page.SortOptions.Single(o => o.Sort == CustomerSort.Sales);
        Assert.Equal("جاسم", page.Items[0].Name);
        page.Sort = page.SortOptions.Single(o => o.Sort == CustomerSort.LastPayment);
        Assert.Equal("أحمد", page.Items[0].Name); // مدين لم يسدّد قط
        page.Search = "باسم";
        Assert.Equal(["باسم"], page.Items.Select(i => i.Name));
        page.Search = "zzz";
        Assert.False(page.HasResults);
        Assert.True(page.HasAny);
    }

    [Fact]
    public async Task Customer_detail_statement_edit_and_delete_rules()
    {
        var t = await TestApp.CreateAsync();
        await Seed.ProductAndCustomerAsync(t, opening: 5000);
        await t.App.CommitAsync(db => db with
        {
            Transactions = [.. db.Transactions, new Transaction { Id = "s1", Type = TransactionType.Sell, ProductId = "p1", Qty = 10, Price = 1000, CustomerId = "c1", PaidAmount = 4000, Date = new DateOnly(2026, 11, 20), ReceiptNo = "A-0001", UpdatedAt = t.App.Now }],
            Payments = [new Payment { Id = "y1", CustomerId = "c1", Amount = 2000, Date = new DateOnly(2026, 11, 25), Method = PaymentMethod.Cash, ReceiptNo = "A-0002", UpdatedAt = t.App.Now }],
        });
        var page = t.Page<CustomersViewModel>(PageId.Customers);
        page.OpenById("c1");
        var d = page.Detail!;
        Assert.Equal("9,000", d.BalanceText);
        Assert.Equal(["تسديد", "بيع", "دين سابق"], d.Statement.Select(s => s.Title)); // الأحدث أولاً
        Assert.Equal("ماء 0.5 × 10", d.Statement[1].Detail);
        Assert.Equal("الإجمالي 10,000 · مدفوع 4,000", d.Statement[1].SaleSummary);
        Assert.Equal("9,000", d.Statement[0].BalanceText);
        Assert.True(d.Statement[0].HasReceipt && !d.Statement[2].HasReceipt);

        // الوصل: يفتح معاينة بنص منسَّق
        await d.ReceiptCommand.ExecuteAsync(d.Statement[1]);
        var rv = (ReceiptViewModel)t.Dialogs.LastEditor!;
        Assert.Contains("وصل بيع رقم A-0001", rv.Text);
        Assert.Contains("المتبقي: 6,000 د.ع", rv.Text);
        Assert.Contains("رصيدكم الحالي: 9,000 د.ع", rv.Text);

        // لا يُحذف زبون له حركات
        await d.DeleteCommand.ExecuteAsync(null);
        Assert.NotNull(page.Detail);
        Assert.True(t.Notes.LastIsError);

        // حذف قيد تسديد يعيد الدين
        await d.DeleteEntryCommand.ExecuteAsync(d.Statement[0]);
        Assert.Equal(11000, t.App.AccountOf("c1").Balance);

        // زبون بلا حركات يُحذف ويُغلق التفاصيل
        await t.App.CommitAsync(db => db with { Customers = [.. db.Customers, new Customer { Id = "c2", Name = "فارغ", UpdatedAt = t.App.Now }] });
        page.OpenById("c2");
        await page.Detail!.DeleteCommand.ExecuteAsync(null);
        Assert.Null(page.Detail);
        Assert.Null(t.App.FindCustomer("c2"));
    }
}

public class MessagingTests
{
    [Fact]
    public async Task Reminder_uses_the_shop_template_and_opens_whatsapp_then_records_the_message()
    {
        var t = await TestApp.CreateAsync();
        var me = (t.App.Me!) with { Reminders = new ReminderSettings(true, false, 1, 7, 7, 9, "مرحبا {name}: {amount} {currency} ({days} يوماً) — {shop}") };
        t.App.SetMe(me);
        await Seed.ProductAndCustomerAsync(t, opening: 9000);
        var c = t.App.FindCustomer("c1")!;

        await t.Flows.ShowReminderAsync(c);
        var rv = (ReceiptViewModel)t.Dialogs.LastEditor!;
        Assert.Equal("مرحبا زبون أ: 9,000 د.ع (30 يوماً) — مخزن ئاڤا", rv.Text);
        Assert.True(rv.CanSend);

        t.Dialogs.Script = _ => true;
        await t.Flows.ShowReminderAsync(c);
        Assert.StartsWith("https://wa.me/9647701234567?text=", Assert.Single(t.Launcher.Urls));
        var msg = Assert.Single(t.App.Db.Messages);
        Assert.Equal("reminder", msg.Kind);
        Assert.Equal("sent", msg.Status);
        Assert.Equal("9647701234567", msg.PhoneWa);
        Assert.Equal(9000, msg.BalanceSnapshot);
        Assert.NotNull(msg.SentAt);
    }

    [Fact]
    public async Task Default_template_is_used_when_the_shop_has_none_and_missing_phone_is_explained()
    {
        var t = await TestApp.CreateAsync();
        await Seed.ProductAndCustomerAsync(t, opening: 1500, phone: "");
        await t.Flows.ShowReminderAsync(t.App.FindCustomer("c1")!);
        var rv = (ReceiptViewModel)t.Dialogs.LastEditor!;
        Assert.Contains("السلام عليكم زبون أ", rv.Text);
        Assert.Contains("1,500 د.ع", rv.Text);
        Assert.False(rv.CanSend);

        t.Dialogs.Script = _ => true;
        await t.Flows.ShowReminderAsync(t.App.FindCustomer("c1")!);
        Assert.NotNull(((ReceiptViewModel)t.Dialogs.LastEditor!).Error);
        Assert.Empty(t.Launcher.Urls);

        // فشل فتح الرابط لا يسجّل رسالة
        await t.App.CommitAsync(db => db with { Customers = [.. db.Customers.Select(c => c with { Phone = "0770 123 4567", UpdatedAt = t.App.Now })] });
        t.Launcher.CanOpen = false;
        await t.Flows.ShowReminderAsync(t.App.FindCustomer("c1")!);
        Assert.Empty(t.App.Db.Messages);
    }

    [Fact]
    public async Task Copy_command_and_statement_text()
    {
        var t = await TestApp.CreateAsync();
        await Seed.ProductAndCustomerAsync(t, opening: 4000);
        await t.Flows.ShowStatementAsync(t.App.FindCustomer("c1")!);
        var rv = (ReceiptViewModel)t.Dialogs.LastEditor!;
        Assert.Contains("كشف حساب: زبون أ", rv.Text);
        var card = rv.Card!;
        Assert.Equal("كشف حساب", card.Title);
        Assert.Equal("زبون أ", card.Customer);
        Assert.Equal(ReceiptCards.CustomerCode("c1"), card.Code);
        Assert.Contains(card.Entries, e => e.Title == "دين سابق" && e.Amount == "+4,000" && !e.Credit);
        Assert.Equal("4,000 د.ع", card.HighlightValue);
        Assert.Contains("الرصيد الحالي: 4,000 د.ع", rv.Text);
        await rv.CopyCommand.ExecuteAsync(null);
        Assert.Equal(rv.Text, t.Launcher.Copied[0]);
    }

    [Fact]
    public async Task Queue_send_marks_sent_and_skip_cancels_and_generation_calls_the_server()
    {
        var t = await TestApp.CreateAsync();
        await Seed.ProductAndCustomerAsync(t, opening: 9000);
        await t.App.CommitAsync(db => db with
        {
            Messages =
            [
                new OutboundMessage { Id = "m1", Kind = "reminder", Status = "queued", CustomerId = "c1", PhoneWa = "9647701234567", Body = "نص التذكير", BalanceSnapshot = 9000, UpdatedAt = t.App.Now },
                new OutboundMessage { Id = "m2", Kind = "reminder", Status = "queued", CustomerId = "c1", PhoneWa = "", Body = "بلا رقم", BalanceSnapshot = 100, UpdatedAt = t.App.Now },
            ],
        });
        var cust = t.Page<CustomersViewModel>(PageId.Customers);
        var rem = cust.Reminders;
        Assert.Equal(2, rem.Queue.Count);
        Assert.Equal("m1", rem.Queue[0].Message.Id); // الأكبر مبلغاً أولاً
        Assert.False(rem.Queue[1].CanSend);

        t.Dialogs.Script = _ => true;
        await rem.SendCommand.ExecuteAsync(rem.Queue[0]);
        Assert.Equal("sent", t.App.Db.Messages.Single(m => m.Id == "m1").Status);
        Assert.Contains("نص التذكير", t.Launcher.Urls[0].Length > 0 ? Uri.UnescapeDataString(t.Launcher.Urls[0]) : "");
        Assert.Single(rem.Queue);
        Assert.Single(rem.Recent);

        await rem.SkipCommand.ExecuteAsync(rem.Queue[0]);
        Assert.Equal("skipped", t.App.Db.Messages.Single(m => m.Id == "m2").Status);
        Assert.False(rem.HasQueue);

        await rem.GenerateCommand.ExecuteAsync(null);
        Assert.Equal("لا تذكيرات جديدة الآن", t.Notes.Last);
    }

    [Fact]
    public async Task Reminder_settings_are_saved_to_the_server_by_a_manager()
    {
        var t = await TestApp.CreateAsync();
        var rem = t.Page<CustomersViewModel>(PageId.Customers).Reminders;
        Assert.True(rem.CanManage);
        rem.Enabled = true;
        rem.MinDaysText = "3";
        rem.RepeatText = "5";
        rem.HourText = "10";
        rem.Template = "قالب {name}";
        await rem.SaveSettingsCommand.ExecuteAsync(null);
        Assert.Equal(new ReminderSettings(true, false, 1, 3, 5, 10, "قالب {name}"), t.Server.Reminders);
        Assert.Equal("تم حفظ إعدادات التذكير", t.Notes.Last);
    }
}

public class TruckFlowTests
{
    [Fact]
    public async Task New_truck_opens_its_details_and_items_enter_the_stock()
    {
        var t = await TestApp.CreateAsync();
        await t.App.CommitAsync(db => db with { Products = [new Product { Id = "p1", Name = "ماء", Unit = "كرتون", BuyPrice = 500, SellPrice = 1000, UpdatedAt = t.App.Now }, new Product { Id = "p2", Name = "كاسات", UpdatedAt = t.App.Now }] });
        var page = t.Page<TrucksViewModel>(PageId.Trucks);
        Assert.False(page.HasAny);

        t.Dialogs.Script = e =>
        {
            if (e is TruckIntakeViewModel) return false;
            var tr = (TruckEditorViewModel)e;
            tr.TruckNo = "T-7";
            tr.Plate = "123456";
            tr.DriverName = "سائق";
            tr.Supplier = "مصنع الماء";
            tr.TimeText = "8:30";
            tr.FreightText = "20000";
            tr.OtherText = "5000";
            return true;
        };
        await t.Shell.NewTruckCommand.ExecuteAsync(null);
        Assert.Equal(PageId.Trucks, t.Shell.Selected!.Id);
        var detail = Assert.IsType<TruckDetailViewModel>(page.Detail);
        Assert.Equal("تريلة ‎T-7‏", detail.Title);
        Assert.False(detail.HasItems);
        Assert.Equal("25,000", detail.GrandText);
        Assert.Equal("08:30", t.App.Db.Trucks[0].ArrivedTime);

        // دفعة متعددة المنتجات مرتبطة بالتريلة، دون إضافة منفصلة.
        t.Dialogs.Script = e =>
        {
            var it = Assert.IsType<TruckIntakeViewModel>(e);
            var first = it.Rows[0];
            first.Name = "ماء";
            first.Quantity = "100";
            first.BuyPrice = "500";
            first.SellPrice = "1000";
            it.AddRowCommand.Execute(null);
            var second = it.Rows[1];
            second.Name = "كاسات";
            second.Quantity = "50";
            second.BuyPrice = "200";
            second.SellPrice = "300";
            return true;
        };
        await detail.AddItemCommand.ExecuteAsync(null);

        Assert.Equal(2, detail.Items.Count);
        Assert.Equal("60,000", detail.ItemsTotalText);
        Assert.Equal("85,000", detail.GrandText);
        Assert.Equal("2 منتجات · 150 وحدة", detail.CountText);
        Assert.All(t.App.Db.Transactions, x => { Assert.Equal(TransactionType.Buy, x.Type); Assert.Equal(t.App.Db.Trucks[0].Id, x.TruckId); Assert.Equal("مصنع الماء", x.Party); });
        Assert.Equal(100, t.App.Report.Find("p1")!.Available); // دخلت المخزون تلقائياً
        Assert.Equal(50, t.App.Report.Find("p2")!.Available);
        Assert.Equal(t.App.Db.Trucks[0].ArrivedOn, t.App.Db.Transactions[0].Date);

        // لا تُحذف تريلة لها منتجات
        await detail.DeleteCommand.ExecuteAsync(null);
        Assert.NotNull(page.Detail);
        Assert.True(t.Notes.LastIsError);
        // بعد حذف المنتجات تُحذف
        foreach (var r in detail.Items.ToList())
        {
            await detail.DeleteItemCommand.ExecuteAsync(r);
        }

        await detail.DeleteCommand.ExecuteAsync(null);
        Assert.Null(page.Detail);
        Assert.Empty(page.Items);
        Assert.Equal(0, t.App.Report.Find("p1")!.Available);
    }

    [Fact]
    public async Task Truck_time_validation_and_list_search_and_finance_masking()
    {
        var t = await TestApp.CreateAsync();
        t.Dialogs.Script = e =>
        {
            ((TruckEditorViewModel)e).TimeText = "25:99";
            return true;
        };
        await t.Flows.NewTruckAsync();
        Assert.NotNull(((TruckEditorViewModel)t.Dialogs.LastEditor!).TimeError);
        Assert.Empty(t.App.Db.Trucks);

        await t.App.CommitAsync(db => db with
        {
            Products = [new Product { Id = "p1", Name = "ماء", UpdatedAt = 1 }],
            Trucks = [new Truck { Id = "tr1", TruckNo = "A1", Supplier = "مورد س", ArrivedOn = new DateOnly(2026, 12, 1), FreightCost = 1000, UpdatedAt = 1 }, new Truck { Id = "tr2", TruckNo = "B2", ArrivedOn = new DateOnly(2026, 12, 2), UpdatedAt = 1 }],
            Transactions = [new Transaction { Id = "b", Type = TransactionType.Buy, ProductId = "p1", Qty = 10, Price = 100, TruckId = "tr1", Date = new DateOnly(2026, 12, 1), UpdatedAt = 1 }],
        });
        var page = t.Page<TrucksViewModel>(PageId.Trucks);
        Assert.Equal(["B2", "A1"], page.Items.Select(i => i.Model.TruckNo)); // الأحدث أولاً
        Assert.Equal("2,000", page.Items[1].TotalText);
        page.Search = "مورد";
        Assert.Equal("A1", Assert.Single(page.Items).Model.TruckNo);

        // مشرف بلا finance.view: لا يرى الأسعار ولا التكاليف
        var sup = await TestApp.CreateAsync(me: InMemoryCloud.Supervisor("s@x", "products.view", "purchases.view", "trucks.view", "trucks.create"));
        await sup.App.ReplaceAsync(t.App.Db);
        var sp = sup.Page<TrucksViewModel>(PageId.Trucks);
        Assert.Equal("", sp.Items[1].TotalText);
        sp.OpenById("tr1");
        Assert.False(sp.Detail!.ShowFinance);
        Assert.Equal("", sp.Detail.Items[0].PriceText);
    }

    [Fact]
    public async Task Permission_gates_block_actions_with_a_message()
    {
        var t = await TestApp.CreateAsync(me: InMemoryCloud.Supervisor("v@x", "products.view", "sales.view"));
        await t.Flows.NewTruckAsync();
        Assert.True(t.Notes.LastIsError);
        Assert.Contains("صلاحية", t.Notes.Last);
        await t.Flows.NewCustomerAsync();
        Assert.True(t.Notes.LastIsError);
        Assert.Empty(t.App.Db.Trucks);
        Assert.Null(t.Dialogs.LastEditor);
    }
}

public class ShellAndAccountTests
{
    [Fact]
    public async Task Nav_follows_permissions_and_updates_when_they_change()
    {
        var t = await TestApp.CreateAsync();
        Assert.Equal(["الرئيسية", "المخزن", "الحركات", "الزبائن", "التريلات", "المستخدمون", "المتابعة", "التقارير", "المزيد"], t.Shell.Items.Select(i => i.Title));
        Assert.Equal("Ctrl+8", t.Shell.Items[7].Hint);

        var cashier = await TestApp.CreateAsync(me: InMemoryCloud.Supervisor("c@x", "products.view", "sales.view", "sales.create", "customers.view"));
        Assert.Equal(["الرئيسية", "المخزن", "الحركات", "الزبائن", "المزيد"], cashier.Shell.Items.Select(i => i.Title));
        cashier.Shell.GoTo(PageId.Trucks); // غير متاحة: لا تغيّر الصفحة
        Assert.Equal(PageId.Dashboard, cashier.Shell.Selected!.Id);

        // تغيّرت صلاحياته: تظهر التريلات ويبقى على صفحته
        cashier.Shell.GoTo(PageId.Customers);
        cashier.App.SetMe(InMemoryCloud.Supervisor("c@x", "products.view", "sales.view", "customers.view", "trucks.view"));
        Assert.Contains(cashier.Shell.Items, i => i.Id == PageId.Trucks);
        Assert.Equal(PageId.Customers, cashier.Shell.Selected!.Id);
        cashier.Shell.GoToIndexCommand.Execute("1");
        Assert.Equal(PageId.Dashboard, cashier.Shell.Selected!.Id);
    }

    [Fact]
    public async Task Dashboard_shows_debts_and_quick_actions_for_those_who_can_see_customers()
    {
        var t = await TestApp.CreateAsync();
        await Seed.ProductAndCustomerAsync(t, opening: 7000);
        var d = t.Page<DashboardViewModel>(PageId.Dashboard);
        Assert.True(d.HasDebts);
        Assert.Equal("7,000", d.ReceivableText);
        Assert.Equal("1 زبون مدين", d.DebtorsText);
        d.OpenCustomersCommand.Execute(null);
        Assert.Equal(PageId.Customers, t.Shell.Selected!.Id);
        await d.NewTruckCommand.ExecuteAsync(null);
        Assert.IsType<TruckEditorViewModel>(t.Dialogs.LastEditor);

        var viewer = await TestApp.CreateAsync(me: InMemoryCloud.Supervisor("v@x", "products.view"));
        Assert.False(viewer.Page<DashboardViewModel>(PageId.Dashboard).HasDebts);
    }

    [Fact]
    public async Task More_shows_the_account_and_has_no_logout()
    {
        var t = await TestApp.CreateAsync();
        await Seed.ProductAndCustomerAsync(t);
        var more = t.Page<MoreViewModel>(PageId.More);
        Assert.Equal("مدير", more.AccountSub.Split(' ')[0]);
        Assert.Equal("مخزن ئاڤا", more.ShopName);
        // لا تسجيل خروج في التطبيق: الدخول مرة واحدة ويبقى
        Assert.Null(typeof(MoreViewModel).GetProperty("LogoutCommand"));
    }

    [Fact]
    public async Task Wipe_clears_the_local_replica_and_sync_state_but_keeps_the_device_id()
    {
        var t = await TestApp.CreateAsync();
        await Seed.ProductAndCustomerAsync(t);
        var device = t.App.Db.DeviceId;
        await t.App.WipeAsync();
        Assert.Empty(t.App.Db.Products);
        Assert.Equal(0, t.App.Sync.PendingCount);
        Assert.Equal(device, t.App.Db.DeviceId);
        Assert.Null(t.App.Me);
    }

    [Fact]
    public async Task Min_client_version_blocks_old_apps()
    {
        var t = await TestApp.CreateAsync();
        Assert.False(t.Shell.UpdateRequired);
        t.App.SetMe(t.App.Me! with { MinClientVersion = "0.5.0" });
        Assert.True(t.Shell.UpdateRequired);
    }
}

public class SyncCoordinatorTests
{
    [Fact]
    public async Task Sync_now_pushes_and_reports_idle_then_offline_then_recovers()
    {
        var t = await TestApp.CreateAsync();
        await Seed.ProductAndCustomerAsync(t);
        Assert.Equal(3, t.App.Sync.PendingCount);
        var r = await t.Sync.SyncNowAsync();
        Assert.NotNull(r);
        Assert.Equal(SyncStatus.Idle, t.Sync.Status);
        Assert.Equal(0, t.Sync.Pending);
        Assert.Equal("متزامن مع السحابة", t.Sync.StatusText);
        Assert.Equal(3, t.Server.Snapshot().Products.Count + t.Server.Snapshot().Customers.Count + t.Server.Snapshot().Transactions.Count);
        Assert.NotEqual("لم تتم مزامنة بعد", t.Sync.LastSyncText);

        t.Server.Online = false;
        await t.App.CommitAsync(db => db with { Products = [.. db.Products, new Product { Id = "p9", Name = "جديد", UpdatedAt = t.App.Now }] });
        Assert.Null(await t.Sync.SyncNowAsync());
        Assert.Equal(SyncStatus.Offline, t.Sync.Status);
        Assert.Contains("غير متصل", t.Sync.StatusText);
        Assert.Equal(1, t.Sync.Pending);

        t.Server.Online = true;
        await t.Sync.SyncNowAsync();
        Assert.Equal(SyncStatus.Idle, t.Sync.Status);
        Assert.Equal(0, t.Sync.Pending);
    }

    [Fact]
    public async Task Disabled_account_raises_auth_lost()
    {
        var t = await TestApp.CreateAsync();
        var lost = new List<CloudException>();
        t.Sync.AuthLost += lost.Add;
        var failing = new FailingCloud(t.Cloud, new CloudException(CloudErrorKind.AccountDisabled, "account_disabled"));
        var engine = new SyncEngine(failing, t.App, t.App.Sync, new MemorySyncStateStore(), new SyncOptions("x", "windows", "0.4.0"));
        using var coordinator = new SyncCoordinator(engine, t.App, t.Notes);
        coordinator.AuthLost += lost.Add;
        Assert.Null(await coordinator.SyncNowAsync());
        Assert.Equal(SyncStatus.Error, coordinator.Status);
        Assert.Single(lost);
        Assert.Equal(CloudErrorKind.AccountDisabled, lost[0].Kind);
    }

    [Fact]
    public async Task Rejected_edits_are_reported_to_the_user()
    {
        var t = await TestApp.CreateAsync(me: InMemoryCloud.Supervisor("c@x", "products.view", "sales.view", "sales.create"));
        await t.App.CommitAsync(db => db with { Products = [new Product { Id = "p", Name = "ممنوع", UpdatedAt = t.App.Now }] });
        await t.Sync.SyncNowAsync();
        Assert.True(t.Notes.LastIsError);
        Assert.Contains("رفض الخادم", t.Notes.Last);
        Assert.Empty(t.App.Db.Products);
    }

    private sealed class FailingCloud(ICloud inner, CloudException error) : ICloud
    {
        public Task<MeInfo> MeAsync(CancellationToken ct = default) => throw error;
        public Task<DeviceInfo> RegisterDeviceAsync(string deviceId, string name, string platform, string appVersion, CancellationToken ct = default) => inner.RegisterDeviceAsync(deviceId, name, platform, appVersion, ct);
        public Task<PullPage> PullAsync(string? since, int limit, CancellationToken ct = default) => inner.PullAsync(since, limit, ct);
        public Task<PushResult> PushAsync(string deviceId, Database changes, CancellationToken ct = default) => inner.PushAsync(deviceId, changes, ct);
        public Task<StatsInfo> StatsAsync(CancellationToken ct = default) => inner.StatsAsync(ct);
        public Task<int> GenerateRemindersAsync(bool ignoreRepeat, CancellationToken ct = default) => inner.GenerateRemindersAsync(ignoreRepeat, ct);
        public Task<IReadOnlyList<CloudUser>> ListUsersAsync(CancellationToken ct = default) => inner.ListUsersAsync(ct);
        public Task<PermissionCatalog> CatalogAsync(CancellationToken ct = default) => inner.CatalogAsync(ct);
        public Task<CloudUser> CreateUserAsync(NewUser user, CancellationToken ct = default) => inner.CreateUserAsync(user, ct);
        public Task<CloudUser> UpdateUserAsync(string userId, UserPatch patch, CancellationToken ct = default) => inner.UpdateUserAsync(userId, patch, ct);
        public Task SetPasswordAsync(string userId, string password, CancellationToken ct = default) => inner.SetPasswordAsync(userId, password, ct);
        public Task UpdateShopAsync(ShopPatch patch, CancellationToken ct = default) => inner.UpdateShopAsync(patch, ct);
    }
}

public class LoginTests
{
    private sealed class FakeAuth(bool ok = true) : ICloudAuth
    {
        public bool HasSession { get; private set; }
        public string? CurrentEmail => HasSession ? "m@x" : null;
        public List<string> Logins { get; } = [];

        public Task<SessionInfo> LoginAsync(string login, string password, CancellationToken ct = default)
        {
            Logins.Add(login);
            if (!ok || password != "good-password")
            {
                throw new CloudException(CloudErrorKind.BadCredentials, "bad");
            }

            HasSession = true;
            return Task.FromResult(new SessionInfo("a", "r", 0, "u", login));
        }

        public Task LogoutAsync()
        {
            HasSession = false;
            return Task.CompletedTask;
        }
    }

    [Fact]
    public async Task Successful_login_raises_the_event_and_clears_the_password()
    {
        var server = new InMemoryCloud();
        var cloud = server.ClientFor(InMemoryCloud.Manager("m@x"));
        var auth = new FakeAuth();
        var vm = new LoginViewModel(auth, cloud);
        MeInfo? me = null;
        vm.LoggedIn += x => me = x;
        vm.Login = " m@x ";
        vm.Password = "good-password";
        await vm.SignInCommand.ExecuteAsync(null);
        Assert.NotNull(me);
        Assert.True(me.IsManager);
        Assert.Equal("m@x", auth.Logins[0]);
        Assert.Equal("", vm.Password);
        Assert.False(vm.HasError);
        Assert.False(vm.IsBusy);
    }

    [Fact]
    public async Task Bad_credentials_empty_fields_and_non_member_show_arabic_errors()
    {
        var server = new InMemoryCloud();
        var cloud = server.ClientFor(InMemoryCloud.Manager("m@x"));
        var auth = new FakeAuth();
        var vm = new LoginViewModel(auth, cloud);
        await vm.SignInCommand.ExecuteAsync(null);
        Assert.Equal("اكتب اسم المستخدم وكلمة المرور", vm.Error);
        vm.Login = "m@x";
        vm.Password = "wrong";
        await vm.SignInCommand.ExecuteAsync(null);
        Assert.Equal("اسم المستخدم أو كلمة المرور غير صحيحة", vm.Error);
        Assert.False(auth.HasSession);
        vm.Password = "x"; // تعديل الحقل يمسح الخطأ
        Assert.False(vm.HasError);
    }
}

public class UsersAndUpdateTests
{
    [Fact]
    public async Task Manager_creates_supervisors_with_presets_edits_permissions_and_toggles_them()
    {
        var t = await TestApp.CreateAsync();
        var page = t.Page<UsersViewModel>(PageId.Users);
        await page.LoadAsync();
        Assert.Single(page.Items);
        Assert.Equal("مدير", page.Items[0].RoleText);
        Assert.False(page.Items[0].CanToggle == page.Items[0].IsSelf); // المدير نفسه لا يعطّل نفسه

        // اسم دخول غير صالح، ثم كلمة مرور قصيرة، ثم ناجح بقالب كاشير
        t.Dialogs.Script = e =>
        {
            var u = (UserEditorViewModel)e;
            u.FullName = "علي";
            u.Login = "ع";
            return true;
        };
        await page.NewCommand.ExecuteAsync(null);
        Assert.NotNull(((UserEditorViewModel)t.Dialogs.LastEditor!).LoginError);
        t.Dialogs.Script = e =>
        {
            var u = (UserEditorViewModel)e;
            u.FullName = "علي";
            u.Login = "ali";
            u.Password = "short";
            return true;
        };
        await page.NewCommand.ExecuteAsync(null);
        Assert.NotNull(((UserEditorViewModel)t.Dialogs.LastEditor!).PasswordError);

        t.Dialogs.Script = e =>
        {
            var u = (UserEditorViewModel)e;
            u.FullName = "علي الكاشير";
            u.Login = "ali";
            u.Password = "Passw0rd!";
            u.SelectedPreset = u.Presets.Single(p => p.Key == "cashier");
            Assert.Contains("sales.create", u.SelectedPermissions);
            Assert.DoesNotContain(u.Groups.SelectMany(g => g.Items), x => x.Key == "users.manage"); // لا تُمنح لمشرف
            return true;
        };
        await page.NewCommand.ExecuteAsync(null);
        Assert.Equal(2, page.Items.Count);
        var ali = page.Items.Single(i => !i.IsManager);
        Assert.Equal("ali", ali.Login); // البريد الداخلي لا يظهر
        Assert.Equal("مشرف", ali.RoleText);
        Assert.Equal("علي الكاشير", ali.Name);
        Assert.True(t.Server.Logins.ContainsKey("ali@users.makhzan.invalid"));

        // تكرار الاسم
        await page.NewCommand.ExecuteAsync(null);
        Assert.Equal("اسم الدخول هذا مستعمل مسبقاً", ((UserEditorViewModel)t.Dialogs.LastEditor!).ServerError);

        // تعديل الصلاحيات
        t.Dialogs.Script = e =>
        {
            var u = (UserEditorViewModel)e;
            u.SelectNoneCommand.Execute(null);
            u.Groups.SelectMany(g => g.Items).Single(x => x.Key == "products.view").IsOn = true;
            return true;
        };
        await page.EditCommand.ExecuteAsync(ali);
        Assert.Equal(["products.view"], t.Server.Users["ali@users.makhzan.invalid"].EffectivePermissions);

        // تعطيل بعد تأكيد، ثم تفعيل
        await page.ToggleCommand.ExecuteAsync(page.Items.Single(i => !i.IsManager));
        Assert.False(t.Server.Logins["ali@users.makhzan.invalid"].Active);
        Assert.Contains("تعطيل", t.Dialogs.Confirms[^1]);
        Assert.False(page.Items.Single(i => !i.IsManager).Active);
        await page.ToggleCommand.ExecuteAsync(page.Items.Single(i => !i.IsManager));
        Assert.True(t.Server.Logins["ali@users.makhzan.invalid"].Active);

        // كلمة مرور جديدة
        t.Dialogs.Script = e => { ((PasswordEditorViewModel)e).Password = "N3w-Passw0rd"; return true; };
        await page.PasswordCommand.ExecuteAsync(page.Items.Single(i => !i.IsManager));
        Assert.Equal("N3w-Passw0rd", t.Server.Logins["ali@users.makhzan.invalid"].Password);
        t.Dialogs.Script = e => { ((PasswordEditorViewModel)e).Password = "x"; return true; };
        await page.PasswordCommand.ExecuteAsync(page.Items.Single(i => !i.IsManager));
        Assert.NotNull(((PasswordEditorViewModel)t.Dialogs.LastEditor!).Error);
    }

    [Fact]
    public async Task Update_button_checks_then_downloads_and_handles_errors()
    {
        var t = await TestApp.CreateAsync();
        var more = t.Page<MoreViewModel>(PageId.More);
        var u = more.Update;
        Assert.Equal(UpdateState.Idle, u.State);

        await u.CheckCommand.ExecuteAsync(null);
        Assert.Equal(UpdateState.UpToDate, u.State);
        Assert.Equal("أنت تستعمل أحدث إصدار", u.Message);

        t.Updates.Latest = new Core.Updates.ReleaseInfo("0.4.5", "v0.4.5", "ملاحظات الإصدار", "https://x/win.exe", "https://x/app.apk", null, "https://x");
        await u.CheckCommand.ExecuteAsync(null);
        Assert.True(u.IsAvailable);
        Assert.Equal("يتوفر إصدار جديد: 0.4.5", u.Message);
        Assert.Equal("ملاحظات الإصدار", u.Notes);

        await u.InstallCommand.ExecuteAsync(null);
        Assert.Equal("0.4.5", t.Updates.Installed!.Version);
        await Task.Delay(100); // Progress<T> يُبلّغ عبر مجرى آخر
        Assert.Equal(1.0, u.Progress);

        t.Updates.Fail = new HttpRequestException("offline");
        t.Updates.Installed = null;
        await u.CheckCommand.ExecuteAsync(null);
        Assert.Equal(UpdateState.Error, u.State);
        Assert.Contains("الاتصال", u.Message);
        t.Updates.Fail = new InvalidDataException("bad");
        u.State = UpdateState.Available;
        await u.InstallCommand.ExecuteAsync(null);
        Assert.Equal(UpdateState.Error, u.State);
        Assert.Contains("تالف", u.Message);
    }
}
