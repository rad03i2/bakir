using System.Net;
using System.Text;
using System.Text.Json;
using Makhzan.Core.Cloud;
using Makhzan.Core.Model;

namespace Makhzan.Core.Tests;

internal sealed class StubHandler : HttpMessageHandler
{
    public sealed record Call(HttpMethod Method, string Path, string? Bearer, string? ApiKey, string Body, string? BaghdadDate);

    public List<Call> Calls { get; } = [];

    public Queue<Func<Call, HttpResponseMessage>> Script { get; } = new();

    protected override async Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken)
    {
        var body = request.Content is null ? "" : await request.Content.ReadAsStringAsync(cancellationToken);
        var call = new Call(request.Method, request.RequestUri!.PathAndQuery, request.Headers.Authorization?.Parameter,
            request.Headers.TryGetValues("apikey", out var k) ? k.First() : null, body, request.Headers.TryGetValues("X-Makhzan-Date", out var dates) ? dates.Single() : null);
        Calls.Add(call);
        return Script.Count > 0 ? Script.Dequeue()(call) : Json(HttpStatusCode.NotFound, "{}");
    }

    public static HttpResponseMessage Json(HttpStatusCode status, string json) =>
        new(status) { Content = new StringContent(json, Encoding.UTF8, "application/json") };

    public void Reply(HttpStatusCode status, string json) => Script.Enqueue(_ => Json(status, json));
}

public sealed class CloudHttpTests
{
    private const string TokenJson = """{"access_token":"AT1","refresh_token":"RT1","expires_in":3600,"user":{"id":"u1","email":"smoke@users.makhzan.invalid"}}""";

    private static (SupabaseCloud Cloud, StubHandler Stub, MemorySessionStore Store, Func<long> Clock, Action<long> Advance) Make()
    {
        var stub = new StubHandler();
        var store = new MemorySessionStore();
        long now = 1_000_000;
        var cloud = new SupabaseCloud(new HttpClient(stub), new CloudConfig("https://x.supabase.co", "PUBKEY"), store, () => now);
        return (cloud, stub, store, () => now, v => now += v);
    }

    private const string MeJson = """
        {"server_time":"2026-12-03T10:00:00.000001+00:00","server_ms":1700000000000,
         "user":{"id":"u1","email":"m@x","full_name":"باكر","phone":"","role":"manager","preset":"all","active":true,"is_owner":true,"permissions":[],"effective_permissions":["products.view","sales.view","finance.view"]},
         "shop":{"id":"s1","name":"مخزن الماء","phone":"","address":"","currency_code":"IQD","currency_symbol":"د.ع","timezone":"Asia/Baghdad",
           "settings":{"reminders":{"enabled":true,"auto_send":false,"min_balance":1,"min_days":7,"repeat_every_days":7,"hour_local":9,"template":"مرحبا {name}"},"receipt":{"footer":"شكراً","show_balance":true}}},
         "config":{"schema_version":1,"min_client_version":"0.4.0"}}
        """;

    [Fact]
    public async Task Permission_catalog_uses_the_trailer_wording()
    {
        var (cloud, stub, _, _, _) = Make();
        stub.Reply(HttpStatusCode.OK, TokenJson);
        await cloud.LoginAsync("Smoke", "pw");
        stub.Reply(HttpStatusCode.OK, """{"groups":[{"key":"trucks","label":"الشاحنات","permissions":[{"key":"trucks.view","label":"عرض"}]}],"presets":[{"key":"warehouse","label":"أمين مخزن (منتجات وشراء وشاحنات)","permissions":["trucks.view"]}]}""");
        var c = await cloud.CatalogAsync();
        Assert.Equal("التريلات", c.Groups[0].Label);
        Assert.Equal("أمين مخزن (منتجات وشراء وتريلات)", c.Presets[0].Label);
        Assert.Equal("عرض", c.Groups[0].Permissions[0].Label);
    }

    [Fact]
    public async Task Login_with_username_maps_to_internal_email_and_saves_the_session()
    {
        var (cloud, stub, store, _, _) = Make();
        stub.Reply(HttpStatusCode.OK, TokenJson);
        var s = await cloud.LoginAsync("Smoke", "pw");
        var call = Assert.Single(stub.Calls);
        Assert.Equal("/auth/v1/token?grant_type=password", call.Path);
        Assert.Equal("PUBKEY", call.ApiKey);
        Assert.Null(call.Bearer);
        using (var doc = JsonDocument.Parse(call.Body))
        {
            Assert.Equal("smoke@users.makhzan.invalid", doc.RootElement.GetProperty("email").GetString());
        }

        Assert.Equal("AT1", s.AccessToken);
        Assert.Equal(1_000_000 + 3_600_000, s.ExpiresAtMs);
        Assert.Equal("RT1", store.Load()!.RefreshToken);
        Assert.True(cloud.HasSession);

        await cloud.LogoutAsync();
        Assert.False(cloud.HasSession);
        Assert.Null(store.Load());
    }

    [Fact]
    public async Task The_same_account_can_be_signed_in_on_several_devices_at_once()
    {
        // كل جهاز له جلسته ورمز تحديثه؛ إنهاء جلسة جهاز محلي فقط ولا يرسل شيئاً للخادم فلا يمسّ الأجهزة الأخرى
        var (cloudA, stubA, _, _, _) = Make();
        var (cloudB, stubB, _, _, _) = Make();
        stubA.Reply(HttpStatusCode.OK, TokenJson);
        stubB.Reply(HttpStatusCode.OK, TokenJson);
        await cloudA.LoginAsync("bakir20r@gmail.com", "x");
        await cloudB.LoginAsync("bakir20r@gmail.com", "x");
        Assert.True(cloudA.HasSession && cloudB.HasSession);
        var before = stubA.Calls.Count;
        await cloudA.LogoutAsync();
        Assert.Equal(before, stubA.Calls.Count); // لا استدعاء لـ /auth/v1/logout (نطاقه عام ويُنهي كل الأجهزة)
        Assert.False(cloudA.HasSession);
        Assert.True(cloudB.HasSession);
    }

    [Fact]
    public async Task Login_with_email_keeps_it_and_errors_map()
    {
        var (cloud, stub, _, _, _) = Make();
        stub.Reply(HttpStatusCode.BadRequest, """{"code":400,"error_code":"invalid_credentials","msg":"Invalid login credentials"}""");
        var ex = await Assert.ThrowsAsync<CloudException>(() => cloud.LoginAsync("Bakir20@Gmail.com", "bad"));
        Assert.Equal(CloudErrorKind.BadCredentials, ex.Kind);
        using (var doc = JsonDocument.Parse(stub.Calls[0].Body))
        {
            Assert.Equal("bakir20@gmail.com", doc.RootElement.GetProperty("email").GetString());
        }

        stub.Reply(HttpStatusCode.BadRequest, """{"code":400,"error_code":"user_banned","msg":"User is banned"}""");
        Assert.Equal(CloudErrorKind.AccountDisabled, (await Assert.ThrowsAsync<CloudException>(() => cloud.LoginAsync("a@b.c", "x"))).Kind);
    }

    [Fact]
    public async Task Me_is_parsed_and_sent_with_both_headers()
    {
        var (cloud, stub, _, _, _) = Make();
        stub.Reply(HttpStatusCode.OK, TokenJson);
        await cloud.LoginAsync("a@b.c", "x");
        stub.Reply(HttpStatusCode.OK, MeJson);
        var me = await cloud.MeAsync();
        var call = stub.Calls[1];
        Assert.Equal("/rest/v1/rpc/api_me", call.Path);
        Assert.Equal("AT1", call.Bearer);
        Assert.Equal("PUBKEY", call.ApiKey);
        Assert.Equal("{}", call.Body);
        Assert.True(me.IsManager);
        Assert.True(me.IsOwner);
        Assert.Equal("مخزن الماء", me.ShopName);
        Assert.True(me.Can("finance.view"));
        Assert.False(me.Can("customers.view"));
        Assert.Equal(1700000000000, me.ServerMs);
        Assert.True(me.Reminders.Enabled);
        Assert.Equal("مرحبا {name}", me.Reminders.Template);
        Assert.Equal("0.4.0", me.MinClientVersion);
    }

    [Fact]
    public async Task Expiring_token_is_refreshed_first_and_a_gateway_401_retries_once()
    {
        var (cloud, stub, store, _, advance) = Make();
        stub.Reply(HttpStatusCode.OK, TokenJson);
        await cloud.LoginAsync("a@b.c", "x");
        advance(3_550_000); // بقي أقل من دقيقة
        stub.Reply(HttpStatusCode.OK, """{"access_token":"AT2","refresh_token":"RT2","expires_in":3600,"user":{"id":"u1","email":"a@b.c"}}""");
        stub.Reply(HttpStatusCode.OK, MeJson);
        await cloud.MeAsync();
        Assert.Equal("/auth/v1/token?grant_type=refresh_token", stub.Calls[1].Path);
        Assert.Contains("RT1", stub.Calls[1].Body, StringComparison.Ordinal);
        Assert.Equal("AT2", stub.Calls[2].Bearer);
        Assert.Equal("RT2", store.Load()!.RefreshToken);

        // 401 من البوابة (JWT منتهٍ): تجديد ثم إعادة المحاولة مرة
        stub.Reply(HttpStatusCode.Unauthorized, """{"message":"JWT expired"}""");
        stub.Reply(HttpStatusCode.OK, """{"access_token":"AT3","refresh_token":"RT3","expires_in":3600,"user":{"id":"u1","email":"a@b.c"}}""");
        stub.Reply(HttpStatusCode.OK, MeJson);
        await cloud.MeAsync();
        Assert.Equal("AT3", stub.Calls[^1].Bearer);

        // رفض من قاعدة البيانات (42501) لا يُعاد
        stub.Reply(HttpStatusCode.Forbidden, """{"code":"42501","message":"account_disabled"}""");
        var n = stub.Calls.Count;
        var ex = await Assert.ThrowsAsync<CloudException>(() => cloud.MeAsync());
        Assert.Equal(CloudErrorKind.AccountDisabled, ex.Kind);
        Assert.Equal(n + 1, stub.Calls.Count);
    }

    [Fact]
    public async Task Failed_refresh_clears_the_session_and_reports_unauthorized()
    {
        var (cloud, stub, store, _, advance) = Make();
        stub.Reply(HttpStatusCode.OK, TokenJson);
        await cloud.LoginAsync("a@b.c", "x");
        advance(3_600_000);
        stub.Reply(HttpStatusCode.BadRequest, """{"error_code":"refresh_token_not_found","msg":"x"}""");
        var ex = await Assert.ThrowsAsync<CloudException>(() => cloud.MeAsync());
        Assert.Equal(CloudErrorKind.Unauthorized, ex.Kind);
        Assert.False(cloud.HasSession);
        Assert.Null(store.Load());
    }

    [Theory]
    [InlineData(403, """{"code":"42501","message":"permission_denied: users.manage"}""", CloudErrorKind.Forbidden)]
    [InlineData(401, """{"code":"42501","message":"not_authenticated"}""", CloudErrorKind.Unauthorized)]
    [InlineData(403, """{"code":"42501","message":"not_a_member"}""", CloudErrorKind.AccountDisabled)]
    [InlineData(400, """{"code":"22023","message":"too_many_rows: at most 500"}""", CloudErrorKind.Invalid)]
    [InlineData(409, """{"code":"23505","message":"dup"}""", CloudErrorKind.Conflict)]
    [InlineData(500, """{"message":"boom"}""", CloudErrorKind.Server)]
    public async Task Rpc_errors_map_to_kinds(int status, string body, CloudErrorKind kind)
    {
        var (cloud, stub, _, _, _) = Make();
        stub.Reply(HttpStatusCode.OK, TokenJson);
        await cloud.LoginAsync("a@b.c", "x");
        stub.Reply((HttpStatusCode)status, body);
        var ex = await Assert.ThrowsAsync<CloudException>(() => cloud.MeAsync());
        Assert.Equal(kind, ex.Kind);
        Assert.False(string.IsNullOrWhiteSpace(ex.UserMessage));
    }

    private sealed class ThrowingHandler : HttpMessageHandler
    {
        protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken) =>
            throw new HttpRequestException("no route");
    }

    [Fact]
    public async Task Network_failure_is_reported_as_network()
    {
        using var cloud = new SupabaseCloud(new HttpClient(new ThrowingHandler()), new CloudConfig("https://x", "k"), new MemorySessionStore());
        var ex = await Assert.ThrowsAsync<CloudException>(() => cloud.LoginAsync("a@b.c", "x"));
        Assert.Equal(CloudErrorKind.Network, ex.Kind);
    }

    [Fact]
    public async Task Push_sends_snake_case_rows_with_explicit_nulls_and_parses_the_result()
    {
        var (cloud, stub, _, _, _) = Make();
        stub.Reply(HttpStatusCode.OK, TokenJson);
        await cloud.LoginAsync("a@b.c", "x");
        stub.Reply(HttpStatusCode.OK, """
            {"server_time":"t","applied":{"products":0,"customers":1,"trucks":0,"transactions":1,"payments":0,"outbound_messages":0},
             "skipped":{"products":0,"customers":0,"trucks":0,"transactions":0,"payments":0,"outbound_messages":0},
             "rejected":[{"table":"transactions","id":"t2","code":"permission_denied","message":"permission_denied: sales.create","constraint":null}]}
            """);
        var changes = new Database
        {
            Customers = [new Customer { Id = "c1", Name = "زبون", OpeningBalance = 5000, OpeningDate = new DateOnly(2026, 11, 3), UpdatedAt = 9 }],
            Transactions = [new Transaction { Id = "t1", Type = TransactionType.Sell, ProductId = "p1", Qty = 10, Price = 1000.5m, Date = new DateOnly(2026, 12, 3), CustomerId = "c1", PaidAmount = 4000, UpdatedAt = 10 }],
        };
        var res = await cloud.PushAsync("dev-1", changes);
        var call = stub.Calls[^1];
        Assert.Equal("/rest/v1/rpc/api_sync_push", call.Path);
        using var doc = JsonDocument.Parse(call.Body);
        var ch = doc.RootElement.GetProperty("p_changes");
        Assert.Equal("dev-1", ch.GetProperty("device_id").GetString());
        Assert.False(ch.TryGetProperty("products", out _)); // الجداول الفارغة لا تُرسل
        var c = ch.GetProperty("customers")[0];
        Assert.Equal("2026-11-03", c.GetProperty("opening_date").GetString());
        Assert.Equal(5000m, c.GetProperty("opening_balance").GetDecimal());
        Assert.True(c.GetProperty("reminders_enabled").GetBoolean());
        Assert.Equal(JsonValueKind.Number, c.GetProperty("payment_term_days").ValueKind);
        var t = ch.GetProperty("transactions")[0];
        Assert.Equal("sell", t.GetProperty("type").GetString());
        Assert.Equal(1000.5m, t.GetProperty("price").GetDecimal());
        Assert.Equal(4000m, t.GetProperty("paid_amount").GetDecimal());
        Assert.Equal(JsonValueKind.Null, t.GetProperty("truck_id").ValueKind); // null صريح يفرّغ العمود
        Assert.Equal("c1", t.GetProperty("customer_id").GetString());
        Assert.Equal(1, res.Applied["customers"]);
        var rj = Assert.Single(res.Rejected);
        Assert.Equal("permission_denied", rj.Code);
        Assert.Null(rj.Constraint);
    }

    [Fact]
    public async Task Pull_parses_rows_including_masked_nulls_and_paging()
    {
        var (cloud, stub, _, _, _) = Make();
        stub.Reply(HttpStatusCode.OK, TokenJson);
        await cloud.LoginAsync("a@b.c", "x");
        stub.Reply(HttpStatusCode.OK, """
            {"server_time":"2026-12-03T10:00:00.5+00:00","has_more":true,"next_since":"2026-12-03T09:59:59.000002+00:00",
             "products":[{"id":"p1","name":"ماء","unit":"كرتون","per_pallet":100,"buy_price":null,"sell_price":1000.5,"min_stock":10,"color":"#0f766e","extra":{},"updated_at":123,"deleted":false,"created_at":"x","created_by":null,"updated_by":null}],
             "customers":[{"id":"c1","name":"زبون","phone":"0770","phone2":"","address":"","area":"","category":"","notes":"","opening_balance":5000,"opening_date":"2026-11-03","credit_limit":0,"payment_term_days":7,"reminders_enabled":false,"updated_at":5,"deleted":false}],
             "trucks":[{"id":"tr1","truck_no":"T-1","plate":"1","driver_name":"","driver_phone":"","supplier":"","arrived_on":"2026-12-01","arrived_time":null,"freight_cost":null,"other_costs":null,"note":"","updated_at":6,"deleted":false}],
             "transactions":[{"id":"t1","type":"buy","product_id":"p1","qty":100,"price":null,"date":"2026-12-01","party":"","note":"","customer_id":null,"paid_amount":null,"truck_id":"tr1","receipt_no":"","device_id":null,"updated_at":7,"deleted":true}],
             "payments":[{"id":"y1","customer_id":"c1","amount":2000,"kind":"discount","method":"transfer","date":"2026-12-02","note":"","receipt_no":"A-0001","device_id":"d","updated_at":8,"deleted":false}],
             "outbound_messages":[{"id":"m1","kind":"reminder","mode":"manual","status":"queued","customer_id":"c1","phone_wa":"9647701234567","body":"نص","ref_type":null,"ref_id":null,"scheduled_for":"2026-12-03T06:00:00+00:00","sent_at":null,"attempts":0,"error":null,"provider_message_id":null,"balance_snapshot":9000,"updated_at":9,"deleted":false}]}
            """);
        var page = await cloud.PullAsync("2026-12-03T09:00:00.000000+00:00", 1000);
        using (var doc = JsonDocument.Parse(stub.Calls[^1].Body))
        {
            Assert.Equal("2026-12-03T09:00:00.000000+00:00", doc.RootElement.GetProperty("p_since").GetString());
            Assert.Equal(1000, doc.RootElement.GetProperty("p_limit").GetInt32());
        }

        Assert.True(page.HasMore);
        Assert.Equal("2026-12-03T09:59:59.000002+00:00", page.NextSince);
        Assert.Equal("2026-12-03T10:00:00.5+00:00", page.ServerTime);
        var p = Assert.Single(page.Data.Products);
        Assert.Equal(0, p.BuyPrice);
        Assert.Equal(1000.5m, p.SellPrice);
        var c = Assert.Single(page.Data.Customers);
        Assert.Equal(new DateOnly(2026, 11, 3), c.OpeningDate);
        Assert.False(c.RemindersEnabled);
        var tr = Assert.Single(page.Data.Trucks);
        Assert.Equal(0, tr.FreightCost);
        Assert.Null(tr.ArrivedTime);
        var t = Assert.Single(page.Data.Transactions);
        Assert.True(t.Deleted);
        Assert.Equal("tr1", t.TruckId);
        Assert.Null(t.PaidAmount);
        var y = Assert.Single(page.Data.Payments);
        Assert.Equal(PaymentKind.Discount, y.Kind);
        Assert.Equal(PaymentMethod.Transfer, y.Method);
        var m = Assert.Single(page.Data.Messages);
        Assert.Equal(9000, m.BalanceSnapshot);
        Assert.Equal("9647701234567", m.PhoneWa);
    }

    [Fact]
    public async Task Admin_calls_go_to_the_edge_function_and_map_errors()
    {
        var (cloud, stub, _, _, _) = Make();
        stub.Reply(HttpStatusCode.OK, TokenJson);
        await cloud.LoginAsync("a@b.c", "x");
        stub.Reply(HttpStatusCode.OK, """{"ok":true,"user":{"id":"u9","email":"ali@users.makhzan.invalid","full_name":"علي","role":"supervisor","permissions":["sales.create"],"effective_permissions":["sales.create","sales.view"],"active":true,"phone":"","preset":"custom"}}""");
        var u = await cloud.CreateUserAsync(new NewUser("Ali", "Passw0rd!", "علي", "supervisor", ["sales.create"], "0770"));
        var call = stub.Calls[^1];
        Assert.Equal("/functions/v1/admin-users", call.Path);
        Assert.Equal("AT1", call.Bearer);
        using (var doc = JsonDocument.Parse(call.Body))
        {
            Assert.Equal("create", doc.RootElement.GetProperty("action").GetString());
            Assert.Equal("ali", doc.RootElement.GetProperty("username").GetString());
            Assert.False(doc.RootElement.TryGetProperty("email", out _));
            Assert.Equal("sales.create", doc.RootElement.GetProperty("permissions")[0].GetString());
        }

        Assert.Equal("u9", u.Id);
        Assert.Contains("sales.view", u.EffectivePermissions);

        stub.Reply(HttpStatusCode.Conflict, """{"ok":false,"error":{"code":"email_exists","message":"x"}}""");
        Assert.Equal(CloudErrorKind.Conflict, (await Assert.ThrowsAsync<CloudException>(() => cloud.CreateUserAsync(new NewUser("ali@x.com", "Passw0rd!", "x", "manager", [])))).Kind);
        using (var doc = JsonDocument.Parse(stub.Calls[^1].Body))
        {
            Assert.Equal("ali@x.com", doc.RootElement.GetProperty("email").GetString());
        }

        stub.Reply(HttpStatusCode.Forbidden, """{"ok":false,"error":{"code":"forbidden","message":"managers only"}}""");
        Assert.Equal(CloudErrorKind.Forbidden, (await Assert.ThrowsAsync<CloudException>(() => cloud.SetPasswordAsync("u9", "Passw0rd!"))).Kind);

        stub.Reply(HttpStatusCode.OK, """{"ok":true,"user":{"id":"u9","active":false,"role":"supervisor","permissions":[],"effective_permissions":[]}}""");
        var off = await cloud.UpdateUserAsync("u9", new UserPatch(Active: false));
        Assert.False(off.Active);
        using var d2 = JsonDocument.Parse(stub.Calls[^1].Body);
        Assert.Equal("update", d2.RootElement.GetProperty("action").GetString());
        Assert.False(d2.RootElement.GetProperty("active").GetBoolean());
        Assert.False(d2.RootElement.TryGetProperty("role", out _));
    }

    [Fact]
    public async Task Stats_users_catalog_register_and_settings_calls()
    {
        var (cloud, stub, _, _, _) = Make();
        stub.Reply(HttpStatusCode.OK, TokenJson);
        await cloud.LoginAsync("a@b.c", "x");

        stub.Reply(HttpStatusCode.OK, """{"server_time":"t","device_id":"d1","code":"B"}""");
        var d = await cloud.RegisterDeviceAsync("d1", "جهازي", "windows", "0.4.0");
        Assert.Equal("B", d.Code);
        Assert.Equal("1970-01-01", stub.Calls[^1].BaghdadDate);
        Assert.Null(stub.Calls[0].BaghdadDate);
        using (var doc = JsonDocument.Parse(stub.Calls[^1].Body))
        {
            Assert.Equal("windows", doc.RootElement.GetProperty("p_platform").GetString());
            Assert.Equal("0.4.0", doc.RootElement.GetProperty("p_app_version").GetString());
        }

        stub.Reply(HttpStatusCode.OK, """{"server_time":"t","tables":{"products":{"total":2,"active":1,"last_server_ts":"x","checksum":"abc"}},"negative_stock_products":null,"debts":null,"queued_reminders":3}""");
        var st = await cloud.StatsAsync();
        Assert.Equal("abc", st.Tables["products"].Checksum);
        Assert.Null(st.NegativeStockProducts);
        Assert.Equal(3, st.QueuedReminders);

        stub.Reply(HttpStatusCode.OK, """[{"id":"u1","email":"m@x","full_name":"مدير","phone":"","role":"manager","preset":"all","permissions":[],"effective_permissions":["a"],"active":true,"created_at":"x","last_sign_in_at":"2026-12-01T00:00:00+00:00","devices":2}]""");
        var users = await cloud.ListUsersAsync();
        Assert.True(users[0].IsManager);
        Assert.Equal(2, users[0].Devices);

        stub.Reply(HttpStatusCode.OK, """{"groups":[{"key":"products","label":"المنتجات","permissions":[{"key":"products.view","label":"عرض"}]}],"presets":[{"key":"cashier","label":"كاشير","permissions":["sales.create"]}]}""");
        var cat = await cloud.CatalogAsync();
        Assert.Equal("products.view", cat.Groups[0].Permissions[0].Key);
        Assert.Equal(["sales.create"], cat.Presets[0].Permissions);

        stub.Reply(HttpStatusCode.OK, """{"created":4,"server_time":"t"}""");
        Assert.Equal(4, await cloud.GenerateRemindersAsync(true));
        using (var doc = JsonDocument.Parse(stub.Calls[^1].Body))
        {
            Assert.True(doc.RootElement.GetProperty("p_ignore_repeat").GetBoolean());
        }

        stub.Reply(HttpStatusCode.OK, "{}");
        await cloud.UpdateShopAsync(new ShopPatch(new ReminderSettings(true, false, 1000, 3, 5, 10, "قالب"), new ReceiptSettings("تذييل", false)));
        using var p = JsonDocument.Parse(stub.Calls[^1].Body);
        var patch = p.RootElement.GetProperty("p_patch");
        Assert.True(patch.GetProperty("reminders").GetProperty("enabled").GetBoolean());
        Assert.Equal(5, patch.GetProperty("reminders").GetProperty("repeat_every_days").GetInt32());
        Assert.False(patch.GetProperty("receipt").GetProperty("show_balance").GetBoolean());
    }
}
