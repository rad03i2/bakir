using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Makhzan.Presentation.Services;

namespace Makhzan.Presentation.Pages;

public sealed partial class MoreViewModel : PageViewModel
{
    private readonly AppModel _app;
    private readonly DataActions _data;
    private readonly INotificationService _notify;

    [ObservableProperty]
    private string _shopName = "";

    [ObservableProperty]
    private string _currencyText = "";

    [ObservableProperty]
    private bool _isEmpty;

    public MoreViewModel(AppModel app, DataActions data, INotificationService notify, AppInfo info)
        : base(app)
    {
        _app = app;
        _data = data;
        _notify = notify;
        Info = info;
        Refresh();
    }

    public AppInfo Info { get; }

    public string DeviceShortId => _app.Db.DeviceId.Length >= 8 ? _app.Db.DeviceId[..8] : _app.Db.DeviceId;

    /// <summary>آخر تعديل على البيانات (محلياً).</summary>
    public string LastChange
    {
        get
        {
            var m = Math.Max(_app.Db.Settings.UpdatedAt,
                Math.Max(_app.Db.Products.Select(p => p.UpdatedAt).DefaultIfEmpty().Max(), _app.Db.Transactions.Select(t => t.UpdatedAt).DefaultIfEmpty().Max()));
            return m == 0 ? "-" : DateTimeOffset.FromUnixTimeMilliseconds(m).LocalDateTime.ToString("yyyy-MM-dd HH:mm", System.Globalization.CultureInfo.InvariantCulture);
        }
    }

    [RelayCommand]
    private async Task SaveSettingsAsync()
    {
        var shop = string.IsNullOrWhiteSpace(ShopName) ? "المخزن" : ShopName.Trim();
        var cur = string.IsNullOrWhiteSpace(CurrencyText) ? "IQD" : CurrencyText.Trim();
        await _app.CommitAsync(db => db with { Settings = db.Settings with { ShopName = shop, Currency = cur, UpdatedAt = _app.Now } }).ConfigureAwait(true);
        _notify.Show("تم حفظ الإعدادات");
    }

    [RelayCommand]
    private Task ExportInventoryAsync() => _data.ExportInventoryAsync();

    [RelayCommand]
    private Task ExportTransactionsAsync() => _data.ExportTransactionsAsync();

    [RelayCommand]
    private Task BackupAsync() => _data.BackupAsync();

    [RelayCommand]
    private Task ImportMergeAsync() => _data.ImportMergeAsync();

    [RelayCommand]
    private Task LoadDemoAsync() => _data.LoadDemoAsync();

    [RelayCommand]
    private Task ResetAsync() => _data.ResetAsync();

    protected override void Refresh()
    {
        ShopName = _app.Db.Settings.ShopName;
        CurrencyText = _app.Db.Settings.Currency;
        IsEmpty = !_app.Db.Products.Any(p => !p.Deleted);
        OnPropertyChanged(nameof(DeviceShortId));
        OnPropertyChanged(nameof(LastChange));
        OnPropertyChanged(nameof(Currency));
    }
}
