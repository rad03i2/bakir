using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.Primitives;
using Avalonia.Media;
using Avalonia.Media.Imaging;
using Avalonia.Threading;
using Makhzan.App.Views;
using Makhzan.Presentation;

namespace Makhzan.App.Services;

/// <summary>يرسم <see cref="ReceiptCard"/> إلى صورة PNG بدقة مضاعفة (1080 بكسل عرضاً) عبر نافذة مخفية خارج الشاشة كي تُطبَّق الأنماط والخطوط.</summary>
public static class ReceiptImageRenderer
{
    private const double Scale = 2;

    /// <summary>يعيد صورة الوصل (RenderTargetBitmap)؛ يجب استدعاؤه على خيط الواجهة.</summary>
    public static RenderTargetBitmap Render(ReceiptCard card)
    {
        var view = new ReceiptCardView { DataContext = card, VerticalAlignment = Avalonia.Layout.VerticalAlignment.Top };
        // تكبير منطقي ×2 (لا تغيير dpi) كي تخرج الصورة حادة بعرض 1080 بكسل
        var scaled = new LayoutTransformControl { LayoutTransform = new ScaleTransform(Scale, Scale), Child = view };
        var host = new Window
        {
            Content = scaled, SizeToContent = SizeToContent.Manual, Width = 540 * Scale, Height = 6000, ShowInTaskbar = false, ShowActivated = false,
            SystemDecorations = SystemDecorations.None, Opacity = 0, Position = new PixelPoint(-20000, -20000), CanResize = false,
        };
        host.Show();
        try
        {
            Dispatcher.UIThread.RunJobs(DispatcherPriority.Render);
            // الارتفاع يتبع المحتوى (قد يتجاوز ارتفاع الشاشة: لا نعتمد SizeToContent المقيَّد بها)
            host.UpdateLayout();
            var height = Math.Ceiling(view.Bounds.Height * Scale);
            host.Height = height;
            host.UpdateLayout();
            var size = new Size(540 * Scale, height);
            var bmp = new RenderTargetBitmap(new PixelSize((int)Math.Ceiling(size.Width), (int)Math.Ceiling(size.Height)), new Vector(96, 96));
            bmp.Render(scaled);
            return bmp;
        }
        finally
        {
            host.Close();
        }
    }

    /// <summary>يحفظ الصورة PNG في مجلد مؤقت ويعيد مسارها.</summary>
    public static string SavePng(ReceiptCard card, string name)
    {
        var dir = Path.Combine(Path.GetTempPath(), "Makhzan", "receipts");
        Directory.CreateDirectory(dir);
        foreach (var old in Directory.EnumerateFiles(dir, "*.png").Where(f => File.GetLastWriteTimeUtc(f) < DateTime.UtcNow.AddHours(-6)))
        {
            File.Delete(old);
        }

        var safe = new string([.. name.Where(ch => char.IsLetterOrDigit(ch) || ch is '-' or '_')]);
        var path = Path.Combine(dir, (safe.Length == 0 ? "receipt" : safe) + ".png");
        using var bmp = Render(card);
        bmp.Save(path);
        return path;
    }
}
