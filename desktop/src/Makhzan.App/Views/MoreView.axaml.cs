using Avalonia.Controls;
using Avalonia.Interactivity;
using Avalonia;
using Avalonia.Layout;
using Avalonia.Media;
using Makhzan.App.Services;

namespace Makhzan.App.Views;

public partial class MoreView : UserControl
{
    public MoreView()
    {
        InitializeComponent();
        ThemeSystem.IsChecked = ThemeService.Mode == ThemeMode.System;
        ThemeLight.IsChecked = ThemeService.Mode == ThemeMode.Light;
        ThemeDark.IsChecked = ThemeService.Mode == ThemeMode.Dark;
        ThemeSystem.IsCheckedChanged += (_, e) => Pick(ThemeSystem, ThemeMode.System);
        ThemeLight.IsCheckedChanged += (_, e) => Pick(ThemeLight, ThemeMode.Light);
        ThemeDark.IsCheckedChanged += (_, e) => Pick(ThemeDark, ThemeMode.Dark);
    }

    private async void LockSettingsClicked(object? sender,RoutedEventArgs args)
    {
        if(TopLevel.GetTopLevel(this) is not Window owner)return;
        var active=AppLockStore.Enabled;
        var first=new TextBox {PasswordChar='●',MaxLength=128,Watermark=active?"كلمة المرور الحالية":"كلمة المرور أو الرقم السري"};
        var confirm=new TextBox {PasswordChar='●',MaxLength=128,Watermark="تأكيد كلمة المرور",IsVisible=!active};
        var error=new TextBlock {TextWrapping=TextWrapping.Wrap,Foreground=Brushes.IndianRed};
        var save=new Button {Content=active?"إلغاء القفل":"تفعيل القفل",HorizontalAlignment=HorizontalAlignment.Stretch};
        save.Classes.Add("mk");save.Classes.Add("primary");
        var cancel=new Button {Content="رجوع",HorizontalAlignment=HorizontalAlignment.Stretch};
        cancel.Classes.Add("mk");cancel.Classes.Add("tonal");
        var dialog=new Window {Title="قفل التطبيق",Width=470,SizeToContent=SizeToContent.Height,CanResize=false,WindowStartupLocation=WindowStartupLocation.CenterOwner,FlowDirection=FlowDirection.RightToLeft};
        dialog.Content=new StackPanel{Margin=new Thickness(26),Spacing=14,Children={
            new TextBlock {Text=active?"قفل التطبيق مفعّل على هذا الجهاز":"تفعيل قفل التطبيق",FontSize=22,FontWeight=FontWeight.Bold},
            new TextBlock {Text=active?"أدخل كلمة المرور الحالية لإلغاء القفل.":"أنشئ كلمة مرور أو رقمًا سريًا من ست خانات على الأقل. احتفظ به في مكان آمن.",TextWrapping=TextWrapping.Wrap},
            first,confirm,error,save,cancel
        }};
        cancel.Click+=(_,_)=>dialog.Close();
        save.Click+=(_,_)=>{
            var secret=first.Text??"";
            if(active){
                error.Text=AppLockStore.Verify(secret)??"";
                if(string.IsNullOrEmpty(error.Text)) {if(AppLockStore.Disable())dialog.Close();else error.Text="تعذّر حفظ إعداد القفل";}
            }else if(secret.Length<6 || secret!=confirm.Text)error.Text="الرقم السري أو التأكيد غير صحيح";
            else if(AppLockStore.Configure(secret))dialog.Close();
            else error.Text="تعذّر حفظ القفل";
        };
        await dialog.ShowDialog(owner);
    }

    private static void Pick(RadioButton button, ThemeMode mode)
    {
        if (button.IsChecked == true && ThemeService.Mode != mode)
        {
            ThemeService.Set(mode);
        }
    }
}
