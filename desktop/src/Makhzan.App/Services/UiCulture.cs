using System.Globalization;

namespace Makhzan.App.Services;

/// <summary>
/// ثقافة الواجهة: أسماء الأشهر والأيام بالعربية (يحتاجها التقويم)، مع إبقاء الأرقام والفواصل بصيغتها الثابتة
/// (2026 لا ٢٠٢٦، والنقطة فاصل عشري) حتى لا يتأثر أي تنسيق أو تحليل للأرقام والتواريخ في بقية البرنامج.
/// </summary>
internal static class UiCulture
{
    public static void Apply()
    {
        CultureInfo culture;
        try
        {
            culture = (CultureInfo)CultureInfo.CreateSpecificCulture("ar-IQ").Clone();
        }
        catch (CultureNotFoundException)
        {
            return; // جهاز بلا بيانات ثقافات: تبقى الافتراضية
        }

        culture.NumberFormat = (NumberFormatInfo)CultureInfo.InvariantCulture.NumberFormat.Clone();
        CultureInfo.DefaultThreadCurrentCulture = culture;
        CultureInfo.CurrentCulture = culture;
    }
}
