using System.Collections.ObjectModel;
using System.Collections.Specialized;
using System.ComponentModel;

namespace Makhzan.Presentation;

/// <summary>
/// مجموعة مراقَبة تُستبدل محتوياتها دفعة واحدة بإشعار <c>Reset</c> واحد. إعادة بناء قائمة من مئات الصفوف بـ Clear ثم Add لكل صف
/// كانت تُطلق إشعاراً لكل صف فتتباطأ الواجهة؛ هنا إشعار واحد وإعادة بناء واحدة للحاويات.
/// </summary>
public sealed class BulkObservableCollection<T> : ObservableCollection<T>
{
    /// <summary>يستبدل كل العناصر بالقائمة الجديدة (يُتجاهل إن كانت القائمتان فارغتين).</summary>
    public void ReplaceAll(IEnumerable<T> items)
    {
        ArgumentNullException.ThrowIfNull(items);
        CheckReentrancy();
        var wasEmpty = Items.Count == 0;
        Items.Clear();
        foreach (var item in items)
        {
            Items.Add(item);
        }

        if (wasEmpty && Items.Count == 0)
        {
            return;
        }

        OnPropertyChanged(new PropertyChangedEventArgs(nameof(Count)));
        OnPropertyChanged(new PropertyChangedEventArgs("Item[]"));
        OnCollectionChanged(new NotifyCollectionChangedEventArgs(NotifyCollectionChangedAction.Reset));
    }
}
