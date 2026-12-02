using System.IO;
using System.Reflection;
using System.Windows;
using Makhzan.App.Services;
using Makhzan.App.Views;
using Makhzan.Core.Storage;
using Makhzan.Presentation;
using Makhzan.Presentation.Services;

namespace Makhzan.App;

public partial class App : Application
{
    private Mutex? _singleInstance;
    private FileDatabaseStore? _store;

    protected override async void OnStartup(StartupEventArgs e)
    {
        base.OnStartup(e);

        // نسخة واحدة فقط (وإلا سيكتب اثنان على نفس ملف البيانات).
        _singleInstance = new Mutex(initiallyOwned: true, @"Local\MakhzanSingleInstance", out var created);
        if (!created)
        {
            MessageBox.Show("البرنامج يعمل بالفعل.", "المخزن", MessageBoxButton.OK, MessageBoxImage.Information);
            Shutdown();
            return;
        }

        DispatcherUnhandledException += (_, args) =>
        {
            MessageBox.Show("حدث خطأ غير متوقع:\n" + args.Exception.Message, "المخزن", MessageBoxButton.OK, MessageBoxImage.Error);
            args.Handled = true;
        };

        // نفس مجلد نسخة Go القديمة (%APPDATA%\Makhzan\data.json) والصيغة متطابقة: ينتقل المستخدم بلا فقدان بيانات.
        var dataDir = Environment.GetEnvironmentVariable("MAKHZAN_DATA_DIR")
                      ?? Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "Makhzan");
        var exportDir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.MyDocuments), "Makhzan");
        _store = new FileDatabaseStore(dataDir);

        var toasts = new ToastService();
        AppModel model;
        try
        {
            model = await AppModel.LoadAsync(_store, new SystemClock(), toasts);
        }
        catch (DataCorruptedException ex)
        {
            MessageBox.Show(
                $"تعذّرت قراءة ملف البيانات، ولم يتم تعديل أي شيء:\n{ex.Path}\n\nأغلق البرنامج واحتفظ بالملف، أو استرجع نسخة من مجلد backups.",
                "المخزن", MessageBoxButton.OK, MessageBoxImage.Error);
            Shutdown(1);
            return;
        }

        var dialogs = new WpfDialogService();
        var version = Assembly.GetExecutingAssembly().GetName().Version?.ToString(3) ?? "0.2.0";
        var shell = new ShellViewModel(model, dialogs, new WpfFileService(exportDir), toasts, new AppInfo(version, _store.DataPath, exportDir));

        var window = new MainWindow(shell, toasts);
        dialogs.Owner = window;
        window.Closed += (_, _) => Shutdown();
        MainWindow = window;
        window.Show();
    }

    protected override void OnExit(ExitEventArgs e)
    {
        _store?.Dispose();
        _singleInstance?.Dispose();
        base.OnExit(e);
    }
}
