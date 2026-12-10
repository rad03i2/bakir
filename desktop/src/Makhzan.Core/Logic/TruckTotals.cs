using Makhzan.Core.Model;

namespace Makhzan.Core.Logic;

public sealed record TruckSummary(int ItemCount, decimal TotalQty, decimal ItemsTotal, decimal ExtraCosts, decimal GrandTotal);

/// <summary>إجماليات التريلة: منتجاتها حركات شراء (<see cref="Transaction.TruckId"/>) وتكاليفها الإضافية (نقل وغيره).</summary>
public static class TruckTotals
{
    public static IEnumerable<Transaction> Items(Database db, string truckId) =>
        db.Transactions.Where(t => !t.Deleted && t.Type == TransactionType.Buy && t.TruckId == truckId);

    public static TruckSummary Compute(Database db, Truck truck)
    {
        decimal items = 0, qty = 0;
        var n = 0;
        foreach (var t in Items(db, truck.Id))
        {
            items += t.Total;
            qty += t.Qty;
            n++;
        }

        var extra = truck.FreightCost + truck.OtherCosts;
        return new TruckSummary(n, Numbers.R2(qty), Numbers.R2(items), Numbers.R2(extra), Numbers.R2(items + extra));
    }
}
