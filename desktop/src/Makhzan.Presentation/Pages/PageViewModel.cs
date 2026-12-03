using CommunityToolkit.Mvvm.ComponentModel;
using Makhzan.Core.Cloud;

namespace Makhzan.Presentation.Pages;

/// <summary>أساس صفحات التطبيق: تُحدَّث تلقائياً عند أي تغيير في البيانات.</summary>
public abstract class PageViewModel : ObservableObject
{
    protected PageViewModel(AppModel app)
    {
        App = app;
        app.Changed += OnAppChanged;
    }

    protected AppModel App { get; }

    public string Currency => App.Currency;

    /// <summary>صلاحيات المستخدم الحالي: الواجهة تُظهر الأزرار وتُخفيها بناءً عليها.</summary>
    public Access Access => App.Access;

    private void OnAppChanged()
    {
        OnPropertyChanged(nameof(Access));
        Refresh();
    }

    /// <summary>يعيد بناء بيانات الصفحة من <see cref="AppModel"/>.</summary>
    protected abstract void Refresh();
}
