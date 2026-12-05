using CommunityToolkit.Mvvm.ComponentModel;
using Makhzan.Core.Cloud;

namespace Makhzan.Presentation.Pages;

/// <summary>
/// أساس صفحات التطبيق: تُحدَّث تلقائياً عند أي تغيير في البيانات، لكن <b>الصفحة غير المعروضة</b> ([IsActive] = false) تؤجّل إعادة بنائها
/// حتى تُفتح (كانت ثماني صفحات تعيد بناء قوائمها كاملة مع كل تعديل أو سحب من السحابة ولو كانت مخفية).
/// وصفحات التفاصيل تُلغى (<see cref="Dispose"/>) عند إغلاقها كي لا تبقى مشتركة في التغييرات إلى الأبد.
/// </summary>
public abstract class PageViewModel : ObservableObject, IDisposable
{
    private bool _active = true;
    private bool _dirty;
    private bool _disposed;

    protected PageViewModel(AppModel app)
    {
        App = app;
        app.Changed += OnAppChanged;
    }

    protected AppModel App { get; }

    public string Currency => App.Currency;

    /// <summary>صلاحيات المستخدم الحالي: الواجهة تُظهر الأزرار وتُخفيها بناءً عليها.</summary>
    public Access Access => App.Access;

    /// <summary>
    /// هل الصفحة معروضة الآن؟ الافتراضي نعم (صفحة تفاصيل جديدة أو اختبار مباشر). الإطار العام يُخفي غير الحالية،
    /// وعند تفعيل صفحة تغيّرت بياناتها وهي مخفية تُعاد بناؤها فوراً قبل ظهورها.
    /// </summary>
    public bool IsActive
    {
        get => _active;
        set
        {
            if (_active == value)
            {
                return;
            }

            _active = value;
            if (value && _dirty && !_disposed)
            {
                _dirty = false;
                Refresh();
            }

            OnPropertyChanged();
        }
    }

    private void OnAppChanged()
    {
        if (_disposed)
        {
            return;
        }

        OnPropertyChanged(nameof(Access));
        if (_active)
        {
            Refresh();
        }
        else
        {
            _dirty = true;
        }
    }

    /// <summary>يعيد بناء بيانات الصفحة من <see cref="AppModel"/>.</summary>
    protected abstract void Refresh();

    /// <summary>يوقف الاشتراك في تغييرات البيانات (عند إغلاق صفحة تفاصيل).</summary>
    public void Dispose()
    {
        if (_disposed)
        {
            return;
        }

        _disposed = true;
        App.Changed -= OnAppChanged;
        GC.SuppressFinalize(this);
    }
}
