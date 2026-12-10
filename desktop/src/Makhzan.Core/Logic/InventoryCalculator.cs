using Makhzan.Core.Model;

namespace Makhzan.Core.Logic;

public enum StockStatus
{
    /// <summary>لا شراء ولا بيع بعد.</summary>
    None,
    Ok,
    /// <summary>المتوفر ≤ حد التنبيه.</summary>
    Low,
    /// <summary>نفد (المتوفر = 0).</summary>
    Out,
    /// <summary>بيع أكثر من المشترى (حالة خطأ بيانات).</summary>
    Negative,
}

/// <summary>سطر المخزن لمنتج واحد (يقابل صفاً في جدول الإكسل).</summary>
public sealed record InventoryRow(
    Product Product,
    decimal BoughtQty,
    decimal BoughtTotal,
    decimal SoldQty,
    decimal SoldTotal,
    decimal AvgBuy,
    decimal AvgSell,
    decimal Available,
    decimal? Pallets,
    decimal Balance,
    decimal Profit,
    decimal StockValue,
    StockStatus Status)
{
    public string Id => Product.Id;
}

public sealed record InventoryTotals(
    decimal BoughtTotal,
    decimal SoldTotal,
    decimal Balance,
    decimal Profit,
    decimal StockValue,
    int ProductCount,
    int LowCount,
    int OutCount);

public sealed record InventoryReport(IReadOnlyList<InventoryRow> Rows, InventoryTotals Totals)
{
    public InventoryRow? Find(string productId) => Rows.FirstOrDefault(r => r.Id == productId);
}

/// <summary>
/// حسابات المخزن. القيم "المشتقة" (المتوفر وغيره) لا تُخزَّن أبداً بل تُحسب من الحركات،
/// فلا يمكن أن تختلف بين جهازين.
/// <list type="bullet">
/// <item>المتوفر = Σشراء − Σبيع</item>
/// <item>الرصيد = Σمبيعات − Σشراء (يقابل عمود «الربح» في ملف الإكسل)</item>
/// <item>الربح الفعلي = Σمبيعات − (المباع × متوسط الشراء المرجّح)</item>
/// <item>قيمة المخزون = المتوفر × متوسط الشراء</item>
/// </list>
/// </summary>
public static class InventoryCalculator
{
    public static InventoryReport Compute(Database db)
    {
        var acc = new Dictionary<string, Acc>(StringComparer.Ordinal);
        var order = new List<Product>();
        foreach (var p in db.Products.Where(p => !p.Deleted))
        {
            if (acc.TryAdd(p.Id, new Acc()))
            {
                order.Add(p);
            }
        }

        foreach (var t in db.Transactions.Where(t => !t.Deleted))
        {
            if (!acc.TryGetValue(t.ProductId, out var a))
            {
                continue;
            }

            if (t.Type == TransactionType.Buy)
            {
                a.BoughtQty += t.Qty;
                a.BoughtTotal += t.Total;
            }
            else
            {
                a.SoldQty += t.Qty;
                a.SoldTotal += t.Total;
            }
        }

        var rows = new List<InventoryRow>(order.Count);
        foreach (var p in order)
        {
            var a = acc[p.Id];
            var avgBuy = a.BoughtQty > 0 ? a.BoughtTotal / a.BoughtQty : p.BuyPrice;
            var avgSell = a.SoldQty > 0 ? a.SoldTotal / a.SoldQty : p.SellPrice;
            var available = Numbers.R2(a.BoughtQty - a.SoldQty);
            decimal? pallets = p.PerPallet > 0 ? available / p.PerPallet : null;

            StockStatus status;
            if (a.BoughtQty == 0 && a.SoldQty == 0)
            {
                status = StockStatus.None;
            }
            else if (available < 0)
            {
                status = StockStatus.Negative;
            }
            else if (available == 0)
            {
                status = StockStatus.Out;
            }
            else if (p.MinStock > 0 && available <= p.MinStock)
            {
                status = StockStatus.Low;
            }
            else
            {
                status = StockStatus.Ok;
            }

            rows.Add(new InventoryRow(
                p, a.BoughtQty, a.BoughtTotal, a.SoldQty, a.SoldTotal, avgBuy, avgSell, available, pallets,
                Balance: a.SoldTotal - a.BoughtTotal,
                Profit: a.SoldTotal - (a.SoldQty * avgBuy),
                StockValue: Math.Max(0, available) * avgBuy,
                status));
        }

        var totals = new InventoryTotals(
            Numbers.R2(rows.Sum(r => r.BoughtTotal)),
            Numbers.R2(rows.Sum(r => r.SoldTotal)),
            Numbers.R2(rows.Sum(r => r.Balance)),
            Numbers.R2(rows.Sum(r => r.Profit)),
            Numbers.R2(rows.Sum(r => r.StockValue)),
            rows.Count,
            rows.Count(r => r.Status == StockStatus.Low),
            rows.Count(r => r.Status == StockStatus.Out));

        return new InventoryReport(rows, totals);
    }

    private sealed class Acc
    {
        public decimal BoughtQty;
        public decimal BoughtTotal;
        public decimal SoldQty;
        public decimal SoldTotal;
    }
}
