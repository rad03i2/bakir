using Avalonia;
using Avalonia.Controls;
using Avalonia.Layout;
using Avalonia.Media;

namespace Makhzan.App.Views;

/// <summary>تُعرض عند فتح نسخة ثانية من البرنامج (لحماية ملف البيانات من الكتابة المزدوجة).</summary>
public sealed class AlreadyRunningWindow : Window
{
    public AlreadyRunningWindow()
    {
        Title = "مخزن ئاڤا";
        using (var stream = Avalonia.Platform.AssetLoader.Open(new Uri("avares://Makhzan/Assets/logo.png")))
            Icon = new WindowIcon(stream);
        Width = 440;
        Height = 190;
        CanResize = false;
        WindowStartupLocation = WindowStartupLocation.CenterScreen;
        FlowDirection = FlowDirection.RightToLeft;
        var ok = new Button { Content = "حسناً", HorizontalAlignment = HorizontalAlignment.Center, Classes = { "mk", "primary" }, Padding = new Thickness(36, 0) };
        ok.Click += (_, _) => Close();
        Content = new StackPanel
        {
            VerticalAlignment = VerticalAlignment.Center,
            HorizontalAlignment = HorizontalAlignment.Center,
            Spacing = 18,
            Children =
            {
                new TextBlock { Text = "مخزن ئاڤا مفتوح بالفعل", FontSize = 18, FontWeight = FontWeight.SemiBold, HorizontalAlignment = HorizontalAlignment.Center },
                new TextBlock { Text = "ابحث عنه في شريط المهام. لا يمكن فتح نسختين معاً حمايةً لبياناتك.", Classes = { "soft" }, TextWrapping = TextWrapping.Wrap, TextAlignment = TextAlignment.Center, MaxWidth = 360 },
                ok,
            },
        };
    }
}
