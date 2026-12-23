using System.Globalization;
using Makhzan.Core.Cloud;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;
using Tbl = Makhzan.Core.Logic.Tables;

namespace Makhzan.Testing;

/// <summary>
/// خادم Supabase في الذاكرة (للاختبار): جداول بتوقيت خادم متزايد، الأحدث يفوز، صلاحيات، إخفاء أسعار الشراء،
/// ترقيم صفحات، وبصمات تحقق. <see cref="ClientFor"/> يعطي واجهة <see cref="ICloud"/> لمستخدم معيّن (جهاز).
/// </summary>
public sealed class InMemoryCloud
{
    private static readonly DateTimeOffset Base = new(2026, 12, 1, 0, 0, 0, TimeSpan.Zero);
    private long _ts;
    private long _deviceCount;

    public bool Online { get; set; } = true;

    public int PushCalls { get; private set; }

    public int PullCalls { get; private set; }

    public long ServerOffsetMs { get; set; }

    public Dictionary<string, MeInfo> Users { get; } = [];

    public Dictionary<string, (string Password, bool Active)> Logins { get; } = [];

    public Dictionary<string, Dictionary<string, (object Row, long Ts)>> Tables { get; } =
        Tbl.All.ToDictionary(t => t, _ => new Dictionary<string, (object, long)>(StringComparer.Ordinal));

    public Dictionary<string, string> DeviceCodes { get; } = [];

    public ReminderSettings Reminders { get; set; } = new();

    private static string Stamp(long ts) => Base.AddTicks(ts * 10).ToString("yyyy-MM-dd'T'HH:mm:ss.ffffffzzz", CultureInfo.InvariantCulture);

    private static long ParseTs(string iso) => (DateTimeOffset.Parse(iso, CultureInfo.InvariantCulture) - Base).Ticks / 10;

    public static MeInfo Manager(string email = "m@x", string shop = "محل") => new()
    {
        UserId = "u-" + email, Email = email, FullName = "مدير", Role = "manager", IsOwner = true, ShopId = "shop", ShopName = shop,
        EffectivePermissions = [.. AllPerms],
    };

    public static MeInfo Supervisor(string email, params string[] perms) => new()
    {
        UserId = "u-" + email, Email = email, FullName = email, Role = "supervisor", ShopId = "shop", ShopName = "محل",
        EffectivePermissions = perms,
    };

    public static readonly string[] AllPerms =
    [
        "products.view", "products.create", "products.edit", "products.delete", "sales.view", "sales.create", "sales.edit", "sales.delete",
        "purchases.view", "purchases.create", "purchases.edit", "purchases.delete", "trucks.view", "trucks.create", "trucks.edit", "trucks.delete",
        "customers.view", "customers.create", "customers.edit", "customers.delete", "payments.view", "payments.create", "payments.edit", "payments.delete",
        "reminders.send", "reminders.manage", "finance.view", "reports.view", "settings.edit", "users.manage",
    ];

    public IReadOnlyList<ActivityEntry> Activity { get; set; } = [];

    public ICloud ClientFor(MeInfo me)
    {
        Users[me.Email] = me;
        return new Client(this, me.Email);
    }

    /// <summary>يضع صفاً على الخادم مباشرة (ما يرفعه جهاز آخر).</summary>
    public void Seed(string table, string id, object row)
    {
        Tables[table][id] = (row, ++_ts);
    }

    public Database Snapshot() => Build(Tables, masked: false);

    private static Database Build(Dictionary<string, Dictionary<string, (object Row, long Ts)>> t, bool masked, Func<string, bool>? visible = null)
    {
        List<T> Rows<T>(string name) => visible is not null && !visible(name) ? [] : [.. t[name].Values.OrderBy(v => v.Ts).Select(v => (T)v.Row)];
        var db = new Database
        {
            Products = Rows<Product>(Tbl.Products), Customers = Rows<Customer>(Tbl.Customers), Trucks = Rows<Truck>(Tbl.Trucks),
            Transactions = Rows<Transaction>(Tbl.Transactions), Payments = Rows<Payment>(Tbl.Payments), Messages = Rows<OutboundMessage>(Tbl.Messages),
        };
        return masked
            ? db with
            {
                Products = [.. db.Products.Select(p => p with { BuyPrice = 0 })],
                Trucks = [.. db.Trucks.Select(x => x with { FreightCost = 0, OtherCosts = 0, Extra = x.Extra with { Expenses = null } })],
                Transactions = [.. db.Transactions.Select(x => x.Type == TransactionType.Buy ? x with { Price = 0 } : x)],
            }
            : db;
    }

    private static string Resource(Transaction t) => t.Type == TransactionType.Sell ? "sales" : t.TruckId is not null ? "trucks" : "purchases";

    private sealed class Client(InMemoryCloud s, string email) : ICloud
    {
        private MeInfo Me => s.Users[email];

        private void Gate()
        {
            if (!s.Online)
            {
                throw new CloudException(CloudErrorKind.Network, "offline");
            }
        }

        public Task<IReadOnlyList<ActivityEntry>> ActivityFeedAsync(long? before = null, CancellationToken ct = default)
        {
            Gate();
            IReadOnlyList<ActivityEntry> rows = [.. s.Activity.Where(r => before is null || long.Parse(r.Id, CultureInfo.InvariantCulture) < before.Value).Take(100)];
            return Task.FromResult(rows);
        }

        public Task<MeInfo> MeAsync(CancellationToken ct = default)
        {
            Gate();
            return Task.FromResult(Me with { ServerMs = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds() + s.ServerOffsetMs, Reminders = s.Reminders });
        }

        public Task<DeviceInfo> RegisterDeviceAsync(string deviceId, string name, string platform, string appVersion, CancellationToken ct = default)
        {
            Gate();
            if (!s.DeviceCodes.TryGetValue(deviceId, out var code))
            {
                code = ((char)('A' + s._deviceCount++)).ToString();
                s.DeviceCodes[deviceId] = code;
            }

            return Task.FromResult(new DeviceInfo(deviceId, code));
        }

        public Task<PullPage> PullAsync(string? since, int limit, CancellationToken ct = default)
        {
            Gate();
            s.PullCalls++;
            var access = new Access(Me);
            var from = since is null ? long.MinValue : ParseTs(since);
            var picked = Tbl.All.ToDictionary(t => t, _ => new Dictionary<string, (object Row, long Ts)>(StringComparer.Ordinal));
            long? edge = null;
            var more = false;
            foreach (var t in Tbl.All)
            {
                if (!access.CanSee(t))
                {
                    continue;
                }

                var rows = s.Tables[t].Where(kv => kv.Value.Ts >= from).OrderBy(kv => kv.Value.Ts).ToList();
                var take = rows.Take(limit).ToList();
                foreach (var kv in take)
                {
                    picked[t][kv.Key] = kv.Value;
                }

                if (rows.Count > limit)
                {
                    more = true;
                    var e = take[^1].Value.Ts + 1;
                    edge = edge is null ? e : Math.Min(edge.Value, e);
                }
            }

            var data = Build(picked, masked: !access.CanSeeFinance, name => access.CanSee(name));
            return Task.FromResult(new PullPage(Stamp(s._ts), more, edge is null ? null : Stamp(edge.Value), data));
        }

        public Task<PushResult> PushAsync(string deviceId, Database changes, CancellationToken ct = default)
        {
            Gate();
            s.PushCalls++;
            var total = changes.Products.Count + changes.Customers.Count + changes.Trucks.Count + changes.Transactions.Count + changes.Payments.Count + changes.Messages.Count;
            if (total > 500)
            {
                throw new CloudException(CloudErrorKind.Invalid, "too_many_rows");
            }

            var access = new Access(Me);
            var applied = Tbl.All.ToDictionary(t => t, _ => 0);
            var skipped = Tbl.All.ToDictionary(t => t, _ => 0);
            var rejected = new List<Rejection>();

            void Apply<T>(string table, IReadOnlyList<T> rows, Func<T, string> id, Func<T, long> stamp, Func<T, bool> deleted, Func<T, string> resource, Func<T, string?>? missing = null)
            {
                foreach (var r in rows)
                {
                    var key = id(r);
                    var exists = s.Tables[table].TryGetValue(key, out var cur);
                    var action = !exists ? "create" : deleted(r) && !deleted((T)cur.Row) ? "delete" : "edit";
                    var perm = resource(r) + "." + action;
                    if (!access.Can(perm) && !(table == Tbl.Messages && access.CanSendReminders))
                    {
                        rejected.Add(new Rejection(table, key, "permission_denied", "permission_denied: " + perm, null));
                        continue;
                    }

                    if (missing?.Invoke(r) is { } what)
                    {
                        rejected.Add(new Rejection(table, key, "missing_reference", what, null));
                        continue;
                    }

                    if (exists && stamp(r) <= stamp((T)cur.Row))
                    {
                        skipped[table]++;
                        continue;
                    }

                    var toStore = r;
                    if (r is Transaction tx && exists && !access.CanSeeFinance && ((Transaction)cur.Row).Type == TransactionType.Buy)
                    {
                        toStore = (T)(object)(tx with { Price = ((Transaction)cur.Row).Price });
                    }

                    s.Tables[table][key] = (toStore!, ++s._ts);
                    applied[table]++;
                }
            }

            bool Has(string table, string id) => s.Tables[table].ContainsKey(id);
            Apply(Tbl.Products, changes.Products, x => x.Id, x => x.UpdatedAt, x => x.Deleted, _ => "products");
            Apply(Tbl.Customers, changes.Customers, x => x.Id, x => x.UpdatedAt, x => x.Deleted, _ => "customers");
            Apply(Tbl.Trucks, changes.Trucks, x => x.Id, x => x.UpdatedAt, x => x.Deleted, _ => "trucks");
            Apply(Tbl.Transactions, changes.Transactions, x => x.Id, x => x.UpdatedAt, x => x.Deleted, Resource,
                x => !Has(Tbl.Products, x.ProductId) ? "product missing" : x.TruckId is { } tr && !Has(Tbl.Trucks, tr) ? "truck missing" : x.CustomerId is { } c && !Has(Tbl.Customers, c) ? "customer missing" : null);
            Apply(Tbl.Payments, changes.Payments, x => x.Id, x => x.UpdatedAt, x => x.Deleted, _ => "payments", x => !Has(Tbl.Customers, x.CustomerId) ? "customer missing" : null);
            Apply(Tbl.Messages, changes.Messages, x => x.Id, x => x.UpdatedAt, x => x.Deleted, _ => "reminders");
            return Task.FromResult(new PushResult(applied, skipped, rejected));
        }

        public Task<StatsInfo> StatsAsync(CancellationToken ct = default)
        {
            Gate();
            var access = new Access(Me);
            var db = s.Snapshot();
            var tables = Tbl.All.Where(access.CanSee).ToDictionary(t => t, t => new TableStats(s.Tables[t].Count, s.Tables[t].Count, Checksums.For(db, t)));
            return Task.FromResult(new StatsInfo(tables, null, null));
        }

        public Task<int> GenerateRemindersAsync(bool ignoreRepeat, CancellationToken ct = default) { Gate(); return Task.FromResult(0); }

        public Task<IReadOnlyList<CloudUser>> ListUsersAsync(CancellationToken ct = default)
        {
            Gate();
            return Task.FromResult<IReadOnlyList<CloudUser>>([.. s.Users.Values.Select(u => new CloudUser
            {
                Id = u.UserId, Email = u.Email, FullName = u.FullName, Role = u.Role, Permissions = u.EffectivePermissions, EffectivePermissions = u.EffectivePermissions,
                Active = s.Logins.TryGetValue(u.Email, out var l) ? l.Active : true,
            })]);
        }

        public Task<PermissionCatalog> CatalogAsync(CancellationToken ct = default)
        {
            var groups = new[] { "products", "sales", "purchases", "trucks", "customers", "payments" }.Select(g => new PermissionGroup(g, g,
                [.. new[] { "view", "create", "edit", "delete" }.Select(a => new PermissionItem($"{g}.{a}", a))])).ToList();
            groups.Add(new PermissionGroup("other", "أخرى", [.. new[] { "reminders.send", "reminders.manage", "finance.view", "reports.view", "settings.edit", "users.manage" }.Select(k => new PermissionItem(k, k))]));
            var presets = new List<PermissionPreset>
            {
                new("cashier", "كاشير", ["products.view", "sales.view", "sales.create", "customers.view", "customers.create", "customers.edit", "payments.view", "payments.create", "reminders.send"]),
                new("viewer", "عرض فقط", ["products.view", "sales.view", "purchases.view", "trucks.view", "customers.view", "payments.view", "reports.view"]),
            };
            return Task.FromResult(new PermissionCatalog(groups, presets));
        }

        public Task<CloudUser> CreateUserAsync(NewUser user, CancellationToken ct = default)
        {
            Gate();
            var email = CloudConfig.LoginEmail(user.Login);
            if (s.Users.ContainsKey(email))
            {
                throw new CloudException(CloudErrorKind.Conflict, "exists");
            }

            var me = user.Role == "manager" ? Manager(email) with { FullName = user.FullName, IsOwner = false } : Supervisor(email, [.. user.Permissions]) with { FullName = user.FullName };
            s.Users[email] = me;
            s.Logins[email] = (user.Password, true);
            return Task.FromResult(new CloudUser { Id = me.UserId, Email = email, FullName = user.FullName, Role = user.Role, Permissions = user.Permissions, EffectivePermissions = me.EffectivePermissions });
        }

        public Task<CloudUser> UpdateUserAsync(string userId, UserPatch patch, CancellationToken ct = default)
        {
            Gate();
            var u = s.Users.Values.First(x => x.UserId == userId);
            var next = u with
            {
                FullName = patch.FullName ?? u.FullName, Role = patch.Role ?? u.Role,
                EffectivePermissions = patch.Permissions is { } p ? [.. p] : u.EffectivePermissions,
            };
            s.Users[u.Email] = next;
            if (patch.Active is { } a && s.Logins.TryGetValue(u.Email, out var l))
            {
                s.Logins[u.Email] = (l.Password, a);
            }

            return Task.FromResult(new CloudUser { Id = userId, Email = u.Email, FullName = next.FullName, Role = next.Role, Active = patch.Active ?? true });
        }

        public Task SetPasswordAsync(string userId, string password, CancellationToken ct = default)
        {
            Gate();
            var u = s.Users.Values.First(x => x.UserId == userId);
            s.Logins[u.Email] = (password, true);
            return Task.CompletedTask;
        }

        public Task UpdateShopAsync(ShopPatch patch, CancellationToken ct = default)
        {
            Gate();
            if (patch.Reminders is { } r)
            {
                s.Reminders = r;
            }

            return Task.CompletedTask;
        }
    }
}
