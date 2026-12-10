using Makhzan.Core.Logic;
using Makhzan.Core.Model;

namespace Makhzan.Presentation;

/// <summary>أسماء الأيام والتواريخ بالعربية (أرقام لاتينية كما في بقية التطبيق).</summary>
public static class ArabicDates
{
    // System.DayOfWeek: الأحد = 0 ... السبت = 6
    private static readonly string[] Full = ["الأحد", "الاثنين", "الثلاثاء", "الأربعاء", "الخميس", "الجمعة", "السبت"];
    private static readonly string[] Short = ["أحد", "اثنين", "ثلاثاء", "أربعاء", "خميس", "جمعة", "سبت"];

    public static string Weekday(DateOnly d) => Full[(int)d.DayOfWeek];

    public static string WeekdayShort(DateOnly d) => Short[(int)d.DayOfWeek];

    /// <summary>«اليوم» / «أمس» / «الأحد · 2026-11-29».</summary>
    public static string DayLabel(DateOnly d, DateOnly today) =>
        d == today ? "اليوم" : d == today.AddDays(-1) ? "أمس" : $"{Weekday(d)} · {Display.Ltr(Display.Date(d))}";

    /// <summary>«الأربعاء · 2026-12-02».</summary>
    public static string DateLine(DateOnly today) => $"{Weekday(today)} · {Display.Ltr(Display.Date(today))}";
}

/// <summary>يوم واحد في رسم النشاط: مجموع المبيعات والمشتريات.</summary>
public sealed record DayBar(DateOnly Date, string Label, decimal Sales, decimal Purchases);

public sealed record WeekActivity(IReadOnlyList<DayBar> Days, decimal SalesTotal, decimal PurchasesTotal)
{
    /// <summary>أكبر قيمة في الرسم (لتحجيم الأعمدة).</summary>
    public decimal Max { get; } = Days.Count == 0 ? 0 : Days.Max(d => Math.Max(d.Sales, d.Purchases));

    public bool HasActivity => Max > 0;

    /// <summary>نسبة قيمة من أكبر عمود (0..1).</summary>
    public double Ratio(decimal v) => Max == 0 ? 0 : Math.Round((double)(v / Max), 6);
}

public static class ActivityBuilder
{
    /// <summary>نشاط آخر <paramref name="days"/> يوماً تنتهي باليوم <paramref name="today"/> (الأقدم أولاً). المحذوفة لا تُحسب.</summary>
    public static WeekActivity Week(Database db, DateOnly today, int days = 7)
    {
        var start = today.AddDays(-(days - 1));
        var sales = new Dictionary<DateOnly, decimal>();
        var buys = new Dictionary<DateOnly, decimal>();
        foreach (var t in db.Transactions)
        {
            if (t.Deleted || t.Date < start || t.Date > today)
            {
                continue;
            }

            var map = t.Type == TransactionType.Sell ? sales : buys;
            map[t.Date] = map.GetValueOrDefault(t.Date) + t.Total;
        }

        var bars = Enumerable.Range(0, days).Select(i =>
        {
            var d = start.AddDays(i);
            return new DayBar(d, ArabicDates.WeekdayShort(d), sales.GetValueOrDefault(d), buys.GetValueOrDefault(d));
        }).ToList();
        return new WeekActivity(bars, bars.Sum(b => b.Sales), bars.Sum(b => b.Purchases));
    }
}

/// <summary>شريحة في رسم توزيع قيمة المخزون.</summary>
public sealed record StockSlice(string Name, string Color, decimal Value, double Fraction)
{
    /// <summary>«71%» — نسبة الشريحة للعرض (بأرقام لاتينية دائماً).</summary>
    public string PercentText => ((int)Math.Round(Fraction * 100, MidpointRounding.AwayFromZero)).ToString(System.Globalization.CultureInfo.InvariantCulture) + "%";

    public string ValueText => Display.Num(Value);
}

public static class DistributionBuilder
{
    private const string OthersColor = "#94a3b8";

    /// <summary>أكبر <paramref name="top"/> منتجات بقيمة المخزون، والباقي مجمّع في «أخرى». المجموع = 1.</summary>
    public static IReadOnlyList<StockSlice> Slices(InventoryReport report, int top = 5)
    {
        var rows = report.Rows.Where(r => r.StockValue > 0).OrderByDescending(r => r.StockValue).ToList();
        var total = rows.Sum(r => r.StockValue);
        if (total == 0)
        {
            return [];
        }

        double Frac(decimal v) => Math.Round((double)(v / total), 6);
        var head = rows.Take(top).Select(r => new StockSlice(r.Product.Name, r.Product.Color, r.StockValue, Frac(r.StockValue))).ToList();
        var rest = rows.Skip(top).ToList();
        if (rest.Count > 0)
        {
            var restValue = rest.Sum(r => r.StockValue);
            head.Add(new StockSlice("أخرى", OthersColor, restValue, Frac(restValue)));
        }

        return head;
    }

    /// <summary>نسبة ما استُرجع من رأس المال: المبيعات ÷ الشراء (0 إن لم يوجد شراء). قد تتجاوز 1 عند الربح.</summary>
    public static double Recovery(InventoryReport report) =>
        report.Totals.BoughtTotal <= 0 ? 0 : Math.Round((double)(report.Totals.SoldTotal / report.Totals.BoughtTotal), 6);
}

/// <summary>مرشح حالة المخزون في صفحة المخزن. «نفد» يشمل الحالة الخاطئة (كمية سالبة).</summary>
public enum StockFilter
{
    All,
    Available,
    Low,
    Out,
}

public sealed record StockCounts(int All, int Available, int Low, int Out);

public static class InventoryList
{
    public static bool Matches(StockStatus status, StockFilter f) => f switch
    {
        StockFilter.All => true,
        StockFilter.Available => status == StockStatus.Ok,
        StockFilter.Low => status == StockStatus.Low,
        _ => status is StockStatus.Out or StockStatus.Negative,
    };

    public static IReadOnlyList<InventoryRow> Rows(InventoryReport report, string query, StockFilter filter = StockFilter.All)
    {
        var q = query.Trim();
        return [.. report.Rows.Where(r => Matches(r.Status, filter) && (q.Length == 0 || r.Product.Name.Contains(q, StringComparison.CurrentCultureIgnoreCase)))];
    }

    public static StockCounts Counts(InventoryReport report) => new(
        report.Rows.Count,
        report.Rows.Count(r => Matches(r.Status, StockFilter.Available)),
        report.Rows.Count(r => Matches(r.Status, StockFilter.Low)),
        report.Rows.Count(r => Matches(r.Status, StockFilter.Out)));
}

public enum TypeFilter
{
    All,
    Buy,
    Sell,
}

public sealed record TransactionFilter(TypeFilter Type = TypeFilter.All, string? ProductId = null, string Query = "");

/// <summary>حركات يوم واحد: <see cref="Net"/> = مبيعات اليوم − مشترياته.</summary>
public sealed record TransactionGroup(DateOnly Date, string Label, IReadOnlyList<TransactionItem> Items, decimal Net)
{
    /// <summary>صافي اليوم بإشارة صريحة: «+391,000» أو «−250,950».</summary>
    public string NetText => (Net > 0 ? "+" : Net < 0 ? "−" : "") + Display.Num(Math.Abs(Net));

    public string NetKind => Display.SignKind(Net);

    public string CountText => Display.Num(Items.Count);
}

public static class TransactionList
{
    /// <summary>الحركات المرشّحة (الأحدث أولاً).</summary>
    public static IReadOnlyList<TransactionItem> Filter(Database db, TransactionFilter f, bool showFinance = true)
    {
        var products = db.Products.ToDictionary(p => p.Id);
        var customers = db.Customers.ToDictionary(c => c.Id);
        var q = f.Query.Trim();
        return [.. db.Transactions
            .Where(t => !t.Deleted)
            .Where(t => f.Type == TypeFilter.All || (f.Type == TypeFilter.Buy) == (t.Type == TransactionType.Buy))
            .Where(t => f.ProductId is null || t.ProductId == f.ProductId)
            .Select(t => new TransactionItem(t, products.GetValueOrDefault(t.ProductId),
                t.CustomerId is { } cid && customers.TryGetValue(cid, out var c) ? c.Name : "", showFinance))
            .Where(i => q.Length == 0 || $"{i.ProductName} {i.Party} {i.Note} {i.DateText}".Contains(q, StringComparison.CurrentCultureIgnoreCase))
            .OrderByDescending(i => i.Model.Date).ThenByDescending(i => i.Model.UpdatedAt)];
    }

    public static string Summary(IReadOnlyList<TransactionItem> items, string currency) =>
        $"{Display.Num(items.Count)} حركة · الإجمالي: {Display.Num(items.Sum(i => i.Model.Total))} {currency}";

    /// <summary>الحركات المرشّحة مجمّعة حسب اليوم (الأحدث أولاً).</summary>
    public static IReadOnlyList<TransactionGroup> Groups(Database db, TransactionFilter f, DateOnly today, bool showFinance = true) =>
        [.. Filter(db, f, showFinance).GroupBy(i => i.Model.Date).OrderByDescending(g => g.Key).Select(g =>
            new TransactionGroup(g.Key, ArabicDates.DayLabel(g.Key, today), [.. g],
                g.Sum(i => i.IsBuy ? -i.Model.Total : i.Model.Total)))];
}
