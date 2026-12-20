using Makhzan.Core.Model;

namespace Makhzan.Core.Logic;

/// <summary>قواعد دفتر الحركات: المتوفر، آخر سعر، ومنع الكميات السالبة.</summary>
public static class Ledger
{
    /// <summary>المتوفر لمنتج مع استثناء حركة (عند تعديلها).</summary>
    public static decimal AvailableFor(Database db, string productId, string? excludeTransactionId = null)
    {
        decimal q = 0;
        foreach (var t in db.Transactions)
        {
            if (t.Deleted || t.ProductId != productId || t.Id == excludeTransactionId)
            {
                continue;
            }

            q += t.Type == TransactionType.Buy ? t.Qty : -t.Qty;
        }

        return Numbers.R2(q);
    }

    /// <summary>آخر سعر استُعمل لمنتج ونوع حركة (الأحدث تعديلاً)، أو null.</summary>
    public static decimal? LastPrice(Database db, string productId, TransactionType type)
    {
        Transaction? best = null;
        foreach (var t in db.Transactions)
        {
            if (t.Deleted || t.ProductId != productId || t.Type != type)
            {
                continue;
            }

            if (best is null || t.UpdatedAt >= best.UpdatedAt)
            {
                best = t;
            }
        }

        return best?.Price;
    }

    /// <summary>
    /// هل تجعل هذه الحركة (بعد إضافتها/تعديلها/حذفها) متوفر أي منتج سالباً؟
    /// يُرجع معرّف أول منتج يصبح سالباً، أو null إن كان كل شيء سليماً.
    /// </summary>
    /// <param name="candidate">النسخة الجديدة للحركة (Deleted=true لحالة الحذف).</param>
    /// <param name="oldProductId">منتج الحركة قبل التعديل إن تغيّر المنتج.</param>
    public static string? ProductGoingNegative(Database db, Transaction candidate, string? oldProductId = null)
    {
        var list = db.Transactions.Where(t => !t.Deleted && t.Id != candidate.Id).ToList();
        if (!candidate.Deleted)
        {
            list.Add(candidate);
        }

        var ids = new List<string> { candidate.ProductId };
        if (oldProductId is not null && !ids.Contains(oldProductId))
        {
            ids.Add(oldProductId);
        }

        foreach (var id in ids)
        {
            var q = list.Where(t => t.ProductId == id)
                .Sum(t => t.Type == TransactionType.Buy ? t.Qty : -t.Qty);
            if (Numbers.R2(q) < 0)
            {
                return id;
            }
        }

        return null;
    }

    public static decimal TrailerAvailable(Database db, string truckId, string productId, string? excludeId = null) =>
        TrailerReports.For(db with { Transactions = db.Transactions.Where(t=>t.Id!=excludeId).ToArray() },truckId,DateOnly.FromDateTime(DateTime.Today))?.Lines.FirstOrDefault(l=>l.ProductId==productId)?.AvailableQty ?? 0;
    public static bool TrailerReservationValid(Database db, Transaction candidate)
    {
        var list=db.Transactions.Where(t=>!t.Deleted && t.Id!=candidate.Id).Concat(candidate.Deleted?Array.Empty<Transaction>():new[]{candidate}).ToArray();
        var old=db.Transactions.FirstOrDefault(t=>t.Id==candidate.Id);
        var keys=new[]{(candidate.TruckId,candidate.ProductId),(old?.TruckId,old?.ProductId)}.Where(k=>k.Item1!=null&&k.Item2!=null).Distinct();
        return keys.All(k => {
            var rows=list.Where(t=>t.TruckId==k.Item1&&t.ProductId==k.Item2).ToArray();
            return rows.Where(t=>t.Type==TransactionType.Sell).Sum(t=>t.Qty)<=rows.Where(t=>t.Type==TransactionType.Buy).Sum(t=>t.Qty);
        });
    }
}
