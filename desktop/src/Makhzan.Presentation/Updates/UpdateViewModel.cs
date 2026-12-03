using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Makhzan.Core.Updates;

namespace Makhzan.Presentation.Updates;

/// <summary>خدمة التحديث (تنفّذها كل منصة): بحث عن أحدث إصدار، ثم تنزيله وتثبيته (قد يغلق التطبيق).</summary>
public interface IUpdateService
{
    string CurrentVersion { get; }

    Task<UpdateCheck> CheckAsync(CancellationToken ct = default);

    Task DownloadAndInstallAsync(ReleaseInfo release, IProgress<double> progress, CancellationToken ct = default);
}

public enum UpdateState
{
    Idle,
    Checking,
    UpToDate,
    Available,
    Downloading,
    Error,
}

/// <summary>زر «تحديث التطبيق»: يبحث عن أحدث إصدار على GitHub ثم ينزّله ويثبّته.</summary>
public sealed partial class UpdateViewModel(IUpdateService service) : ObservableObject
{
    private ReleaseInfo? _release;

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(IsAvailable), nameof(IsBusy), nameof(CanCheck), nameof(IsDownloading))]
    private UpdateState _state = UpdateState.Idle;

    [ObservableProperty]
    private string _message = "";

    [ObservableProperty]
    private double _progress;

    public string CurrentVersion => service.CurrentVersion;

    public bool IsAvailable => State == UpdateState.Available;

    public bool IsDownloading => State == UpdateState.Downloading;

    public bool IsBusy => State is UpdateState.Checking or UpdateState.Downloading;

    public bool CanCheck => !IsBusy;

    public string Notes => _release?.Notes ?? "";

    public string LatestVersion => _release?.Version ?? "";

    [RelayCommand(CanExecute = nameof(CanCheck))]
    private async Task CheckAsync()
    {
        State = UpdateState.Checking;
        Message = "جارٍ البحث عن تحديث…";
        try
        {
            var r = await service.CheckAsync().ConfigureAwait(true);
            _release = r.Latest;
            OnPropertyChanged(nameof(Notes));
            OnPropertyChanged(nameof(LatestVersion));
            if (r.IsNewer && r.Latest is { } l)
            {
                State = UpdateState.Available;
                Message = $"يتوفر إصدار جديد: {l.Version}";
            }
            else
            {
                State = UpdateState.UpToDate;
                Message = "أنت تستعمل أحدث إصدار";
            }
        }
        catch (Exception ex) when (ex is HttpRequestException or TaskCanceledException or InvalidOperationException or System.Text.Json.JsonException)
        {
            State = UpdateState.Error;
            Message = "تعذّر البحث عن تحديث. تحقق من الاتصال بالإنترنت وحاول مجدداً.";
        }
    }

    [RelayCommand]
    private async Task InstallAsync()
    {
        if (_release is null || State != UpdateState.Available)
        {
            return;
        }

        State = UpdateState.Downloading;
        Progress = 0;
        Message = "جارٍ تنزيل التحديث…";
        try
        {
            await service.DownloadAndInstallAsync(_release, new Progress<double>(p => Progress = p)).ConfigureAwait(true);
            Message = "اكتمل التنزيل. سيُعاد تشغيل التطبيق…";
        }
        catch (Exception ex) when (ex is HttpRequestException or IOException or InvalidDataException or InvalidOperationException or UnauthorizedAccessException or TaskCanceledException)
        {
            State = UpdateState.Error;
            Message = ex is InvalidDataException ? "الملف المنزَّل تالف. حاول مجدداً." : "تعذّر تنزيل التحديث: " + ex.Message;
        }
    }
}
