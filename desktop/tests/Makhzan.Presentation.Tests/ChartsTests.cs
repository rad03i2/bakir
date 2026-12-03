using Makhzan.Core.Logic;
using Makhzan.Core.Model;
using Makhzan.Testing;

namespace Makhzan.Presentation.Tests;

/// <summary>نفس سيناريوهات اختبارات Kotlin (ChartsTest.kt): تطابق منطق العرض بين التطبيقين.</summary>
public class ChartsTests
{
    private static readonly DateOnly Today = new(2026, 12, 2); // الأربعاء

    private static Transaction Tx(string id, TransactionType type, string pid, int qty, int price, DateOnly date, bool deleted = false) =>
        new() { Id = id, Type = type, ProductId = pid, Qty = qty, Price = price, Date = date, UpdatedAt = 1, Deleted = deleted };

    private static Database Demo() => SampleData.AddTo(Database.Empty("t"), 1, Today);

    [Fact]
    public void Weekday_names_and_labels()
    {
        Assert.Equal("الأربعاء", ArabicDates.Weekday(Today));
        Assert.Equal("أربعاء", ArabicDates.WeekdayShort(Today));
        Assert.Equal("الأربعاء · " + Display.Ltr("2026-12-02"), ArabicDates.DateLine(Today));
        Assert.Equal("اليوم", ArabicDates.DayLabel(Today, Today));
        Assert.Equal("أمس", ArabicDates.DayLabel(Today.AddDays(-1), Today));
        Assert.Equal("الأحد · " + Display.Ltr("2026-11-29"), ArabicDates.DayLabel(new DateOnly(2026, 11, 29), Today));
    }

    [Fact]
    public void Initial_skips_spaces_and_symbols()
    {
        Assert.Equal("ب", Display.Initial("بطل 500ml"));
        Assert.Equal("5", Display.Initial("  500ml"));
        Assert.Equal("؟", Display.Initial("  - "));
    }

    [Fact]
    public void Week_sums_sales_and_purchases_inside_the_window_only()
    {
        var db = new Database
        {
            Products = [new Product { Id = "a", Name = "A" }],
            Transactions =
            [
                Tx("1", TransactionType.Sell, "a", 10, 100, Today),
                Tx("2", TransactionType.Sell, "a", 5, 100, Today),
                Tx("3", TransactionType.Buy, "a", 20, 50, Today.AddDays(-2)),
                Tx("4", TransactionType.Sell, "a", 1, 100, Today.AddDays(-6)),
                Tx("5", TransactionType.Sell, "a", 99, 100, Today.AddDays(-7)),
                Tx("6", TransactionType.Sell, "a", 99, 100, Today.AddDays(1)),
                Tx("7", TransactionType.Sell, "a", 99, 100, Today, deleted: true),
            ],
        };
        var w = ActivityBuilder.Week(db, Today);
        Assert.Equal(7, w.Days.Count);
        Assert.Equal(Today.AddDays(-6), w.Days[0].Date);
        Assert.Equal(Today, w.Days[^1].Date);
        Assert.Equal(1500m, w.Days[^1].Sales);
        Assert.Equal(1000m, w.Days[4].Purchases);
        Assert.Equal(100m, w.Days[0].Sales);
        Assert.Equal(1600m, w.SalesTotal);
        Assert.Equal(1000m, w.PurchasesTotal);
        Assert.True(w.HasActivity);
        Assert.Equal(1.0, w.Ratio(1500m));
        Assert.Equal(0.0, ActivityBuilder.Week(Database.Empty("x"), Today).Ratio(5m));
        Assert.False(ActivityBuilder.Week(Database.Empty("x"), Today).HasActivity);
    }

    [Fact]
    public void Demo_data_fills_the_chart()
    {
        var w = ActivityBuilder.Week(Demo(), Today);
        Assert.True(w.HasActivity);
        Assert.True(w.SalesTotal > 0);
    }

    [Fact]
    public void Slices_are_top_five_plus_others_and_sum_to_one()
    {
        var slices = DistributionBuilder.Slices(InventoryCalculator.Compute(Demo()));
        Assert.Equal("بطل 420ml", slices[0].Name);
        Assert.Equal(6, slices.Count);
        Assert.Equal("أخرى", slices[^1].Name);
        Assert.Equal(1.0, slices.Sum(s => s.Fraction), 3);
        Assert.Equal(slices.Take(5).OrderByDescending(s => s.Value), slices.Take(5));
    }

    [Fact]
    public void Recovery_ratio_and_empty_cases()
    {
        var report = InventoryCalculator.Compute(Demo());
        Assert.Equal(0.4321, DistributionBuilder.Recovery(report), 3); // 2,229,925 ÷ 5,160,720
        var empty = InventoryCalculator.Compute(Database.Empty("t"));
        Assert.Empty(DistributionBuilder.Slices(empty));
        Assert.Equal(0.0, DistributionBuilder.Recovery(empty));
    }

    [Fact]
    public void Counts_and_filters_by_status()
    {
        var report = InventoryCalculator.Compute(Demo());
        var c = InventoryList.Counts(report);
        Assert.Equal(new StockCounts(10, 6, 0, 2), c);
        Assert.Equal(new[] { "كاسة الضيف", "كولا" }, InventoryList.Rows(report, "", StockFilter.Out).Select(r => r.Product.Name).Order().ToArray());
        Assert.Equal(6, InventoryList.Rows(report, "", StockFilter.Available).Count);
        Assert.Single(InventoryList.Rows(report, "420", StockFilter.Available));
        Assert.Equal(10, InventoryList.Rows(report, "", StockFilter.All).Count);
    }

    [Fact]
    public void Low_stock_appears_under_low_and_fill_is_clamped()
    {
        var p = new Product { Id = "a", Name = "قليل", MinStock = 10 };
        var db = new Database { Products = [p], Transactions = [Tx("1", TransactionType.Buy, "a", 100, 5, Today), Tx("2", TransactionType.Sell, "a", 95, 9, Today)] };
        var report = InventoryCalculator.Compute(db);
        Assert.Equal(StockStatus.Low, report.Rows[0].Status);
        Assert.Equal(1, InventoryList.Counts(report).Low);
        Assert.Equal(0.05, new InventoryRowItem(report.Rows[0]).Fill, 3);
        Assert.Equal(0.0, new InventoryRowItem(InventoryCalculator.Compute(new Database { Products = [p] }).Rows[0]).Fill);
    }

    [Fact]
    public void Groups_by_day_newest_first_with_labels_and_net()
    {
        var db = new Database
        {
            Products = [new Product { Id = "a", Name = "A" }],
            Transactions =
            [
                Tx("1", TransactionType.Buy, "a", 10, 100, Today.AddDays(-1)),
                Tx("2", TransactionType.Sell, "a", 4, 100, Today),
                Tx("3", TransactionType.Sell, "a", 2, 100, Today),
                Tx("4", TransactionType.Sell, "a", 1, 100, new DateOnly(2026, 11, 29)),
            ],
        };
        var g = TransactionList.Groups(db, new TransactionFilter(), Today);
        Assert.Equal(new[] { "اليوم", "أمس", "الأحد · " + Display.Ltr("2026-11-29") }, g.Select(x => x.Label).ToArray());
        Assert.Equal(new[] { 2, 1, 1 }, g.Select(x => x.Items.Count).ToArray());
        Assert.Equal(600m, g[0].Net);
        Assert.Equal(-1000m, g[1].Net);
        Assert.Single(TransactionList.Groups(db, new TransactionFilter(TypeFilter.Buy), Today));

        // نصوص العرض الجاهزة للواجهة (إشارة صريحة، ولون حسب الإشارة، وعدد الحركات)
        Assert.Equal(new[] { "+600", "−1,000", "+100" }, g.Select(x => x.NetText).ToArray());
        Assert.Equal(new[] { "pos", "neg", "pos" }, g.Select(x => x.NetKind).ToArray());
        Assert.Equal(new[] { "2", "1", "1" }, g.Select(x => x.CountText).ToArray());
    }

    [Fact]
    public void Slice_texts_round_the_percentage_and_group_the_value()
    {
        Assert.Equal("71%", new StockSlice("أ", "#0f766e", 1234m, 0.7142).PercentText);
        Assert.Equal("1,234", new StockSlice("أ", "#0f766e", 1234m, 0.7142).ValueText);
        Assert.Equal("0%", new StockSlice("ب", "#0f766e", 0m, 0.0).PercentText);
        Assert.Equal("100%", new StockSlice("ج", "#0f766e", 5m, 1.0).PercentText);
    }
}
