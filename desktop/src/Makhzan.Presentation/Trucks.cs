using Makhzan.Core.Logic;
using Makhzan.Core.Model;

namespace Makhzan.Presentation;

/// <summary>سطر شاحنة بقيم جاهزة للعرض. الأسعار تُخفى عمّن لا يملك finance.view.</summary>
public sealed class TruckItem(Truck truck, TruckSummary summary, bool showFinance)
{
    public Truck Model { get; } = truck;
    public TruckSummary Summary { get; } = summary;
    public bool ShowFinance { get; } = showFinance;

    public string Id => Model.Id;

    /// <summary>العنوان: «شاحنة T-1» أو «شاحنة 2026-12-01» إن لم يُكتب رقم.</summary>
    public string Title => Model.TruckNo.Length > 0 ? $"شاحنة {Display.Ltr(Model.TruckNo)}" : $"شاحنة {Display.Ltr(Display.Date(Model.ArrivedOn))}";

    public string DateText => Display.Ltr(Display.Date(Model.ArrivedOn) + (Model.ArrivedTime is { Length: > 0 } t ? " " + t : ""));
    public string Plate => Model.Plate;
    public string Driver => Model.DriverName;
    public string Supplier => Model.Supplier;
    public string Sub => string.Join(" · ", new[] { Model.Supplier, Model.DriverName, Model.Plate }.Where(s => s.Length > 0));
    public string ItemsText => Summary.ItemCount == 0 ? "لا بنود بعد" : $"{Display.Num(Summary.ItemCount)} بند · {Display.Num(Summary.TotalQty)} وحدة";
    public bool IsEmpty => Summary.ItemCount == 0;
    public string TotalText => ShowFinance ? Display.Num(Summary.GrandTotal) : "";
    public string Initial => "ش";
}

/// <summary>سطر بند في تفاصيل الشاحنة (حركة شراء).</summary>
public sealed class TruckItemRow(Transaction tx, Product? product, bool showFinance)
{
    private readonly bool _showFinance = showFinance;
    public Transaction Model { get; } = tx;
    public string ProductName => product?.Name ?? "(صنف محذوف)";
    public string Color => product?.Color ?? "#999999";
    public string Unit => product?.Unit ?? "";
    public string QtyText => Display.Num(Model.Qty);
    public string PriceText => _showFinance ? Display.Num(Model.Price) : "";
    public string TotalText => _showFinance ? Display.Num(Model.Total) : "";
    public bool ShowFinance => _showFinance;
    public string Note => Model.Note;
}

public static class TruckList
{
    public static IReadOnlyList<TruckItem> Rows(Database db, string query, bool showFinance)
    {
        var q = query.Trim();
        return [.. db.Trucks.Where(t => !t.Deleted)
            .Where(t => q.Length == 0 || string.Join(' ', t.TruckNo, t.Plate, t.DriverName, t.Supplier, t.Note, Display.Date(t.ArrivedOn)).Contains(q, StringComparison.OrdinalIgnoreCase))
            .OrderByDescending(t => t.ArrivedOn).ThenByDescending(t => t.ArrivedTime ?? "").ThenByDescending(t => t.UpdatedAt)
            .Select(t => new TruckItem(t, TruckTotals.Compute(db, t), showFinance))];
    }

    public static IReadOnlyList<TruckItemRow> Items(Database db, Truck truck, bool showFinance)
    {
        var products = db.Products.ToDictionary(p => p.Id);
        return [.. TruckTotals.Items(db, truck.Id).OrderBy(t => t.UpdatedAt).Select(t => new TruckItemRow(t, products.GetValueOrDefault(t.ProductId), showFinance))];
    }
}
