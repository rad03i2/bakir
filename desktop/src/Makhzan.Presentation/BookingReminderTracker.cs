using System.Globalization;
namespace Makhzan.Presentation;

internal sealed class BookingReminderTracker(string dataPath)
{
    private readonly HashSet<string> _seen = new(StringComparer.Ordinal);
    public bool TryMark(string user, string booking, long stamp, int offset)
    {
        if (!Guid.TryParse(user, out var uid) || !Guid.TryParse(booking, out var bid)) return false;
        var key = string.Create(CultureInfo.InvariantCulture, $"{uid}-{bid}-{stamp}-{offset}");
        if (!_seen.Add(key)) return false;
        if (!Path.IsPathFullyQualified(dataPath)) return true;
        try
        {
            var dir = Path.Combine(Path.GetDirectoryName(dataPath)!, "booking-reminders");
            Directory.CreateDirectory(dir);
            var file = Path.Combine(dir, key);
            if (File.Exists(file)) return false;
            using var marker = File.Open(file, FileMode.CreateNew);
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException) { }
        return true;
    }
}
