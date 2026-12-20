using Avalonia.Controls;
using Avalonia.Controls.Primitives;
using Avalonia.Input;
using Avalonia.Interactivity;
using Avalonia.Threading;
using Avalonia.VisualTree;
using Makhzan.Presentation.Services;
using Makhzan.App.Services;

namespace Makhzan.App;

public partial class MainWindow : Window
{
    public MainWindow()
    {
        InitializeComponent();
        if(AppLockStore.Enabled) LockApp();
        Opened += (_,_) => { if(LockPanel.IsVisible) LockPassword.Focus(); };
        Deactivated += (_,_) => _backgroundAt=Environment.TickCount64;
        Activated += (_,_) => {
            if(AppLockStore.Enabled && _backgroundAt!=0 && Environment.TickCount64-_backgroundAt>=30_000L) LockApp();
            if(LockPanel.IsVisible) LockPassword.Focus();
        };
        AddHandler(KeyDownEvent, (_,e)=>{
            if(!LockPanel.IsVisible)return;
            if(e.Key==Key.Enter){ Unlock();e.Handled=true; }
            else if(e.KeyModifiers.HasFlag(KeyModifiers.Control) && e.Key!=Key.A && e.Key!=Key.V && e.Key!=Key.C && e.Key!=Key.X) e.Handled=true;
            else if(e.Key==Key.Escape || e.Key==Key.F5)e.Handled=true;
        }, RoutingStrategies.Tunnel, handledEventsToo:true);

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

    private long _backgroundAt;
    private void LockApp()
    {
        MainContent.IsVisible=false;
        MainContent.IsEnabled=false;
        LockPanel.IsVisible=true;
        LockPassword.Text="";
        LockError.Text="";
        LockPassword.Focus();
    }
    private void UnlockClicked(object? sender,RoutedEventArgs e)=>Unlock();
    private void Unlock()
    {
        var error=AppLockStore.Verify(LockPassword.Text??"");
        LockError.Text=error??"";
        if(error is null)
        {
            LockPassword.Text="";
            LockPanel.IsVisible=false;
            MainContent.IsEnabled=true;
            MainContent.IsVisible=true;
            _backgroundAt=0;
        }
    }

    private void OnAnyClick(object? sender, RoutedEventArgs e)
    {
        if (DataContext is not MainViewModel vm)
        {
            return;
        }

        var cue = e.Source switch
        {
            RadioButton => SoundCue.Select,
            ToggleButton t => t.IsChecked == true ? SoundCue.On : SoundCue.Off,
            _ => SoundCue.Tap,
        };
        if (cue != SoundCue.Tap)
        {
            vm.Sounds.Play(cue);
            return;
        }

        // زر فتح نافذة (منتج، زبون، تريلة، شراء، بيع...): صوت الانبثاق وحده بلا نقرة؛ نؤجّل النقرة لنرى هل فُتحت نافذة
        var t0 = Environment.TickCount64;
        Dispatcher.UIThread.Post(() =>
        {
            if (vm.Dialogs.LastOpenedMs < t0 - 50)
            {
                vm.Sounds.Play(SoundCue.Tap);
            }
        }, DispatcherPriority.Send); // بعد انتهاء أمر الزر مباشرة (Background كان ينتظر الرسم فيتأخر الصوت)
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
            if(AppLockStore.Enabled)LockApp();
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
