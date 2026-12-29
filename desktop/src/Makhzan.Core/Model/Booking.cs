using System.Globalization;
using System.Text.Json.Serialization;
using Makhzan.Core.Logic;

namespace Makhzan.Core.Model;

public sealed record BookingLine(string ProductId, string Name, decimal Qty, decimal Price)
{
    [JsonIgnore] public decimal Total => Numbers.R2(Qty * Price);
}

public sealed record Booking
{
    public string Id { get; init; } = "";
    public string? CustomerId { get; init; }
    public string Name { get; init; } = "";
    public string Phone { get; init; } = "";
    public string Location { get; init; } = "";
    public string Date { get; init; } = "";
    public string Time { get; init; } = "";
    public string Payment { get; init; } = "cash";
    public string Status { get; init; } = "confirmed";
    public IReadOnlyList<BookingLine> Lines { get; init; } = [];
    public IReadOnlyList<int> Reminders { get; init; } = [60, 0];
    public string Actor { get; init; } = "";
    public long UpdatedAt { get; init; }
    public bool Pending { get; init; }
    public string StockError { get; init; } = "";
    public long RejectedAt { get; init; }
    [JsonIgnore] public decimal Total => Lines.Sum(l => l.Total);
    [JsonIgnore] public DateTimeOffset? Arrival => DateTime.TryParseExact(Date + " " + Time, "yyyy-MM-dd HH:mm", CultureInfo.InvariantCulture, DateTimeStyles.None, out var dt)
        ? new DateTimeOffset(DateTime.SpecifyKind(dt, DateTimeKind.Unspecified), TimeSpan.FromHours(3)) : null;
    [JsonIgnore] public string StatusText => Status switch { "conflict" => "غير مؤكد · راجع الكمية", "delivered" => "تم التسليم", "cancelled" => "ملغى", _ => "مؤكد" };
}

public static class BookingRules
{
    public static Dictionary<string, decimal> Available(InventoryReport report, IEnumerable<Booking> bookings, string? editing)
    {
        var free = report.Rows.ToDictionary(x => x.Id, x => Math.Max(x.Available, 0), StringComparer.Ordinal);
        foreach (var b in bookings.Where(x => x.Status == "confirmed" && x.Id != editing))
            foreach (var line in b.Lines)
                if (free.TryGetValue(line.ProductId, out var n)) free[line.ProductId] = Math.Max(0, n - line.Qty);
        return free;
    }
    public static string? Shortage(Dictionary<string, decimal> free, IEnumerable<BookingLine> lines)
    {
        foreach (var group in lines.GroupBy(l => l.ProductId, StringComparer.Ordinal))
        {
            var qty = group.Sum(l => Math.Max(0, l.Qty));
            var limit = free.GetValueOrDefault(group.Key);
            if (qty > limit) return $"كمية {group.First().Name} المطلوبة {qty:0.############################} تتجاوز المتاح للحجز {limit:0.##}";
        }
        return null;
    }
    public static string? Validate(Booking b)
    {
        if (string.IsNullOrWhiteSpace(b.Name) || b.Name.Length > 200) return "اسم الزبون مطلوب";
        if (Phone.Normalize(b.Phone).Length == 0) return "أدخل رقم هاتف صحيحًا";
        if (string.IsNullOrWhiteSpace(b.Location) || b.Location.Length > 500) return "الموقع مطلوب";
        if (b.Arrival is null) return "حدد التاريخ وساعة الوصول";
        if (b.Payment is not ("cash" or "debt") || string.IsNullOrWhiteSpace(b.CustomerId)) return "حدد الزبون وطريقة الدفع";
        if (b.Lines.Count is < 1 or > 40 || b.Lines.Any(l => string.IsNullOrWhiteSpace(l.ProductId) || string.IsNullOrWhiteSpace(l.Name) || l.Qty is <= 0 or > 1_000_000_000 || l.Price is <= 0 or > 1_000_000_000)) return "حدد المنتج والعدد والسعر لكل بند";
        if (b.Status is not ("confirmed" or "delivered" or "cancelled")) return "حالة الحجز غير صالحة";
        if (b.Reminders.Count is < 1 or > 6 || b.Reminders.Distinct().Count() != b.Reminders.Count || b.Reminders.Any(x => x is < 0 or > 10080)) return "حدد توقيت التذكير";
        return null;
    }
    public static IReadOnlyList<Booking> Merge(IReadOnlyList<Booking> local, IReadOnlyList<Booking> remote)
    {
        var result = local.ToDictionary(b => b.Id, StringComparer.Ordinal);
        foreach (var b in remote)
            if (b.RejectedAt > 0
                ? result.TryGetValue(b.Id, out var sent) && sent.Pending && sent.UpdatedAt == b.RejectedAt
                : !result.TryGetValue(b.Id, out var old) || b.UpdatedAt > old.UpdatedAt || (b.UpdatedAt == old.UpdatedAt && old.Pending))
                result[b.Id] = b with { Pending = false };
        return [.. result.Values.OrderBy(b => b.Date, StringComparer.Ordinal).ThenBy(b => b.Time, StringComparer.Ordinal)];
    }
    public static bool Changed(IReadOnlyList<Booking> a, IReadOnlyList<Booking> b) =>
        a.Count != b.Count || a.Any(x => !b.Any(y => x.Id == y.Id && x.UpdatedAt == y.UpdatedAt && x.Pending == y.Pending));
}
