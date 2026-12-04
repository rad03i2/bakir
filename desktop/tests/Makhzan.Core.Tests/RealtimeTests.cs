using System.Net;
using System.Net.WebSockets;
using System.Text;
using System.Text.Json;
using Makhzan.Core.Cloud;
using Makhzan.Testing;

namespace Makhzan.Core.Tests;

public sealed class RealtimeTests
{
    private static readonly Uri Uri = new("wss://x/realtime/v1/websocket?apikey=k");
    private static readonly TimeSpan[] Fast = [TimeSpan.FromMilliseconds(20), TimeSpan.FromMilliseconds(40)];

    private static async Task<bool> WaitAsync(Func<bool> cond, int ms = 3000)
    {
        var until = Environment.TickCount64 + ms;
        while (Environment.TickCount64 < until)
        {
            if (cond())
            {
                return true;
            }

            await Task.Delay(10);
        }

        return cond();
    }

    private static RealtimeClient Make(FakeHub hub, string device) =>
        new(hub.NewSocket, Uri, RealtimeClient.ChannelFor("shop1"), device, TimeSpan.FromMilliseconds(200), Fast);

    [Fact]
    public void Uri_and_channel_names()
    {
        var u = RealtimeClient.UriFor(new CloudConfig("https://abc.supabase.co/", "sb_publishable_x"));
        Assert.Equal("wss://abc.supabase.co/realtime/v1/websocket?apikey=sb_publishable_x&vsn=1.0.0", u.ToString());
        Assert.Equal("makhzan-s1", RealtimeClient.ChannelFor("s1"));
    }

    [Fact]
    public async Task A_broadcast_reaches_the_other_devices_but_not_the_sender()
    {
        var hub = new FakeHub();
        await using var a = Make(hub, "A");
        await using var b = Make(hub, "B");
        var gotA = new List<RealtimeSignal>();
        var gotB = new List<RealtimeSignal>();
        a.Signal += gotA.Add;
        b.Signal += gotB.Add;
        a.Start();
        b.Start();
        Assert.True(await WaitAsync(() => a.IsConnected && b.IsConnected));

        Assert.True(await a.BroadcastAsync("علي", 3));
        Assert.True(await WaitAsync(() => gotB.Count == 1));
        Assert.Equal(new RealtimeSignal("A", "علي", 3), gotB[0]);
        await Task.Delay(100);
        Assert.Empty(gotA);
    }

    [Fact]
    public async Task Broadcast_is_refused_while_disconnected()
    {
        var hub = new FakeHub();
        await using var a = Make(hub, "A");
        Assert.False(await a.BroadcastAsync("x", 1));
    }

    [Fact]
    public async Task It_reconnects_after_a_drop_and_keeps_receiving()
    {
        var hub = new FakeHub();
        await using var a = Make(hub, "A");
        await using var b = Make(hub, "B");
        var gotB = new List<RealtimeSignal>();
        var states = new List<bool>();
        b.Signal += gotB.Add;
        b.ConnectionChanged += states.Add;
        a.Start();
        b.Start();
        Assert.True(await WaitAsync(() => a.IsConnected && b.IsConnected));

        hub.DropAll();
        Assert.True(await WaitAsync(() => states.Count >= 3)); // اتصل ← انقطع ← اتصل
        Assert.True(await WaitAsync(() => a.IsConnected && b.IsConnected));
        Assert.True(hub.Connects >= 4);

        Assert.True(await a.BroadcastAsync("س", 1));
        Assert.True(await WaitAsync(() => gotB.Count == 1));
        Assert.Equal([true, false, true], states.Take(3));
    }

    [Fact]
    public async Task Stop_ends_the_loop()
    {
        var hub = new FakeHub();
        var a = Make(hub, "A");
        a.Start();
        Assert.True(await WaitAsync(() => a.IsConnected));
        await a.StopAsync();
        Assert.False(a.IsConnected);
    }

    /// <summary>اختبار حقيقي لمحوّل WebSocket على خادم محلي (HttpListener) يتكلم بروتوكول Phoenix المختصر.</summary>
    [Fact]
    public async Task The_real_websocket_adapter_joins_and_receives_a_broadcast()
    {
        using var listener = new HttpListener();
        var port = 0;
        for (var p = 18765; p < 18800 && port == 0; p++)
        {
            try
            {
                listener.Prefixes.Clear();
                listener.Prefixes.Add($"http://127.0.0.1:{p}/");
                listener.Start();
                port = p;
            }
            catch (HttpListenerException)
            {
                // المنفذ مشغول: جرّب التالي
            }
        }

        Assert.NotEqual(0, port);
        var server = Task.Run(async () =>
        {
            var ctx = await listener.GetContextAsync();
            var ws = (await ctx.AcceptWebSocketAsync(null)).WebSocket;
            var buf = new byte[4096];
            var r = await ws.ReceiveAsync(buf, CancellationToken.None);
            using var doc = JsonDocument.Parse(Encoding.UTF8.GetString(buf, 0, r.Count));
            var joinRef = doc.RootElement.GetProperty("ref").GetString();
            await ws.SendAsync(Encoding.UTF8.GetBytes(JsonSerializer.Serialize(new { @ref = joinRef, @event = "phx_reply", payload = new { status = "ok" }, topic = "realtime:makhzan-shop1" })), WebSocketMessageType.Text, true, CancellationToken.None);
            await ws.SendAsync(Encoding.UTF8.GetBytes("""{"ref":null,"event":"broadcast","topic":"realtime:makhzan-shop1","payload":{"type":"broadcast","event":"changed","payload":{"from":"OTHER","by":"حسن","n":2}}}"""), WebSocketMessageType.Text, true, CancellationToken.None);
            await Task.Delay(500);
            await ws.CloseAsync(WebSocketCloseStatus.NormalClosure, "bye", CancellationToken.None);
        });

        await using var client = new RealtimeClient(() => new WebSocketAdapter(), new Uri($"ws://127.0.0.1:{port}/realtime/v1/websocket"), RealtimeClient.ChannelFor("shop1"), "ME", TimeSpan.FromSeconds(5), Fast);
        RealtimeSignal? got = null;
        client.Signal += s => got = s;
        client.Start();
        Assert.True(await WaitAsync(() => got is not null, 5000));
        Assert.Equal(new RealtimeSignal("OTHER", "حسن", 2), got);
        await server;
    }
}
