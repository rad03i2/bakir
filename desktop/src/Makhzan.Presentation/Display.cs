using Makhzan.Core.Logic;
using Makhzan.Core.Model;

namespace Makhzan.Presentation;

/// <summary>تنسيقات العرض المشتركة بين كل الشاشات.</summary>
public static class Display
{
    public static string Num(decimal v) => Numbers.Format(v);

    public static string StatusText(StockStatus s) => s switch
    {
        StockStatus.Ok => "متوفر",
        StockStatus.Low => "قارب على النفاد",
        StockStatus.Out => "نفد",
        StockStatus.Negative => "خطأ: كمية سالبة",
        _ => "بدون حركة",
    };

    public static string TypeText(TransactionType t) => t == TransactionType.Buy ? "شراء" : "بيع";

    /// <summary>الإشارة: 1 موجب، -1 سالب، 0 صفر (لتلوين الأرقام).</summary>
    public static int Sign(decimal v) => Numbers.R2(v) switch { > 0 => 1, < 0 => -1, _ => 0 };

    public static string Date(DateOnly d) => d.ToString("yyyy-MM-dd", System.Globalization.CultureInfo.InvariantCulture);
}
