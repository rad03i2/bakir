using Makhzan.Core.Model;

namespace Makhzan.Core.Logic;

public sealed record MergeResult(Database Database, int Added, int Updated)
{
    public bool HasChanges => Added > 0 || Updated > 0;
}

/// <summary>
/// دمج نسخة من جهاز آخر في نسخة محلية (أساس المزامنة): لكل معرّف يفوز الأحدث
/// <c>UpdatedAt</c> (Last-Write-Wins)، والتعادل يُبقي المحلي. الحذف الناعم ينتشر.
/// العملية متماثلة (إعادتها لا تغيّر شيئاً) ولا تعدّل المدخلات.
/// </summary>
public static class DatabaseMerger
{
    public static MergeResult Merge(Database local, Database remote)
    {
        var l = Normalizer.Normalize(local, local.DeviceId);
        var r = Normalizer.Normalize(remote);
        var added = 0;
        var updated = 0;

        var products = MergeList(l.Products, r.Products, p => p.Id, p => p.UpdatedAt, ref added, ref updated);
        var transactions = MergeList(l.Transactions, r.Transactions, t => t.Id, t => t.UpdatedAt, ref added, ref updated);

        var merged = new Database
        {
            Version = Database.CurrentVersion,
            DeviceId = l.DeviceId, // يبقى معرّف الجهاز المحلي
            Settings = r.Settings.UpdatedAt > l.Settings.UpdatedAt ? r.Settings : l.Settings,
            Products = products,
            Transactions = transactions,
        };
        return new MergeResult(merged, added, updated);
    }

    private static List<T> MergeList<T>(
        IReadOnlyList<T> local,
        IReadOnlyList<T> remote,
        Func<T, string> id,
        Func<T, long> stamp,
        ref int added,
        ref int updated)
    {
        var index = new Dictionary<string, int>(StringComparer.Ordinal);
        var result = new List<T>(local.Count + remote.Count);
        foreach (var x in local)
        {
            index[id(x)] = result.Count;
            result.Add(x);
        }

        foreach (var x in remote)
        {
            if (!index.TryGetValue(id(x), out var i))
            {
                index[id(x)] = result.Count;
                result.Add(x);
                added++;
            }
            else if (stamp(x) > stamp(result[i]))
            {
                result[i] = x;
                updated++;
            }
        }

        return result;
    }
}
