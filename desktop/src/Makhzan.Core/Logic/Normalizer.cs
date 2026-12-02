using Makhzan.Core.Model;

namespace Makhzan.Core.Logic;

/// <summary>
/// ينظّف البيانات الداخلة (من ملف أو نسخة احتياطية): يحذف السجلات بلا معرّف،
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
            Currency = Or(raw.Settings?.Currency, "IQD"),
            UpdatedAt = raw.Settings?.UpdatedAt ?? 0,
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
            })
            .ToList();

        return new Database
        {
            Version = Database.CurrentVersion,
            DeviceId = !string.IsNullOrWhiteSpace(raw.DeviceId) ? raw.DeviceId : (deviceId ?? Guid.NewGuid().ToString()),
            Settings = settings,
            Products = products,
            Transactions = transactions,
        };
    }

    private static string Or(string? value, string fallback) =>
        string.IsNullOrWhiteSpace(value) ? fallback : value;
}
