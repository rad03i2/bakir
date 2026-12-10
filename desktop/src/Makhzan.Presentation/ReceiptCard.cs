using Makhzan.Core.Logic;
using Makhzan.Core.Model;

namespace Makhzan.Presentation;

/// <summary>سطر «عنوان: قيمة» في بطاقة الوصل.</summary>
public sealed record ReceiptLine(string Label, string Value, bool Strong = false);

/// <summary>قيد في كشف الحساب (التاريخ، النوع، المبلغ؛ <paramref name="Credit"/> = تخفيض للدين: تسديد أو خصم).</summary>
public sealed record ReceiptEntry(string Date, string Title, string Amount, bool Credit);

/// <summary>
/// محتوى «وصل الصورة» (بيع/قبض/تذكير/كشف حساب) المشترك بين التطبيقين؛ كل منصة ترسمه بخطها وألوانها (Canvas في أندرويد، Avalonia في ويندوز).
/// Kind: sale | payment | discount | charge | reminder | statement. HighlightTone: neg (دين) | pos (لا دين). ≡ ReceiptCard.kt
/// </summary>
public sealed record ReceiptCard(
    string Brand, string Title, string Kind, string Number, string Date, string Customer, string Code,
    IReadOnlyList<ReceiptLine> Lines, IReadOnlyList<ReceiptEntry> Entries,
    string HighlightLabel, string HighlightValue, string HighlightTone, string Footer)
{
    public bool HasHighlight => HighlightValue.Length > 0;

    public bool IsPositive => HighlightTone == "pos";
}

public static class ReceiptBrand
{
    public const string Name = "مخزن آفا";

    /// <summary>اسم الواجهة: اسم المحل من الخادم، وإن كان الاسم الافتراضي العام («المخزن») أو فارغاً فالعلامة «مخزن آفا».</summary>
    public static string For(string shopName) => shopName.Trim() is { Length: > 0 } s && s != "المخزن" ? s : Name;
}

public static class ReceiptCards
{
    private const string Closing = "شكراً لتعاملكم";
    private const int StatementRows = 12;

    /// <summary>رمز حساب الزبون القصير للكشف: أول 6 خانات من المعرّف بحروف كبيرة.</summary>
    public static string CustomerCode(string id) => new([.. id.Where(char.IsLetterOrDigit).Take(6).Select(char.ToUpperInvariant)]);

    private static string Tone(decimal balance) => balance > 0 ? "neg" : "pos";

    private static string M(decimal v) => Receipts.Money(v) + " " + Money.Symbol;

    public static ReceiptCard Sale(string brand, Transaction tx, string customerName, string productName, string unit, decimal? balance, string footer)
    {
        var remaining = tx.RoundedTotal - tx.Paid;
        List<ReceiptLine> lines =
        [
            new("المنتج", productName),
            new("الكمية", (Receipts.Money(tx.Qty) + " " + unit).Trim()),
            new("السعر", M(tx.Price)),
            new("الإجمالي", M(tx.RoundedTotal), true),
            new("المدفوع", M(tx.Paid)),
        ];
        if (balance is { } b)
        {
            lines.Add(new("رصيدكم الحالي", M(b)));
        }

        return new(brand, "وصل بيع", "sale", tx.ReceiptNo, Display.Date(tx.Date), customerName, "", lines, [], "المتبقي من هذا الوصل", M(remaining), Tone(remaining), footer);
    }

    public static ReceiptCard Payment(string brand, Payment p, string customerName, decimal? balance, string footer)
    {
        var title = p.Kind switch { PaymentKind.Discount => "وصل خصم", PaymentKind.Charge => "إشعار زيادة", _ => "وصل قبض" };
        var label = p.Kind switch { PaymentKind.Discount => "مبلغ الخصم", PaymentKind.Charge => "مبلغ الزيادة", _ => "المبلغ المقبوض" };
        List<ReceiptLine> lines = [new(label, M(p.Amount), true)];
        if (p.Kind == PaymentKind.Payment)
        {
            lines.Add(new("طريقة الدفع", Receipts.MethodText(p.Method)));
        }

        if (p.Note.Length > 0)
        {
            lines.Add(new("ملاحظة", p.Note));
        }

        var kind = p.Kind switch { PaymentKind.Discount => "discount", PaymentKind.Charge => "charge", _ => "payment" };
        return new(brand, title, kind, p.ReceiptNo, Display.Date(p.Date), customerName, "", lines, [],
            balance is null ? "" : "رصيدكم المتبقي", balance is { } v ? M(v) : "", balance is { } t ? Tone(t) : "pos", footer);
    }

    public static ReceiptCard Reminder(string brand, Customer c, decimal balance, int overdueDays, DateOnly today)
    {
        IReadOnlyList<ReceiptLine> lines = overdueDays > 0 ? [new("مدة التأخير", Display.Days(overdueDays))] : [];
        return new(brand, "تذكير بالدين", "reminder", "", Display.Date(today), c.Name, "", lines, [], "المبلغ المستحق", M(balance), Tone(balance), Closing);
    }

    public static ReceiptCard Statement(string brand, Database db, Customer c, decimal balance, DateOnly today)
    {
        var entries = CustomerAccounts.Statement(db, c).TakeLast(StatementRows).Select(r =>
        {
            var title = r.Kind switch { "opening" => "دين سابق", "sale" => "بيع", "payment" => "تسديد", "discount" => "خصم", _ => "زيادة" };
            return r.Debit > 0
                ? new ReceiptEntry(Display.Date(r.Date), title, "+" + Receipts.Money(r.Debit), false)
                : new ReceiptEntry(Display.Date(r.Date), title, "−" + Receipts.Money(r.Credit), true);
        }).ToList();
        return new(brand, "كشف حساب", "statement", "", Display.Date(today), c.Name, CustomerCode(c.Id), [], entries, "الرصيد الحالي", M(balance), Tone(balance), Closing);
    }
}
