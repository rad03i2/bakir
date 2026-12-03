using Makhzan.Core.Model;

namespace Makhzan.Core.Logic;

public sealed record SaleReceipt(
    string Shop, string ReceiptNo, string Date, string CustomerName, string ProductName, string Unit,
    decimal Qty, decimal Price, decimal Total, decimal Paid, decimal? Balance, string Footer, string Currency);

public sealed record PaymentReceipt(
    string Shop, string ReceiptNo, string Date, string CustomerName, PaymentKind Kind, PaymentMethod Method,
    decimal Amount, string Note, decimal? Balance, string Footer, string Currency);

/// <summary>نصوص الوصولات والتذكيرات (تُرسل واتساب أو تُشارَك). مطابقة تماماً للمرجع JavaScript.</summary>
public static class Receipts
{
    private const string Rule = "━━━━━━━━━━";

    /// <summary>مبلغ للعرض: صحيح بفواصل آلاف، وغيره بخانتين ثابتتين (مثل نص التذكير في الخادم).</summary>
    public static string Money(decimal v)
    {
        var r = Numbers.R2(v);
        var neg = r < 0;
        var a = Math.Abs(r);
        var s = a == decimal.Truncate(a)
            ? a.ToString("#,##0", System.Globalization.CultureInfo.InvariantCulture)
            : a.ToString("#,##0.00", System.Globalization.CultureInfo.InvariantCulture);
        return (neg ? "-" : "") + s;
    }

    /// <summary>قالب التذكير: {name} {amount} {currency} {shop} {days}.</summary>
    public static string RenderTemplate(string template, string name, string amount, string currency, string shop, int days) =>
        template.Replace("{name}", name, StringComparison.Ordinal).Replace("{amount}", amount, StringComparison.Ordinal)
            .Replace("{currency}", currency, StringComparison.Ordinal).Replace("{shop}", shop, StringComparison.Ordinal)
            .Replace("{days}", days.ToString(System.Globalization.CultureInfo.InvariantCulture), StringComparison.Ordinal);

    public static string MethodText(PaymentMethod m) => m switch
    {
        PaymentMethod.Cash => "نقداً",
        PaymentMethod.Transfer => "تحويل",
        PaymentMethod.Check => "صك",
        _ => "أخرى",
    };

    public static string SaleText(SaleReceipt r)
    {
        var c = r.Currency;
        return Join(
            $"*{r.Shop}*",
            r.ReceiptNo.Length > 0 ? $"وصل بيع رقم {r.ReceiptNo}" : "وصل بيع",
            $"التاريخ: {r.Date}",
            r.CustomerName.Length > 0 ? $"الزبون: {r.CustomerName}" : "",
            Rule,
            r.ProductName,
            $"{Money(r.Qty)} {r.Unit} × {Money(r.Price)} = {Money(r.Total)} {c}",
            Rule,
            $"الإجمالي: {Money(r.Total)} {c}",
            $"المدفوع: {Money(r.Paid)} {c}",
            $"المتبقي: {Money(r.Total - r.Paid)} {c}",
            r.Balance is { } b ? $"رصيدكم الحالي: {Money(b)} {c}" : "",
            r.Footer);
    }

    public static string PaymentText(PaymentReceipt r)
    {
        var c = r.Currency;
        var title = r.Kind switch { PaymentKind.Discount => "وصل خصم", PaymentKind.Charge => "إشعار زيادة", _ => "وصل قبض" };
        var label = r.Kind switch { PaymentKind.Discount => "مبلغ الخصم", PaymentKind.Charge => "مبلغ الزيادة", _ => "المبلغ المقبوض" };
        return Join(
            $"*{r.Shop}*",
            r.ReceiptNo.Length > 0 ? $"{title} رقم {r.ReceiptNo}" : title,
            $"التاريخ: {r.Date}",
            r.CustomerName.Length > 0 ? $"الزبون: {r.CustomerName}" : "",
            Rule,
            $"{label}: {Money(r.Amount)} {c}",
            r.Kind == PaymentKind.Payment ? $"طريقة الدفع: {MethodText(r.Method)}" : "",
            r.Note.Length > 0 ? $"ملاحظة: {r.Note}" : "",
            Rule,
            r.Balance is { } b ? $"رصيدكم الآن: {Money(b)} {c}" : "",
            r.Footer);
    }

    private static string Join(params string[] lines) => string.Join('\n', lines.Where(l => l.Length > 0));
}
