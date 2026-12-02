using System.Globalization;
using System.Text.RegularExpressions;

namespace Makhzan.Core.Logic;

/// <summary>أدوات الأرقام: التقريب والتنسيق والقراءة (تقبل الأرقام العربية).</summary>
public static partial class Numbers
{
    private static readonly CultureInfo Inv = CultureInfo.InvariantCulture;

    /// <summary>تقريب لخانتين عشريتين (نصف يُقرَّب للأعلى، مطابقاً لسلوك JavaScript المرجعي).</summary>
    public static decimal R2(decimal value) => Math.Floor((value * 100m) + 0.5m) / 100m;

    /// <summary>تنسيق للعرض: فواصل آلاف وأرقام لاتينية كما في ملف الإكسل (مثال: 1,234,567).</summary>
    public static string Format(decimal value, int maxFraction = 2)
    {
        var v = Math.Round(R2(value), Math.Clamp(maxFraction, 0, 2), MidpointRounding.AwayFromZero);
        var fmt = maxFraction <= 0 ? "#,##0" : "#,##0." + new string('#', Math.Min(maxFraction, 2));
        return v.ToString(fmt, Inv);
    }

    /// <summary>تنسيق عدد بخانتين ثابتتين (للباليتات: 0.50).</summary>
    public static string Fixed2(decimal value) => R2(value).ToString("0.00", Inv);

    /// <summary>نص عادي بلا فواصل وبلا أصفار زائدة (لملفات CSV).</summary>
    public static string Plain(decimal value) => value.ToString("0.############################", Inv);

    /// <summary>
    /// يحوّل نصاً إلى رقم: يقبل الأرقام العربية (٠-٩) والفارسية (۰-۹) وفاصل الآلاف (، ٬ ,)
    /// والفاصلة العشرية العربية (٫). النص غير الرقمي يعطي 0 (كما parseFloat).
    /// </summary>
    public static decimal Parse(string? text)
    {
        if (string.IsNullOrWhiteSpace(text))
        {
            return 0m;
        }

        var chars = new List<char>(text.Length);
        foreach (var c in text)
        {
            switch (c)
            {
                case >= '٠' and <= '٩':
                    chars.Add((char)('0' + (c - '٠')));
                    break;
                case >= '۰' and <= '۹':
                    chars.Add((char)('0' + (c - '۰')));
                    break;
                case '٫': // ٫
                    chars.Add('.');
                    break;
                case '٬' or ',' or '،': // ٬ , ،
                    break;
                default:
                    if (!char.IsWhiteSpace(c))
                    {
                        chars.Add(c);
                    }

                    break;
            }
        }

        var m = LeadingNumber().Match(new string([.. chars]));
        return m.Success && decimal.TryParse(m.Value, NumberStyles.Float, Inv, out var d) ? d : 0m;
    }

    [GeneratedRegex(@"^[+-]?(\d+(\.\d*)?|\.\d+)")]
    private static partial Regex LeadingNumber();
}
