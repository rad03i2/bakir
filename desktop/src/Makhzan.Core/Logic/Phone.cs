namespace Makhzan.Core.Logic;

/// <summary>أرقام الهاتف وروابط واتساب. مطابق لـ <c>app.normalize_phone</c> في الخادم وللمرجع JavaScript.</summary>
public static class Phone
{
    /// <summary>
    /// رقم دولي بلا «+» (للعراق: 0770… و770… و+964… و00964… كلها ← 964770…). تُقبل الأرقام العربية والفارسية.
    /// النتيجة الفارغة = رقم غير صالح.
    /// </summary>
    private static string Digits(string? phone)
    {
        if (string.IsNullOrEmpty(phone))
        {
            return "";
        }

        var sb = new System.Text.StringBuilder(phone.Length);
        foreach (var c in phone)
        {
            switch (c)
            {
                case >= '0' and <= '9':
                    sb.Append(c);
                    break;
                case >= '٠' and <= '٩':
                    sb.Append((char)('0' + (c - '٠')));
                    break;
                case >= '۰' and <= '۹':
                    sb.Append((char)('0' + (c - '۰')));
                    break;
                default:
                    break;
            }
        }

        return sb.ToString();
    }

    public static string Local(string? phone)
    {
        var d = Digits(phone);
        var n = Normalize(d);
        return n.Length == 13 && n.StartsWith("9647", StringComparison.Ordinal) ? "0" + n[3..] : d;
    }

    public static string Normalize(string? phone)
    {
        var d = Digits(phone);
        if (d.Length == 0)
        {
            return "";
        }

        if (d.StartsWith("00", StringComparison.Ordinal))
        {
            d = d[2..];
        }

        if (d.StartsWith("9640", StringComparison.Ordinal))
        {
            d = "964" + d[4..];
        }
        else if (d.StartsWith("964", StringComparison.Ordinal))
        {
            // كما هو
        }
        else if (d.StartsWith('0'))
        {
            d = "964" + d[1..];
        }
        else if (d.StartsWith('7') && d.Length == 10)
        {
            d = "964" + d;
        }

        return d.Length is < 10 or > 15 ? "" : d;
    }

    /// <summary>رابط فتح محادثة واتساب بنص جاهز، أو فارغ إن كان الرقم غير صالح.</summary>
    public static string WaLink(string? phone, string text)
    {
        var n = Normalize(phone);
        return n.Length == 0 ? "" : $"https://wa.me/{n}?text={Uri.EscapeDataString(text)}";
    }
}
