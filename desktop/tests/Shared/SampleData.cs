using Makhzan.Core.Logic;
using Makhzan.Core.Model;

namespace Makhzan.Testing;

/// <summary>
/// بيانات عيّنة للاختبار (منتجات ومبيعات واقعية) — لا تُستعمل في التطبيق.
/// التواريخ تجريبية.
/// </summary>
public static class SampleData
{
    // الاسم، عدد القطع بالباليتة، سعر الشراء، سعر البيع، اللون، حد التنبيه
    private static readonly (string Name, int Pallet, int Buy, int Sell, string Color, int Min)[] ProductDefs =
    [
        ("بطل 500ml", 200, 833, 935, "#38bdf8", 50),
        ("بطل 420ml", 220, 808, 925, "#facc15", 200),
        ("بطل 330ml", 0, 1598, 1950, "#94a3b8", 0),
        ("بطل 1.5L سولاف", 140, 933, 1250, "#fb923c", 30),
        ("كاسة سولاف", 90, 1568, 2000, "#86efac", 20),
        ("دبة 15L", 50, 1598, 2125, "#cbd5e1", 0),
        ("كولا", 0, 8000, 8500, "#3b82f6", 0),
        ("كاسة ضفاف 2", 0, 1550, 1750, "#ea580c", 0),
        ("كاسة الضيف", 0, 1400, 1750, "#22c55e", 0),
        ("كاسة الاين", 90, 1350, 1750, "#ef4444", 0),
    ];

    private static readonly (string Product, TransactionType Type, int Qty, int Price)[] TransactionDefs =
    [
        ("بطل 500ml", TransactionType.Buy, 400, 833), ("بطل 500ml", TransactionType.Sell, 100, 935), ("بطل 500ml", TransactionType.Sell, 90, 925),
        ("بطل 420ml", TransactionType.Buy, 3960, 808), ("بطل 420ml", TransactionType.Sell, 355, 925), ("بطل 420ml", TransactionType.Sell, 320, 915), ("بطل 420ml", TransactionType.Sell, 440, 900),
        ("بطل 1.5L سولاف", TransactionType.Buy, 140, 933), ("بطل 1.5L سولاف", TransactionType.Sell, 40, 1250),
        ("كاسة سولاف", TransactionType.Buy, 90, 1568), ("كاسة سولاف", TransactionType.Sell, 45, 2000),
        ("دبة 15L", TransactionType.Buy, 100, 1598),
        ("كولا", TransactionType.Buy, 35, 8000), ("كولا", TransactionType.Sell, 35, 8500),
        ("كاسة الضيف", TransactionType.Buy, 317, 1400), ("كاسة الضيف", TransactionType.Sell, 317, 1750),
        ("كاسة الاين", TransactionType.Buy, 350, 1350), ("كاسة الاين", TransactionType.Sell, 25, 1750),
    ];

    /// <summary>يضيف البيانات التجريبية إلى قاعدة البيانات ويُرجع النسخة الجديدة.</summary>
    public static Database AddTo(Database db, long now, DateOnly? today = null)
    {
        var day = today ?? DateOnly.FromDateTime(DateTime.Today);
        var ids = new Dictionary<string, string>();
        var products = ProductDefs.Select(p =>
        {
            var id = Guid.NewGuid().ToString();
            ids[p.Name] = id;
            return new Product
            {
                Id = id, Name = p.Name, PerPallet = p.Pallet, BuyPrice = p.Buy, SellPrice = p.Sell,
                Color = p.Color, MinStock = p.Min, UpdatedAt = now,
            };
        });

        var transactions = TransactionDefs.Select((t, i) => new Transaction
        {
            Id = Guid.NewGuid().ToString(), Type = t.Type, ProductId = ids[t.Product], Qty = t.Qty, Price = t.Price,
            // تواريخ موزّعة على آخر أيام (المبيعات تبدأ من اليوم) فيظهر رسم النشاط ببيانات حيّة
            Date = t.Type == TransactionType.Buy ? day.AddDays(-(2 + ((i * 5) % 8))) : day.AddDays(-(((i - 1) % 12 + 12) % 12)),
            Party = t.Type == TransactionType.Buy ? "مورد تجريبي" : "زبون تجريبي", UpdatedAt = now + i,
        });

        return db with
        {
            Products = [.. db.Products, .. products],
            Transactions = [.. db.Transactions, .. transactions],
        };
    }

    /// <summary>زبائن وديون وتريلات تجريبية فوق <see cref="AddTo"/> (يلزم استدعاؤها بعده).</summary>
    public static Database AddCustomersAndTrucks(Database db, long now, DateOnly today)
    {
        var customers = new[]
        {
            new Customer { Id = "c-rafidain", Name = "مطعم الرافدين", Phone = "0770 123 4567", Area = "الكرادة", Category = "مطعم", OpeningBalance = 450000, OpeningDate = today.AddDays(-48), PaymentTermDays = 30, CreditLimit = 1_500_000, UpdatedAt = now },
            new Customer { Id = "c-baghdad", Name = "سوبرماركت بغداد", Phone = "0781 555 0102", Area = "المنصور", Category = "محل", PaymentTermDays = 15, UpdatedAt = now },
            new Customer { Id = "c-ahmed", Name = "أحمد الساعدي", Phone = "07901234567", Notes = "يدفع نهاية الشهر", OpeningBalance = 120000, OpeningDate = today.AddDays(-9), PaymentTermDays = 30, UpdatedAt = now },
            new Customer { Id = "c-noor", Name = "كافتريا النور", Area = "الجادرية", UpdatedAt = now },
        };
        var product = db.Products.First(p => p.Name == "بطل 500ml");
        var cup = db.Products.First(p => p.Name == "كاسة سولاف");
        var p420 = db.Products.First(p => p.Name == "بطل 420ml");
        var sells = new[]
        {
            new Transaction { Id = "s-1", Type = TransactionType.Sell, ProductId = product.Id, Qty = 30, Price = 935, Date = today.AddDays(-3), Party = "مطعم الرافدين", CustomerId = "c-rafidain", PaidAmount = 10000, ReceiptNo = "A-0001", UpdatedAt = now },
            new Transaction { Id = "s-2", Type = TransactionType.Sell, ProductId = cup.Id, Qty = 10, Price = 2000, Date = today.AddDays(-1), Party = "سوبرماركت بغداد", CustomerId = "c-baghdad", PaidAmount = 0, ReceiptNo = "A-0002", UpdatedAt = now },
            // مبيعات استنفدت بضاعة التريلة t-0 بشرائح أسعار مختلفة (FIFO: الأقدم أولاً)
            new Transaction { Id = "so-1", Type = TransactionType.Sell, ProductId = product.Id, Qty = 400, Price = 935, Date = today.AddDays(-33), Party = "زبون تجريبي", UpdatedAt = now },
            new Transaction { Id = "so-2", Type = TransactionType.Sell, ProductId = product.Id, Qty = 200, Price = 925, Date = today.AddDays(-24), Party = "زبون تجريبي", UpdatedAt = now },
            new Transaction { Id = "so-3", Type = TransactionType.Sell, ProductId = cup.Id, Qty = 120, Price = 2000, Date = today.AddDays(-26), Party = "زبون تجريبي", UpdatedAt = now },
            new Transaction { Id = "so-4", Type = TransactionType.Sell, ProductId = p420.Id, Qty = 600, Price = 925, Date = today.AddDays(-30), Party = "زبون تجريبي", UpdatedAt = now },
            new Transaction { Id = "so-5", Type = TransactionType.Sell, ProductId = p420.Id, Qty = 400, Price = 915, Date = today.AddDays(-22), Party = "زبون تجريبي", UpdatedAt = now },
        };
        var payments = new[]
        {
            new Payment { Id = "p-1", CustomerId = "c-rafidain", Amount = 200000, Kind = PaymentKind.Payment, Method = PaymentMethod.Cash, Date = today.AddDays(-12), ReceiptNo = "A-0003", UpdatedAt = now },
            new Payment { Id = "p-2", CustomerId = "c-ahmed", Amount = 20000, Kind = PaymentKind.Payment, Method = PaymentMethod.Transfer, Date = today.AddDays(-2), ReceiptNo = "A-0004", UpdatedAt = now },
        };
        var trucks = new[]
        {
            // تريلة منتهية (بِيعت كلها) اشتُريت قبل وصولها بيومين: لها تاريخ شراء مستقل وإيجار ومصروفات
            new Truck { Id = "t-0", TruckNo = "11", Plate = "بغداد 33214 ج", DriverName = "مصطفى جاسم", DriverPhone = "07712223344", Supplier = "معمل الينابيع", ArrivedOn = today.AddDays(-38), FreightCost = 130000, OtherCosts = 20000, Extra = new TruckExtra { PurchasedOn = today.AddDays(-40) }, UpdatedAt = now },
            new Truck { Id = "t-1", TruckNo = "12", Plate = "بغداد 45821 ك", DriverName = "حيدر علي", DriverPhone = "07705551234", Supplier = "معمل الينابيع", ArrivedOn = today.AddDays(-4), ArrivedTime = "08:30", FreightCost = 150000, OtherCosts = 25000, UpdatedAt = now },
            new Truck { Id = "t-2", TruckNo = "13", Plate = "بغداد 12987 ب", DriverName = "كرار حسن", Supplier = "معمل الينابيع", ArrivedOn = today.AddDays(-1), FreightCost = 120000, UpdatedAt = now },
        };
        var items = new[]
        {
            new Transaction { Id = "ti-0a", Type = TransactionType.Buy, ProductId = product.Id, Qty = 600, Price = 828, Date = today.AddDays(-40), Party = "معمل الينابيع", TruckId = "t-0", UpdatedAt = now },
            new Transaction { Id = "ti-0b", Type = TransactionType.Buy, ProductId = cup.Id, Qty = 120, Price = 1563, Date = today.AddDays(-40), Party = "معمل الينابيع", TruckId = "t-0", UpdatedAt = now },
            new Transaction { Id = "ti-0c", Type = TransactionType.Buy, ProductId = p420.Id, Qty = 1000, Price = 803, Date = today.AddDays(-40), Party = "معمل الينابيع", TruckId = "t-0", UpdatedAt = now },
            new Transaction { Id = "ti-1", Type = TransactionType.Buy, ProductId = product.Id, Qty = 200, Price = 833, Date = today.AddDays(-4), Party = "معمل الينابيع", TruckId = "t-1", UpdatedAt = now },
            new Transaction { Id = "ti-2", Type = TransactionType.Buy, ProductId = cup.Id, Qty = 90, Price = 1568, Date = today.AddDays(-4), Party = "معمل الينابيع", TruckId = "t-1", UpdatedAt = now },
            new Transaction { Id = "ti-3", Type = TransactionType.Buy, ProductId = product.Id, Qty = 300, Price = 833, Date = today.AddDays(-1), Party = "معمل الينابيع", TruckId = "t-2", UpdatedAt = now },
        };
        return db with
        {
            Customers = [.. db.Customers, .. customers],
            Transactions = [.. db.Transactions, .. sells, .. items],
            Payments = [.. db.Payments, .. payments],
            Trucks = [.. db.Trucks, .. trucks],
        };
    }
}
