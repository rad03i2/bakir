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
    private static readonly Dictionary<string, string> CustomerPaths = new()
    {
        ["manager"] = "M12,2 A4.6,4.6 0 1,1 12,11.2 A4.6,4.6 0 1,1 12,2 Z M2.5,21.5 C2.5,17.5 5,14.7 8.2,13.5 L12,17 L15.8,13.5 C19,14.7 21.5,17.5 21.5,21.5 Z M10.5,21 L12,17 L13.5,21",
        ["inventory-table"] = "M3,4 H21 V20 H3 Z M3,9 H21 M3,14 H21 M9,4 V20 M15,4 V20",
        ["team-chat"] = "M4,4 H20 Q22,4 22,6 V16 Q22,18 20,18 H11 L5,22 V18 H4 Q2,18 2,16 V6 Q2,4 4,4 Z M7,9 H17 M7,13 H14",

        ["customer-tea"] = "M6,3 H18 Q18,7 16,11 Q14,15 17,20 Q12,22 7,20 Q10,15 8,11 Q6,7 6,3 Z M8,10 Q12,12 16,10 M4,22 H20",
        ["customer-cafe"] = "M4,7 H17 V17 Q17,21 13,21 H8 Q4,21 4,17 Z M17,9 H20 Q23,9 23,12 Q23,15 20,15 H17 M8,3 V5 M13,3 V5",
        ["customer-gym"] = "M3,9 H6 V15 H3 Z M18,9 H21 V15 H18 Z M6,6 H9 V18 H6 Z M15,6 H18 V18 H15 Z M9,12 H15",
        ["customer-field"] = "M3,4 H21 V20 H3 Z M12,4 V20 M3,8 H7 V16 H3 M21,8 H17 V16 H21 M12,9 A3,3 0 1,0 12,15 A3,3 0 1,0 12,9",
        ["customer-pool"] = "M3,7 Q6,4 9,7 T15,7 T21,7 M3,12 Q6,9 9,12 T15,12 T21,12 M3,17 Q6,14 9,17 T15,17 T21,17",
        ["customer-restaurant"] = "M5,3 V10 M8,3 V10 M11,3 V10 Q11,13 8,13 Q5,13 5,10 M8,13 V21 M18,3 Q14,5 14,11 H18 V21 M18,3 V11",
        ["customer-hall"] = "M3,20 H21 M4,20 V9 L12,3 L20,9 V20 M9,20 V13 H15 V20 M7,10 H17",
        ["customer-market"] = "M3,9 L5,4 H19 L21,9 M3,9 V12 Q5,15 8,12 Q12,15 16,12 Q19,15 21,12 V9 M5,14 V21 H19 V14 M9,21 V16 H15 V21",
        ["customer-car"] = "M4,13 L6,7 H18 L20,13 M3,13 H21 V19 H3 Z M5,19 V21 M19,19 V21 M6,16 H8 M16,16 H18",
        ["customer-factory"] = "M3,21 V10 L9,13 V9 L15,13 V4 H20 V21 Z M7,17 H9 M12,17 H14 M17,17 H19",
        ["customer-supermarket"] = "M3,4 H6 L9,16 H19 L21,8 H7 M10,20 A1,1 0 1,0 10,22 A1,1 0 1,0 10,20 M19,20 A1,1 0 1,0 19,22 A1,1 0 1,0 19,20",
        ["customer-basket"] = "M3,10 H21 L19,20 H5 Z M7,10 L10,4 M17,10 L14,4 M9,13 V17 M15,13 V17",
        ["customer-wholesale"] = "M7,3 H17 V10 H7 Z M3,12 H11 V21 H3 Z M13,12 H21 V21 H13 Z M12,3 V6 M7,12 V15 M17,12 V15",
        ["customer-person"] = "M12,3 A4,4 0 1,0 12,11 A4,4 0 1,0 12,3 M4,21 Q4,14 12,14 Q20,14 20,21 Z",
    };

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

        if (CustomerPaths.TryGetValue(kind, out var customerPath))
        {
            if (!Cache.TryGetValue(kind, out var custom))
            {
                custom = StreamGeometry.Parse(customerPath);
                Cache[kind] = custom;
            }
            if (custom is null) return;
            var scale24 = Size / 24.0;
            var center = custom.Bounds.Center;
            using (context.PushTransform(Matrix.CreateScale(scale24, scale24) * Matrix.CreateTranslation(Bounds.Width / 2 - center.X * scale24, Bounds.Height / 2 - center.Y * scale24)))
            {
                context.DrawGeometry(null, new Pen(Foreground, 1.7), custom);
            }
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
        using (context.PushTransform(Matrix.CreateScale(scale, scale) * Matrix.CreateTranslation((Bounds.Width - Size) / 2, (Bounds.Height - Size) / 2)))
        {
            context.DrawGeometry(Foreground, null, geometry);
        }
    }
}
