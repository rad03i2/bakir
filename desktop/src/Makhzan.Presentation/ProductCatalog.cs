using System.Globalization;
using System.Text.RegularExpressions;
using Makhzan.Core.Model;

namespace Makhzan.Presentation;

/// <summary>منتج مقترح جاهز داخل التطبيق (ليس سجلاً في القاعدة): يملأ محرر «منتج جديد» بضغطة.</summary>
public sealed record ProductSuggestion(string Name, string Unit = "قطعة", int PerPallet = 0)
{
    public string PerPalletText => PerPallet > 0 ? PerPallet.ToString(System.Globalization.CultureInfo.InvariantCulture) : "";
}

/// <summary>منتجات الماء والمشروبات المعتادة (من كتل التريلات الفعلية للعميل) + أيقونة المنتج بحسب اسمه. ≡ ProductCatalog.kt</summary>
public static partial class ProductCatalog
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
        new("كاسة 110 مل"),
        new("كاسة 180 مل"),
        new("كاسة 200 مل"),
        new("بطل 220 مل"),
        new("بطل 250 مل"),
        new("بطل زجاج 750 مل"),
        new("بطل 1 لتر"),
        new("دبة 5 لتر"),
        new("دبة 16.5 لتر"),
        new("دبة 17 لتر"),
        new("بيبسي 1.75 لتر"),
        new("سفن أب 1.25 لتر"),
        new("ميرندا برتقال"),
        new("كولا علبة"),
        new("بيبسي علبة"),
        new("ميرندا علبة"),
        new("سفن أب علبة"),
        new("كولا زجاج"),
        new("سفن أب زجاج"),
        new("عصير برتقال"),
    ];

    /// <summary>المقترحات التي لا يوجد منتج (غير محذوف) بالاسم نفسه.</summary>
    public static IReadOnlyList<ProductSuggestion> Available(IEnumerable<Product> products)
    {
        var taken = products.Where(p => !p.Deleted).Select(p => p.Name.Trim()).ToHashSet();
        return [.. Suggestions.Where(s => !taken.Contains(s.Name))];
    }

    public sealed record Photo(string Key);
    [GeneratedRegex(@"(?<![0-9.])([0-9]{1,5}(?:\.[0-9]{1,3})?)\s*(مليلتر|ملي\s*لتر|مللتر|مللي|ملي|مل|ml|لتر|ل|l)(?![a-z])", RegexOptions.CultureInvariant)]
    private static partial Regex Capacity();
    public static string? IconKey(string name) => Resolve(name)?.Key;

    public static Photo? Resolve(string name)
    {
        var n = string.Concat(name.ToLowerInvariant().Select(ch => char.IsDigit(ch) ? (char)('0' + (int)char.GetNumericValue(ch)) : ch))
            .Replace('٫', '.').Replace(',', '.').Replace('،', '.').Replace("ـ", "", StringComparison.Ordinal).Replace("ّ", "", StringComparison.Ordinal).Trim() + " ";
        bool Has(params string[] words) => words.Any(word => n.Contains(word, StringComparison.Ordinal));
        var cup = Has("كاسه", "كاسة", "كأس", "كاس", "كوب", "قدح", "أقداح", "اقداح", "cup");
        var can = Has("علبة", "علبه", "تنكه", "تنكة", "كانز", "كنز", "can");
        var glass = Has("قزاز", "زجاجي", "زجاج ", "glass");
        var orange = Has("ميرندا", "ميراند", "ميراندا", "مرندا", "فانتا", "mirinda", "fanta");
        var lime = Has("سفن", "سڤن", "سيفن", "سبرايت", "7up", "7 up", "sprite", "seven up");
        var blue = Has("بيبسي", "ببسي", "پپسي", "پيبسي", "pepsi");
        var cola = Has("كولا", "كوكا", "كوكه", "كوله", "cola", "coke");
        var softDrink = cola || Has("مشروب", "غازي");
        var juice = Has("عصير", "juice");
        var jug = Has("دبة", "دبه", "جالون", "غالون", "گالون", "كالون", "دبات", "جلكان", "عبوة كبيرة", "gallon");
        var water = Has("بطل", "قنينة", "قنينه", "زجاجة", "ماء", "مياه", "مي ", "عبوة", "عبوه", "water", "سولاف", "سلسل", "ئاڤا", "آفا");
        if (cup) return new("cup");
        if (juice) return new("juice");
        if (can && orange) return new("orangecan");
        if (can && lime) return new("greencan");
        if (can && blue) return new("bluecan");
        if (can && softDrink) return new("redcan");
        if (glass && lime) return new("glasslime");
        if (glass && orange) return new("juice");
        if (glass && (blue || softDrink)) return new("glasscola");
        if (orange) return new("orange");
        if (lime) return new("lime");
        if (blue) return new("pepsi");
        if (cola) return new("redcan");
        if (softDrink) return new("cola");
        var match = Capacity().Match(n);
        var number = match.Groups[1].Value;
        var litres = match.Groups[2].Value.FirstOrDefault() is 'ل' or 'l';
        _ = decimal.TryParse(number, NumberStyles.AllowDecimalPoint, CultureInfo.InvariantCulture, out var size);
        var ml = size * (litres ? 1000 : 1);
        if (!jug && !water && !(ml > 0 && char.IsDigit(n[0]))) return null;
        var key = ml switch
        {
            _ when glass => "glasswater",
            >= 15000 => "cooler",
            0 when jug => "cooler",
            >= 3000 => "handle",
            _ when jug => "handle",
            >= 1000 => "family",
            0 => "classic",
            <= 250 => "mini",
            <= 350 => "short",
            <= 450 => "spiral",
            _ => "classic",
        };
        return new(key);
    }
}
