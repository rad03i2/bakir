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
    public static ThemeMode Mode { get; private set; } = ThemeMode.System;

    public static void LoadAndApply(string dataDir)
    {
        UiPrefs.Load(dataDir);
        if (UiPrefs.Get("theme") is { } t && Enum.TryParse<ThemeMode>(t, out var mode))
        {
            Mode = mode;
        }

        Apply();
    }

    public static void Set(ThemeMode mode)
    {
        Mode = mode;
        Apply();
        UiPrefs.Set("theme", mode.ToString());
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
