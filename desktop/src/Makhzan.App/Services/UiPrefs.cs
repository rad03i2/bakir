using System.Text.Json;

namespace Makhzan.App.Services;

/// <summary>
/// تفضيلات الواجهة الصغيرة (المظهر، الأصوات) في ملف <c>ui.json</c> بجانب البيانات. كل مفتاح نص؛ الكتابة تحافظ على بقية المفاتيح.
/// أي خلل في القراءة أو الكتابة يُتجاهل (تفضيلات ثانوية لا تعطّل العمل).
/// </summary>
public static class UiPrefs
{
    private static readonly object Gate = new();
    private static string? _file;
    private static Dictionary<string, string> _values = [];

    public static void Load(string dataDir)
    {
        lock (Gate)
        {
            _file = Path.Combine(dataDir, "ui.json");
            try
            {
                _values = File.Exists(_file) && JsonSerializer.Deserialize<Dictionary<string, string>>(File.ReadAllText(_file)) is { } d ? d : [];
            }
            catch (Exception ex) when (ex is IOException or JsonException or UnauthorizedAccessException)
            {
                _values = [];
            }
        }
    }

    public static string? Get(string key)
    {
        lock (Gate)
        {
            return _values.GetValueOrDefault(key);
        }
    }

    public static void Set(string key, string value)
    {
        lock (Gate)
        {
            _values[key] = value;
            if (_file is null)
            {
                return;
            }

            try
            {
                Directory.CreateDirectory(Path.GetDirectoryName(_file)!);
                File.WriteAllText(_file, JsonSerializer.Serialize(_values));
            }
            catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
            {
                // نبقى على القيمة في الذاكرة
            }
        }
    }
}
