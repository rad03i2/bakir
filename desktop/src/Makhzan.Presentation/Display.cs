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

    /// <summary>ok / low / out / none: يحدد لون الشارات في الواجهة.</summary>
    public static string StatusKind(StockStatus s) => s switch
    {
        StockStatus.Ok => "ok",
        StockStatus.Low => "low",
        StockStatus.Out or StockStatus.Negative => "out",
        _ => "none",
    };

    /// <summary>pos / neg / zero: يحدد لون الأرقام (أخضر/أحمر/عادي).</summary>
    public static string SignKind(decimal v) => Sign(v) switch { > 0 => "pos", < 0 => "neg", _ => "zero" };

    public static string TypeText(TransactionType t) => t == TransactionType.Buy ? "شراء" : "بيع";

    /// <summary>
    /// يجعل نصاً (تاريخ، وقت...) يُعرض من اليسار لليمين داخل جملة عربية. بدونه تنقلب مجموعات الأرقام:
    /// «2026-12-02» تصير «02-12-2026» لأن الأرقام بعد حرف عربي تُعامل كأرقام عربية والشرطة تفصلها (UAX#9).
    /// نستعمل علامتي LRM قبله وRLM بعده، لا العزل LRI/PDI، لأن محرك نصوص Avalonia (ويندوز) يتجاهل العزل،
    /// أما RLM بعده فيمنع اندماجه مع أي مقطع لاتيني يليه (يبقى الترتيب المنطقي عند القراءة من اليمين).
    /// </summary>
    public static string Ltr(string text) => "\u200E" + text + "\u200F";

    /// <summary>أول حرف أو رقم من الاسم (لصورة المنتج الرمزية): «بطل 500ml» ← «ب».</summary>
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

    /// <summary>مبلغ مع رمز العملة: «9,000 د.ع».</summary>
    public static string Money(decimal v) => Numbers.Format(v) + " " + Core.Model.Money.Symbol;

    /// <summary>اسم الدخول للعرض: البريد الداخلي للمشرفين بأسماء المستخدمين يُعرض اسماً فقط.</summary>
    public static string Login(string email)
    {
        var suffix = "@" + Core.Cloud.CloudConfig.UsernameDomain;
        return email.EndsWith(suffix, StringComparison.OrdinalIgnoreCase) ? email[..^suffix.Length] : email;
    }

    public static string Date(DateOnly d) => d.ToString("yyyy-MM-dd", System.Globalization.CultureInfo.InvariantCulture);

    /// <summary>عدد أيام بالعربية الصحيحة: «يوم واحد» و«يومان» و«5 أيام» و«25 يوماً».</summary>
    public static string Days(int n) => n switch
    {
        <= 0 => "أقل من يوم",
        1 => "يوم واحد",
        2 => "يومان",
        <= 10 => $"{Num(n)} أيام",
        _ => $"{Num(n)} يوماً",
    };
}
