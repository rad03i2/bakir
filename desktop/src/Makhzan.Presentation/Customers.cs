using System.Globalization;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;

namespace Makhzan.Presentation;

public enum CustomerSort
{
    /// <summary>الأكثر ديناً أولاً.</summary>
    Balance,

    /// <summary>الأكثر تأخراً عن السداد أولاً.</summary>
    Overdue,

    /// <summary>أبجدياً.</summary>
    Name,

    /// <summary>من لم يسدّد منذ أطول مدة أولاً (للمدينين).</summary>
    LastPayment,

    /// <summary>الأكثر مشتريات أولاً.</summary>
    Sales,

    /// <summary>الأحدث شراءً أولاً.</summary>
    Recent,
}

public enum CustomerFilter
{
    All,
    Debt,
    Overdue,
    Clear,
}

/// <summary>إحصاءات الديون في أعلى صفحة الزبائن.</summary>
public sealed record CustomerStats(decimal Receivable, int WithDebt, int Overdue, decimal CollectedThisMonth, int Total);

/// <summary>سطر زبون بقيم جاهزة للعرض. <see cref="Rank"/> ترتيبه بين المدينين بالرصيد (0 = بلا دين).</summary>
public sealed class CustomerItem(Customer customer, CustomerAccount account, int rank)
{
    public Customer Model { get; } = customer;
    public CustomerAccount Account { get; } = account;
    public int Rank { get; } = rank;

    public string Id => Model.Id;
    public string Name => Model.Name;
    public string Phone => Model.Phone;
    public bool HasPhone => Phone.Length > 0;
    public bool CanWhatsApp => Core.Logic.Phone.Normalize(Model.Phone).Length > 0 || Core.Logic.Phone.Normalize(Model.Phone2).Length > 0;
    public string Initial => Display.Initial(Model.Name);
    public string CustomerIcon => CustomerIcons.Key(Model.Category, Model.Name);
    public string RankText => Rank > 0 ? "#" + Rank.ToString(CultureInfo.InvariantCulture) : "";
    public bool HasRank => Rank > 0;
    public string BalanceText => Display.Num(Account.Balance);

    /// <summary>debt (يدين لنا) | credit (له رصيد عندنا) | zero.</summary>
    public string BalanceKind => Account.Balance > 0 ? "debt" : Account.Balance < 0 ? "credit" : "zero";

    /// <summary>لون الرقم: neg (دين، أحمر) | pos (رصيد له، أخضر) | zero.</summary>
    public string BalanceTag => Account.Balance > 0 ? "neg" : Account.Balance < 0 ? "pos" : "zero";

    /// <summary>نوع الشارة: out (متأخر) | low (مستحق) | ok (مسدَّد).</summary>
    public string BadgeKind => Account.OverdueDays > 0 ? "out" : Account.Balance > 0 ? "low" : "ok";

    public string OverdueText => Account.OverdueDays > 0 ? $"متأخر {Display.Num(Account.OverdueDays)} يوماً" : "";
    public bool IsOverdue => Account.OverdueDays > 0;

    /// <summary>overdue | due | clear: لون الشارة.</summary>
    public string DueKind => Account.OverdueDays > 0 ? "overdue" : Account.Balance > 0 ? "due" : "clear";

    public string DueText => Account.OverdueDays > 0 ? OverdueText : Account.Balance > 0 ? "مستحق" : Account.Balance < 0 ? "له رصيد" : "مسدَّد";

    public string LastPaymentText => Account.LastPaymentDate is { } d
        ? "آخر تسديد: " + Display.Ltr(Display.Date(d))
        : Account.Balance > 0 ? "لم يسدّد بعد" : "";

    public string TotalSalesText => Display.Num(Account.TotalSales);
    public string Sub => string.Join(" · ", new[] { Model.Phone, Model.Area, Model.Category }.Where(s => s.Length > 0));
}

/// <summary>قائمة الزبائن: بحث وفرز وترشيح وترتيب وإحصاءات. كلها مشتقة من الحركات (لا شيء مخزَّن).</summary>
public static class CustomerList
{
    public static bool Matches(Customer c, string query)
    {
        var q = query.Trim();
        return q.Length == 0
            || c.Name.Contains(q, StringComparison.OrdinalIgnoreCase)
            || c.Phone.Contains(q, StringComparison.Ordinal)
            || c.Phone2.Contains(q, StringComparison.Ordinal)
            || c.Area.Contains(q, StringComparison.OrdinalIgnoreCase)
            || c.Category.Contains(q, StringComparison.OrdinalIgnoreCase)
            || c.Notes.Contains(q, StringComparison.OrdinalIgnoreCase);
    }

    public static bool Passes(CustomerAccount a, CustomerFilter f) => f switch
    {
        CustomerFilter.Debt => a.Balance > 0,
        CustomerFilter.Overdue => a.OverdueDays > 0,
        CustomerFilter.Clear => a.Balance <= 0,
        _ => true,
    };

    /// <summary>الترتيب بين المدينين: 1 = أكبر دين. الزبون بلا دين يأخذ 0.</summary>
    public static Dictionary<string, int> Ranks(IReadOnlyCollection<(Customer C, CustomerAccount A)> all) =>
        all.Where(x => x.A.Balance > 0)
            .OrderByDescending(x => x.A.Balance).ThenBy(x => x.C.Name, StringComparer.Ordinal)
            .Select((x, i) => (x.C.Id, Rank: i + 1))
            .ToDictionary(x => x.Id, x => x.Rank, StringComparer.Ordinal);

    public static IReadOnlyList<CustomerItem> Rows(
        Database db, IReadOnlyDictionary<string, CustomerAccount> accounts, string query, CustomerSort sort, CustomerFilter filter)
    {
        var all = db.Customers.Where(c => !c.Deleted)
            .Select(c => (C: c, A: accounts.TryGetValue(c.Id, out var a) ? a : new CustomerAccount(c.Id, 0, 0, 0, 0, null, null, null, 0)))
            .ToList();
        var ranks = Ranks(all);
        IEnumerable<(Customer C, CustomerAccount A)> list = all.Where(x => Matches(x.C, query) && Passes(x.A, filter));
        list = sort switch
        {
            CustomerSort.Overdue => list.OrderByDescending(x => x.A.OverdueDays).ThenByDescending(x => x.A.Balance),
            CustomerSort.Name => list.OrderBy(x => x.C.Name, StringComparer.OrdinalIgnoreCase),
            CustomerSort.LastPayment => list.OrderByDescending(x => x.A.Balance > 0)
                .ThenBy(x => x.A.LastPaymentDate ?? DateOnly.MinValue).ThenByDescending(x => x.A.Balance),
            CustomerSort.Sales => list.OrderByDescending(x => x.A.TotalSales).ThenBy(x => x.C.Name, StringComparer.OrdinalIgnoreCase),
            CustomerSort.Recent => list.OrderByDescending(x => x.A.LastSaleDate ?? DateOnly.MinValue).ThenBy(x => x.C.Name, StringComparer.OrdinalIgnoreCase),
            _ => list.OrderByDescending(x => x.A.Balance).ThenBy(x => x.C.Name, StringComparer.OrdinalIgnoreCase),
        };
        return [.. list.Select(x => new CustomerItem(x.C, x.A, ranks.GetValueOrDefault(x.C.Id)))];
    }

    public static CustomerStats Stats(Database db, IReadOnlyDictionary<string, CustomerAccount> accounts, DateOnly today)
    {
        var active = db.Customers.Where(c => !c.Deleted).ToList();
        var ids = active.Select(c => c.Id).ToHashSet(StringComparer.Ordinal);
        decimal receivable = 0;
        var withDebt = 0;
        var overdue = 0;
        foreach (var c in active)
        {
            if (!accounts.TryGetValue(c.Id, out var a) || a.Balance <= 0)
            {
                continue;
            }

            receivable += a.Balance;
            withDebt++;
            if (a.OverdueDays > 0)
            {
                overdue++;
            }
        }

        var collected = db.Payments
            .Where(p => !p.Deleted && p.Kind == PaymentKind.Payment && ids.Contains(p.CustomerId) && p.Date.Year == today.Year && p.Date.Month == today.Month)
            .Sum(p => p.Amount);
        return new CustomerStats(Numbers.R2(receivable), withDebt, overdue, Numbers.R2(collected), active.Count);
    }
}

/// <summary>سطر في كشف حساب الزبون بقيم جاهزة للعرض.</summary>
public sealed class StatementItem(StatementRow row, Transaction? sale, Payment? payment, string productName)
{
    public StatementRow Row { get; } = row;
    public Transaction? Sale { get; } = sale;
    public Payment? Payment { get; } = payment;
    public string Kind => Row.Kind;
    public string DateText => Display.Ltr(Display.Date(Row.Date));

    public string Title => Row.Kind switch
    {
        "opening" => "دين سابق",
        "sale" => "بيع",
        "payment" => "تسديد",
        "discount" => "خصم",
        _ => "زيادة",
    };

    /// <summary>وصف قصير: للبيع «ماء × 10» وللتسديد طريقة الدفع والملاحظة.</summary>
    public string Detail => Row.Kind switch
    {
        "sale" when Sale is not null => $"{productName} × {Display.Num(Sale.Qty)}",
        "payment" when Payment is not null => string.Join(" · ", new[] { Receipts.MethodText(Payment.Method), Payment.Note }.Where(s => s.Length > 0)),
        _ when Payment is not null => Payment.Note,
        _ => "",
    };

    public string ReceiptNo => Sale?.ReceiptNo ?? Payment?.ReceiptNo ?? "";

    /// <summary>مدين (يزيد الدين): الباقي من البيع أو الدين السابق أو الزيادة.</summary>
    public string DebitText => Row.Debit > 0 ? Display.Num(Row.Debit) : "";

    public string CreditText => Row.Credit > 0 ? Display.Num(Row.Credit) : "";

    public string BalanceText => Display.Num(Row.Balance);
    public int BalanceSign => Display.Sign(Row.Balance);
    public string BalanceTag => Row.Balance > 0 ? "neg" : Row.Balance < 0 ? "pos" : "zero";
    public string KindTag => Row.Kind switch { "payment" => "pos", "discount" => "pos", "charge" => "neg", "sale" => "sell", "opening" => "neg", _ => "zero" };
    public string IconName => Row.Kind switch { "opening" => "notebook", "sale" => "arrow-up-right", "payment" => "hand-coins", "discount" => "percent", _ => "plus-circle" };

    /// <summary>ملخص السطر للبيع: «الإجمالي 10,000 · مدفوع 4,000».</summary>
    public string SaleSummary => Row.Kind == "sale" ? $"الإجمالي {Display.Num(Row.Total)} · مدفوع {Display.Num(Row.Paid)}" : "";

    public bool CanEdit => Row.Kind != "opening";
    public bool HasReceipt => Row.Kind != "opening";
}
