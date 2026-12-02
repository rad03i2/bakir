using CommunityToolkit.Mvvm.ComponentModel;

namespace Makhzan.Presentation.Pages;

/// <summary>أساس صفحات التطبيق: تُحدَّث تلقائياً عند أي تغيير في البيانات.</summary>
public abstract class PageViewModel : ObservableObject
{
    protected PageViewModel(AppModel app)
    {
        App = app;
        app.Changed += Refresh;
    }

    protected AppModel App { get; }

    public string Currency => App.Currency;

    /// <summary>يعيد بناء بيانات الصفحة من <see cref="AppModel"/>.</summary>
    protected abstract void Refresh();
}
