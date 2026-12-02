using System.Text;
using System.Text.Json;
using Makhzan.Core.Model;

namespace Makhzan.Core.Storage;

/// <summary>ملف البيانات موجود لكن لا يمكن قراءته. لا نكتب فوقه أبداً حمايةً لبيانات المستخدم.</summary>
public sealed class DataCorruptedException(string path, Exception inner)
    : Exception($"تعذّر قراءة ملف البيانات: {path}", inner)
{
    public string Path { get; } = path;
}

public interface IDatabaseStore
{
    /// <summary>يُرجع null إن لم يوجد ملف بعد (أول تشغيل). يرمي <see cref="DataCorruptedException"/> إن كان تالفاً.</summary>
    Task<Database?> LoadAsync(CancellationToken ct = default);

    Task SaveAsync(Database db, CancellationToken ct = default);
}

/// <summary>
/// تخزين في ملف JSON: كتابة ذرّية (ملف مؤقت ثم استبدال)، ونسخة احتياطية يومية
/// (أول كتابة في اليوم تنسخ الحالة السابقة إلى backups/، ويُحتفظ بآخر <see cref="KeepBackups"/> يوماً).
/// </summary>
public sealed class FileDatabaseStore(string directory, Func<DateTime>? clock = null) : IDatabaseStore, IDisposable
{
    public const int KeepBackups = 30;

    private readonly SemaphoreSlim _gate = new(1, 1);
    private readonly Func<DateTime> _now = clock ?? (() => DateTime.Now);

    public void Dispose() => _gate.Dispose();

    public string DataPath => Path.Combine(directory, "data.json");

    public string BackupsDirectory => Path.Combine(directory, "backups");

    public async Task<Database?> LoadAsync(CancellationToken ct = default)
    {
        await _gate.WaitAsync(ct).ConfigureAwait(false);
        try
        {
            if (!File.Exists(DataPath))
            {
                return null;
            }

            try
            {
                var json = await File.ReadAllTextAsync(DataPath, Encoding.UTF8, ct).ConfigureAwait(false);
                return MakhzanJson.Deserialize(json);
            }
            catch (Exception ex) when (ex is JsonException or IOException or UnauthorizedAccessException)
            {
                throw new DataCorruptedException(DataPath, ex);
            }
        }
        finally
        {
            _gate.Release();
        }
    }

    public async Task SaveAsync(Database db, CancellationToken ct = default)
    {
        var json = MakhzanJson.Serialize(db);
        await _gate.WaitAsync(ct).ConfigureAwait(false);
        try
        {
            Directory.CreateDirectory(directory);
            DailyBackup();

            var tmp = Path.Combine(directory, $"data-{Guid.NewGuid():N}.tmp");
            try
            {
                await using (var fs = new FileStream(tmp, FileMode.CreateNew, FileAccess.Write, FileShare.None, 4096, useAsync: true))
                {
                    await fs.WriteAsync(new UTF8Encoding(false).GetBytes(json), ct).ConfigureAwait(false);
                    await fs.FlushAsync(ct).ConfigureAwait(false);
                    fs.Flush(flushToDisk: true);
                }

                if (File.Exists(DataPath))
                {
                    File.Replace(tmp, DataPath, destinationBackupFileName: null);
                }
                else
                {
                    File.Move(tmp, DataPath);
                }
            }
            finally
            {
                if (File.Exists(tmp))
                {
                    File.Delete(tmp);
                }
            }
        }
        finally
        {
            _gate.Release();
        }
    }

    private void DailyBackup()
    {
        try
        {
            if (!File.Exists(DataPath) || new FileInfo(DataPath).Length == 0)
            {
                return;
            }

            Directory.CreateDirectory(BackupsDirectory);
            var dst = Path.Combine(BackupsDirectory, $"data-{_now():yyyy-MM-dd}.json");
            if (File.Exists(dst))
            {
                return;
            }

            File.Copy(DataPath, dst);
            var old = Directory.GetFiles(BackupsDirectory, "data-*.json").Order(StringComparer.Ordinal).ToList();
            foreach (var f in old.Take(Math.Max(0, old.Count - KeepBackups)))
            {
                File.Delete(f);
            }
        }
        catch (IOException)
        {
            // النسخة الاحتياطية ثانوية: لا تُفشل الحفظ الأساسي.
        }
        catch (UnauthorizedAccessException)
        {
        }
    }
}
