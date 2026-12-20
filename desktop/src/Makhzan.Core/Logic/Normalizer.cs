using Makhzan.Core.Model;

namespace Makhzan.Core.Logic;

/// <summary>
/// ينظّف البيانات الداخلة (من ملف أو من السحابة): يحذف السجلات بلا معرّف،
/// يقصّ الأسماء، ويمنع القيم السالبة. لا يرمي استثناءً لبيانات ناقصة.
/// </summary>
public static class Normalizer
{
    public static Database Normalize(Database? raw, string? deviceId = null)
    {
        if (raw is null)
        {
            return Database.Empty(deviceId);
        }

        var settings = new Settings
        {
            ShopName = Or(raw.Settings?.ShopName, "المخزن"),
            UpdatedAt = raw.Settings?.UpdatedAt ?? 0,
            SellFromTrailers = raw.Settings?.SellFromTrailers ?? false,
        };

        var products = (raw.Products ?? [])
            .Where(p => p is not null && !string.IsNullOrWhiteSpace(p.Id))
            .Select(p => p with
            {
                Name = Or(p.Name?.Trim(), "بدون اسم"),
                Unit = Or(p.Unit, "قطعة"),
                PerPallet = Math.Max(0, p.PerPallet),
                BuyPrice = Math.Max(0, p.BuyPrice),
                SellPrice = Math.Max(0, p.SellPrice),
                MinStock = Math.Max(0, p.MinStock),
                Color = Or(p.Color, "#0f766e"),
            })
            .ToList();

        var transactions = (raw.Transactions ?? [])
            .Where(t => t is not null && !string.IsNullOrWhiteSpace(t.Id) && !string.IsNullOrWhiteSpace(t.ProductId))
            .Select(t => t with
            {
                Qty = Math.Max(0, t.Qty),
                Price = Math.Max(0, t.Price),
                Party = t.Party ?? "",
                Note = t.Note ?? "",
                ReceiptNo = t.ReceiptNo ?? "",
                CustomerId = Blank(t.CustomerId),
                TruckId = Blank(t.TruckId),
                PaidAmount = t.PaidAmount is { } p ? Math.Max(0, p) : null,
            })
            .ToList();

        var customers = (raw.Customers ?? [])
            .Where(c => c is not null && !string.IsNullOrWhiteSpace(c.Id))
            .Select(c => c with
            {
                Name = Or(c.Name?.Trim(), "بدون اسم"),
                Phone = c.Phone ?? "",
                Phone2 = c.Phone2 ?? "",
                Address = c.Address ?? "",
                Area = c.Area ?? "",
                Category = c.Category ?? "",
                Notes = c.Notes ?? "",
                OpeningBalance = Math.Max(0, c.OpeningBalance),
                CreditLimit = Math.Max(0, c.CreditLimit),
                PaymentTermDays = Math.Clamp(c.PaymentTermDays, 0, 3650),
            })
            .ToList();

        var payments = (raw.Payments ?? [])
            .Where(p => p is not null && !string.IsNullOrWhiteSpace(p.Id) && !string.IsNullOrWhiteSpace(p.CustomerId))
            .Select(p => p with { Amount = Math.Max(0, p.Amount), Note = p.Note ?? "", ReceiptNo = p.ReceiptNo ?? "" })
            .ToList();

        var trucks = (raw.Trucks ?? [])
            .Where(t => t is not null && !string.IsNullOrWhiteSpace(t.Id))
            .Select(t => t with
            {
                TruckNo = t.TruckNo ?? "",
                Plate = t.Plate ?? "",
                DriverName = t.DriverName ?? "",
                DriverPhone = t.DriverPhone ?? "",
                Supplier = t.Supplier ?? "",
                Note = t.Note ?? "",
                FreightCost = Math.Max(0, t.FreightCost),
                OtherCosts = Math.Max(0, t.OtherCosts),
            })
            .ToList();

        var messages = (raw.Messages ?? [])
            .Where(m => m is not null && !string.IsNullOrWhiteSpace(m.Id))
            .Select(m => m with { PhoneWa = m.PhoneWa ?? "", Body = m.Body ?? "" })
            .ToList();

        return new Database
        {
            Version = Database.CurrentVersion,
            DeviceId = !string.IsNullOrWhiteSpace(raw.DeviceId) ? raw.DeviceId : (deviceId ?? Guid.NewGuid().ToString()),
            Settings = settings,
            Products = products,
            Transactions = transactions,
            Customers = customers,
            Payments = payments,
            Trucks = trucks,
            Messages = messages,
            Bookings = raw.Bookings ?? [],
        };
    }

    private static string Or(string? value, string fallback) =>
        string.IsNullOrWhiteSpace(value) ? fallback : value;

    private static string? Blank(string? value) => string.IsNullOrWhiteSpace(value) ? null : value;
}
