using Makhzan.Core.Model;
using Makhzan.Presentation;
using Makhzan.Presentation.Services;

namespace Makhzan.Presentation.Tests;

public sealed class FollowUpTests
{
    [Fact]
    public void Customer_avatars_recognize_local_spellings_and_market_sizes()
    {
        Assert.Equal("customer-cafe", CustomerIcons.Key("", "كافتريا النور"));
        Assert.Equal("customer-supermarket", CustomerIcons.Key("محل", "سوبرماركت بغداد"));
        Assert.Equal("customer-wholesale", CustomerIcons.Key("جملة", "مخزن النور"));
        Assert.Equal("customer-basket", CustomerIcons.Key("أسواق", "النور"));
        Assert.Equal("customer-gym", CustomerIcons.Key("مركز تدريب", "الحياة"));
    }

    [Fact]
    public async Task Fifo_only_overdue_amount_and_confirmed_send_archive_then_new_movement_returns()
    {
        var t = await TestApp.CreateAsync();
        await Seed.ProductAndCustomerAsync(t, opening: 9000);
        var c = t.App.FindCustomer("c1")!;
        var today = t.App.Clock.Today;
        await t.App.CommitAsync(db => db with {
            Customers = [c with { OpeningDate = today.AddDays(-65), PaymentTermDays = 30, UpdatedAt = t.App.Now }],
            Payments = [
                new Payment { Id = "charge1", CustomerId = c.Id, Kind = PaymentKind.Charge, Amount = 4000, Date = today.AddDays(-5), UpdatedAt = t.App.Now },
                new Payment { Id = "paid1", CustomerId = c.Id, Kind = PaymentKind.Payment, Amount = 2000, Date = today, UpdatedAt = t.App.Now }
            ]
        });
        var row = Assert.Single(FollowUp.Rows(t.App));
        Assert.Equal(11000, row.Balance);
        Assert.Equal(7000, row.Overdue);
        Assert.Equal(3, row.Bucket);
        t.Dialogs.ConfirmAnswer = false;
        await t.Flows.SendFollowUpAsync(row.Customer, false, false);
        Assert.Empty(t.App.Db.Messages);
        Assert.Null(Assert.Single(FollowUp.Rows(t.App)).Sent);
        t.Dialogs.ConfirmAnswer = true;
        await t.Flows.SendFollowUpAsync(row.Customer, false, true);
        Assert.Equal("sms", Assert.Single(t.App.Db.Messages).Channel);
        Assert.NotNull(Assert.Single(FollowUp.Rows(t.App)).Sent);
        await t.App.CommitAsync(db => db with { Payments = [..db.Payments, new Payment { Id="paid2", CustomerId=c.Id, Kind=PaymentKind.Payment, Amount=1, Date=today, UpdatedAt=t.App.Now }] });
        Assert.Null(Assert.Single(FollowUp.Rows(t.App)).Sent);
        t.Shell.GoTo(PageId.FollowUp);
        Assert.Equal(PageId.FollowUp, t.Shell.CurrentId);
    }
}
