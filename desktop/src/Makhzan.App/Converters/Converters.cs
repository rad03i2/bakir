using System.Globalization;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Data.Converters;
using Avalonia.Media;
using Avalonia.Styling;

namespace Makhzan.App.Converters;

/// <summary>"#rrggbb" ← فرشاة. المعامل "soft" لخلفية شفافة للصورة الرمزية، و"text" للون نص مقروء في السمتين.</summary>
public sealed class HexBrushConverter : IValueConverter
{
    public static readonly HexBrushConverter Instance = new();

    public object Convert(object? value, Type targetType, object? parameter, CultureInfo culture)
    {
        var color = value is string s && Color.TryParse(s, out var c) ? c : Colors.Gray;
        var dark = Application.Current?.ActualThemeVariant == ThemeVariant.Dark;
        return (parameter as string) switch
        {
            "soft" => new SolidColorBrush(Color.FromArgb((byte)(dark ? 56 : 51), color.R, color.G, color.B)),
            "text" => new SolidColorBrush(Mix(color, dark ? Colors.White : Colors.Black, dark ? 0.25 : 0.32)),
            _ => new SolidColorBrush(color),
        };
    }

    public object ConvertBack(object? value, Type targetType, object? parameter, CultureInfo culture) => throw new NotSupportedException();

    private static Color Mix(Color a, Color b, double t) => Color.FromRgb(
        (byte)(a.R + ((b.R - a.R) * t)), (byte)(a.G + ((b.G - a.G) * t)), (byte)(a.B + ((b.B - a.B) * t)));
}

/// <summary>نسبة (0..1) × المعامل ← قيمة بالبكسل (أطوال الأعمدة وعرض الأشرطة).</summary>
public sealed class RatioConverter : IValueConverter
{
    public static readonly RatioConverter Instance = new();

    public object Convert(object? value, Type targetType, object? parameter, CultureInfo culture)
    {
        var ratio = value is double d ? d : 0;
        var max = parameter is string s && double.TryParse(s, NumberStyles.Float, CultureInfo.InvariantCulture, out var m) ? m : 1;
        return Math.Max(0, Math.Min(1, ratio)) * max;
    }

    public object ConvertBack(object? value, Type targetType, object? parameter, CultureInfo culture) => throw new NotSupportedException();
}

/// <summary>نص لون الحالة ("pos"/"neg"/"zero") ← فرشاة اللون المناسب.</summary>
public sealed class KindBrushConverter : IValueConverter
{
    public static readonly KindBrushConverter Instance = new();

    public object? Convert(object? value, Type targetType, object? parameter, CultureInfo culture)
    {
        var key = (value as string) switch
        {
            "pos" or "ok" or "sale" => "Sale",
            "neg" or "out" => "Neg",
            "low" or "warn" => "Warn",
            "buy" or "purchase" => "Purchase",
            _ => "Ink",
        };
        return Application.Current is { } app && app.TryGetResource(key, app.ActualThemeVariant, out var brush) ? brush : Brushes.Gray;
    }

    public object ConvertBack(object? value, Type targetType, object? parameter, CultureInfo culture) => throw new NotSupportedException();
}

/// <summary>نوع الإشارة ("pos"/"neg"/"zero") ← نوع مربع الأيقونة ("sale"/"neg"/"brand").</summary>
public sealed class TileKindConverter : IValueConverter
{
    public static readonly TileKindConverter Instance = new();

    public object Convert(object? value, Type targetType, object? parameter, CultureInfo culture) =>
        (value as string) switch { "pos" => "sale", "neg" => "neg", _ => "brand" };

    public object ConvertBack(object? value, Type targetType, object? parameter, CultureInfo culture) => throw new NotSupportedException();
}

/// <summary>طريقة الدفع (نقد/تحويل/صك/أخرى) ← نص عربي.</summary>
public sealed class PaymentMethodConverter : IValueConverter
{
    public static readonly PaymentMethodConverter Instance = new();

    public object Convert(object? value, Type targetType, object? parameter, CultureInfo culture) =>
        value is Makhzan.Core.Model.PaymentMethod m ? Makhzan.Core.Logic.Receipts.MethodText(m) : "";

    public object ConvertBack(object? value, Type targetType, object? parameter, CultureInfo culture) => throw new NotSupportedException();
}

/// <summary>true ← عمود بعرض نسبي (المعامل)، false ← عمود مطويّ (عرض 0): لحذف أعمدة الجدول عمّن لا يملك الصلاحية بلا فراغات.</summary>
public sealed class BoolStarConverter : IValueConverter
{
    public static readonly BoolStarConverter Instance = new();

    public object Convert(object? value, Type targetType, object? parameter, CultureInfo culture)
    {
        var star = parameter is string s && double.TryParse(s, NumberStyles.Float, CultureInfo.InvariantCulture, out var m) ? m : 1;
        return value is true ? new GridLength(star, GridUnitType.Star) : new GridLength(0);
    }

    public object ConvertBack(object? value, Type targetType, object? parameter, CultureInfo culture) => throw new NotSupportedException();
}
