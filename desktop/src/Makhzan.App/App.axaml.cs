using System.Reflection;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.ApplicationLifetimes;
using Avalonia.Markup.Xaml;
using Avalonia.Platform;
using Avalonia.Threading;
using Makhzan.App.Services;
using Makhzan.App.Views;
using Makhzan.Core.Cloud;
using Makhzan.Core.Storage;
using Makhzan.Presentation.Services;

namespace Makhzan.App;

public partial class App : Application
{
    private SingleInstance? _single;
    private TrayIcon? _tray;

    public override void Initialize() => AvaloniaXamlLoader.Load(this);

    public override void OnFrameworkInitializationCompleted()
    {
        if (ApplicationLifetime is IClassicDesktopStyleApplicationLifetime desktop)
        {
            // نسخة واحدة فقط (وإلا سيكتب اثنان على نفس ملف البيانات). الثانية توقظ الأولى (قد تكون مخفية في الشريط) وتنتهي.
            _single = new SingleInstance("MakhzanSingleInstance");
            if (!_single.IsFirst)
            {
                if (!_single.SignalFirst())
                {
                    desktop.MainWindow = new AlreadyRunningWindow();
                    base.OnFrameworkInitializationCompleted();
                }
                else
                {
                    desktop.Shutdown();
                }

                return;
            }

            // المجلد نفسه في كل الإصدارات (%APPDATA%\Makhzan): data.json (نسخة محلية من بيانات السحابة) و sync.json و session.bin و ui.json
            var dataDir = Environment.GetEnvironmentVariable("MAKHZAN_DATA_DIR")
                          ?? Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "Makhzan");
            var store = new FileDatabaseStore(dataDir);
            var syncStore = new FileSyncStateStore(dataDir);
            var http = new HttpClient { Timeout = TimeSpan.FromSeconds(60) };
            var cloud = new SupabaseCloud(http, CloudConfig.Production, new DpapiSessionStore(dataDir));
            var updates = new WindowsUpdateService(http, () => desktop.Shutdown());

            AppLockStore.Initialize(dataDir);
            ThemeService.LoadAndApply(dataDir); // يقرأ ui.json (المظهر والأصوات)
            var sounds = new WinSoundPlayer(on => UiPrefs.Set("sounds", on ? "on" : "off")) { Enabled = UiPrefs.Get("sounds") != "off" };
            _ = Task.Run(sounds.Preload);
            var main = new MainViewModel();
            // يفتح مكبَّراً لملء الشاشة تلقائياً
            var window = new MainWindow { DataContext = main, HideOnClose = true, WindowState = WindowState.Maximized };
            desktop.MainWindow = window;

            void ShowMain()
            {
                Dispatcher.UIThread.Post(() =>
                {
                    if (!window.IsVisible)
                    {
                        window.Show();
                    }

                    if (window.WindowState == WindowState.Minimized)
                    {
                        window.WindowState = WindowState.Normal;
                    }

                    window.Activate();
                });
            }

            void Exit()
            {
                window.ExitRequested = true;
                desktop.Shutdown();
            }

            _single.Listen(ShowMain);
            SetupTray(ShowMain, Exit);
            if (desktop.Args?.Contains("--tray", StringComparer.Ordinal) == true)
            {
                window.Opened += (_, _) => Dispatcher.UIThread.Post(window.Hide); // بدء مع ويندوز: يبقى في الشريط
            }

            desktop.Exit += (_, _) =>
            {
                _tray?.Dispose();
                main.Dispose();
                cloud.Dispose();
                http.Dispose();
                store.Dispose();
                _single?.Dispose();
            };

            var info = new AppInfo(updates.CurrentVersion, store.DataPath, "windows", "ويندوز — " + Environment.MachineName);
            var host = new HostServices(
                store, syncStore, cloud, cloud,
                new AvaloniaLauncher(() => TopLevel.GetTopLevel(window)),
                updates,
                info,
                RealtimeFactory: (shop, deviceId) => new RealtimeClient(
                    () => new WebSocketAdapter(), RealtimeClient.UriFor(CloudConfig.Production), RealtimeClient.ChannelFor(shop), deviceId),
                SystemNotifier: new PopupNotifier(() => window, ShowMain, key => Dispatcher.UIThread.Post(() => main.Shell?.OpenNotice(key))),
                Startup: new WindowsStartup(),
                Sounds: sounds);

            // تظهر النافذة فوراً بشاشة تحميل، ثم تُقرأ البيانات دون تجميد الواجهة
            _ = main.InitializeAsync(host);
        }

        base.OnFrameworkInitializationCompleted();
    }

    /// <summary>أيقونة بجانب الساعة: نقر = فتح، والقائمة: فتح / خروج (الإغلاق من ✕ يخفي النافذة فقط).</summary>
    private void SetupTray(Action show, Action exit)
    {
        try
        {
            using var icon = AssetLoader.Open(new Uri("avares://Makhzan/Assets/logo.png"));
            var open = new NativeMenuItem("فتح مخزن ئاڤا");
            open.Click += (_, _) => show();
            var quit = new NativeMenuItem("خروج");
            quit.Click += (_, _) => exit();
            _tray = new TrayIcon
            {
                Icon = new WindowIcon(icon),
                ToolTipText = "مخزن ئاڤا",
                Menu = new NativeMenu { open, new NativeMenuItemSeparator(), quit },
            };
            _tray.Clicked += (_, _) => show();
            TrayIcon.SetIcons(this, new TrayIcons { _tray });
        }
        catch (Exception ex) when (ex is IOException or InvalidOperationException or PlatformNotSupportedException or NotSupportedException)
        {
            _tray = null; // بيئة بلا شريط مهام: يعمل البرنامج بلا أيقونة
        }
    }
}
