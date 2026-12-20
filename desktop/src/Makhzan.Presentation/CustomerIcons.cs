namespace Makhzan.Presentation;
public static class CustomerIcons
{
    public static string Key(string category, string name) => Match(category) ?? Match(name) ?? "customer-person";

    private static string? Match(string text)
    {
        if (text.Contains("كافتيريا", StringComparison.OrdinalIgnoreCase) || text.Contains("كافيه", StringComparison.OrdinalIgnoreCase) || text.Contains("مقهى", StringComparison.OrdinalIgnoreCase) || text.Contains("شيخانة", StringComparison.OrdinalIgnoreCase) || text.Contains("شايخانة", StringComparison.OrdinalIgnoreCase) || text.Contains("چايخانة", StringComparison.OrdinalIgnoreCase) || text.Contains("قهوة", StringComparison.OrdinalIgnoreCase)) return "customer-cafe";
        if (text.Contains("تدريب", StringComparison.OrdinalIgnoreCase) || text.Contains("جيم", StringComparison.OrdinalIgnoreCase) || text.Contains("كمال", StringComparison.OrdinalIgnoreCase) || text.Contains("لياقة", StringComparison.OrdinalIgnoreCase) || text.Contains("نادي رياضي", StringComparison.OrdinalIgnoreCase)) return "customer-gym";
        if (text.Contains("ملعب", StringComparison.OrdinalIgnoreCase) || text.Contains("كرة قدم", StringComparison.OrdinalIgnoreCase)) return "customer-field";
        if (text.Contains("مسبح", StringComparison.OrdinalIgnoreCase) || text.Contains("سباحة", StringComparison.OrdinalIgnoreCase)) return "customer-pool";
        if (text.Contains("مطعم", StringComparison.OrdinalIgnoreCase) || text.Contains("مأكولات", StringComparison.OrdinalIgnoreCase) || text.Contains("معلي", StringComparison.OrdinalIgnoreCase) || text.Contains("مشويات", StringComparison.OrdinalIgnoreCase) || text.Contains("معمل اكل", StringComparison.OrdinalIgnoreCase)) return "customer-restaurant";
        if (text.Contains("قاعة", StringComparison.OrdinalIgnoreCase) || text.Contains("مناسبات", StringComparison.OrdinalIgnoreCase)) return "customer-hall";
        if (text.Contains("سوبر", StringComparison.OrdinalIgnoreCase) || text.Contains("ماركت", StringComparison.OrdinalIgnoreCase) || text.Contains("اسواق", StringComparison.OrdinalIgnoreCase) || text.Contains("أسواق", StringComparison.OrdinalIgnoreCase) || text.Contains("سوق", StringComparison.OrdinalIgnoreCase) || text.Contains("جملة", StringComparison.OrdinalIgnoreCase) || text.Contains("بقالة", StringComparison.OrdinalIgnoreCase) || text.Contains("محل", StringComparison.OrdinalIgnoreCase)) return "customer-market";
        if (text.Contains("سيارات", StringComparison.OrdinalIgnoreCase) || text.Contains("سياره", StringComparison.OrdinalIgnoreCase) || text.Contains("سيارة", StringComparison.OrdinalIgnoreCase) || text.Contains("صيانة", StringComparison.OrdinalIgnoreCase) || text.Contains("غسيل", StringComparison.OrdinalIgnoreCase)) return "customer-car";
        if (text.Contains("معمل", StringComparison.OrdinalIgnoreCase) || text.Contains("مصنع", StringComparison.OrdinalIgnoreCase) || text.Contains("مخزن", StringComparison.OrdinalIgnoreCase)) return "customer-factory";
        return null;
    }
}
