using Makhzan.Core.Model;

namespace Makhzan.Core.Logic;

public sealed record MergeResult(Database Database, int Added, int Updated)
{
    public bool HasChanges => Added > 0 || Updated > 0;
}

/// <summary>أسماء الجداول المتزامنة (كما في الخادم).</summary>
public static class Tables
{
    public const string Products = "products";
    public const string Customers = "customers";
    public const string Trucks = "trucks";
    public const string Transactions = "transactions";
    public const string Payments = "payments";
    public const string Messages = "outbound_messages";

    /// <summary>ترتيب الرفع: الآباء قبل الأبناء.</summary>
    public static readonly string[] All = [Products, Customers, Trucks, Transactions, Payments, Messages];
}

/// <summary>
/// دمج نسخة قادمة (من السحابة) في النسخة المحلية: لكل معرّف يفوز الأحدث
/// <c>UpdatedAt</c> (Last-Write-Wins)، والتعادل يُبقي المحلي. الحذف الناعم ينتشر.
/// العملية متماثلة (إعادتها لا تغيّر شيئاً) ولا تعدّل المدخلات.
/// <paramref name="force"/> يُجبر أخذ نسخة الخادم لسجلات مرفوضة (جدول، معرّف) مهما كان توقيتها.
/// </summary>
public static class DatabaseMerger
{
    public static MergeResult Merge(Database local, Database remote, Func<string, string, bool>? force = null)
    {
        var l = Normalizer.Normalize(local, local.DeviceId);
        var r = Normalizer.Normalize(remote);
        var added = 0;
        var updated = 0;
        bool F(string table, string id) => force?.Invoke(table, id) ?? false;

        var merged = new Database
        {
            Version = Database.CurrentVersion,
            DeviceId = l.DeviceId, // يبقى معرّف الجهاز المحلي
            Settings = r.Settings.UpdatedAt > l.Settings.UpdatedAt ? r.Settings : l.Settings,
            Products = MergeList(l.Products, r.Products, p => p.Id, p => p.UpdatedAt, id => F(Tables.Products, id), ref added, ref updated),
            Transactions = MergeList(l.Transactions, r.Transactions, t => t.Id, t => t.UpdatedAt, id => F(Tables.Transactions, id), ref added, ref updated),
            Customers = MergeList(l.Customers, r.Customers, c => c.Id, c => c.UpdatedAt, id => F(Tables.Customers, id), ref added, ref updated),
            Payments = MergeList(l.Payments, r.Payments, p => p.Id, p => p.UpdatedAt, id => F(Tables.Payments, id), ref added, ref updated),
            Trucks = MergeList(l.Trucks, r.Trucks, t => t.Id, t => t.UpdatedAt, id => F(Tables.Trucks, id), ref added, ref updated),
            Bookings = BookingRules.Merge(l.Bookings, r.Bookings),
            Messages = MergeList(l.Messages, r.Messages, m => m.Id, m => m.UpdatedAt, id => F(Tables.Messages, id), ref added, ref updated),
        };
        return new MergeResult(merged, added, updated);
    }

    private static List<T> MergeList<T>(
        IReadOnlyList<T> local,
        IReadOnlyList<T> remote,
        Func<T, string> id,
        Func<T, long> stamp,
        Func<string, bool> force,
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
            else if (stamp(x) > stamp(result[i]) || (force(id(x)) && !EqualityComparer<T>.Default.Equals(x, result[i])))
            {
                result[i] = x;
                updated++;
            }
        }

        return result;
    }
}
