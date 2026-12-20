namespace Makhzan.Presentation;

public static class CustomerIcons
{
    public static string Key(string category, string name)
    {
        var selected = Match(category);
        return selected is null or "customer-market" ? Match(name) ?? selected ?? "customer-person" : selected;
    }

    private static string? Match(string text)
    {
        bool Has(params string[] words) => words.Any(word => text.Contains(word, StringComparison.OrdinalIgnoreCase));
        if (Has("شيخانة", "شيخانه", "شايخانة", "شايخانه", "چايخانة", "چايخانه")) return "customer-tea";
        if (Has("كافتيريا", "كافتريا", "كافيتيريا", "كافيه", "كافي", "مقهى", "قهوة")) return "customer-cafe";
        if (Has("تدريب", "جيم", "كمال", "لياقة", "نادي رياضي")) return "customer-gym";
        if (Has("ملعب", "كرة قدم")) return "customer-field";
        if (Has("مسبح", "سباحة")) return "customer-pool";
        if (Has("مطعم", "مأكولات", "معلي", "مشويات", "معمل اكل")) return "customer-restaurant";
        if (Has("قاعة", "مناسبات")) return "customer-hall";
        if (Has("سوبر", "هايبر", "ماركت")) return "customer-supermarket";
        if (Has("جملة")) return "customer-wholesale";
        if (Has("اسواق", "أسواق", "سوق")) return "customer-basket";
        if (Has("سيارات", "سياره", "سيارة", "صيانة", "غسيل")) return "customer-car";
        if (Has("معمل", "مصنع", "مخزن")) return "customer-factory";
        if (Has("بقالة", "محل")) return "customer-market";
        return null;
    }
}
