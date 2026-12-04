using Avalonia;
using Makhzan.App.Services;
using Velopack;

namespace Makhzan.App;

internal static class Program
{
    [STAThread]
    public static int Main(string[] args)
    {
        // Velopack: يعالج أوامر التثبيت/التحديث/الإزالة (من المثبّت) قبل أي واجهة. لا أثر له عند التشغيل المحمول أو أثناء التطوير.
        VelopackApp.Build().Run();
        UiCulture.Apply();
        return BuildAvaloniaApp().StartWithClassicDesktopLifetime(args);
    }

    /// <summary>يُستعمل أيضاً من اختبارات الواجهة (headless) لإنشاء نفس التطبيق.</summary>
    public static AppBuilder BuildAvaloniaApp() =>
        AppBuilder.Configure<App>()
            .UsePlatformDetect()
            .LogToTrace();
}
