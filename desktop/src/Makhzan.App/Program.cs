using Avalonia;
using Makhzan.App.Services;

namespace Makhzan.App;

internal static class Program
{
    [STAThread]
    public static int Main(string[] args)
    {
        UiCulture.Apply();
        return BuildAvaloniaApp().StartWithClassicDesktopLifetime(args);
    }

    /// <summary>يُستعمل أيضاً من اختبارات الواجهة (headless) لإنشاء نفس التطبيق.</summary>
    public static AppBuilder BuildAvaloniaApp() =>
        AppBuilder.Configure<App>()
            .UsePlatformDetect()
            .LogToTrace();
}
