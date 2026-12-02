using System.Globalization;
using System.Windows;
using System.Windows.Data;
using System.Windows.Media;
using Makhzan.Core.Logic;

namespace Makhzan.App.Converters;

/// <summary>"#rrggbb" → فرشاة.</summary>
public sealed class HexToBrushConverter : IValueConverter
{
    private static readonly Dictionary<string, Brush> Cache = [];

    public object Convert(object? value, Type targetType, object? parameter, CultureInfo culture)
    {
        var hex = value as string;
        if (string.IsNullOrWhiteSpace(hex))
        {
            return Brushes.Gray;
        }

        if (!Cache.TryGetValue(hex, out var brush))
        {
            try
            {
                brush = (Brush)new BrushConverter().ConvertFromInvariantString(hex)!;
                brush.Freeze();
            }
            catch (FormatException)
            {
                brush = Brushes.Gray;
            }

            Cache[hex] = brush;
        }

        return brush;
    }

    public object ConvertBack(object? value, Type targetType, object? parameter, CultureInfo culture) => throw new NotSupportedException();
}

/// <summary>إشارة الرقم (1 / 0 / -1) → لون النص (أخضر / عادي / أحمر).</summary>
public sealed class SignToBrushConverter : IValueConverter
{
    public object Convert(object? value, Type targetType, object? parameter, CultureInfo culture) =>
        (value is int s ? s : 0) switch
        {
            > 0 => Application.Current.Resources["PosBrush"],
            < 0 => Application.Current.Resources["NegBrush"],
            _ => Application.Current.Resources["InkBrush"],
        };

    public object ConvertBack(object? value, Type targetType, object? parameter, CultureInfo culture) => throw new NotSupportedException();
}

/// <summary>حالة المخزون → لون الشارة. المعامل "bg" للخلفية، وإلا للنص.</summary>
public sealed class StatusToBrushConverter : IValueConverter
{
    public object Convert(object? value, Type targetType, object? parameter, CultureInfo culture)
    {
        var bg = parameter as string == "bg";
        var key = value is StockStatus s ? s switch
        {
            StockStatus.Ok => bg ? "PosBgBrush" : "PosBrush",
            StockStatus.Low => bg ? "WarnBgBrush" : "WarnBrush",
            StockStatus.Out or StockStatus.Negative => bg ? "NegBgBrush" : "NegBrush",
            _ => bg ? "Surface2Brush" : "Ink2Brush",
        } : "Ink2Brush";
        return Application.Current.Resources[key];
    }

    public object ConvertBack(object? value, Type targetType, object? parameter, CultureInfo culture) => throw new NotSupportedException();
}

/// <summary>نص فارغ/null → مخفي، غير ذلك ظاهر (لرسائل الأخطاء).</summary>
public sealed class NullOrEmptyToCollapsedConverter : IValueConverter
{
    public object Convert(object? value, Type targetType, object? parameter, CultureInfo culture) =>
        string.IsNullOrEmpty(value as string) ? Visibility.Collapsed : Visibility.Visible;

    public object ConvertBack(object? value, Type targetType, object? parameter, CultureInfo culture) => throw new NotSupportedException();
}

/// <summary>العكس: true → مخفي.</summary>
public sealed class InverseBoolToVisibilityConverter : IValueConverter
{
    public object Convert(object? value, Type targetType, object? parameter, CultureInfo culture) =>
        value is true ? Visibility.Collapsed : Visibility.Visible;

    public object ConvertBack(object? value, Type targetType, object? parameter, CultureInfo culture) => throw new NotSupportedException();
}

/// <summary>true → ظاهر (بديل مباشر لـ BooleanToVisibilityConverter ليكون كل شيء في مكان واحد).</summary>
public sealed class BoolToVisibilityConverter : IValueConverter
{
    public object Convert(object? value, Type targetType, object? parameter, CultureInfo culture) =>
        value is true ? Visibility.Visible : Visibility.Collapsed;

    public object ConvertBack(object? value, Type targetType, object? parameter, CultureInfo culture) => throw new NotSupportedException();
}
