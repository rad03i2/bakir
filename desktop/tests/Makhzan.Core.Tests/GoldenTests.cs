using System.Text.Json;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;

namespace Makhzan.Core.Tests;

public class GoldenTests
{
    public static IEnumerable<object[]> ComputeCases() =>
        Vectors.Section("compute").EnumerateArray().Select((c, i) => new object[] { i, c.GetProperty("name").GetString()! });

    [Theory]
    [MemberData(nameof(ComputeCases))]
    public void Compute_matches_reference(int index, string name)
    {
        var c = Vectors.Section("compute")[index];
        var report = InventoryCalculator.Compute(Vectors.Db(c.GetProperty("db")));
        var expected = c.GetProperty("expected");

        var rows = expected.GetProperty("rows").EnumerateArray().ToList();
        Assert.Equal(rows.Count, report.Rows.Count);
        foreach (var e in rows)
        {
            var id = e.GetProperty("id").GetString()!;
            var r = report.Find(id) ?? throw new InvalidOperationException($"{name}: {id} غير موجود");
            void Eq(string field, decimal actual) =>
                Assert.True(Vectors.Dec(e.GetProperty(field)) == Numbers.R2(actual), $"{name}/{id}/{field}: المتوقع {e.GetProperty(field)} لكن {Numbers.R2(actual)}");

            Eq("boughtQty", r.BoughtQty);
            Eq("boughtTotal", r.BoughtTotal);
            Eq("soldQty", r.SoldQty);
            Eq("soldTotal", r.SoldTotal);
            Eq("avgBuy", r.AvgBuy);
            Eq("avgSell", r.AvgSell);
            Eq("available", r.Available);
            Eq("balance", r.Balance);
            Eq("profit", r.Profit);
            Eq("stockValue", r.StockValue);
            var pallets = e.GetProperty("pallets");
            if (pallets.ValueKind == JsonValueKind.Null)
            {
                Assert.Null(r.Pallets);
            }
            else
            {
                Assert.NotNull(r.Pallets);
                Eq("pallets", r.Pallets.Value);
            }

            Assert.Equal(e.GetProperty("status").GetString(), r.Status.ToString().ToLowerInvariant());
        }

        var t = expected.GetProperty("totals");
        void EqT(string field, decimal actual) =>
            Assert.True(Vectors.Dec(t.GetProperty(field)) == actual, $"{name}/totals/{field}: المتوقع {t.GetProperty(field)} لكن {actual}");
        EqT("boughtTotal", report.Totals.BoughtTotal);
        EqT("soldTotal", report.Totals.SoldTotal);
        EqT("balance", report.Totals.Balance);
        EqT("profit", report.Totals.Profit);
        EqT("stockValue", report.Totals.StockValue);
        Assert.Equal(t.GetProperty("productCount").GetInt32(), report.Totals.ProductCount);
        Assert.Equal(t.GetProperty("lowCount").GetInt32(), report.Totals.LowCount);
        Assert.Equal(t.GetProperty("outCount").GetInt32(), report.Totals.OutCount);
    }

    [Fact]
    public void Excel_totals_are_correct_and_the_420ml_bug_is_fixed()
    {
        var r = InventoryCalculator.Compute(Vectors.Named("demo"));
        Assert.Equal(5_160_720m, r.Totals.BoughtTotal); // نفس مجموع الشراء في ملف الإكسل
        Assert.Equal(2_229_925m, r.Totals.SoldTotal);   // نفس مجموع المبيعات في الإكسل
        Assert.Equal(-2_930_795m, r.Totals.Balance);    // الإكسل يعرض -3,619,595 (خطأ)
        Assert.Equal(305_305m, r.Totals.Profit);
        Assert.Equal(r.Totals.Profit, r.Totals.Balance + r.Totals.StockValue);

        var ml420 = r.Rows.Single(x => x.Product.Name == "بطل 420ml");
        Assert.Equal(1115m, ml420.SoldQty);
        Assert.Equal(2845m, ml420.Available);           // الإكسل يعرض 3605
        Assert.Equal(-2_182_505m, ml420.Balance);       // الإكسل يعرض -2,871,305
    }

    public static IEnumerable<object[]> CsvCases() =>
        Vectors.Section("csv").EnumerateArray().Select(c => new object[] { c.GetProperty("db").GetString()! });

    [Theory]
    [MemberData(nameof(CsvCases))]
    public void Csv_matches_reference(string dbName)
    {
        var c = Vectors.Section("csv").EnumerateArray().Single(x => x.GetProperty("db").GetString() == dbName);
        var db = Vectors.Named(dbName);
        Assert.Equal(c.GetProperty("inventory").GetString(), CsvExporter.Inventory(db));
        Assert.Equal(c.GetProperty("transactions").GetString(), CsvExporter.Transactions(db));
    }

    public static IEnumerable<object[]> MergeCases() =>
        Vectors.Section("merge").EnumerateArray().Select((c, i) => new object[] { i, c.GetProperty("name").GetString()! });

    [Theory]
    [MemberData(nameof(MergeCases))]
    public void Merge_matches_reference(int index, string name)
    {
        var c = Vectors.Section("merge")[index];
        var local = Vectors.Db(c.GetProperty("local"));
        var remote = Vectors.Db(c.GetProperty("remote"));
        var e = c.GetProperty("expected");

        var res = DatabaseMerger.Merge(local, remote);
        Assert.Equal(e.GetProperty("added").GetInt32(), res.Added);
        Assert.Equal(e.GetProperty("updated").GetInt32(), res.Updated);
        Assert.Equal(e.GetProperty("deviceId").GetString(), res.Database.DeviceId);
        Assert.Equal(e.GetProperty("settings").GetProperty("updatedAt").GetInt64(), res.Database.Settings.UpdatedAt);
        Assert.Equal(e.GetProperty("settings").GetProperty("shopName").GetString(), res.Database.Settings.ShopName);

        var prods = res.Database.Products.ToDictionary(p => p.Id);
        var expProds = e.GetProperty("products").EnumerateArray().ToList();
        Assert.Equal(expProds.Count, prods.Count);
        foreach (var p in expProds)
        {
            var actual = prods[p.GetProperty("id").GetString()!];
            Assert.Equal(p.GetProperty("name").GetString(), actual.Name);
            Assert.Equal(p.GetProperty("deleted").GetBoolean(), actual.Deleted);
            Assert.Equal(p.GetProperty("updatedAt").GetInt64(), actual.UpdatedAt);
        }

        var txs = res.Database.Transactions.ToDictionary(t => t.Id);
        var expTx = e.GetProperty("transactions").EnumerateArray().ToList();
        Assert.Equal(expTx.Count, txs.Count);
        foreach (var t in expTx)
        {
            var actual = txs[t.GetProperty("id").GetString()!];
            Assert.Equal(Vectors.Dec(t.GetProperty("price")), actual.Price);
            Assert.Equal(Vectors.Dec(t.GetProperty("qty")), actual.Qty);
            Assert.Equal(t.GetProperty("deleted").GetBoolean(), actual.Deleted);
            Assert.Equal(t.GetProperty("updatedAt").GetInt64(), actual.UpdatedAt);
        }

        // متماثل: إعادة الدمج لا تغيّر شيئاً
        var again = DatabaseMerger.Merge(res.Database, remote);
        Assert.False(again.HasChanges, name);
    }

    public static IEnumerable<object[]> ParseCases() =>
        Vectors.Section("parseNum").EnumerateArray().Select(a => new object[] { a[0].GetString()!, Vectors.Dec(a[1]) });

    [Theory]
    [MemberData(nameof(ParseCases))]
    public void ParseNum_matches_reference(string input, decimal expected) =>
        Assert.Equal(expected, Numbers.Parse(input));

    public static IEnumerable<object[]> FmtCases() =>
        Vectors.Section("fmt").EnumerateArray().Select(a => new object[] { Vectors.Dec(a[0]), a[1].GetString()! });

    [Theory]
    [MemberData(nameof(FmtCases))]
    public void Fmt_matches_reference(decimal input, string expected) =>
        Assert.Equal(expected, Numbers.Format(input));

    [Fact]
    public void AvailableFor_and_LastPrice_match_reference()
    {
        foreach (var c in Vectors.Section("availableFor").EnumerateArray())
        {
            var db = Vectors.Named(c.GetProperty("db").GetString()!);
            var exclude = c.GetProperty("exclude").ValueKind == JsonValueKind.Null ? null : c.GetProperty("exclude").GetString();
            Assert.Equal(Vectors.Dec(c.GetProperty("expected")), Ledger.AvailableFor(db, c.GetProperty("productId").GetString()!, exclude));
        }

        foreach (var c in Vectors.Section("lastPrice").EnumerateArray())
        {
            var db = Vectors.Named(c.GetProperty("db").GetString()!);
            var type = c.GetProperty("type").GetString() == "buy" ? TransactionType.Buy : TransactionType.Sell;
            var exp = c.GetProperty("expected");
            var actual = Ledger.LastPrice(db, c.GetProperty("productId").GetString()!, type);
            if (exp.ValueKind == JsonValueKind.Null)
            {
                Assert.Null(actual);
            }
            else
            {
                Assert.Equal(Vectors.Dec(exp), actual);
            }
        }
    }
}
