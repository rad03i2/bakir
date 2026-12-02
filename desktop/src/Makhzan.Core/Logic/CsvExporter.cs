using System.Text;
using Makhzan.Core.Model;

namespace Makhzan.Core.Logic;

/// <summary>تصدير جدول المخزن والحركات إلى CSV (يُضاف BOM عند الحفظ لتفتح العربية في الإكسل).</summary>
public static class CsvExporter
{
    private static readonly string[] InventoryHeader =
    [
        "المنتج", "الكمية المشتراة", "متوسط سعر الشراء", "سعر الشراء الكلي",
        "الكمية المباعة", "متوسط سعر البيع", "سعر البيع الكلي", "الكمية المتوفرة",
        "عدد الباليتات", "الرصيد (مبيعات - شراء)", "الربح الفعلي", "قيمة المخزون",
    ];

    private static readonly string[] TransactionHeader =
        ["التاريخ", "النوع", "المنتج", "الكمية", "السعر", "الإجمالي", "الطرف (مورد/زبون)", "ملاحظة"];

    public static string Inventory(Database db)
    {
        var report = InventoryCalculator.Compute(db);
        var rows = report.Rows.Select(r => new[]
        {
            r.Product.Name, Num(r.BoughtQty), Num(Numbers.R2(r.AvgBuy)), Num(Numbers.R2(r.BoughtTotal)),
            Num(r.SoldQty), Num(Numbers.R2(r.AvgSell)), Num(Numbers.R2(r.SoldTotal)), Num(r.Available),
            r.Pallets is { } p ? Num(Numbers.R2(p)) : "", Num(Numbers.R2(r.Balance)), Num(Numbers.R2(r.Profit)),
            Num(Numbers.R2(r.StockValue)),
        }).ToList();
        var t = report.Totals;
        rows.Add(["المجموع", "", "", Num(t.BoughtTotal), "", "", Num(t.SoldTotal), "", "", Num(t.Balance), Num(t.Profit), Num(t.StockValue)]);
        return ToCsv(InventoryHeader, rows);
    }

    public static string Transactions(Database db)
    {
        var names = db.Products.ToDictionary(p => p.Id, p => p.Name);
        var list = db.Transactions
            .Where(t => !t.Deleted)
            .OrderBy(t => t.Date).ThenBy(t => t.UpdatedAt)
            .Select(t => new[]
            {
                t.Date.ToString("yyyy-MM-dd", System.Globalization.CultureInfo.InvariantCulture),
                t.Type == TransactionType.Buy ? "شراء" : "بيع",
                names.GetValueOrDefault(t.ProductId, "?"), Num(t.Qty), Num(t.Price), Num(Numbers.R2(t.Total)), t.Party, t.Note,
            });
        return ToCsv(TransactionHeader, list);
    }

    private static string Num(decimal v) => Numbers.Plain(v);

    private static string ToCsv(IEnumerable<string> header, IEnumerable<string[]> rows)
    {
        var sb = new StringBuilder();
        sb.Append(string.Join(',', header.Select(Cell)));
        foreach (var r in rows)
        {
            sb.Append("\r\n").Append(string.Join(',', r.Select(Cell)));
        }

        return sb.ToString();
    }

    private static string Cell(string s) =>
        s.AsSpan().IndexOfAny(",\"\r\n") >= 0 ? "\"" + s.Replace("\"", "\"\"", StringComparison.Ordinal) + "\"" : s;
}
