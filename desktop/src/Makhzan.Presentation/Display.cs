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

    /// <summary>
    /// يعزل نصاً (تاريخ، نسبة...) كي يُعرض من اليسار لليمين داخل جملة عربية. بدونه تنقلب مجموعات الأرقام:
    /// «2026-12-02» تصير «02-12-2026» لأن الأرقام بعد حرف عربي تُعامل كأرقام عربية والشرطة تفصلها (UAX#9).
    /// </summary>
    public static string Ltr(string text) => "\u2066" + text + "\u2069";

    /// <summary>أول حرف أو رقم من الاسم (لصورة الصنف الرمزية): «بطل 500ml» ← «ب».</summary>
    public static string Initial(string name)
    {
        foreach (var c in name.Trim())
        {
            if (char.IsLetterOrDigit(c))
            {
                return c.ToString();
            }
        }

        return "؟";
    }

    /// <summary>الإشارة: 1 موجب، -1 سالب، 0 صفر (لتلوين الأرقام).</summary>
    public static int Sign(decimal v) => Numbers.R2(v) switch { > 0 => 1, < 0 => -1, _ => 0 };

    public static string Date(DateOnly d) => d.ToString("yyyy-MM-dd", System.Globalization.CultureInfo.InvariantCulture);
}
