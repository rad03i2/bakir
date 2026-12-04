namespace Makhzan.App.Services;

/// <summary>
/// نسخة واحدة فقط من البرنامج (وإلا يكتب اثنان على ملف البيانات). النسخة الثانية تُنبّه الأولى لتظهر (قد تكون مخفية في شريط المهام) ثم تنتهي.
/// </summary>
public sealed class SingleInstance : IDisposable
{
    private readonly Mutex _mutex;
    private readonly EventWaitHandle _activate;
    private readonly CancellationTokenSource _cts = new();

    public SingleInstance(string name)
    {
        _mutex = new Mutex(initiallyOwned: true, @"Local\" + name, out var created);
        IsFirst = created;
        _activate = new EventWaitHandle(false, EventResetMode.AutoReset, @"Local\" + name + ".Activate");
    }

    public bool IsFirst { get; }

    /// <summary>النسخة الثانية: أيقظ الأولى. يُرجع true إن وُجدت نسخة أولى تسمع.</summary>
    public bool SignalFirst() => _activate.Set();

    /// <summary>النسخة الأولى: استدعِ <paramref name="onActivate"/> كلما حاولت نسخة ثانية أن تبدأ.</summary>
    public void Listen(Action onActivate)
    {
        var token = _cts.Token;
        _ = Task.Run(() =>
        {
            var handles = new[] { _activate, token.WaitHandle };
            while (WaitHandle.WaitAny(handles) == 0)
            {
                onActivate();
            }
        }, token);
    }

    public void Dispose()
    {
        _cts.Cancel();
        _cts.Dispose();
        if (IsFirst)
        {
            try
            {
                _mutex.ReleaseMutex();
            }
            catch (ApplicationException)
            {
            }
        }

        _mutex.Dispose();
        _activate.Dispose();
    }
}
