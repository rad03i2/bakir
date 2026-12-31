using System.Globalization;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Media;
using Avalonia.Media.Imaging;
using Avalonia.Platform;
using Makhzan.Presentation;

namespace Makhzan.App.Controls;

public sealed class ProductPhoto : Control
{
    public static readonly StyledProperty<string?> ProductNameProperty =
        AvaloniaProperty.Register<ProductPhoto, string?>(nameof(ProductName));
    public string? ProductName { get => GetValue(ProductNameProperty); set => SetValue(ProductNameProperty, value); }
    private static readonly Dictionary<string, Bitmap> Images = new(StringComparer.Ordinal);
    private static readonly IBrush Ink = new Avalonia.Media.Immutable.ImmutableSolidColorBrush(Color.FromRgb(7, 55, 82));
    private ProductCatalog.Photo? _photo;
    static ProductPhoto() => AffectsRender<ProductPhoto>(ProductNameProperty);

    // Keep the pixels and printed capacity upright inside RTL layouts.
    public ProductPhoto() => FlowDirection = FlowDirection.LeftToRight;

    protected override void OnPropertyChanged(AvaloniaPropertyChangedEventArgs change)
    {
        base.OnPropertyChanged(change);
        if (change.Property == ProductNameProperty) _photo = ProductCatalog.Resolve(ProductName ?? "");
    }

    public override void Render(DrawingContext context)
    {
        base.Render(context);
        var h = Math.Min(Bounds.Width, Bounds.Height) * 0.92;
        if (h <= 0) return;
        var x = Bounds.Width / 2;
        var y = Bounds.Height / 2;
        if (_photo is not { } photo)
        {
            if (!string.IsNullOrWhiteSpace(ProductName))
                DrawText(context, Display.Initial(ProductName), x, y, h * 0.43, h, Brushes.SteelBlue);
            return;
        }
        if (!Images.TryGetValue(photo.Key, out var image))
        {
            using var stream = AssetLoader.Open(new Uri($"avares://Makhzan/Assets/Products/drink_{photo.Key}.png"));
            Images[photo.Key] = image = new Bitmap(stream);
        }
        var w = h * image.Size.Width / image.Size.Height;
        context.DrawImage(image, new Rect(x - w / 2, y - h / 2, w, h));
        if (photo.Number.Length == 0) return;
        y += h * (photo.Key switch
        {
            "mini" => 0.15,
            "short" or "glasswater" or "handle" => 0.09,
            "spiral" => -0.03,
            "family" => -0.07,
            _ => 0.0,
        });
        DrawText(context, photo.Number, x, y - h * 0.066, h * 0.23, w * 0.80, Ink);
        DrawText(context, photo.Unit, x, y + h * 0.097, h * 0.16, w * 0.88, Ink);
    }

    private static void DrawText(DrawingContext context, string value, double x, double y, double size, double maxWidth, IBrush ink)
    {
        FormattedText MeasureText(double em) => new(value, CultureInfo.InvariantCulture, FlowDirection.LeftToRight,
            new Typeface(FontFamily.Default, FontStyle.Normal, FontWeight.Bold), em, ink);
        var text = MeasureText(size);
        if (text.Width > maxWidth) text = MeasureText(size * maxWidth / text.Width);
        context.DrawText(text, new Point(x - text.Width / 2, y - text.Height / 2));
    }
}
