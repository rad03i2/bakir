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

    // ---------------------------------------------------------------- الإصدار 0.4: ديون وهاتف ووصولات
    private static DateOnly D(string s) => DateOnly.ParseExact(s, "yyyy-MM-dd", System.Globalization.CultureInfo.InvariantCulture);

    private static DateOnly? DN(JsonElement e) => e.ValueKind == JsonValueKind.Null ? null : D(e.GetString()!);

    public static IEnumerable<object[]> DebtCases() =>
        Vectors.Section("debts").EnumerateArray().Select((c, i) => new object[] { i, c.GetProperty("name").GetString()! });

    [Theory]
    [MemberData(nameof(DebtCases))]
    public void Customer_accounts_match_reference(int index, string name)
    {
        var c = Vectors.Section("debts")[index];
        var db = Vectors.Db(c.GetProperty("db"));
        var asOf = D(c.GetProperty("asOf").GetString()!);
        foreach (var e in c.GetProperty("expected").EnumerateArray())
        {
            var customer = db.Customers.Single(x => x.Id == e.GetProperty("customerId").GetString());
            var a = CustomerAccounts.Compute(db, customer, asOf);
            var tag = $"{name}/{customer.Id}";
            Assert.True(Vectors.Dec(e.GetProperty("balance")) == a.Balance, $"{tag} balance {a.Balance}");
            Assert.True(Vectors.Dec(e.GetProperty("totalSales")) == a.TotalSales, $"{tag} sales {a.TotalSales}");
            Assert.True(Vectors.Dec(e.GetProperty("totalPaid")) == a.TotalPaid, $"{tag} paid {a.TotalPaid}");
            Assert.True(Vectors.Dec(e.GetProperty("totalDiscounts")) == a.TotalDiscounts, $"{tag} discounts {a.TotalDiscounts}");
            Assert.Equal(DN(e.GetProperty("lastSaleDate")), a.LastSaleDate);
            Assert.Equal(DN(e.GetProperty("lastPaymentDate")), a.LastPaymentDate);
            Assert.Equal(DN(e.GetProperty("oldestUnpaidDate")), a.OldestUnpaidDate);
            Assert.Equal(e.GetProperty("overdueDays").GetInt32(), a.OverdueDays);

            var rows = CustomerAccounts.Statement(db, customer);
            var exp = e.GetProperty("statement").EnumerateArray().ToList();
            Assert.Equal(exp.Count, rows.Count);
            for (var i = 0; i < rows.Count; i++)
            {
                Assert.Equal(D(exp[i].GetProperty("date").GetString()!), rows[i].Date);
                Assert.Equal(exp[i].GetProperty("kind").GetString(), rows[i].Kind);
                Assert.Equal(exp[i].GetProperty("id").GetString(), rows[i].Id);
                Assert.Equal(Vectors.Dec(exp[i].GetProperty("debit")), rows[i].Debit);
                Assert.Equal(Vectors.Dec(exp[i].GetProperty("credit")), rows[i].Credit);
                Assert.Equal(Vectors.Dec(exp[i].GetProperty("total")), rows[i].Total);
                Assert.Equal(Vectors.Dec(exp[i].GetProperty("paid")), rows[i].Paid);
                Assert.Equal(Vectors.Dec(exp[i].GetProperty("balance")), rows[i].Balance);
            }
        }
    }

    [Fact]
    public void Phone_normalization_matches_reference()
    {
        foreach (var a in Vectors.Section("phone").EnumerateArray())
        {
            Assert.Equal(a[1].GetString(), Phone.Normalize(a[0].GetString()));
        }

        Assert.Equal("", Phone.Normalize(null));
        Assert.Equal("https://wa.me/9647701234567?text=%D9%85%D8%B1%D8%AD%D8%A8%D8%A7%20x", Phone.WaLink("0770 123 4567", "مرحبا x"));
        Assert.Equal("", Phone.WaLink("123", "x"));
    }

    [Fact]
    public void Money_matches_reference()
    {
        foreach (var a in Vectors.Section("money").EnumerateArray())
        {
            Assert.Equal(a[1].GetString(), Receipts.Money(Vectors.Dec(a[0])));
        }
    }

    [Fact]
    public void Reminder_template_matches_reference()
    {
        foreach (var c in Vectors.Section("template").EnumerateArray())
        {
            var v = c.GetProperty("vars");
            Assert.Equal(c.GetProperty("expected").GetString(), Receipts.RenderTemplate(c.GetProperty("template").GetString()!,
                v.GetProperty("name").GetString()!, v.GetProperty("amount").GetString()!, v.GetProperty("currency").GetString()!,
                v.GetProperty("shop").GetString()!, v.GetProperty("days").GetInt32()));
        }
    }

    private static decimal? DecN(JsonElement e) => e.ValueKind == JsonValueKind.Null ? null : Vectors.Dec(e);

    [Fact]
    public void Receipt_texts_match_reference()
    {
        foreach (var c in Vectors.Section("receipts").GetProperty("sale").EnumerateArray())
        {
            var i = c.GetProperty("input");
            var r = new SaleReceipt(i.GetProperty("shop").GetString()!, i.GetProperty("receiptNo").GetString()!, i.GetProperty("date").GetString()!,
                i.GetProperty("customerName").GetString()!, i.GetProperty("productName").GetString()!, i.GetProperty("unit").GetString()!,
                Vectors.Dec(i.GetProperty("qty")), Vectors.Dec(i.GetProperty("price")), Vectors.Dec(i.GetProperty("total")),
                Vectors.Dec(i.GetProperty("paid")), DecN(i.GetProperty("balance")), i.GetProperty("footer").GetString()!, i.GetProperty("currency").GetString()!);
            Assert.Equal(c.GetProperty("expected").GetString(), Receipts.SaleText(r));
        }

        foreach (var c in Vectors.Section("receipts").GetProperty("payment").EnumerateArray())
        {
            var i = c.GetProperty("input");
            var kind = Enum.Parse<PaymentKind>(i.GetProperty("kind").GetString()!, ignoreCase: true);
            var method = Enum.Parse<PaymentMethod>(i.GetProperty("method").GetString()!, ignoreCase: true);
            var r = new PaymentReceipt(i.GetProperty("shop").GetString()!, i.GetProperty("receiptNo").GetString()!, i.GetProperty("date").GetString()!,
                i.GetProperty("customerName").GetString()!, kind, method, Vectors.Dec(i.GetProperty("amount")), i.GetProperty("note").GetString()!,
                DecN(i.GetProperty("balance")), i.GetProperty("footer").GetString()!, i.GetProperty("currency").GetString()!);
            Assert.Equal(c.GetProperty("expected").GetString(), Receipts.PaymentText(r));
        }
    }

    [Fact]
    public void Truck_totals_match_reference()
    {
        foreach (var c in Vectors.Section("trucks").EnumerateArray())
        {
            var db = Vectors.Db(c.GetProperty("db"));
            foreach (var e in c.GetProperty("expected").EnumerateArray())
            {
                var truck = db.Trucks.Single(t => t.Id == e.GetProperty("id").GetString());
                var s = TruckTotals.Compute(db, truck);
                Assert.Equal(e.GetProperty("itemCount").GetInt32(), s.ItemCount);
                Assert.Equal(Vectors.Dec(e.GetProperty("totalQty")), s.TotalQty);
                Assert.Equal(Vectors.Dec(e.GetProperty("itemsTotal")), s.ItemsTotal);
                Assert.Equal(Vectors.Dec(e.GetProperty("extraCosts")), s.ExtraCosts);
                Assert.Equal(Vectors.Dec(e.GetProperty("grandTotal")), s.GrandTotal);
            }
        }
    }
}
