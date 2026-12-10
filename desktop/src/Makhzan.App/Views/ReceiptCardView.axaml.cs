using Avalonia.Controls;

namespace Makhzan.App.Views;

/// <summary>صورة الوصل (بيع/قبض/تذكير/كشف حساب) كعنصر Avalonia يُرسَم إلى PNG بـ <see cref="Services.ReceiptImageRenderer"/>.</summary>
public partial class ReceiptCardView : UserControl
{
    public ReceiptCardView() => InitializeComponent();
}
