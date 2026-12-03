using System.Text;
using System.Text.Json;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;
using Makhzan.Core.Storage;

namespace Makhzan.Core.Cloud;

/// <summary>
/// حالة المزامنة على هذا الجهاز (تُحفظ في sync.json): مؤشر السحب، السجلات المعلَّقة للرفع، رمز الجهاز، وآخر هوية معروفة
/// (لتبقى الصلاحيات معروفة دون اتصال). كل الدوال آمنة للاستدعاء من أكثر من مجرى.
/// </summary>
public sealed class SyncState
{
    private readonly object _lock = new();

    public string? Cursor { get; set; }

    /// <summary>رمز الجهاز من الخادم (A..Z) لترقيم الوصولات.</summary>
    public string DeviceCode { get; set; } = "";

    public int ReceiptSeq { get; set; }

    public string PermissionsFingerprint { get; set; } = "";

    public MeInfo? Me { get; set; }

    public long LastSyncMs { get; set; }

    public bool NeedFull { get; set; }

    /// <summary>جدول ← معرّفات سجلات تغيّرت محلياً ولم تُرفع بعد.</summary>
    public Dictionary<string, List<string>> Dirty { get; set; } = [];

    /// <summary>محاولات «مرجع مفقود» لكل «جدول/معرّف» (بعد 3 تُعدّ مرفوضة).</summary>
    public Dictionary<string, int> Attempts { get; set; } = [];

    /// <summary>آخر ما رفضه الخادم (للعرض للمستخدم).</summary>
    public List<Rejection> Rejections { get; set; } = [];

    public object Lock => _lock;

    public int PendingCount
    {
        get
        {
            lock (_lock)
            {
                return Dirty.Values.Sum(v => v.Count);
            }
        }
    }

    public void MarkDirty(string table, string id)
    {
        lock (_lock)
        {
            if (!Dirty.TryGetValue(table, out var list))
            {
                Dirty[table] = list = [];
            }

            if (!list.Contains(id))
            {
                list.Add(id);
            }
        }
    }

    public void ClearDirty(string table, string id)
    {
        lock (_lock)
        {
            if (Dirty.TryGetValue(table, out var list))
            {
                list.Remove(id);
                if (list.Count == 0)
                {
                    Dirty.Remove(table);
                }
            }

            Attempts.Remove(table + "/" + id);
        }
    }

    public void ClearTable(string table)
    {
        lock (_lock)
        {
            Dirty.Remove(table);
        }
    }

    /// <summary>يقارن نسختين ويعلّم كل سجل جديد أو متغيّر (السجلات غير قابلة للتعديل فالمقارنة بالقيمة).</summary>
    public void MarkDiff(Database before, Database after)
    {
        Diff(Tables.Products, before.Products, after.Products, p => p.Id);
        Diff(Tables.Customers, before.Customers, after.Customers, c => c.Id);
        Diff(Tables.Trucks, before.Trucks, after.Trucks, t => t.Id);
        Diff(Tables.Transactions, before.Transactions, after.Transactions, t => t.Id);
        Diff(Tables.Payments, before.Payments, after.Payments, p => p.Id);
        Diff(Tables.Messages, before.Messages, after.Messages, m => m.Id);
    }

    private void Diff<T>(string table, IReadOnlyList<T> before, IReadOnlyList<T> after, Func<T, string> id)
    {
        if (ReferenceEquals(before, after))
        {
            return;
        }

        var old = new Dictionary<string, T>(before.Count, StringComparer.Ordinal);
        foreach (var x in before)
        {
            old[id(x)] = x;
        }

        foreach (var x in after)
        {
            if (!old.TryGetValue(id(x), out var prev) || !EqualityComparer<T>.Default.Equals(prev, x))
            {
                MarkDirty(table, id(x));
            }
        }
    }

    public Dictionary<string, List<string>> SnapshotDirty()
    {
        lock (_lock)
        {
            return Dirty.ToDictionary(k => k.Key, k => new List<string>(k.Value));
        }
    }

    /// <summary>يصفّر كل شيء (عند الخروج من الحساب).</summary>
    public void Reset()
    {
        lock (_lock)
        {
            Cursor = null;
            DeviceCode = "";
            ReceiptSeq = 0;
            PermissionsFingerprint = "";
            Me = null;
            LastSyncMs = 0;
            NeedFull = false;
            Dirty.Clear();
            Attempts.Clear();
            Rejections.Clear();
        }
    }
}

public interface ISyncStateStore
{
    SyncState Load();

    void Save(SyncState state);
}

public sealed class MemorySyncStateStore : ISyncStateStore
{
    private string? _json;

    public SyncState Load() => _json is null ? new SyncState() : JsonSerializer.Deserialize<SyncState>(_json, MakhzanJson.Options) ?? new SyncState();

    public void Save(SyncState state)
    {
        lock (state.Lock)
        {
            _json = JsonSerializer.Serialize(state, MakhzanJson.Options);
        }
    }
}

/// <summary>sync.json بجانب data.json، بكتابة ذرّية. ملف تالف = حالة جديدة (تُعاد مزامنة كاملة).</summary>
public sealed class FileSyncStateStore(string directory) : ISyncStateStore
{
    private readonly object _io = new();

    public string Path => System.IO.Path.Combine(directory, "sync.json");

    public SyncState Load()
    {
        lock (_io)
        {
            try
            {
                return File.Exists(Path)
                    ? JsonSerializer.Deserialize<SyncState>(File.ReadAllText(Path, Encoding.UTF8), MakhzanJson.Options) ?? new SyncState { NeedFull = true }
                    : new SyncState();
            }
            catch (Exception ex) when (ex is JsonException or IOException or UnauthorizedAccessException)
            {
                return new SyncState { NeedFull = true };
            }
        }
    }

    public void Save(SyncState state)
    {
        string json;
        lock (state.Lock)
        {
            json = JsonSerializer.Serialize(state, MakhzanJson.Options);
        }

        lock (_io)
        {
            Directory.CreateDirectory(directory);
            var tmp = System.IO.Path.Combine(directory, $"sync-{Guid.NewGuid():N}.tmp");
            try
            {
                File.WriteAllText(tmp, json, new UTF8Encoding(false));
                File.Move(tmp, Path, overwrite: true);
            }
            finally
            {
                if (File.Exists(tmp))
                {
                    File.Delete(tmp);
                }
            }
        }
    }
}

/// <summary>أرقام الوصولات: «رمز-الجهاز-0001». العدّاد محلي لكل جهاز فلا يتعارض بين الأجهزة.</summary>
public static class ReceiptNumbers
{
    public static string Next(Database db, SyncState state)
    {
        var code = state.DeviceCode.Length > 0 ? state.DeviceCode : "L";
        var prefix = code + "-";
        var max = 0;
        foreach (var no in db.Transactions.Select(t => t.ReceiptNo).Concat(db.Payments.Select(p => p.ReceiptNo)))
        {
            if (no.StartsWith(prefix, StringComparison.Ordinal) && int.TryParse(no.AsSpan(prefix.Length), out var n) && n > max)
            {
                max = n;
            }
        }

        lock (state.Lock)
        {
            state.ReceiptSeq = Math.Max(state.ReceiptSeq, max) + 1;
            return $"{prefix}{state.ReceiptSeq:D4}";
        }
    }
}

/// <summary>بصمة تحقق من تطابق النسخة المحلية مع الخادم (مطابقة لـ api_stats): md5 لـ «id:updated_at:t|f» مرتَّبة بالمعرّف.</summary>
public static class Checksums
{
    public static string Of(IEnumerable<(string Id, long UpdatedAt, bool Deleted)> rows)
    {
        var sb = new StringBuilder();
        var first = true;
        foreach (var r in rows.OrderBy(r => r.Id, StringComparer.Ordinal))
        {
            if (!first)
            {
                sb.Append(',');
            }

            first = false;
            sb.Append(r.Id).Append(':').Append(r.UpdatedAt).Append(':').Append(r.Deleted ? 't' : 'f');
        }

#pragma warning disable CA5351 // MD5 هنا بصمة تطابق لا أمان (يطابق md5 في الخادم)
        return Convert.ToHexStringLower(System.Security.Cryptography.MD5.HashData(Encoding.UTF8.GetBytes(sb.ToString())));
#pragma warning restore CA5351
    }

    public static string For(Database db, string table) => table switch
    {
        Tables.Products => Of(db.Products.Select(x => (x.Id, x.UpdatedAt, x.Deleted))),
        Tables.Customers => Of(db.Customers.Select(x => (x.Id, x.UpdatedAt, x.Deleted))),
        Tables.Trucks => Of(db.Trucks.Select(x => (x.Id, x.UpdatedAt, x.Deleted))),
        Tables.Transactions => Of(db.Transactions.Select(x => (x.Id, x.UpdatedAt, x.Deleted))),
        Tables.Payments => Of(db.Payments.Select(x => (x.Id, x.UpdatedAt, x.Deleted))),
        Tables.Messages => Of(db.Messages.Select(x => (x.Id, x.UpdatedAt, x.Deleted))),
        _ => "",
    };
}
