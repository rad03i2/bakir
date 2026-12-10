using Makhzan.Core.Model;

namespace Makhzan.Presentation;

/// <summary>منتج مقترح جاهز داخل التطبيق (ليس سجلاً في القاعدة): يملأ محرر «منتج جديد» بضغطة.</summary>
public sealed record ProductSuggestion(string Name, string Unit = "قطعة", int PerPallet = 0)
{
    public string PerPalletText => PerPallet > 0 ? PerPallet.ToString(System.Globalization.CultureInfo.InvariantCulture) : "";
}

/// <summary>منتجات الماء والمشروبات المعتادة (من كتل التريلات الفعلية للعميل) + أيقونة المنتج بحسب اسمه. ≡ ProductCatalog.kt</summary>
public static class ProductCatalog
{
    public static IReadOnlyList<ProductSuggestion> Suggestions { get; } =
    [
        new("بطل 500ml", PerPallet: 200),
        new("بطل 420ml", PerPallet: 220),
        new("بطل 330ml", PerPallet: 143),
        new("بطل 1.5L سولاف", PerPallet: 140),
        new("كاسة سولاف", PerPallet: 90),
        new("دبة 15L"),
        new("كولا 2", PerPallet: 50),
        new("كولا"),
        new("كاسة ضفاف 2"),
        new("كاسة الضيف", PerPallet: 75),
        new("كاسة الابن"),
    ];

    /// <summary>المقترحات التي لا يوجد منتج (غير محذوف) بالاسم نفسه.</summary>
    public static IReadOnlyList<ProductSuggestion> Available(IEnumerable<Product> products)
    {
        var taken = products.Where(p => !p.Deleted).Select(p => p.Name.Trim()).ToHashSet();
        return [.. Suggestions.Where(s => !taken.Contains(s.Name))];
    }

    private static readonly (string[] Words, string Key)[] Rules =
    [
        (["دبة", "دبه", "جالون", "غالون", "15L"], "water-bottle-large"),
        (["كاسة", "كاسه", "كأس", "كاس"], "glass-cup"),
        (["كولا", "بيبسي", "ببسي", "سفن", "عصير", "مشروب", "غازي"], "local-drink"),
        (["بطل", "بطلة", "قنينة", "زجاجة", "ماء", "مياه"], "water-bottle"),
    ];

    /// <summary>مفتاح أيقونة المنتج (water-bottle، water-bottle-large، glass-cup، local-drink) أو null ← يُعرض الحرف الأول.</summary>
    public static string? IconKey(string name)
    {
        foreach (var (words, key) in Rules)
        {
            if (words.Any(w => name.Contains(w, StringComparison.OrdinalIgnoreCase)))
            {
                return key;
            }
        }

        return null;
    }
}
