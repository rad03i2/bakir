using System.Windows;
using Makhzan.App.Services;
using Makhzan.Presentation;

namespace Makhzan.App;

public partial class MainWindow : Window
{
    public MainWindow(ShellViewModel shell, ToastService toasts)
    {
        Toasts = toasts.Toasts;
        InitializeComponent();
        DataContext = shell;
    }

    /// <summary>الإشعارات الظاهرة (تُربط من XAML).</summary>
    public System.Collections.ObjectModel.ObservableCollection<ToastItem> Toasts { get; }
}
