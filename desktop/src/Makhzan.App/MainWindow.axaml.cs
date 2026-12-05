using Avalonia.Controls;
using Avalonia.Controls.Primitives;
using Avalonia.Input;
using Avalonia.Interactivity;
using Avalonia.VisualTree;
using Makhzan.Presentation.Services;

namespace Makhzan.App;

public partial class MainWindow : Window
{
    public MainWindow()
    {
        InitializeComponent();

        // النقر على الخلفية المعتمة يلغي النافذة المفتوحة
        AddHandler(PointerPressedEvent, (_, e) =>
        {
            if (e.Source is Control c && c.Classes.Contains("scrim") && DataContext is MainViewModel vm)
            {
                vm.Dialogs.CancelCurrent();
            }
        }, RoutingStrategies.Tunnel);

        // صوت نقر موحّد لكل زر في النافذة (حتى لو عالج الزر الحدث): مفتاح التبديل يُصدر تشغيل/إيقاف، وأزرار الاختيار صوت اختيار
        AddHandler(Button.ClickEvent, OnAnyClick, RoutingStrategies.Bubble, handledEventsToo: true);
    }

    private void OnAnyClick(object? sender, RoutedEventArgs e)
    {
        if (DataContext is not MainViewModel vm)
        {
            return;
        }

        vm.Sounds.Play(e.Source switch
        {
            RadioButton => SoundCue.Select,
            ToggleButton t => t.IsChecked == true ? SoundCue.On : SoundCue.Off,
            _ => SoundCue.Tap,
        });
    }

    /// <summary>true (في التطبيق الحقيقي): إغلاق النافذة يخفيها في شريط المهام ويبقى البرنامج يستقبل التغييرات؛ الخروج من القائمة بجانب الساعة.</summary>
    public bool HideOnClose { get; set; }

    /// <summary>الخروج الفعلي (من أيقونة الشريط).</summary>
    public bool ExitRequested { get; set; }

    protected override void OnClosing(WindowClosingEventArgs e)
    {
        if (HideOnClose && !ExitRequested && DataContext is MainViewModel { ShowShell: true })
        {
            e.Cancel = true;
            Hide();
            return;
        }

        base.OnClosing(e);
    }

    protected override void OnKeyDown(KeyEventArgs e)
    {
        // Ctrl+F: ركّز على حقل البحث في الصفحة الحالية
        if (e.Key == Key.F && e.KeyModifiers == KeyModifiers.Control)
        {
            var box = this.GetVisualDescendants().OfType<TextBox>().FirstOrDefault(t => t.Classes.Contains("bare") && t.IsEffectivelyVisible);
            if (box is not null)
            {
                box.Focus();
                box.SelectAll();
                e.Handled = true;
                return;
            }
        }

        base.OnKeyDown(e);
    }
}
