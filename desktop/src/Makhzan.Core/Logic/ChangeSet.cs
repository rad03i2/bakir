using Makhzan.Core.Model;

namespace Makhzan.Core.Logic;

/// <summary>تغيير واحد وصل من السحابة: سجل جديد أو معدَّل أو محذوف (حذف ناعم).</summary>
public sealed record RecordChange(string Table, string Id, bool IsNew, bool Deleted);

/// <summary>يقارن نسختين من قاعدة البيانات ويُرجع السجلات الجديدة والمتغيّرة (لإشعارات «تغيّر شيء عند غيرك»).</summary>
public static class ChangeSet
{
    public static IReadOnlyList<RecordChange> Between(Database before, Database after)
    {
        var list = new List<RecordChange>();
        Diff(Tables.Products, before.Products, after.Products, x => x.Id, x => x.UpdatedAt, x => x.Deleted, list);
        Diff(Tables.Customers, before.Customers, after.Customers, x => x.Id, x => x.UpdatedAt, x => x.Deleted, list);
        Diff(Tables.Trucks, before.Trucks, after.Trucks, x => x.Id, x => x.UpdatedAt, x => x.Deleted, list);
        Diff(Tables.Transactions, before.Transactions, after.Transactions, x => x.Id, x => x.UpdatedAt, x => x.Deleted, list);
        Diff(Tables.Payments, before.Payments, after.Payments, x => x.Id, x => x.UpdatedAt, x => x.Deleted, list);
        return list;
    }

    private static void Diff<T>(
        string table, IReadOnlyList<T> before, IReadOnlyList<T> after, Func<T, string> id, Func<T, long> stamp, Func<T, bool> deleted, List<RecordChange> into)
    {
        if (ReferenceEquals(before, after))
        {
            return;
        }

        var old = new Dictionary<string, long>(before.Count, StringComparer.Ordinal);
        foreach (var x in before)
        {
            old[id(x)] = stamp(x);
        }

        foreach (var x in after)
        {
            if (!old.TryGetValue(id(x), out var s))
            {
                if (!deleted(x))
                {
                    into.Add(new RecordChange(table, id(x), true, false));
                }
            }
            else if (stamp(x) > s)
            {
                into.Add(new RecordChange(table, id(x), false, deleted(x)));
            }
        }
    }
}
