using System.Reflection;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.ApplicationLifetimes;
using Avalonia.Markup.Xaml;
using Makhzan.App.Services;
using Makhzan.App.Views;
using Makhzan.Core.Cloud;
using Makhzan.Core.Storage;
using Makhzan.Presentation.Services;

namespace Makhzan.App;

public partial class App : Application
{
    private Mutex? _singleInstance;

    public override void Initialize() => AvaloniaXamlLoader.Load(this);

    public override void OnFrameworkInitializationCompleted()
    {
        if (ApplicationLifetime is IClassicDesktopStyleApplicationLifetime desktop)
        {
            // نسخة واحدة فقط (وإلا سيكتب اثنان على نفس ملف البيانات).
            _singleInstance = new Mutex(initiallyOwned: true, @"Local\MakhzanSingleInstance", out var created);
            if (!created)
            {
                desktop.MainWindow = new AlreadyRunningWindow();
                base.OnFrameworkInitializationCompleted();
                return;
            }

            // المجلد نفسه في كل الإصدارات (%APPDATA%\Makhzan): data.json (نسخة محلية من بيانات السحابة) و sync.json و session.bin و ui.json
            var dataDir = Environment.GetEnvironmentVariable("MAKHZAN_DATA_DIR")
                          ?? Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "Makhzan");
            var store = new FileDatabaseStore(dataDir);
            var syncStore = new FileSyncStateStore(dataDir);
            var version = Assembly.GetExecutingAssembly().GetName().Version?.ToString(3) ?? "0.4.0";
            var http = new HttpClient { Timeout = TimeSpan.FromSeconds(60) };
            var cloud = new SupabaseCloud(http, CloudConfig.Production, new DpapiSessionStore(dataDir));

            ThemeService.LoadAndApply(dataDir);
            var main = new MainViewModel();
            var window = new MainWindow { DataContext = main };
            desktop.MainWindow = window;
            desktop.Exit += (_, _) =>
            {
                main.Dispose();
                cloud.Dispose();
                http.Dispose();
                store.Dispose();
                _singleInstance?.Dispose();
            };

            var info = new AppInfo(version, store.DataPath, "windows", "ويندوز — " + Environment.MachineName);
            var host = new HostServices(
                store, syncStore, cloud, cloud,
                new AvaloniaLauncher(() => TopLevel.GetTopLevel(window)),
                new WindowsUpdateService(http, () => desktop.Shutdown()),
                info);

            // تظهر النافذة فوراً بشاشة تحميل، ثم تُقرأ البيانات دون تجميد الواجهة
            _ = main.InitializeAsync(host);
        }

        base.OnFrameworkInitializationCompleted();
    }
}
