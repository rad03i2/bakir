using Makhzan.Core.Model;

namespace Makhzan.Core.Logic;

/// <summary>
/// بيانات تجريبية مأخوذة من نموذج الإكسل الذي أرسله العميل — لتجربة البرنامج والتحقق من الحسابات.
/// التواريخ تجريبية.
/// </summary>
public static class DemoData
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
}
