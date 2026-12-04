using System.Text.Json;
using System.Threading.Channels;
using Makhzan.Core.Cloud;

namespace Makhzan.Testing;

/// <summary>خادم Phoenix مصغّر في الذاكرة: انضمام وردّ وتوزيع إشارات البث على بقية الأعضاء.</summary>
public sealed class FakeHub
{
    private readonly object _lock = new();
    private readonly List<FakeSocket> _members = [];
    public int Connects { get; private set; }

    public FakeSocket NewSocket() => new(this);

    internal void Add(FakeSocket s)
    {
        lock (_lock)
        {
            Connects++;
            _members.Add(s);
        }
    }

    internal void Remove(FakeSocket s)
    {
        lock (_lock)
        {
            _members.Remove(s);
        }
    }

    internal void Fanout(FakeSocket from, string json)
    {
        FakeSocket[] others;
        lock (_lock)
        {
            others = [.. _members.Where(m => m != from && m.Joined)];
        }

        foreach (var o in others)
        {
            o.Inbox.Writer.TryWrite(json);
        }
    }

    /// <summary>يقطع كل الاتصالات (محاكاة انقطاع الشبكة).</summary>
    public void DropAll()
    {
        FakeSocket[] all;
        lock (_lock)
        {
            all = [.. _members];
        }

        foreach (var m in all)
        {
            m.Inbox.Writer.TryWrite(null!);
        }
    }
}

public sealed class FakeSocket(FakeHub hub) : IRealtimeSocket
{
    public Channel<string> Inbox { get; } = Channel.CreateUnbounded<string>();
    public bool Joined { get; private set; }

    public Task ConnectAsync(Uri uri, CancellationToken ct)
    {
        hub.Add(this);
        return Task.CompletedTask;
    }

    public Task SendAsync(string text, CancellationToken ct)
    {
        using var doc = JsonDocument.Parse(text);
        var root = doc.RootElement;
        switch (root.GetProperty("event").GetString())
        {
            case "phx_join":
                Joined = true;
                Inbox.Writer.TryWrite(JsonSerializer.Serialize(new { @ref = root.GetProperty("ref").GetString(), @event = "phx_reply", payload = new { status = "ok" }, topic = root.GetProperty("topic").GetString() }));
                break;
            case "broadcast":
                hub.Fanout(this, text);
                break;
        }

        return Task.CompletedTask;
    }

    public async Task<string?> ReceiveAsync(CancellationToken ct)
    {
        var msg = await Inbox.Reader.ReadAsync(ct).ConfigureAwait(false);
        return msg; // null = إغلاق
    }

    public ValueTask DisposeAsync()
    {
        hub.Remove(this);
        return ValueTask.CompletedTask;
    }
}

