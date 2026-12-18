using Makhzan.Core.Cloud;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;

namespace Makhzan.Presentation;

/// <summary>الوارد من التريلة: إنشاء المنتج عند أول ورود، وإعادة استخدام معرّفه في المرات التالية.</summary>
public sealed record IntakeLine(string Name, string Quantity, string BuyPrice, string SellPrice, string PerPallet);
public sealed record IntakeResult(Database? Database, string? Error);

public static class TruckIntake
{
    public static IntakeResult Apply(Database db, Access access, string truckId, IReadOnlyList<IntakeLine> lines, Func<long> now, Func<string> id)
    {
        var truck = db.Trucks.FirstOrDefault(t => t.Id == truckId && !t.Deleted);
        if (truck is null || !access.CanCreateTrucks) return new(null, "لا يمكن إضافة وارد لهذه التريلة");
        if (lines.Count == 0) return new(null, "أضف منتجاً واحداً على الأقل");
        var products = db.Products.ToList();
        var txs = db.Transactions.ToList();
        var used = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        for (var i = 0; i < lines.Count; i++)
        {
            var line = lines[i];
            var name = line.Name.Trim();
            var qty = Numbers.Parse(line.Quantity);
            var buy = Numbers.Parse(line.BuyPrice);
            var sell = Numbers.Parse(line.SellPrice);
            var pallet = Numbers.Parse(line.PerPallet);
            var prefix = $"المنتج {i + 1}: ";
            if (string.IsNullOrWhiteSpace(name)) return new(null, prefix + "اكتب اسم المنتج");
            if (!used.Add(name)) return new(null, prefix + "المنتج مكرر في هذه الدفعة");
            if (qty <= 0 || qty > 1_000_000_000m) return new(null, prefix + "اكتب كمية صحيحة أكبر من صفر");
            if (access.CanSeeFinance && (buy <= 0 || buy > 1_000_000_000m)) return new(null, prefix + "اكتب سعر الشراء الصحيح");
            if (sell <= 0 || sell > 1_000_000_000m) return new(null, prefix + "اكتب سعر البيع الصحيح");
            if (pallet < 0 || pallet > 1_000_000_000m) return new(null, prefix + "عدد القطع في الباليتة غير صحيح");
            var p = products.FirstOrDefault(x => !x.Deleted && string.Equals(x.Name.Trim(), name, StringComparison.OrdinalIgnoreCase));
            if (p is null)
            {
                if (!access.CanCreateProducts) return new(null, prefix + "تحتاج صلاحية إنشاء المنتجات الجديدة");
                var suggestion = ProductCatalog.Suggestions.FirstOrDefault(s => string.Equals(s.Name, name, StringComparison.OrdinalIgnoreCase));
                p = new Product { Id = id(), Name = name, Unit = suggestion?.Unit ?? "قطعة", PerPallet = pallet > 0 ? pallet : suggestion?.PerPallet ?? 0,
                    BuyPrice = access.CanSeeFinance ? buy : 0, SellPrice = sell, UpdatedAt = now() };
                products.Add(p);
            }
            else
            {
                var changed = p with { BuyPrice = access.CanSeeFinance && access.CanEditProducts ? buy : p.BuyPrice, SellPrice = sell, PerPallet = pallet > 0 ? pallet : p.PerPallet };
                if (changed != p)
                {
                    if (!access.CanEditProducts) return new(null, prefix + "تغيير السعر الافتراضي أو الباليتة يحتاج صلاحية تعديل المنتجات");
                    p = changed with { UpdatedAt = now() };
                    products[products.FindIndex(x => x.Id == p.Id)] = p;
                }
            }
            txs.Add(new Transaction { Id = id(), Type = TransactionType.Buy, ProductId = p.Id, TruckId = truck.Id,
                Qty = qty, Price = access.CanSeeFinance ? buy : 0, Date = truck.PurchaseDate, Party = truck.Supplier, UpdatedAt = now() });
        }
        return new(db with { Products = products, Transactions = txs }, null);
    }
}
