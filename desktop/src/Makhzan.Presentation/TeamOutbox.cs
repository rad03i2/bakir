using System.Globalization;
using System.Text.Json;
using Makhzan.Core.Cloud;

namespace Makhzan.Presentation;

public sealed record PendingChat(string Id, string? Peer, string Body, string At);

public sealed class TeamOutbox(string dataPath)
{
    private readonly object _gate = new();
    private readonly Dictionary<string, List<PendingChat>> _memory = new(StringComparer.Ordinal);
    private bool _flushing;
    private readonly Dictionary<string,string> _cursors = new(StringComparer.Ordinal);
    private string? DirectoryFor(string user) => Path.IsPathFullyQualified(dataPath) && Guid.TryParse(user, out var id)
        ? Path.Combine(Path.GetDirectoryName(dataPath)!, "team-outbox", id.ToString()) : null;
    private List<PendingChat> Read(string user)
    {
        var dir = DirectoryFor(user);
        if (dir is null) return _memory.GetValueOrDefault(user) ?? [];
        if (!Directory.Exists(dir)) return [];
        return [.. Directory.EnumerateFiles(dir,"*.json").Select(f => JsonSerializer.Deserialize<PendingChat>(File.ReadAllText(f))).OfType<PendingChat>().OrderBy(e => e.At,StringComparer.Ordinal)];
    }
    public string? Cursor(string user)
    {
        lock (_gate)
        {
            var dir = DirectoryFor(user);
            if (dir is null) return _cursors.GetValueOrDefault(user);
            var path = Path.Combine(dir,"inbox-cursor");
            return File.Exists(path) ? File.ReadAllText(path) : null;
        }
    }
    public void SetCursor(string user, string cursor)
    {
        if (cursor.Length == 0) return;
        lock (_gate)
        {
            var dir = DirectoryFor(user);
            if (dir is null) { _cursors[user] = cursor; return; }
            Directory.CreateDirectory(dir);
            var path = Path.Combine(dir,"inbox-cursor");
            File.WriteAllText(path + ".tmp",cursor);
            File.Move(path + ".tmp",path,true);
        }
    }
    public void Queue(string user, PendingChat message)
    {
        lock (_gate)
        {
            var dir = DirectoryFor(user);
            if (dir is null)
            {
                _memory[user] = [.. Read(user).Where(x => x.Id != message.Id), message];
                return;
            }
            Directory.CreateDirectory(dir);
            var path = Path.Combine(dir, Guid.Parse(message.Id).ToString() + ".json");
            File.WriteAllText(path + ".tmp", JsonSerializer.Serialize(message));
            File.Move(path + ".tmp", path, true);
        }
    }
    public IReadOnlyList<TeamMessage> Pending(string user, string? peer)
    {
        lock (_gate)
        {
            return [.. Read(user).Where(x => x.Peer == peer).Select(e =>
                new TeamMessage(e.Id,user,"أنت",e.Body,DateTimeOffset.Parse(e.At,CultureInfo.InvariantCulture).ToOffset(TimeSpan.FromHours(3)).ToString("yyyy-MM-dd HH:mm:ss",CultureInfo.InvariantCulture),e.At,true))];
        }
    }
    public async Task FlushAsync(string user, ICloud cloud, Func<bool> stillActive)
    {
        List<PendingChat> entries;
        lock (_gate)
        {
            if (_flushing) return;
            entries = Read(user);
            _flushing = true;
        }
        try
        {
            foreach (var e in entries)
            {
                if (!stillActive()) break;
                try { await cloud.SendTeamMessageAsync(e.Id,e.Peer,e.Body).ConfigureAwait(false); }
                catch (CloudException ex) when (ex.Kind is CloudErrorKind.Forbidden or CloudErrorKind.Invalid) { continue; }
                catch (Exception ex) when (ex is CloudException or NotSupportedException) { break; }
                lock (_gate)
                {
                    var dir = DirectoryFor(user);
                    if (dir is null) _memory[user] = [..Read(user).Where(x => x.Id != e.Id)];
                    else File.Delete(Path.Combine(dir, Guid.Parse(e.Id).ToString() + ".json"));
                }
            }
        }
        finally { lock (_gate) _flushing = false; }
    }
}
