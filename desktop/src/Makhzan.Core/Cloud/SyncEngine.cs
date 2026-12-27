using System.Globalization;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;

namespace Makhzan.Core.Cloud;

/// <summary>الجسر بين محرك المزامنة والتطبيق (AppModel في طبقة العرض). التعديلات القادمة من الخادم لا تُعلَّم «معلَّقة للرفع».</summary>
public interface ISyncHost
{
    Database Db { get; }

    /// <summary>يطبّق تغييراً قادماً من الخادم (يحفظ ويُعلم الواجهات) بلا وسم السجلات للرفع.</summary>
    Task ApplyRemoteAsync(Func<Database, Database> change);

    /// <summary>فرق ساعة الخادم عن ساعة الجهاز (يُضاف إلى كل طابع تعديل).</summary>
    void SetClockOffset(long offsetMs);

    /// <summary>هوية المستخدم وصلاحياته وإعدادات المحل بعد كل مزامنة.</summary>
    void SetMe(MeInfo identity);
}

/// <param name="IdentityTtlMs">في الدورة السريعة نعيد قراءة الهوية والصلاحيات (api_me) مرة كل هذه المدة فقط.</param>
/// <param name="VerifyTtlMs">والتحقق بالبصمة (api_stats) مرة كل هذه المدة فقط في الدورة السريعة.</param>
public sealed record SyncOptions(
    string DeviceName, string Platform, string AppVersion, Func<long>? NowMs = null, int PageSize = 1000, int PushChunk = 500,
    long IdentityTtlMs = 60_000, long VerifyTtlMs = 120_000);

public sealed class SyncReport
{
    public int Pushed { get; set; }
    public int Added { get; set; }
    public int Updated { get; set; }
    public bool Full { get; set; }
    public List<Rejection> Rejected { get; } = [];
    public List<string> ChecksumMismatch { get; } = [];

    public bool Changed => Added + Updated > 0;

    /// <summary>ما وصل من السحابة في هذه الدورة (سجلات جديدة/معدَّلة/محذوفة من غيرك) لتوليد الإشعارات.</summary>
    public List<RecordChange> Incoming { get; } = [];
}

/// <summary>
/// محرك المزامنة: يرفع التعديلات المعلَّقة ثم يسحب ما تغيّر (الأحدث يفوز)، ويتحقق من التطابق ببصمة.
/// البروتوكول والقواعد: supabase/README.md («المزامنة»).
/// </summary>
public sealed class SyncEngine(ICloud cloud, ISyncHost host, SyncState state, ISyncStateStore store, SyncOptions options) : IDisposable
{
    private readonly SemaphoreSlim _gate = new(1, 1);
    private readonly Func<long> _now = options.NowMs ?? (() => DateTimeOffset.UtcNow.ToUnixTimeMilliseconds());
    private bool _registered;
    private long _registrationDay;
    private long _retryRegistrationAt;
    private readonly Dictionary<string, (int Count, int Last)> _missing = new(StringComparer.Ordinal);
    private int _cycle;
    private long _identityAt = long.MinValue;
    private long _verifyAt = long.MinValue;

    public SyncState State => state;

    public void Dispose() => _gate.Dispose();

    /// <summary>يشغّل دورة مزامنة كاملة. يرمي <see cref="CloudException"/> عند فشل الاتصال أو الصلاحية.</summary>
    public async Task<SyncReport> SyncAsync(bool forceFull = false, CancellationToken ct = default)
    {
        await _gate.WaitAsync(ct).ConfigureAwait(false);
        try
        {
            return await RunAsync(forceFull, fast: false, pull: true, ct).ConfigureAwait(false);
        }
        finally
        {
            _gate.Release();
        }
    }

    /// <summary>
    /// الدورة السريعة (لحظية): ترفع المعلَّق وتسحب الجديد فقط، وتتخطى فحص الهوية والبصمة ما لم تنقضِ مدتاهما (SyncOptions).
    /// <paramref name="pull"/> = false: رفع فقط (بعد تعديل محلي) لأن ما يصل من غيرك تُطلقه إشارة الوقت الفعلي.
    /// </summary>
    public async Task<SyncReport> SyncFastAsync(bool pull = true, CancellationToken ct = default)
    {
        await _gate.WaitAsync(ct).ConfigureAwait(false);
        try
        {
            return await RunAsync(false, fast: true, pull, ct).ConfigureAwait(false);
        }
        finally
        {
            _gate.Release();
        }
    }

    private async Task<SyncReport> RunAsync(bool forceFull, bool fast, bool pull, CancellationToken ct)
    {
        var report = new SyncReport();
        _cycle++;
        var now = _now();
        Access access;
        var fpChanged = false;
        if (fast && state.Me is not null && _registered && now - _identityAt < options.IdentityTtlMs)
        {
            access = new Access(state.Me);
        }
        else
        {
            var me = await cloud.MeAsync(ct).ConfigureAwait(false);
            access = new Access(me);
            fpChanged = state.PermissionsFingerprint.Length > 0 && state.PermissionsFingerprint != access.Fingerprint;
            state.Me = me;
            state.PermissionsFingerprint = access.Fingerprint;
            host.SetClockOffset(me.ServerMs - _now());
            host.SetMe(me);
            await WipeInvisibleAsync(access).ConfigureAwait(false);
            _identityAt = now;
            // Refresh the existing last_seen_at on Baghdad day rollover, even in long-running sessions.
            var serverMs = me.ServerMs > 0 ? me.ServerMs : now;
            var day = (serverMs + 10_800_000L) / 86_400_000L;
            var required = !_registered || state.DeviceCode.Length == 0;
            if (required || (day != _registrationDay && serverMs >= _retryRegistrationAt))
            {
                try
                {
                    var d = await cloud.RegisterDeviceAsync(host.Db.DeviceId, options.DeviceName, options.Platform, options.AppVersion, ct).ConfigureAwait(false);
                    state.DeviceCode = d.Code;
                    _registered = true;
                    _registrationDay = day;
                    _retryRegistrationAt = 0;
                }
                catch (CloudException ex) when (!required && ex.Kind == CloudErrorKind.Network)
                {
                    _retryRegistrationAt = serverMs + 900_000L;
                }
            }
        }

        var full = forceFull || state.Cursor is null || fpChanged || state.NeedFull;
        var forced = new HashSet<string>(StringComparer.Ordinal);
        await PushAllAsync(report, forced, ct).ConfigureAwait(false);
        if (forced.Count > 0)
        {
            full = true; // رُفضت تعديلات: أعد نسخة الخادم لها
        }

        if (pull || full)
        {
            await PullAsync(access, full, forced, report, ct).ConfigureAwait(false);
            if (full)
            {
                report.Full = true;
                await PushAllAsync(report, new HashSet<string>(StringComparer.Ordinal), ct).ConfigureAwait(false); // ما رُفع بالمطابقة الكاملة
            }

            if (!fast || now - _verifyAt >= options.VerifyTtlMs || full)
            {
                await VerifyAsync(access, report, ct).ConfigureAwait(false);
                _verifyAt = now;
            }
        }

        state.NeedFull = false;
        state.LastSyncMs = _now();
        store.Save(state);
        return report;
    }

    private async Task WipeInvisibleAsync(Access access)
    {
        var hidden = Tables.All.Where(t => !access.CanSee(t)).ToList();
        if (hidden.Count == 0)
        {
            return;
        }

        var db = host.Db;
        var needs = hidden.Any(t => t switch
        {
            Tables.Products => db.Products.Count > 0,
            Tables.Customers => db.Customers.Count > 0,
            Tables.Trucks => db.Trucks.Count > 0,
            Tables.Transactions => db.Transactions.Count > 0,
            Tables.Payments => db.Payments.Count > 0,
            _ => db.Messages.Count > 0,
        });
        if (!needs)
        {
            return;
        }

        await host.ApplyRemoteAsync(d => d with
        {
            Products = hidden.Contains(Tables.Products) ? [] : d.Products,
            Customers = hidden.Contains(Tables.Customers) ? [] : d.Customers,
            Trucks = hidden.Contains(Tables.Trucks) ? [] : d.Trucks,
            Transactions = hidden.Contains(Tables.Transactions) ? [] : d.Transactions,
            Payments = hidden.Contains(Tables.Payments) ? [] : d.Payments,
            Messages = hidden.Contains(Tables.Messages) ? [] : d.Messages,
        }).ConfigureAwait(false);
        foreach (var t in hidden)
        {
            state.ClearTable(t);
        }
    }

    // ------------------------------------------------------------------------------------------ الرفع
    private async Task PushAllAsync(SyncReport report, HashSet<string> forced, CancellationToken ct)
    {
        while (true)
        {
            var (chunk, sent) = BuildChunk();
            if (sent.Count == 0)
            {
                return;
            }

            var res = await cloud.PushAsync(host.Db.DeviceId, chunk, ct).ConfigureAwait(false);
            var rejected = res.Rejected.ToDictionary(r => r.Table + "/" + r.Id, r => r, StringComparer.Ordinal);
            var progress = false;
            var db = host.Db;
            foreach (var (table, id, stamp) in sent)
            {
                var key = table + "/" + id;
                if (rejected.TryGetValue(key, out var rj))
                {
                    var attempts = state.Attempts.GetValueOrDefault(key) + 1;
                    if (rj.Code == "missing_reference" && attempts < 3)
                    {
                        state.Attempts[key] = attempts; // قد يصل الأب لاحقاً
                        continue;
                    }

                    state.ClearDirty(table, id);
                    forced.Add(key);
                    report.Rejected.Add(rj);
                    progress = true;
                    continue;
                }

                // لا نمسح العلامة إن تعدّل السجل أثناء الرفع
                if (CurrentStamp(db, table, id) == stamp)
                {
                    state.ClearDirty(table, id);
                }
                else
                {
                    continue;
                }

                report.Pushed++;
                progress = true;
            }

            lock (state.Lock)
            {
                state.Rejections = [.. state.Rejections.Concat(report.Rejected).TakeLast(50)];
            }

            store.Save(state);
            if (!progress)
            {
                return;
            }
        }
    }

    private (Database Chunk, List<(string Table, string Id, long Stamp)> Sent) BuildChunk()
    {
        var db = host.Db;
        var dirty = state.SnapshotDirty();
        var sent = new List<(string, string, long)>();
        var budget = options.PushChunk;
        List<T> Take<T>(string table, IReadOnlyList<T> rows, Func<T, string> id, Func<T, long> stamp)
        {
            var result = new List<T>();
            if (!dirty.TryGetValue(table, out var ids) || ids.Count == 0)
            {
                return result;
            }

            var byId = rows.ToDictionary(id, StringComparer.Ordinal);
            foreach (var i in ids)
            {
                if (!byId.TryGetValue(i, out var row))
                {
                    // التعديل يُوسَم للرفع قبل أن تظهر نسخته في البيانات (داخل نفس قفل الحفظ)، فقد نراه ناقصاً للحظة:
                    // لا نمسح العلامة إلا إن غاب في ثلاث دورات مزامنة مختلفة
                    var m = _missing.GetValueOrDefault(table + "/" + i);
                    if (m.Last != _cycle)
                    {
                        m = (m.Count + 1, _cycle);
                    }

                    if (m.Count >= 3)
                    {
                        _missing.Remove(table + "/" + i);
                        state.ClearDirty(table, i); // لم يعد موجوداً محلياً
                    }
                    else
                    {
                        _missing[table + "/" + i] = m;
                    }

                    continue;
                }

                _missing.Remove(table + "/" + i);

                if (budget <= 0)
                {
                    break;
                }

                result.Add(row);
                sent.Add((table, i, stamp(row)));
                budget--;
            }

            return result;
        }

        var chunk = new Database
        {
            Products = Take(Tables.Products, db.Products, x => x.Id, x => x.UpdatedAt),
            Customers = Take(Tables.Customers, db.Customers, x => x.Id, x => x.UpdatedAt),
            Trucks = Take(Tables.Trucks, db.Trucks, x => x.Id, x => x.UpdatedAt),
            Transactions = Take(Tables.Transactions, db.Transactions, x => x.Id, x => x.UpdatedAt),
            Payments = Take(Tables.Payments, db.Payments, x => x.Id, x => x.UpdatedAt),
            Messages = Take(Tables.Messages, db.Messages, x => x.Id, x => x.UpdatedAt),
        };
        return (chunk, sent);
    }

    private static long CurrentStamp(Database db, string table, string id) => table switch
    {
        Tables.Products => db.Products.FirstOrDefault(x => x.Id == id)?.UpdatedAt ?? -1,
        Tables.Customers => db.Customers.FirstOrDefault(x => x.Id == id)?.UpdatedAt ?? -1,
        Tables.Trucks => db.Trucks.FirstOrDefault(x => x.Id == id)?.UpdatedAt ?? -1,
        Tables.Transactions => db.Transactions.FirstOrDefault(x => x.Id == id)?.UpdatedAt ?? -1,
        Tables.Payments => db.Payments.FirstOrDefault(x => x.Id == id)?.UpdatedAt ?? -1,
        _ => db.Messages.FirstOrDefault(x => x.Id == id)?.UpdatedAt ?? -1,
    };

    // ------------------------------------------------------------------------------------------ السحب
    private static string? MinusOverlap(string? cursor)
    {
        if (cursor is null)
        {
            return null;
        }

        return DateTimeOffset.TryParse(cursor, CultureInfo.InvariantCulture, DateTimeStyles.None, out var t)
            ? t.AddMinutes(-5).ToString("yyyy-MM-dd'T'HH:mm:ss.ffffffzzz", CultureInfo.InvariantCulture)
            : null;
    }

    private async Task PullAsync(Access access, bool full, HashSet<string> forced, SyncReport report, CancellationToken ct)
    {
        var since = full ? null : MinusOverlap(state.Cursor);
        string? lastServerTime = null;
        var seen = full ? Tables.All.ToDictionary(t => t, _ => new Dictionary<string, long>(StringComparer.Ordinal)) : null;
        do
        {
            var page = await cloud.PullAsync(since, options.PageSize, ct).ConfigureAwait(false);
            MergeResult? merged = null;
            await host.ApplyRemoteAsync(d =>
            {
                merged = DatabaseMerger.Merge(d, page.Data, (t, id) => forced.Contains(t + "/" + id));
                if (merged.HasChanges && !full)
                {
                    report.Incoming.AddRange(ChangeSet.Between(d, merged.Database));
                }

                return merged.Database;
            }).ConfigureAwait(false);
            report.Added += merged?.Added ?? 0;
            report.Updated += merged?.Updated ?? 0;
            if (seen is not null)
            {
                foreach (var p in page.Data.Products) { seen[Tables.Products][p.Id] = p.UpdatedAt; }
                foreach (var c in page.Data.Customers) { seen[Tables.Customers][c.Id] = c.UpdatedAt; }
                foreach (var t in page.Data.Trucks) { seen[Tables.Trucks][t.Id] = t.UpdatedAt; }
                foreach (var t in page.Data.Transactions) { seen[Tables.Transactions][t.Id] = t.UpdatedAt; }
                foreach (var p in page.Data.Payments) { seen[Tables.Payments][p.Id] = p.UpdatedAt; }
                foreach (var m in page.Data.Messages) { seen[Tables.Messages][m.Id] = m.UpdatedAt; }
            }

            lastServerTime = page.ServerTime;
            since = page.HasMore ? page.NextSince : null;
        }
        while (since is not null);

        state.Cursor = lastServerTime;
        if (seen is not null)
        {
            await ReconcileAsync(access, seen, forced).ConfigureAwait(false);
        }
    }

    /// <summary>بعد سحب كامل: ما ليس على الخادم أو أحدث منه محلياً يُعلَّم للرفع، وما رفضه الخادم ولا نسخة له يُزال محلياً.</summary>
    private async Task ReconcileAsync(Access access, Dictionary<string, Dictionary<string, long>> seen, HashSet<string> forced)
    {
        var db = host.Db;
        void Mark<T>(string table, IReadOnlyList<T> rows, Func<T, string> id, Func<T, long> stamp)
        {
            if (!access.CanSee(table))
            {
                return;
            }

            foreach (var r in rows)
            {
                var k = table + "/" + id(r);
                if (forced.Contains(k))
                {
                    continue;
                }

                if (!seen[table].TryGetValue(id(r), out var server) || stamp(r) > server)
                {
                    state.MarkDirty(table, id(r));
                }
            }
        }

        Mark(Tables.Products, db.Products, x => x.Id, x => x.UpdatedAt);
        Mark(Tables.Customers, db.Customers, x => x.Id, x => x.UpdatedAt);
        Mark(Tables.Trucks, db.Trucks, x => x.Id, x => x.UpdatedAt);
        Mark(Tables.Transactions, db.Transactions, x => x.Id, x => x.UpdatedAt);
        Mark(Tables.Payments, db.Payments, x => x.Id, x => x.UpdatedAt);
        Mark(Tables.Messages, db.Messages, x => x.Id, x => x.UpdatedAt);

        var gone = forced.Where(k =>
        {
            var i = k.IndexOf('/', StringComparison.Ordinal);
            return !seen[k[..i]].ContainsKey(k[(i + 1)..]);
        }).ToHashSet(StringComparer.Ordinal);
        if (gone.Count > 0)
        {
            await host.ApplyRemoteAsync(d => d with
            {
                Products = [.. d.Products.Where(x => !gone.Contains(Tables.Products + "/" + x.Id))],
                Customers = [.. d.Customers.Where(x => !gone.Contains(Tables.Customers + "/" + x.Id))],
                Trucks = [.. d.Trucks.Where(x => !gone.Contains(Tables.Trucks + "/" + x.Id))],
                Transactions = [.. d.Transactions.Where(x => !gone.Contains(Tables.Transactions + "/" + x.Id))],
                Payments = [.. d.Payments.Where(x => !gone.Contains(Tables.Payments + "/" + x.Id))],
                Messages = [.. d.Messages.Where(x => !gone.Contains(Tables.Messages + "/" + x.Id))],
            }).ConfigureAwait(false);
        }
    }

    // ------------------------------------------------------------------------------------------ التحقق
    private async Task VerifyAsync(Access access, SyncReport report, CancellationToken ct)
    {
        if (state.PendingCount > 0)
        {
            return;
        }

        var bad = await MismatchesAsync(access, ct).ConfigureAwait(false);
        if (bad.Count == 0)
        {
            return;
        }

        // قد يكون جهاز آخر رفع للتو: اسحب تزايدياً ثم أعد الفحص، وإلا فسحب كامل مرة واحدة
        await PullAsync(access, full: false, [], report, ct).ConfigureAwait(false);
        bad = await MismatchesAsync(access, ct).ConfigureAwait(false);
        if (bad.Count == 0)
        {
            return;
        }

        if (!report.Full)
        {
            report.Full = true;
            await PullAsync(access, full: true, [], report, ct).ConfigureAwait(false);
            await PushAllAsync(report, [], ct).ConfigureAwait(false);
            bad = await MismatchesAsync(access, ct).ConfigureAwait(false);
        }

        report.ChecksumMismatch.AddRange(bad);
    }

    private async Task<List<string>> MismatchesAsync(Access access, CancellationToken ct)
    {
        var stats = await cloud.StatsAsync(ct).ConfigureAwait(false);
        var db = host.Db;
        return [.. Tables.All.Where(t => access.CanSee(t) && stats.Tables.TryGetValue(t, out var s) && s.Checksum != Checksums.For(db, t))];
    }
}
