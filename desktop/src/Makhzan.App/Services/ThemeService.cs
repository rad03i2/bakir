using System.Text.Json;
using Avalonia;
using Avalonia.Styling;

namespace Makhzan.App.Services;

public enum ThemeMode
{
    System,
    Light,
    Dark,
}

/// <summary>تفضيل المظهر (تلقائي/فاتح/داكن): يُحفظ في ملف صغير بجانب البيانات ويُطبَّق فوراً.</summary>
public static class ThemeService
{
    private static string? _file;

    public static ThemeMode Mode { get; private set; } = ThemeMode.System;

    public static void LoadAndApply(string dataDir)
    {
        _file = Path.Combine(dataDir, "ui.json");
        try
        {
            if (File.Exists(_file) && JsonSerializer.Deserialize<Dictionary<string, string>>(File.ReadAllText(_file)) is { } d
                && d.TryGetValue("theme", out var t) && Enum.TryParse<ThemeMode>(t, out var mode))
            {
                Mode = mode;
            }
        }
        catch (Exception ex) when (ex is IOException or JsonException or UnauthorizedAccessException)
        {
            // تفضيل المظهر ثانوي: نتجاهل أي خلل ونبقى على التلقائي
        }

        Apply();
    }

    public static void Set(ThemeMode mode)
    {
        Mode = mode;
        Apply();
        try
        {
            if (_file is not null)
            {
                Directory.CreateDirectory(Path.GetDirectoryName(_file)!);
                File.WriteAllText(_file, JsonSerializer.Serialize(new Dictionary<string, string> { ["theme"] = mode.ToString() }));
            }
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
        }
    }

    public static void Apply()
    {
        if (Application.Current is { } app)
        {
            app.RequestedThemeVariant = Mode switch
            {
                ThemeMode.Light => ThemeVariant.Light,
                ThemeMode.Dark => ThemeVariant.Dark,
                _ => ThemeVariant.Default,
            };
        }
    }
}
