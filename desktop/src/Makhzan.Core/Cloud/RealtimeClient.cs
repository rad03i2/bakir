using System.Net.WebSockets;
using System.Text;
using System.Text.Json;

namespace Makhzan.Core.Cloud;

/// <summary>إشارة من جهاز آخر في المحل: «تغيّر شيء، اسحب الآن». لا تحمل بيانات (الأرقام تأتي من السحب بصلاحياتك).</summary>
public sealed record RealtimeSignal(string FromDevice, string By, int Changes);

/// <summary>مقبس نصي (WebSocket) بسيط لقابلية الاستبدال في الاختبارات.</summary>
public interface IRealtimeSocket : IAsyncDisposable
{
    Task ConnectAsync(Uri uri, CancellationToken ct);

    Task SendAsync(string text, CancellationToken ct);

    /// <summary>الرسالة التالية، أو null إن أُغلق الاتصال.</summary>
    Task<string?> ReceiveAsync(CancellationToken ct);
}

public sealed class WebSocketAdapter : IRealtimeSocket
{
    private readonly ClientWebSocket _ws = new();

    public async Task ConnectAsync(Uri uri, CancellationToken ct) => await _ws.ConnectAsync(uri, ct).ConfigureAwait(false);

    public async Task SendAsync(string text, CancellationToken ct) =>
        await _ws.SendAsync(Encoding.UTF8.GetBytes(text), WebSocketMessageType.Text, true, ct).ConfigureAwait(false);

    public async Task<string?> ReceiveAsync(CancellationToken ct)
    {
        var buffer = new byte[8192];
        using var ms = new MemoryStream();
        while (true)
        {
            var r = await _ws.ReceiveAsync(buffer, ct).ConfigureAwait(false);
            if (r.MessageType == WebSocketMessageType.Close)
            {
                try
                {
                    await _ws.CloseOutputAsync(WebSocketCloseStatus.NormalClosure, "bye", CancellationToken.None).ConfigureAwait(false);
                }
                catch (WebSocketException)
                {
                    // الطرف الآخر أغلق بالفعل
                }

                return null;
            }

            ms.Write(buffer, 0, r.Count);
            if (r.EndOfMessage)
            {
                return Encoding.UTF8.GetString(ms.ToArray());
            }
        }
    }

    public ValueTask DisposeAsync()
    {
        _ws.Dispose();
        return ValueTask.CompletedTask;
    }
}

/// <summary>
/// قناة Supabase Realtime (Broadcast) على قناة عامة باسم المحل: لا تحتاج أي إعداد في الباكند. كل جهاز يُرسل إشارة بعد رفع تعديلاته،
/// وكل الأجهزة الأخرى تسحب فوراً عند وصولها (ثوانٍ ← أجزاء من الثانية). تعيد الاتصال تلقائياً بتأخير متصاعد، ونبض كل 25 ثانية.
/// البروتوكول: Phoenix channels v1 (phx_join، heartbeat، broadcast).
/// </summary>
public sealed class RealtimeClient : IAsyncDisposable
{
    private const string Event = "changed";
    private readonly Func<IRealtimeSocket> _factory;
    private readonly Uri _uri;
    private readonly string _topic;
    private readonly string _deviceId;
    private readonly TimeSpan _heartbeat;
    private readonly TimeSpan[] _backoff;
    private CancellationTokenSource? _cts;
    private Task? _loop;
    private IRealtimeSocket? _socket;
    private int _ref;
    private volatile bool _connected;

    public RealtimeClient(Func<IRealtimeSocket> factory, Uri websocketUri, string channel, string deviceId, TimeSpan? heartbeat = null, TimeSpan[]? backoff = null)
    {
        _factory = factory;
        _uri = websocketUri;
        _topic = "realtime:" + channel;
        _deviceId = deviceId;
        _heartbeat = heartbeat ?? TimeSpan.FromSeconds(25);
        _backoff = backoff ?? [TimeSpan.FromSeconds(1), TimeSpan.FromSeconds(2), TimeSpan.FromSeconds(4), TimeSpan.FromSeconds(8), TimeSpan.FromSeconds(15), TimeSpan.FromSeconds(30)];
    }

    /// <summary>عنوان WebSocket لمشروع Supabase مع المفتاح العام.</summary>
    public static Uri UriFor(CloudConfig config) =>
        new($"{config.Url.Replace("https://", "wss://", StringComparison.Ordinal).Replace("http://", "ws://", StringComparison.Ordinal).TrimEnd('/')}/realtime/v1/websocket?apikey={Uri.EscapeDataString(config.Key)}&vsn=1.0.0");

    /// <summary>اسم قناة المحل (عام ولا يُكشف إلا لأعضائه).</summary>
    public static string ChannelFor(string shopId) => "makhzan-" + shopId;

    public bool IsConnected => _connected;

    /// <summary>وصلت إشارة من جهاز آخر (لا تصل إشارتك أنت).</summary>
    public event Action<RealtimeSignal>? Signal;

    /// <summary>تغيّرت حالة الاتصال (متصل/منقطع).</summary>
    public event Action<bool>? ConnectionChanged;

    public void Start()
    {
        if (_loop is not null)
        {
            return;
        }

        _cts = new CancellationTokenSource();
        var token = _cts.Token;
        _loop = Task.Run(() => RunAsync(token), token);
    }

    public async Task StopAsync()
    {
        if (_cts is null)
        {
            return;
        }

        await _cts.CancelAsync().ConfigureAwait(false);
        try
        {
            if (_loop is not null)
            {
                await _loop.ConfigureAwait(false);
            }
        }
        catch (OperationCanceledException)
        {
        }

        _cts.Dispose();
        _cts = null;
        _loop = null;
    }

    public async ValueTask DisposeAsync() => await StopAsync().ConfigureAwait(false);

    /// <summary>يُعلم الأجهزة الأخرى أن تعديلاً رُفع. يُرجع false إن لم نكن متصلين (تلتقطها المزامنة الدورية).</summary>
    public async Task<bool> BroadcastAsync(string by, int changes)
    {
        var socket = _socket;
        if (socket is null || !_connected)
        {
            return false;
        }

        var json = JsonSerializer.Serialize(new
        {
            topic = _topic,
            @event = "broadcast",
            payload = new { type = "broadcast", @event = Event, payload = new { from = _deviceId, by, n = changes } },
            @ref = NextRef(),
        });
        try
        {
            await socket.SendAsync(json, _cts?.Token ?? CancellationToken.None).ConfigureAwait(false);
            return true;
        }
        catch (Exception ex) when (ex is WebSocketException or IOException or OperationCanceledException or ObjectDisposedException or InvalidOperationException)
        {
            return false;
        }
    }

    private string NextRef() => Interlocked.Increment(ref _ref).ToString(System.Globalization.CultureInfo.InvariantCulture);

    private async Task RunAsync(CancellationToken ct)
    {
        var attempt = 0;
        while (!ct.IsCancellationRequested)
        {
            var wasConnected = false;
            try
            {
                wasConnected = await SessionAsync(ct).ConfigureAwait(false);
            }
            catch (Exception ex) when (ex is WebSocketException or IOException or HttpRequestException or InvalidOperationException or JsonException or ObjectDisposedException)
            {
                // انقطاع: نعيد المحاولة
            }
            catch (OperationCanceledException) when (ct.IsCancellationRequested)
            {
                break;
            }

            SetConnected(false);
            attempt = wasConnected ? 0 : Math.Min(attempt + 1, _backoff.Length);
            try
            {
                await Task.Delay(_backoff[Math.Max(0, Math.Min(attempt, _backoff.Length - 1))], ct).ConfigureAwait(false);
            }
            catch (OperationCanceledException)
            {
                break;
            }
        }

        SetConnected(false);
    }

    private void SetConnected(bool value)
    {
        if (_connected == value)
        {
            return;
        }

        _connected = value;
        ConnectionChanged?.Invoke(value);
    }

    /// <summary>جلسة اتصال واحدة. تُرجع true إن نجح الانضمام للقناة قبل أن تنتهي.</summary>
    private async Task<bool> SessionAsync(CancellationToken ct)
    {
        await using var socket = _factory();
        _socket = socket;
        var joined = false;
        try
        {
            await socket.ConnectAsync(_uri, ct).ConfigureAwait(false);
            var joinRef = NextRef();
            await socket.SendAsync(JsonSerializer.Serialize(new
            {
                topic = _topic,
                @event = "phx_join",
                payload = new { config = new { broadcast = new { self = false, ack = false }, presence = new { key = "" }, @private = false } },
                @ref = joinRef,
                join_ref = joinRef,
            }), ct).ConfigureAwait(false);

            using var beat = CancellationTokenSource.CreateLinkedTokenSource(ct);
            long lastRx = Environment.TickCount64;
            var heartbeat = Task.Run(async () =>
            {
                while (!beat.IsCancellationRequested)
                {
                    await Task.Delay(_heartbeat, beat.Token).ConfigureAwait(false);
                    if (Environment.TickCount64 - lastRx > _heartbeat.TotalMilliseconds * 2.8)
                    {
                        await socket.DisposeAsync().ConfigureAwait(false); // لا ردّ: اقطع ليعيد الاتصال
                        return;
                    }

                    await socket.SendAsync(JsonSerializer.Serialize(new { topic = "phoenix", @event = "heartbeat", payload = new { }, @ref = NextRef() }), beat.Token).ConfigureAwait(false);
                }
            }, beat.Token);

            try
            {
                while (true)
                {
                    var text = await socket.ReceiveAsync(ct).ConfigureAwait(false);
                    if (text is null)
                    {
                        break;
                    }

                    lastRx = Environment.TickCount64;
                    using var doc = JsonDocument.Parse(text);
                    var root = doc.RootElement;
                    var ev = root.TryGetProperty("event", out var e) ? e.GetString() : null;
                    if (ev == "phx_reply" && root.TryGetProperty("ref", out var r) && r.GetString() == joinRef)
                    {
                        if (root.GetProperty("payload").GetProperty("status").GetString() != "ok")
                        {
                            break;
                        }

                        joined = true;
                        SetConnected(true);
                    }
                    else if (ev == "broadcast" && root.TryGetProperty("payload", out var p) && p.TryGetProperty("event", out var pe) && pe.GetString() == Event)
                    {
                        var inner = p.TryGetProperty("payload", out var ip) ? ip : default;
                        var from = inner.ValueKind == JsonValueKind.Object && inner.TryGetProperty("from", out var f) ? f.GetString() ?? "" : "";
                        if (from != _deviceId)
                        {
                            var by = inner.ValueKind == JsonValueKind.Object && inner.TryGetProperty("by", out var b) ? b.GetString() ?? "" : "";
                            var n = inner.ValueKind == JsonValueKind.Object && inner.TryGetProperty("n", out var nn) && nn.TryGetInt32(out var count) ? count : 0;
                            Signal?.Invoke(new RealtimeSignal(from, by, n));
                        }
                    }
                    else if (ev is "phx_error" or "phx_close")
                    {
                        break;
                    }
                }
            }
            finally
            {
                await beat.CancelAsync().ConfigureAwait(false);
                try
                {
                    await heartbeat.ConfigureAwait(false);
                }
                catch (Exception ex) when (ex is OperationCanceledException or WebSocketException or IOException or ObjectDisposedException)
                {
                }
            }
        }
        finally
        {
            _socket = null;
        }

        return joined;
    }
}
