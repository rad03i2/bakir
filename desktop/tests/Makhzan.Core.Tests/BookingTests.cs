using Makhzan.Core.Logic;
using Makhzan.Core.Model;
using System.Globalization;

namespace Makhzan.Core.Tests;

public class BookingTests
{
    private static Booking Valid() => new()
    {
        Id = "b", CustomerId = "c", Name = "حفل زفاف", Phone = "07701234567", Location = "قاعة",
        Date = "2026-12-21", Time = "18:30", Payment = "debt", Lines = [new("p", "كولا", 20, 1000), new("q", "كاسات", 10, 500)], UpdatedAt = 10, Pending = true,
    };
    [Fact]
    public void Required_fields_and_baghdad_arrival()
    {
        var b = Valid();
        Assert.Null(BookingRules.Validate(b));
        Assert.Equal(25000m, b.Total);
        Assert.Equal(DateTimeOffset.Parse("2026-12-21T18:30:00+03:00", CultureInfo.InvariantCulture), b.Arrival);
        Assert.NotNull(BookingRules.Validate(b with { Phone = "" }));
        Assert.NotNull(BookingRules.Validate(b with { Location = "" }));
        Assert.NotNull(BookingRules.Validate(b with { Time = "" }));
        Assert.NotNull(BookingRules.Validate(b with { Lines = [] }));
        Assert.NotNull(BookingRules.Validate(b with { Lines = [new("p", "كولا", 0, 10)] }));
        Assert.NotNull(BookingRules.Validate(b with { Reminders = [] }));
    }
    [Fact]
    public void Shared_limit_controls_stock_status_without_changing_the_quantity()
    {
        var db = new Database { Products = [new Product { Id = "p", MinStock = 99 }], Transactions = [new Transaction { ProductId = "p", Type = TransactionType.Buy, Qty = 10 }] };
        var report = InventoryCalculator.Compute(db);
        Assert.Equal(1, report.Totals.LowCount);
        var lower = InventoryCalculator.Compute(db with { Settings = db.Settings with { StockAlertLimit = 5 } });
        Assert.Equal(0, lower.Totals.LowCount);
        Assert.Equal(report.Rows[0].Available, lower.Rows[0].Available);
    }

    [Fact]
    public void Stock_excludes_other_confirmed_bookings_and_groups_duplicate_lines()
    {
        var db = new Database { Products = [new Product { Id = "p" }], Transactions = [new Transaction { ProductId = "p", Type = TransactionType.Buy, Qty = 13 }] };
        var report = InventoryCalculator.Compute(db);
        var b = Valid() with { Lines = [new("p","كولا",5,1)] };
        var free = BookingRules.Available(report, [b, b with { Id = "d", Status = "delivered" }, b with { Id = "c", Status = "cancelled" }], null);
        Assert.Equal(8m, free["p"]);
        Assert.Null(BookingRules.Shortage(free, [new("p","كولا",5,1), new("p","كولا",3,1)]));
        Assert.NotNull(BookingRules.Shortage(free, [new("p","كولا",5,1), new("p","كولا",4,1)]));
        var edit = BookingRules.Available(report, [b], b.Id);
        Assert.Equal(13m, edit["p"]);
        Assert.NotNull(BookingRules.Shortage(edit, [new("p","كولا",15,1)]));
        var rejected = b with { Status = "conflict", RejectedAt = 10, Pending = false };
        Assert.Equal(rejected, Assert.Single(BookingRules.Merge([b], [rejected])));
        Assert.True(Assert.Single(BookingRules.Merge([b with { UpdatedAt = 11 }], [rejected])).Pending);
        Assert.Equal("07512345678", Phone.Local("٠٧٥١-٢٣٤ ٥٦٧٨"));
        Assert.Equal("07512345678", Phone.Local("\u202e+964 (751) 234-5678"));
        Assert.Equal("07512345678", Phone.Local("0096407512345678"));
        Assert.Equal("07512345678", Phone.Local("۷۵۱۲۳۴۵۶۷۸"));
        Assert.Equal("07701234567", Phone.Local("07701234567"));
    }

    [Fact]
    public void Booking_does_not_create_sales_or_change_balance()
    {
        var db = new Database();
        var next = db with { Bookings = [Valid()] };
        Assert.Equal(db.Transactions, next.Transactions);
        Assert.Equal(db.Payments, next.Payments);
        Assert.Equal(InventoryCalculator.Compute(db).Totals, InventoryCalculator.Compute(next).Totals);
    }
    [Fact]
    public void Local_pending_changes_survive_older_server_and_acknowledge_matching_revision()
    {
        var b = Valid();
        Assert.True(BookingRules.Merge([b], [b with { UpdatedAt = 5, Pending = false }])[0].Pending);
        Assert.False(BookingRules.Merge([b], [b])[0].Pending);
        Assert.Equal("cancelled", BookingRules.Merge([b], [b with { Status = "cancelled", UpdatedAt = 11 }])[0].Status);
    }
}
