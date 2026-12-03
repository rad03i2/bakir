using Avalonia.Controls;
using Avalonia.Interactivity;
using Makhzan.App.Services;

namespace Makhzan.App.Views;

public partial class MoreView : UserControl
{
    public MoreView()
    {
        InitializeComponent();
        ThemeSystem.IsChecked = ThemeService.Mode == ThemeMode.System;
        ThemeLight.IsChecked = ThemeService.Mode == ThemeMode.Light;
        ThemeDark.IsChecked = ThemeService.Mode == ThemeMode.Dark;
        ThemeSystem.IsCheckedChanged += (_, e) => Pick(ThemeSystem, ThemeMode.System);
        ThemeLight.IsCheckedChanged += (_, e) => Pick(ThemeLight, ThemeMode.Light);
        ThemeDark.IsCheckedChanged += (_, e) => Pick(ThemeDark, ThemeMode.Dark);
    }

    private static void Pick(RadioButton button, ThemeMode mode)
    {
        if (button.IsChecked == true && ThemeService.Mode != mode)
        {
            ThemeService.Set(mode);
        }
    }
}
