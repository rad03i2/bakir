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
