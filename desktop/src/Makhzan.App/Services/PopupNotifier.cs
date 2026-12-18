using Avalonia;
using Avalonia.Controls;
using Avalonia.Input;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.Threading;
using Makhzan.Presentation.Services;

namespace Makhzan.App.Services;

/// <summary>
/// إشعار نظام بويندوز: بطاقة منبثقة أسفل يمين الشاشة (فوق كل النوافذ، بلا سرقة التركيز) تختفي بعد بضع ثوانٍ، والنقر عليها يفتح البرنامج.
/// لا تظهر إن كانت نافذة البرنامج نفسها نشطة (الإشعار الداخلي يكفي). تعمل والبرنامج مصغّر أو في شريط المهام.
/// </summary>
public sealed class PopupNotifier(Func<Window?> mainWindow, Action activate, Action<string>? open = null) : ISystemNotifier
{
    private readonly List<Window> _open = [];

    public void Notify(string title, string body, string target = "")
    {
        if (Dispatcher.UIThread.CheckAccess())
        {
            Show(title, body, target);
        }
        else
        {
            Dispatcher.UIThread.Post(() => Show(title, body, target));
        }
    }

    private void Show(string title, string body, string target)
    {
        var card = BuildCard(title, body);
        var window = new Window
        {
            SystemDecorations = SystemDecorations.None,
            Topmost = true,
            ShowInTaskbar = false,
            ShowActivated = false,
            CanResize = false,
            SizeToContent = SizeToContent.Height,
            Width = 400,
            Background = Brushes.Transparent,
            TransparencyLevelHint = [WindowTransparencyLevel.Transparent],
            FlowDirection = FlowDirection.RightToLeft,
            Content = card,
        };
        window.PointerPressed += (_, _) =>
        {
            Close(window);
            activate();
            if (target.Length > 0)
            {
                open?.Invoke(target); // يفتح الصفحة المعنية (الزبون، التريلة...)
            }
        };
        _open.Add(window);
        window.Opened += (_, _) => Layout();
        window.Show();
        var timer = new DispatcherTimer { Interval = TimeSpan.FromSeconds(7) };
        timer.Tick += (_, _) =>
        {
            timer.Stop();
            Close(window);
        };
        timer.Start();
    }

    private void Close(Window w)
    {
        if (_open.Remove(w))
        {
            w.Close();
            Layout();
        }
    }

    /// <summary>يرتّب البطاقات المفتوحة فوق بعضها من أسفل يمين الشاشة.</summary>
    private void Layout()
    {
        var screen = mainWindow()?.Screens.ScreenFromWindow(mainWindow()!) ?? _open.FirstOrDefault()?.Screens.Primary;
        if (screen is null)
        {
            return;
        }

        var area = screen.WorkingArea;
        var scale = screen.Scaling;
        var y = area.Bottom - (int)(16 * scale);
        foreach (var w in Enumerable.Reverse(_open))
        {
            var h = (int)(Math.Max(w.Bounds.Height, 84) * scale);
            y -= h;
            w.Position = new PixelPoint(area.Right - (int)((w.Width + 16) * scale), y);
            y -= (int)(10 * scale);
        }
    }

    private static Border BuildCard(string title, string body)
    {
        var app = Application.Current!;
        IBrush Brush(string key, Color fallback) => app.TryGetResource(key, app.ActualThemeVariant, out var v) && v is IBrush b ? b : new SolidColorBrush(fallback);
        var text = new StackPanel { Spacing = 3, VerticalAlignment = VerticalAlignment.Center };
        text.Children.Add(new TextBlock { Text = title, FontSize = 15, FontWeight = FontWeight.Bold, Foreground = Brush("Ink", Colors.Black), TextWrapping = TextWrapping.Wrap });
        if (body.Length > 0)
        {
            text.Children.Add(new TextBlock { Text = body, FontSize = 13, Foreground = Brush("InkSoft", Colors.Gray), TextWrapping = TextWrapping.Wrap, MaxLines = 3 });
        }

        var dot = new Border
        {
            Width = 44, Height = 44, CornerRadius = new CornerRadius(14), Background = Brush("Brand", Colors.Teal), VerticalAlignment = VerticalAlignment.Center,
            Child = new Makhzan.App.Controls.PhIcon { Kind = "bell-ringing-fill", Size = 24, Foreground = Brushes.White, HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center },
        };
        // سطر صغير فوق العنوان: اسم التطبيق والوقت
        text.Children.Insert(0, new TextBlock { Text = "مخزن ئاڤا · " + DateTime.Now.ToString("HH:mm", System.Globalization.CultureInfo.InvariantCulture), FontSize = 11.5, Foreground = Brush("InkFaint", Colors.Gray) });
        var row = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*"), ColumnSpacing = 12 };
        row.Children.Add(dot);
        Grid.SetColumn(text, 1);
        row.Children.Add(text);
        return new Border
        {
            Margin = new Thickness(6),
            Padding = new Thickness(16, 14),
            CornerRadius = new CornerRadius(20),
            Background = Brush("Surface", Colors.White),
            BorderBrush = Brush("OutlineSoft", Colors.LightGray),
            BorderThickness = new Thickness(1),
            BoxShadow = BoxShadows.Parse("0 12 32 0 #40000000"),
            Cursor = new Cursor(StandardCursorType.Hand),
            Child = row,
        };
    }
}
