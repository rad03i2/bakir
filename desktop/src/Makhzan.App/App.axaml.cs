using System.Reflection;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.ApplicationLifetimes;
using Avalonia.Markup.Xaml;
using Makhzan.App.Services;
using Makhzan.App.Views;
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

            // نفس مجلد الإصدارات السابقة (%APPDATA%\Makhzan\data.json) والصيغة متطابقة: لا فقدان بيانات عند التحديث.
            var dataDir = Environment.GetEnvironmentVariable("MAKHZAN_DATA_DIR")
                          ?? Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "Makhzan");
            var exportDir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.MyDocuments), "Makhzan");
            var store = new FileDatabaseStore(dataDir);
            var version = Assembly.GetExecutingAssembly().GetName().Version?.ToString(3) ?? "0.3.0";

            ThemeService.LoadAndApply(dataDir);
            var main = new MainViewModel();
            var window = new MainWindow { DataContext = main };
            desktop.MainWindow = window;
            desktop.Exit += (_, _) =>
            {
                store.Dispose();
                _singleInstance?.Dispose();
            };

            // تظهر النافذة فوراً بشاشة تحميل، ثم تُقرأ البيانات دون تجميد الواجهة
            _ = main.InitializeAsync(store, new AvaloniaFileService(() => TopLevel.GetTopLevel(window), exportDir), new AppInfo(version, store.DataPath, exportDir));
        }

        base.OnFrameworkInitializationCompleted();
    }
}
