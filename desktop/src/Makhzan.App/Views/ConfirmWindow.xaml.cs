using System.Windows;

namespace Makhzan.App.Views;

public partial class ConfirmWindow : Window
{
    public ConfirmWindow(string message, string okText, bool danger)
    {
        InitializeComponent();
        MessageText.Text = message;
        OkButton.Content = okText;
        OkButton.Style = (Style)FindResource(danger ? "DangerButton" : "PrimaryButton");
    }

    private void OnOk(object sender, RoutedEventArgs e) => DialogResult = true;

    private void OnCancel(object sender, RoutedEventArgs e) => DialogResult = false;
}
