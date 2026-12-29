using System.Globalization;
using System.Net;
using System.Net.Http.Headers;
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;

namespace Makhzan.Core.Cloud;

/// <summary>
/// عميل Supabase عبر HTTP: الدخول (Auth)، دوال RPC (<c>/rest/v1/rpc</c>)، ودالة Edge للمستخدمين.
/// يجدّد التوكن تلقائياً (قبل انتهائه أو عند 401 مرة واحدة)، ويحوّل الأخطاء إلى <see cref="CloudException"/>.
/// العقد موثَّق في supabase/README.md.
/// </summary>
public sealed class SupabaseCloud(HttpClient http, CloudConfig config, ISessionStore sessions, Func<long>? nowMs = null) : ICloud, ICloudAuth, IDisposable
{
    private readonly Func<long> _now = nowMs ?? (() => DateTimeOffset.UtcNow.ToUnixTimeMilliseconds());
    private readonly SemaphoreSlim _refreshGate = new(1, 1);
    private SessionInfo? _session = sessions.Load();

    public void Dispose() => _refreshGate.Dispose();

    public bool HasSession => _session is not null;

    public string? CurrentEmail => _session?.Email;

    // ------------------------------------------------------------------------------------------ الدخول
    public async Task<SessionInfo> LoginAsync(string login, string password, CancellationToken ct = default)
    {
        var body = new JsonObject { ["email"] = CloudConfig.LoginEmail(login), ["password"] = password };
        using var res = await SendRawAsync(HttpMethod.Post, "/auth/v1/token?grant_type=password", body, bearer: null, ct).ConfigureAwait(false);
        var text = await res.Content.ReadAsStringAsync(ct).ConfigureAwait(false);
        if (!res.IsSuccessStatusCode)
        {
            var code = Field(text, "error_code") ?? Field(text, "code");
            if (code == "user_banned")
            {
                throw new CloudException(CloudErrorKind.AccountDisabled, "user banned", code, (int)res.StatusCode);
            }

            throw res.StatusCode == HttpStatusCode.BadRequest || res.StatusCode == HttpStatusCode.Unauthorized
                ? new CloudException(CloudErrorKind.BadCredentials, Field(text, "msg") ?? "invalid credentials", code, (int)res.StatusCode)
                : Map((int)res.StatusCode, text);
        }

        var s = ParseSession(text);
        _session = s;
        sessions.Save(s);
        return s;
    }

    public Task LogoutAsync()
    {
        _session = null;
        sessions.Clear();
        return Task.CompletedTask;
    }

    private SessionInfo ParseSession(string text)
    {
        using var doc = JsonDocument.Parse(text);
        var r = doc.RootElement;
        var expiresIn = r.TryGetProperty("expires_in", out var e) && e.TryGetInt64(out var sec) ? sec : 3600;
        var user = r.TryGetProperty("user", out var u) ? u : default;
        return new SessionInfo(
            r.GetProperty("access_token").GetString()!,
            r.GetProperty("refresh_token").GetString()!,
            _now() + (expiresIn * 1000),
            user.ValueKind == JsonValueKind.Object && user.TryGetProperty("id", out var id) ? id.GetString() ?? "" : "",
            user.ValueKind == JsonValueKind.Object && user.TryGetProperty("email", out var em) ? em.GetString() ?? "" : "");
    }

    private async Task<string> TokenAsync(bool forceRefresh, CancellationToken ct)
    {
        var s = _session ?? throw new CloudException(CloudErrorKind.Unauthorized, "no session");
        if (!forceRefresh && s.ExpiresAtMs - _now() > 60_000)
        {
            return s.AccessToken;
        }

        await _refreshGate.WaitAsync(ct).ConfigureAwait(false);
        try
        {
            var cur = _session ?? throw new CloudException(CloudErrorKind.Unauthorized, "no session");
            if (!forceRefresh && cur.ExpiresAtMs - _now() > 60_000)
            {
                return cur.AccessToken; // جدّدها طلب آخر للتو
            }

            var body = new JsonObject { ["refresh_token"] = cur.RefreshToken };
            using var res = await SendRawAsync(HttpMethod.Post, "/auth/v1/token?grant_type=refresh_token", body, bearer: null, ct).ConfigureAwait(false);
            var text = await res.Content.ReadAsStringAsync(ct).ConfigureAwait(false);
            if (!res.IsSuccessStatusCode)
            {
                if ((int)res.StatusCode is >= 400 and < 500)
                {
                    _session = null;
                    sessions.Clear();
                    throw new CloudException(Field(text, "error_code") == "user_banned" ? CloudErrorKind.AccountDisabled : CloudErrorKind.Unauthorized,
                        "refresh failed", Field(text, "error_code"), (int)res.StatusCode);
                }

                throw Map((int)res.StatusCode, text);
            }

            var ns = ParseSession(text);
            _session = ns;
            sessions.Save(ns);
            return ns.AccessToken;
        }
        finally
        {
            _refreshGate.Release();
        }
    }

    // ------------------------------------------------------------------------------------------ النقل
    private async Task<HttpResponseMessage> SendRawAsync(HttpMethod method, string path, JsonNode? body, string? bearer, CancellationToken ct)
    {
        var req = new HttpRequestMessage(method, config.Url.TrimEnd('/') + path);
        req.Headers.TryAddWithoutValidation("apikey", config.Key);
        if (path == "/rest/v1/rpc/api_register_device")
        {
            var baghdad = DateTimeOffset.FromUnixTimeMilliseconds(_now()).ToOffset(TimeSpan.FromHours(3));
            req.Headers.TryAddWithoutValidation("X-Makhzan-Date", baghdad.ToString("yyyy-MM-dd", CultureInfo.InvariantCulture));
        }
        if (bearer is not null)
        {
            req.Headers.Authorization = new AuthenticationHeaderValue("Bearer", bearer);
        }

        if (body is not null)
        {
            req.Content = new StringContent(body.ToJsonString(), Encoding.UTF8, "application/json");
        }

        try
        {
            return await http.SendAsync(req, ct).ConfigureAwait(false);
        }
        catch (HttpRequestException ex)
        {
            throw new CloudException(CloudErrorKind.Network, ex.Message, null, 0, ex);
        }
        catch (TaskCanceledException ex) when (!ct.IsCancellationRequested)
        {
            throw new CloudException(CloudErrorKind.Network, "timeout", null, 0, ex);
        }
    }

    /// <summary>طلب موثَّق: يجدّد التوكن عند 401 ويعيد المحاولة مرة واحدة.</summary>
    private async Task<(int Status, string Text)> AuthedAsync(HttpMethod method, string path, JsonNode? body, CancellationToken ct)
    {
        for (var attempt = 0; ; attempt++)
        {
            var token = await TokenAsync(forceRefresh: attempt > 0, ct).ConfigureAwait(false);
            using var res = await SendRawAsync(method, path, body, token, ct).ConfigureAwait(false);
            var text = await res.Content.ReadAsStringAsync(ct).ConfigureAwait(false);
            if (res.StatusCode == HttpStatusCode.Unauthorized && attempt == 0 && !IsDbDenied(text))
            {
                continue;
            }

            return ((int)res.StatusCode, text);
        }
    }

    // رفض من قاعدة البيانات (SQLSTATE 42501) وليس من بوابة الـJWT
    private static bool IsDbDenied(string text) => Field(text, "code") == "42501";

    private async Task<JsonElement> RpcAsync(string name, JsonObject args, CancellationToken ct)
    {
        var (status, text) = await AuthedAsync(HttpMethod.Post, "/rest/v1/rpc/" + name, args, ct).ConfigureAwait(false);
        if (status is < 200 or >= 300)
        {
            throw Map(status, text);
        }

        using var doc = JsonDocument.Parse(string.IsNullOrWhiteSpace(text) ? "null" : text);
        return doc.RootElement.Clone();
    }

    private async Task<JsonElement> EdgeAsync(string function, JsonObject body, CancellationToken ct)
    {
        var (status, text) = await AuthedAsync(HttpMethod.Post, "/functions/v1/" + function, body, ct).ConfigureAwait(false);
        JsonElement root;
        try
        {
            using var doc = JsonDocument.Parse(text);
            root = doc.RootElement.Clone();
        }
        catch (JsonException)
        {
            throw Map(status, text);
        }

        if (status is >= 200 and < 300 && root.TryGetProperty("ok", out var ok) && ok.ValueKind == JsonValueKind.True)
        {
            return root;
        }

        var code = root.TryGetProperty("error", out var er) && er.ValueKind == JsonValueKind.Object && er.TryGetProperty("code", out var c) ? c.GetString() : null;
        var msg = er.ValueKind == JsonValueKind.Object && er.TryGetProperty("message", out var m) ? m.GetString() ?? "" : text;
        throw code switch
        {
            "unauthenticated" => new CloudException(CloudErrorKind.Unauthorized, msg, code, status),
            "forbidden" => new CloudException(CloudErrorKind.Forbidden, msg, code, status),
            "email_exists" or "conflict" => new CloudException(CloudErrorKind.Conflict, msg, code, status),
            "invalid" or "auth_error" or "not_found" => new CloudException(CloudErrorKind.Invalid, msg, code, status),
            _ => new CloudException(CloudErrorKind.Server, msg, code, status),
        };
    }

    private static string? Field(string text, string name)
    {
        try
        {
            using var doc = JsonDocument.Parse(text);
            if (doc.RootElement.ValueKind == JsonValueKind.Object && doc.RootElement.TryGetProperty(name, out var v))
            {
                return v.ValueKind == JsonValueKind.String ? v.GetString() : v.ToString();
            }
        }
        catch (JsonException)
        {
        }

        return null;
    }

    /// <summary>خطأ PostgREST/البوابة ← <see cref="CloudException"/> (الجدول في supabase/README.md).</summary>
    private static CloudException Map(int status, string text)
    {
        var code = Field(text, "code");
        var msg = Field(text, "message") ?? Field(text, "msg") ?? text;
        if (code == "42501" || status is 401 or 403)
        {
            if (msg.Contains("account_disabled", StringComparison.Ordinal) || msg.Contains("not_a_member", StringComparison.Ordinal))
            {
                return new CloudException(CloudErrorKind.AccountDisabled, msg, code, status);
            }

            if (msg.Contains("permission_denied", StringComparison.Ordinal))
            {
                return new CloudException(CloudErrorKind.Forbidden, msg, code, status);
            }

            return new CloudException(CloudErrorKind.Unauthorized, msg, code, status);
        }

        return status switch
        {
            400 => new CloudException(CloudErrorKind.Invalid, msg, code, status),
            409 => new CloudException(CloudErrorKind.Conflict, msg, code, status),
            _ => new CloudException(CloudErrorKind.Server, msg, code, status),
        };
    }

    // ------------------------------------------------------------------------------------------ الواجهة
    public async Task<IReadOnlyList<Booking>> SyncBookingsAsync(IReadOnlyList<Booking> pending, CancellationToken ct = default)
    {
        var r = await RpcAsync("api_bookings_sync", new JsonObject { ["p_items"] = JsonSerializer.SerializeToNode(pending, Makhzan.Core.Storage.MakhzanJson.Options) }, ct).ConfigureAwait(false);
        return JsonSerializer.Deserialize<List<Booking>>(r, Makhzan.Core.Storage.MakhzanJson.Options) ?? [];
    }
    private static StockLimit? ReadLimit(JsonElement r) => r.TryGetProperty("stock_limit", out var value)
        ? new StockLimit(value.GetInt32(), r.GetProperty("stock_revision").GetInt64()) : null;

    public async Task<StockLimit> SetStockLimitAsync(int limit, CancellationToken ct = default)
    {
        var r = await RpcAsync("api_set_stock_limit", new JsonObject { ["p_limit"] = limit }, ct).ConfigureAwait(false);
        return ReadLimit(r) ?? throw new JsonException();
    }

    public async Task<ChatInbox> TeamInboxAsync(string? after, CancellationToken ct = default)
    {
        var r = await RpcAsync("api_chat_inbox", new JsonObject { ["p_after"] = after }, ct).ConfigureAwait(false);
        return new ChatInbox(Str(r,"cursor"), [..r.GetProperty("items").EnumerateArray().Select(o => new ChatInboxMessage(Str(o,"id"),Str(o,"sender"),Str(o,"name"),o.GetProperty("group").GetBoolean(),Str(o,"booking_id"),Str(o,"booking_kind"),Str(o,"summary"),Str(o,"stock_product_id")))], ReadLimit(r));
    }
    public async Task<IReadOnlyList<TeamMember>> TeamMembersAsync(CancellationToken ct = default)
    {
        var r = await RpcAsync("api_chat_members", [], ct).ConfigureAwait(false);
        return [.. r.EnumerateArray().Select(o => new TeamMember(Str(o,"id"), Str(o,"name"), Str(o,"role")))];
    }
    public async Task<IReadOnlyList<TeamMessage>> TeamMessagesAsync(string? peer, string? before = null, CancellationToken ct = default)
    {
        var r = await RpcAsync("api_chat_read", new JsonObject { ["p_peer"] = peer, ["p_before"] = before }, ct).ConfigureAwait(false);
        return [.. r.EnumerateArray().Select(o => new TeamMessage(Str(o,"id"), Str(o,"sender"), Str(o,"name"), Str(o,"body"), Str(o,"at"), Str(o,"cursor"),false,Str(o,"booking_id"),Str(o,"booking_kind")))];
    }
    public async Task SendTeamMessageAsync(string id, string? peer, string body, CancellationToken ct = default)
    {
        await RpcAsync("api_chat_send", new JsonObject { ["p_id"] = id, ["p_peer"] = peer, ["p_body"] = body }, ct).ConfigureAwait(false);
    }
    public async Task<IReadOnlyList<ActivityEntry>> ActivityFeedAsync(long? before = null, CancellationToken ct = default)
    {
        var r = await RpcAsync("api_activity_feed", new JsonObject { ["p_before"] = before }, ct).ConfigureAwait(false);
        return [.. r.EnumerateArray().Select(o => new ActivityEntry(Str(o,"id"), Str(o,"actor_name"), Str(o,"at"), Str(o,"table"), Str(o,"op"), Str(o,"label"),
                Str(o,"row_id"), Str(o,"customer_id"), Str(o,"truck_id"), Str(o,"headline"), Str(o,"detail")))];
    }

    public async Task<MeInfo> MeAsync(CancellationToken ct = default)
    {
        var r = await RpcAsync("api_me", [], ct).ConfigureAwait(false);
        var u = r.GetProperty("user");
        var s = r.GetProperty("shop");
        var st = s.GetProperty("settings");
        var rem = st.GetProperty("reminders");
        var rec = st.GetProperty("receipt");
        return new MeInfo
        {
            UserId = Str(u, "id"),
            Email = Str(u, "email"),
            FullName = Str(u, "full_name"),
            Phone = Str(u, "phone"),
            Role = Str(u, "role"),
            Preset = Str(u, "preset"),
            IsOwner = u.TryGetProperty("is_owner", out var owner) && owner.ValueKind is JsonValueKind.True or JsonValueKind.False ? (bool?)owner.GetBoolean() : null,
            EffectivePermissions = Strings(u, "effective_permissions"),
            ShopId = Str(s, "id"),
            ShopName = Str(s, "name"),
            ShopPhone = Str(s, "phone"),
            ShopAddress = Str(s, "address"),
            Timezone = Str(s, "timezone"),
            Reminders = new ReminderSettings(
                rem.GetProperty("enabled").GetBoolean(), rem.GetProperty("auto_send").GetBoolean(), Dec(rem, "min_balance"),
                (int)Dec(rem, "min_days"), (int)Dec(rem, "repeat_every_days"), (int)Dec(rem, "hour_local"), Str(rem, "template"), Str(rem,"statement_template"), Str(rem,"days_template")),
            Receipt = new ReceiptSettings(Str(rec, "footer"), rec.GetProperty("show_balance").GetBoolean()),
            ServerMs = r.GetProperty("server_ms").GetInt64(),
            MinClientVersion = r.GetProperty("config").TryGetProperty("min_client_version", out var mv) ? mv.GetString() ?? "0.0.0" : "0.0.0",
        };
    }

    public async Task<DeviceInfo> RegisterDeviceAsync(string deviceId, string name, string platform, string appVersion, CancellationToken ct = default)
    {
        var r = await RpcAsync("api_register_device", new JsonObject
        {
            ["p_device_id"] = deviceId,
            ["p_name"] = name,
            ["p_platform"] = platform,
            ["p_app_version"] = appVersion,
        }, ct).ConfigureAwait(false);
        return new DeviceInfo(Str(r, "device_id"), Str(r, "code"));
    }

    public async Task<PullPage> PullAsync(string? since, int limit, CancellationToken ct = default)
    {
        var r = await RpcAsync("api_sync_pull", new JsonObject { ["p_since"] = since, ["p_limit"] = limit }, ct).ConfigureAwait(false);
        List<T> Rows<T>(string key) => r.TryGetProperty(key, out var a) && a.ValueKind == JsonValueKind.Array
            ? JsonSerializer.Deserialize<List<T>>(a, CloudJson.Options) ?? []
            : [];
        var data = new Database
        {
            Products = Rows<Product>(Tables.Products),
            Customers = Rows<Customer>(Tables.Customers),
            Trucks = Rows<Truck>(Tables.Trucks),
            Transactions = Rows<Transaction>(Tables.Transactions),
            Payments = Rows<Payment>(Tables.Payments),
            Messages = Rows<OutboundMessage>(Tables.Messages),
        };
        var next = r.TryGetProperty("next_since", out var ns) && ns.ValueKind == JsonValueKind.String ? ns.GetString() : null;
        return new PullPage(Str(r, "server_time"), r.GetProperty("has_more").GetBoolean(), next, data);
    }

    public async Task<PushResult> PushAsync(string deviceId, Database changes, CancellationToken ct = default)
    {
        var ch = new JsonObject { ["device_id"] = deviceId };
        void Put<T>(string key, IReadOnlyList<T> rows)
        {
            if (rows.Count > 0)
            {
                ch[key] = JsonSerializer.SerializeToNode(rows, CloudJson.Options);
            }
        }

        Put(Tables.Products, changes.Products);
        Put(Tables.Customers, changes.Customers);
        Put(Tables.Trucks, changes.Trucks);
        Put(Tables.Transactions, changes.Transactions);
        Put(Tables.Payments, changes.Payments);
        Put(Tables.Messages, changes.Messages);

        var r = await RpcAsync("api_sync_push", new JsonObject { ["p_changes"] = ch }, ct).ConfigureAwait(false);
        Dictionary<string, int> Counts(string key) => r.GetProperty(key).EnumerateObject().ToDictionary(p => p.Name, p => p.Value.GetInt32());
        var rejected = r.GetProperty("rejected").EnumerateArray().Select(x => new Rejection(
            Str(x, "table"), Str(x, "id"), Str(x, "code"), Str(x, "message"),
            x.TryGetProperty("constraint", out var c) && c.ValueKind == JsonValueKind.String ? c.GetString() : null)).ToList();
        return new PushResult(Counts("applied"), Counts("skipped"), rejected);
    }

    public async Task<StatsInfo> StatsAsync(CancellationToken ct = default)
    {
        var r = await RpcAsync("api_stats", [], ct).ConfigureAwait(false);
        var tables = r.GetProperty("tables").EnumerateObject().ToDictionary(
            p => p.Name,
            p => new TableStats(p.Value.GetProperty("total").GetInt32(), p.Value.GetProperty("active").GetInt32(), Str(p.Value, "checksum")));
        static int? OptInt(JsonElement e, string k) => e.TryGetProperty(k, out var v) && v.ValueKind == JsonValueKind.Number ? v.GetInt32() : null;
        return new StatsInfo(tables, OptInt(r, "negative_stock_products"), OptInt(r, "queued_reminders"));
    }

    public async Task<int> GenerateRemindersAsync(bool ignoreRepeat, CancellationToken ct = default)
    {
        var r = await RpcAsync("api_generate_reminders_now", new JsonObject { ["p_ignore_repeat"] = ignoreRepeat }, ct).ConfigureAwait(false);
        return r.GetProperty("created").GetInt32();
    }

    public async Task<IReadOnlyList<CloudUser>> ListUsersAsync(CancellationToken ct = default)
    {
        var r = await RpcAsync("api_list_users", [], ct).ConfigureAwait(false);
        return [.. r.EnumerateArray().Select(ParseUser)];
    }

    public async Task<PermissionCatalog> CatalogAsync(CancellationToken ct = default)
    {
        var r = await RpcAsync("api_permission_catalog", [], ct).ConfigureAwait(false);
        var groups = r.GetProperty("groups").EnumerateArray().Select(g => new PermissionGroup(
            Str(g, "key"), Wording.Fix(Str(g, "label")),
            [.. g.GetProperty("permissions").EnumerateArray().Select(p => new PermissionItem(Str(p, "key"), Str(p, "label")))])).ToList();
        var presets = r.GetProperty("presets").EnumerateArray().Select(p => new PermissionPreset(Str(p, "key"), Wording.Fix(Str(p, "label")), Strings(p, "permissions"))).ToList();
        return new PermissionCatalog(groups, presets);
    }

    public async Task<CloudUser> CreateUserAsync(NewUser user, CancellationToken ct = default)
    {
        var body = new JsonObject
        {
            ["action"] = "create",
            ["password"] = user.Password,
            ["full_name"] = user.FullName,
            ["role"] = user.Role,
            ["permissions"] = new JsonArray([.. user.Permissions.Select(p => (JsonNode?)JsonValue.Create(p))]),
            ["phone"] = user.Phone,
        };
        body[user.Login.Contains('@', StringComparison.Ordinal) ? "email" : "username"] = user.Login.Trim().ToLowerInvariant();
        if (user.Preset is not null)
        {
            body["preset"] = user.Preset;
        }

        var r = await EdgeAsync("admin-users", body, ct).ConfigureAwait(false);
        return ParseUser(r.GetProperty("user"));
    }

    public async Task<CloudUser> UpdateUserAsync(string userId, UserPatch patch, CancellationToken ct = default)
    {
        var body = new JsonObject { ["action"] = "update", ["user_id"] = userId };
        if (patch.FullName is not null) { body["full_name"] = patch.FullName; }
        if (patch.Phone is not null) { body["phone"] = patch.Phone; }
        if (patch.Role is not null) { body["role"] = patch.Role; }
        if (patch.Permissions is not null) { body["permissions"] = new JsonArray([.. patch.Permissions.Select(p => (JsonNode?)JsonValue.Create(p))]); }
        if (patch.Preset is not null) { body["preset"] = patch.Preset; }
        if (patch.Active is not null) { body["active"] = patch.Active; }
        var r = await EdgeAsync("admin-users", body, ct).ConfigureAwait(false);
        return ParseUser(r.GetProperty("user"));
    }

    public async Task SetPasswordAsync(string userId, string password, CancellationToken ct = default) =>
        await EdgeAsync("admin-users", new JsonObject { ["action"] = "set_password", ["user_id"] = userId, ["password"] = password }, ct).ConfigureAwait(false);

    public async Task UpdateShopAsync(ShopPatch patch, CancellationToken ct = default)
    {
        var p = new JsonObject();
        if (patch.Reminders is { } r)
        {
            p["reminders"] = new JsonObject
            {
                ["enabled"] = r.Enabled,
                ["auto_send"] = r.AutoSend,
                ["min_balance"] = r.MinBalance,
                ["min_days"] = r.MinDays,
                ["repeat_every_days"] = r.RepeatEveryDays,
                ["hour_local"] = r.HourLocal,
                ["template"] = r.Template,
                ["statement_template"] = r.StatementTemplate,
                ["days_template"] = r.DaysTemplate,
            };
        }

        if (patch.Receipt is { } c)
        {
            p["receipt"] = new JsonObject { ["footer"] = c.Footer, ["show_balance"] = c.ShowBalance };
        }

        await RpcAsync("api_update_shop", new JsonObject { ["p_patch"] = p }, ct).ConfigureAwait(false);
    }

    // ------------------------------------------------------------------------------------------ تحليل
    private static string Str(JsonElement e, string key) =>
        e.TryGetProperty(key, out var v) && v.ValueKind == JsonValueKind.String ? v.GetString() ?? "" : "";

    private static decimal Dec(JsonElement e, string key) =>
        e.TryGetProperty(key, out var v) && v.ValueKind == JsonValueKind.Number ? v.GetDecimal() : 0m;

    private static List<string> Strings(JsonElement e, string key) =>
        e.TryGetProperty(key, out var v) && v.ValueKind == JsonValueKind.Array ? [.. v.EnumerateArray().Select(x => x.GetString() ?? "")] : [];

    private static CloudUser ParseUser(JsonElement u) => new()
    {
        Id = Str(u, "id"),
        Email = Str(u, "email"),
        FullName = Str(u, "full_name"),
        Phone = Str(u, "phone"),
        Role = Str(u, "role"),
        Preset = Str(u, "preset"),
        Permissions = Strings(u, "permissions"),
        EffectivePermissions = Strings(u, "effective_permissions"),
        Active = !u.TryGetProperty("active", out var a) || a.ValueKind != JsonValueKind.False,
        LastSignInAt = u.TryGetProperty("last_sign_in_at", out var l) && l.ValueKind == JsonValueKind.String ? l.GetString() : null,
        Devices = u.TryGetProperty("devices", out var d) && d.ValueKind == JsonValueKind.Number ? d.GetInt32() : 0,
    };

    internal static string Iso(DateTimeOffset t) => t.ToString("yyyy-MM-dd'T'HH:mm:ss.ffffffzzz", CultureInfo.InvariantCulture);
}
