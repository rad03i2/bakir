using Avalonia;
using Avalonia.Controls;
using Avalonia.Media;

namespace Makhzan.App.Controls;

/// <summary>شريط تقدم رفيع بنهايتين مدوّرتين (المتوفر من المشترى، واسترجاع رأس المال). يمتلئ من جهة البداية (يمين في RTL).</summary>
public sealed class LevelBar : Control
{
    public static readonly StyledProperty<double> ValueProperty = AvaloniaProperty.Register<LevelBar, double>(nameof(Value));
    public static readonly StyledProperty<IBrush?> FillProperty = AvaloniaProperty.Register<LevelBar, IBrush?>(nameof(Fill));
    public static readonly StyledProperty<IBrush?> TrackProperty = AvaloniaProperty.Register<LevelBar, IBrush?>(nameof(Track));

    static LevelBar()
    {
        AffectsRender<LevelBar>(ValueProperty, FillProperty, TrackProperty);
        HeightProperty.OverrideDefaultValue<LevelBar>(8);
    }

    public double Value
    {
        get => GetValue(ValueProperty);
        set => SetValue(ValueProperty, value);
    }

    public IBrush? Fill
    {
        get => GetValue(FillProperty);
        set => SetValue(FillProperty, value);
    }

    public IBrush? Track
    {
        get => GetValue(TrackProperty);
        set => SetValue(TrackProperty, value);
    }

    public override void Render(DrawingContext context)
    {
        base.Render(context);
        var r = Bounds.Height / 2;
        context.DrawRectangle(Track, null, new RoundedRect(new Rect(0, 0, Bounds.Width, Bounds.Height), r));
        var w = Bounds.Width * Math.Clamp(Value, 0, 1);
        if (w > 0.5)
        {
            context.DrawRectangle(Fill, null, new RoundedRect(new Rect(0, 0, Math.Max(w, Bounds.Height), Bounds.Height), r));
        }
    }
}
