using Avalonia;
using Avalonia.Controls;
using Avalonia.Media;
using Makhzan.Presentation;

namespace Makhzan.App.Controls;

/// <summary>حلقة دائرية لتوزيع القيم. تُرسم دائماً من الأعلى باتجاه عقارب الساعة (لا تنعكس في RTL).</summary>
public sealed class DonutChart : Control
{
    public static readonly StyledProperty<IEnumerable<StockSlice>?> SlicesProperty = AvaloniaProperty.Register<DonutChart, IEnumerable<StockSlice>?>(nameof(Slices));
    public static readonly StyledProperty<double> ThicknessProperty = AvaloniaProperty.Register<DonutChart, double>(nameof(Thickness), 20);
    public static readonly StyledProperty<IBrush?> TrackProperty = AvaloniaProperty.Register<DonutChart, IBrush?>(nameof(Track));

    static DonutChart() => AffectsRender<DonutChart>(SlicesProperty, ThicknessProperty, TrackProperty);

    public DonutChart() => FlowDirection = FlowDirection.LeftToRight;

    public IEnumerable<StockSlice>? Slices
    {
        get => GetValue(SlicesProperty);
        set => SetValue(SlicesProperty, value);
    }

    public double Thickness
    {
        get => GetValue(ThicknessProperty);
        set => SetValue(ThicknessProperty, value);
    }

    public IBrush? Track
    {
        get => GetValue(TrackProperty);
        set => SetValue(TrackProperty, value);
    }

    public override void Render(DrawingContext context)
    {
        base.Render(context);
        var size = Math.Min(Bounds.Width, Bounds.Height);
        if (size <= Thickness)
        {
            return;
        }

        var radius = (size - Thickness) / 2;
        var center = new Point(Bounds.Width / 2, Bounds.Height / 2);
        if (Track is { } track)
        {
            context.DrawEllipse(null, new Pen(track, Thickness), center, radius, radius);
        }

        var slices = Slices?.Where(s => s.Fraction > 0).ToList();
        if (slices is not { Count: > 0 })
        {
            return;
        }

        var start = -90.0;
        foreach (var s in slices)
        {
            var sweep = Math.Min(359.99, s.Fraction * 360);
            var gap = slices.Count > 1 && sweep > 6 ? 2.5 : 0;
            var color = Color.TryParse(s.Color, out var c) ? c : Colors.Gray;
            var pen = new Pen(new SolidColorBrush(color), Thickness, lineCap: PenLineCap.Flat);
            var a0 = start + (gap / 2);
            var a1 = start + sweep - (gap / 2);
            if (sweep >= 359.9)
            {
                context.DrawEllipse(null, pen, center, radius, radius);
            }
            else
            {
                var geo = new StreamGeometry();
                using (var g = geo.Open())
                {
                    g.BeginFigure(Point(center, radius, a0), false);
                    g.ArcTo(Point(center, radius, a1), new Size(radius, radius), 0, a1 - a0 > 180, SweepDirection.Clockwise);
                    g.EndFigure(false);
                }

                context.DrawGeometry(null, pen, geo);
            }

            start += sweep;
        }
    }

    private static Point Point(Point c, double r, double deg)
    {
        var rad = deg * Math.PI / 180;
        return new Point(c.X + (r * Math.Cos(rad)), c.Y + (r * Math.Sin(rad)));
    }
}
