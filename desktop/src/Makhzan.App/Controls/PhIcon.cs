using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.Documents;
using Avalonia.Media;
using Makhzan.App.Assets;

namespace Makhzan.App.Controls;

/// <summary>
/// أيقونة Phosphor (MIT) تُرسم من مسار 256×256. اللون يُورَّث من <see cref="TextElement.ForegroundProperty"/>
/// فتتبع لون النص المحيط (أزرار، قوائم...). الاستعمال: &lt;c:PhIcon Kind="house" Size="22"/&gt; أو "house-fill" للممتلئة.
/// </summary>
public sealed class PhIcon : Control
{
    private static readonly Dictionary<string, Geometry?> Cache = [];

    public static readonly StyledProperty<string?> KindProperty = AvaloniaProperty.Register<PhIcon, string?>(nameof(Kind));
    public static readonly StyledProperty<double> SizeProperty = AvaloniaProperty.Register<PhIcon, double>(nameof(Size), 20);
    public static readonly StyledProperty<IBrush?> ForegroundProperty = TextElement.ForegroundProperty.AddOwner<PhIcon>();

    static PhIcon()
    {
        AffectsRender<PhIcon>(KindProperty, ForegroundProperty);
        AffectsMeasure<PhIcon>(SizeProperty);
    }

    public PhIcon()
    {
        // الأيقونات لا تنعكس في واجهة RTL (الأسهم والرموز تُرسم كما صُمّمت)
        FlowDirection = FlowDirection.LeftToRight;
        IsHitTestVisible = false;
    }

    public string? Kind
    {
        get => GetValue(KindProperty);
        set => SetValue(KindProperty, value);
    }

    public double Size
    {
        get => GetValue(SizeProperty);
        set => SetValue(SizeProperty, value);
    }

    public IBrush? Foreground
    {
        get => GetValue(ForegroundProperty);
        set => SetValue(ForegroundProperty, value);
    }

    protected override Size MeasureOverride(Size availableSize) => new(Size, Size);

    public override void Render(DrawingContext context)
    {
        base.Render(context);
        if (Kind is not { Length: > 0 } kind || Foreground is null)
        {
            return;
        }

        if (!Cache.TryGetValue(kind, out var geometry))
        {
            geometry = PhIconData.Paths.TryGetValue(kind, out var path) ? StreamGeometry.Parse(path) : null;
            Cache[kind] = geometry;
        }

        if (geometry is null)
        {
            return;
        }

        var scale = Size / 256.0;
        using (context.PushTransform(Matrix.CreateScale(scale, scale)))
        {
            context.DrawGeometry(Foreground, null, geometry);
        }
    }
}
