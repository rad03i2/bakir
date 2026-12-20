using Makhzan.Core.Model;
using Makhzan.Core.Logic;

namespace Makhzan.Presentation;

public sealed record FollowUpRow(Customer Customer, decimal Balance, decimal Overdue, int Age, int LateDays, OutboundMessage? Sent)
{
    public int Bucket => Age >= 90 ? 4 : Age >= 60 ? 3 : Age >= 30 ? 2 : 1;
    public string Name => Customer.Name;
    public string Phone => Customer.Phone.Length > 0 ? Customer.Phone : Customer.Phone2;
    public string Category => Customer.Category;
    public string Icon => CustomerIcons.Key(Customer.Category, Customer.Name);
    public string BalanceText => Display.Num(Balance) + " د.ع";
    public string OverdueText => Display.Num(Overdue) + " د.ع";
    public string AgeText => $"{Age} يوم";
    public string LateText => LateDays > 0 ? $"تجاوز المهلة بـ {LateDays} يوم" : "ضمن المهلة";
    public string SentText => Sent is null ? "" : "تم الإرسال";
}

public static class FollowUp
{
    public static IReadOnlyList<FollowUpRow> Rows(AppModel app)
    {
        if (!app.Access.CanFollowUp) return [];
        var db = app.Db;
        var today = app.Clock.Today;
        var sales = db.Transactions.Where(t => t.Type == TransactionType.Sell && t.CustomerId is not null).ToLookup(t => t.CustomerId);
        var payments = db.Payments.ToLookup(p => p.CustomerId);
        var messages = db.Messages.Where(m => !m.Deleted && m.Status == "sent" && (m.Kind is "reminder" or "statement")).ToLookup(m => m.CustomerId);
        List<FollowUpRow> result = [];
        foreach (var c in db.Customers.Where(c => !c.Deleted))
        {
            var account = app.AccountOf(c.Id);
            if (!account.HasDebt || account.OldestUnpaidDate is not { } oldest) continue;
            var age = Math.Max(0, today.DayNumber - oldest.DayNumber);
            if (account.OverdueDays == 0 && age < 30) continue;
            bool Late(DateOnly date) => date.AddDays(c.PaymentTermDays) < today;
            var tx = sales[c.Id];
            var pay = payments[c.Id];
            var due = (Late(c.OpeningDate ?? today) ? c.OpeningBalance : 0)
                + tx.Where(t => !t.Deleted && Late(t.Date)).Sum(t => Math.Max(0, t.Remaining))
                + pay.Where(p => !p.Deleted && p.Kind == PaymentKind.Charge && Late(p.Date)).Sum(p => p.Amount);
            var credits = pay.Where(p => !p.Deleted && p.Kind != PaymentKind.Charge).Sum(p => p.Amount);
            var lastChange = Math.Max(c.UpdatedAt, Math.Max(tx.Select(t => t.UpdatedAt).DefaultIfEmpty().Max(), pay.Select(p => p.UpdatedAt).DefaultIfEmpty().Max()));
            var sent = messages[c.Id].Where(m => m.UpdatedAt >= lastChange && m.BalanceSnapshot == account.Balance).MaxBy(m => m.UpdatedAt);
            result.Add(new(c, account.Balance, Math.Min(account.Balance, Math.Max(0, due - credits)), age, account.OverdueDays, sent));
        }
        return [.. result.OrderByDescending(r => r.LateDays).ThenByDescending(r => r.Age).ThenByDescending(r => r.Balance)];
    }
}
