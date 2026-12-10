using Makhzan.Core.Logic;
using Makhzan.Core.Model;

namespace Makhzan.Presentation;

/// <summary>
/// سطر تريلة بقيم جاهزة للعرض: تواريخها (دخول وشراء وانتهاء الكمية وانتهاء التريلة) وحسابها المستقل.
/// الأرقام المالية تُخفى عمّن لا يملك finance.view.
/// </summary>
public sealed class TruckItem(Truck truck, TruckSummary summary, TrailerReport report, bool showFinance)
{
    public Truck Model { get; } = truck;
    public TruckSummary Summary { get; } = summary;
    public TrailerReport Report { get; } = report;
    public bool ShowFinance { get; } = showFinance;

    public string Id => Model.Id;

    /// <summary>العنوان: «تريلة T-1» أو «تريلة 2026-12-01» إن لم يُكتب رقم.</summary>
    public string Title => Model.TruckNo.Length > 0 ? $"تريلة {Display.Ltr(Model.TruckNo)}" : $"تريلة {Display.Ltr(Display.Date(Model.ArrivedOn))}";

    public string DateText => Display.Ltr(Display.Date(Model.ArrivedOn) + (Model.ArrivedTime is { Length: > 0 } t ? " " + t : ""));
    public string Plate => Model.Plate;
    public string Driver => Model.DriverName;
    public string Supplier => Model.Supplier;
    public string Sub => string.Join(" · ", new[] { Model.Supplier, Model.DriverName, Model.Plate }.Where(s => s.Length > 0));
    public string ItemsText => Summary.ItemCount == 0 ? "لا منتجات بعد" : $"{Display.Num(Summary.ItemCount)} منتجات · {Display.Num(Summary.TotalQty)} وحدة";
    public bool IsEmpty => Summary.ItemCount == 0;
    public string TotalText => ShowFinance ? Display.Num(Summary.GrandTotal) : "";
    public string Initial => "ت";

    // ---------------------------------------------------------------- الحالة والتواريخ
    /// <summary>جارية: لم يُحدَّد لها تاريخ انتهاء (لا إغلاق يدوي ولا نفدت كميتها).</summary>
    public bool IsOpen => !Report.IsClosed;

    public string StatusText => IsOpen ? "جارية" : "منتهية";

    /// <summary>buy (أزرق) للجارية، none (رمادي) للمنتهية: يحدد لون الشارة.</summary>
    public string StatusKind => IsOpen ? "buy" : "none";

    /// <summary>«من 2026-10-22 إلى 2026-11-19 · 28 يوماً» أو «من 2026-11-19 · جارية منذ 16 يوماً».</summary>
    public string PeriodText => Report.EndDate is { } end
        ? $"من {Display.Ltr(Display.Date(Report.EntryDate))} إلى {Display.Ltr(Display.Date(end))} · {Display.Days(Report.Days)}"
        : $"من {Display.Ltr(Display.Date(Report.EntryDate))} · جارية منذ {Display.Days(Report.Days)}";

    public string EntryText => DateText;
    public string PurchaseText => Display.Ltr(Display.Date(Report.PurchaseDate));
    public string FirstSaleText => Report.FirstSaleOn is { } d ? Display.Ltr(Display.Date(d)) : "لم يبدأ البيع";
    public string QuantityEndText => Report.QuantityEndedOn is { } d ? Display.Ltr(Display.Date(d)) : IsEmpty ? "—" : "لم تنتهِ";

    /// <summary>تاريخ انتهاء التريلة: المحدَّد يدوياً، وإلا يوم نفاد كميتها.</summary>
    public string EndText => Report.EndDate is { } d
        ? Display.Ltr(Display.Date(d)) + (Report.ClosedOn is not null ? " (يدوي)" : "")
        : "جارية";

    public string DaysText => Display.Days(Report.Days);

    // ---------------------------------------------------------------- الحساب المستقل لكل تريلة
    private string F(decimal v) => ShowFinance ? Display.Num(v) : "";

    public string PurchasesText => F(Report.Totals.Purchases);
    public string RentText => F(Report.Totals.Rent);
    public string ExpensesText => F(Report.Totals.Expenses);
    public string CostText => F(Report.Totals.Cost);
    public string SalesText => F(Report.Totals.Sales);

    /// <summary>الصافي = المبيعات − (الشراء + الإيجار + المصروفات): سالب حتى تُسترجع التكلفة (كعمود «الربح» في إكسل).</summary>
    public string NetText => F(Report.Totals.Balance);
    public string NetTag => ShowFinance ? Display.SignKind(Report.Totals.Balance) : "";

    /// <summary>الربح الفعلي للمباع: المبيعات − تكلفة ما بيع − حصّته من الإيجار والمصروفات.</summary>
    public string ProfitText => F(Report.Totals.Profit);
    public string ProfitTag => ShowFinance ? Display.SignKind(Report.Totals.Profit) : "";

    /// <summary>قيمة ما بقي من بضاعة التريلة بسعر الشراء.</summary>
    public string AvailableCostText => F(Report.Totals.AvailableCost);
}

/// <summary>سطر منتج في تقرير التريلة (يقابل صفاً في كتلة إكسل: المشترى والمباع بشرائح الأسعار والمتوفر والباليتات والربح).</summary>
public sealed class TrailerLineRow(TrailerLine line, Product? product, bool showFinance)
{
    public TrailerLine Model { get; } = line;
    public bool ShowFinance { get; } = showFinance;

    public string ProductName => product?.Name ?? "(منتج محذوف)";
    public string Color => product?.Color ?? "#999999";
    public string Unit => product?.Unit ?? "";

    public string PurchasedText => Display.Num(Model.PurchasedQty);
    public string AvgBuyText => ShowFinance && Model.PurchasedQty > 0 ? Display.Num(Numbers.R2(Model.PurchaseTotal / Model.PurchasedQty)) : "";
    public string PurchaseTotalText => ShowFinance ? Display.Num(Model.PurchaseTotal) : "";
    public string SoldText => Display.Num(Model.SoldQty);

    /// <summary>شرائح أسعار البيع، كل شريحة «الكمية × السعر»: «194 × 875» و«1,106 × 850» (تُعرض بعنصر أرقام LTR).</summary>
    public IReadOnlyList<string> TierTexts => ShowFinance
        ? [.. Model.Tiers.Select(t => $"{Display.Num(t.Qty)} × {Display.Num(t.Price)}")]
        : [];

    public string TiersText => string.Join(" · ", TierTexts);

    public string SalesTotalText => ShowFinance ? Display.Num(Model.SalesTotal) : "";
    public string AvailableText => Display.Num(Model.AvailableQty);
    public bool IsSoldOut => Model.AvailableQty <= 0;
    public string PalletsText => Model.Pallets is { } p ? Numbers.Fixed2(p) : "";
    public string ProfitText => ShowFinance ? Display.Num(Model.Profit) : "";
    public string ProfitTag => ShowFinance ? Display.SignKind(Model.Profit) : "";
    public string NetText => ShowFinance ? Display.Num(Model.Balance) : "";
    public string NetTag => ShowFinance ? Display.SignKind(Model.Balance) : "";
}

/// <summary>سطر منتج في تفاصيل التريلة (حركة شراء).</summary>
public sealed class TruckItemRow(Transaction tx, Product? product, bool showFinance)
{
    private readonly bool _showFinance = showFinance;
    public Transaction Model { get; } = tx;
    public string ProductName => product?.Name ?? "(منتج محذوف)";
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
    /// <summary>التريلات الأحدث دخولاً أولاً. <paramref name="asOf"/> (اليوم) لحساب مدة التريلات الجارية.</summary>
    public static IReadOnlyList<TruckItem> Rows(Database db, string query, bool showFinance, DateOnly asOf)
    {
        var q = query.Trim();
        var reports = TrailerReports.Compute(db, asOf).ToDictionary(r => r.TruckId);
        return [.. db.Trucks.Where(t => !t.Deleted)
            .Where(t => q.Length == 0 || string.Join(' ', t.TruckNo, t.Plate, t.DriverName, t.Supplier, t.Note, Display.Date(t.ArrivedOn)).Contains(q, StringComparison.OrdinalIgnoreCase))
            .OrderByDescending(t => t.ArrivedOn).ThenByDescending(t => t.ArrivedTime ?? "").ThenByDescending(t => t.UpdatedAt)
            .Select(t => new TruckItem(t, TruckTotals.Compute(db, t), reports[t.Id], showFinance))];
    }

    /// <summary>تريلة واحدة بحسابها المستقل (أو null إن لم توجد).</summary>
    public static TruckItem? One(Database db, string truckId, bool showFinance, DateOnly asOf) =>
        db.Trucks.FirstOrDefault(t => t.Id == truckId && !t.Deleted) is { } t && TrailerReports.For(db, truckId, asOf) is { } r
            ? new TruckItem(t, TruckTotals.Compute(db, t), r, showFinance)
            : null;

    public static IReadOnlyList<TruckItemRow> Items(Database db, Truck truck, bool showFinance)
    {
        var products = db.Products.ToDictionary(p => p.Id);
        return [.. TruckTotals.Items(db, truck.Id).OrderBy(t => t.UpdatedAt).Select(t => new TruckItemRow(t, products.GetValueOrDefault(t.ProductId), showFinance))];
    }

    /// <summary>أسطر منتجات التريلة بترتيب المنتجات في قاعدة البيانات (كصفوف كتلة إكسل).</summary>
    public static IReadOnlyList<TrailerLineRow> Lines(Database db, TruckItem item)
    {
        var products = db.Products.ToDictionary(p => p.Id);
        return [.. item.Report.Lines.Select(l => new TrailerLineRow(l, products.GetValueOrDefault(l.ProductId), item.ShowFinance))];
    }
}
