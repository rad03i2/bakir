using System.Text.RegularExpressions;
using Makhzan.Core.Cloud;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;

namespace Makhzan.Presentation;

public sealed record ExpenseDraft(string? Id, string Description, string Amount, bool Removed = false);
public sealed record ExpenseResult(Database? Database, string? Error);

public static partial class TruckExpenses
{
    // OtherCosts stays the single total used by all existing reports and older clients.
    public static IReadOnlyList<TruckExpense> Visible(Truck truck) =>
        truck.Extra.Expenses is not { Count: > 0 } && truck.OtherCosts > 0
            ? [new TruckExpense("legacy", "مصروفات سابقة", truck.OtherCosts, 0)]
            : [.. (truck.Extra.Expenses ?? []).Where(e => !e.Deleted)];

    public static bool CanEdit(Access access) => access.CanViewTrucks && access.CanEditTrucks && access.CanSeeFinance;

    [GeneratedRegex(@"^(?:[0-9٠-٩۰-۹]+|[0-9٠-٩۰-۹]{1,3}(?:[,٬،][0-9٠-٩۰-۹]{3})+)(?:[.٫][0-9٠-٩۰-۹]{1,2})?$")]
    private static partial Regex Money();

    public static decimal ParseAmount(string text)
    {
        var s = text.Trim();
        if (s.Length > 24 || !Money().IsMatch(s)) return 0;
        var amount = Numbers.Parse(s);
        return amount is > 0 and <= 999_999_999_999.99m ? amount : 0;
    }

    public static ExpenseResult Apply(Database db, Access access, Truck initial, IReadOnlyList<ExpenseDraft> drafts, long now)
    {
        var truck = db.Trucks.FirstOrDefault(x => x.Id == initial.Id && !x.Deleted);
        if (truck is null || !CanEdit(access)) return new(null, "لا يمكن تعديل مصروفات هذه التريلة");
        var rows = Visible(truck);
        const string stale = "تغيّرت المصروفات على جهاز آخر، افتح المصروفات من جديد";
        if (!rows.SequenceEqual(Visible(initial))) return new(null, stale);
        if (rows.Count == 0 && drafts.Count == 0) return new(null, "أضف مصروفاً واحداً على الأقل");
        var old = rows.ToDictionary(x => x.Id, StringComparer.Ordinal);
        var stamp = Math.Max(now, truck.UpdatedAt + 1);
        var saved = (truck.Extra.Expenses ?? []).Where(e => e.Deleted).ToList();
        for (var i = 0; i < drafts.Count; ++i)
        {
            var draft = drafts[i];
            TruckExpense? previous = null;
            if (draft.Id is not null && !old.Remove(draft.Id, out previous)) return new(null, stale);
            if (draft.Removed)
            {
                if (previous is not null) saved.Add(previous with { Deleted = true, UpdatedAt = stamp });
                continue;
            }
            var description = draft.Description.Trim();
            if (description.Length is 0 or > 160) return new(null, $"المصروف {i + 1} يحتاج وصفاً من 1 إلى 160 حرفاً");
            var amount = ParseAmount(draft.Amount);
            if (amount <= 0) return new(null, $"اكتب مبلغاً صحيحاً أكبر من صفر للمصروف {i + 1}");
            saved.Add(previous is not null && previous.Description == description && previous.Amount == amount
                ? previous : new TruckExpense(draft.Id ?? Guid.NewGuid().ToString(), description, amount, stamp));
        }
        if (old.Count > 0) return new(null, stale);
        var updated = truck with
        {
            Extra = truck.Extra with { Expenses = saved },
            OtherCosts = saved.Where(e => !e.Deleted).Sum(e => e.Amount),
            UpdatedAt = stamp,
        };
        return new(db with { Trucks = [.. db.Trucks.Select(t => t.Id == truck.Id ? updated : t)] }, null);
    }
}
