using System.Diagnostics;
using System.Reflection;
using Makhzan.Core.Updates;
using Makhzan.Presentation.Updates;
using Velopack;
using Velopack.Sources;

namespace Makhzan.App.Services;

/// <summary>
/// تحديث ويندوز. عند التثبيت بالمثبّت (Velopack): يبحث عن أحدث Release على GitHub، ينزّل الفرق فقط (delta) أو الحزمة الكاملة، ثم يطبّقها ويعيد التشغيل
/// بنفس الصفحة خلال ثوانٍ. وعند التشغيل المحمول القديم (ملف exe منفرد): ينزّل ملف exe الجديد (ويتحقق من بصمته) ويستبدل الملف الحالي عبر سكربت صغير.
/// البيانات في %APPDATA%\Makhzan فلا تتأثر في الحالتين.
/// </summary>
public sealed class WindowsUpdateService : IUpdateService
{
    private readonly UpdateChecker _checker;
    private readonly Action _requestExit;
    private readonly UpdateManager? _velopack;
    private UpdateInfo? _pending;

    public WindowsUpdateService(HttpClient http, Action requestExit, string? repo = null)
    {
        _checker = repo is null ? new UpdateChecker(http) : new UpdateChecker(http, repo);
        _requestExit = requestExit;
        try
        {
            var mgr = new UpdateManager(new GithubSource($"https://github.com/{repo ?? "rad03i2/bakir"}", null, false));
            _velopack = mgr.IsInstalled ? mgr : null;
        }
        catch (Exception ex) when (ex is InvalidOperationException or NotSupportedException or IOException)
        {
            _velopack = null; // خارج مثبّت Velopack (محمول أو أثناء التطوير)
        }

        CurrentVersion = _velopack?.CurrentVersion?.ToString() ?? Assembly.GetExecutingAssembly().GetName().Version?.ToString(3) ?? "0.0.0";
    }

    /// <summary>مثبَّت بالمثبّت (تحديث تلقائي بفروقات) أم محمول.</summary>
    public bool IsInstalled => _velopack is not null;

    public string CurrentVersion { get; }

    public async Task<UpdateCheck> CheckAsync(CancellationToken ct = default)
    {
        if (_velopack is null)
        {
            return await _checker.CheckAsync(CurrentVersion, ct).ConfigureAwait(false);
        }

        _pending = await _velopack.CheckForUpdatesAsync().ConfigureAwait(false);
        if (_pending is null)
        {
            return new UpdateCheck(false, null, CurrentVersion);
        }

        var notes = "";
        try
        {
            notes = (await _checker.CheckAsync(CurrentVersion, ct).ConfigureAwait(false)).Latest?.Notes ?? "";
        }
        catch (Exception ex) when (ex is HttpRequestException or TaskCanceledException or InvalidOperationException)
        {
            // ملاحظات الإصدار اختيارية
        }

        var v = _pending.TargetFullRelease.Version.ToString();
        return new UpdateCheck(true, new ReleaseInfo(v, "v" + v, notes, null, null, null, $"https://github.com/rad03i2/bakir/releases/tag/v{v}"), CurrentVersion);
    }

    public async Task DownloadAndInstallAsync(ReleaseInfo release, IProgress<double> progress, CancellationToken ct = default)
    {
        if (_velopack is not null && _pending is not null)
        {
            await _velopack.DownloadUpdatesAsync(_pending, p => progress.Report(p / 100.0), cancelToken: ct).ConfigureAwait(false);
            progress.Report(1);
            _velopack.ApplyUpdatesAndRestart(_pending); // يغلق البرنامج ويطبّق ثم يعيد تشغيله
            return;
        }

        await PortableInstallAsync(release, progress, ct).ConfigureAwait(false);
    }

    private async Task PortableInstallAsync(ReleaseInfo release, IProgress<double> progress, CancellationToken ct)
    {
        var current = Environment.ProcessPath ?? throw new InvalidOperationException("تعذّر تحديد مسار البرنامج");
        var dir = Path.Combine(Path.GetTempPath(), "makhzan-update");
        Directory.CreateDirectory(dir);
        var downloaded = Path.Combine(dir, $"Makhzan-{release.Version}.exe");
        await _checker.DownloadAsync(release, "windows", downloaded, progress, ct).ConfigureAwait(false);

        if (!OperatingSystem.IsWindows())
        {
            return; // المعاينة على لينكس: التنزيل والتحقق فقط
        }

        var script = Path.Combine(dir, "apply-update.cmd");
        var pid = Environment.ProcessId;
        File.WriteAllText(script,
            "@echo off\r\n" +
            $"set PID={pid}\r\n" +
            ":wait\r\n" +
            "tasklist /FI \"PID eq %PID%\" 2>NUL | find \"%PID%\" >NUL\r\n" +
            "if not errorlevel 1 (timeout /t 1 /nobreak >NUL & goto wait)\r\n" +
            $"copy /Y \"{downloaded}\" \"{current}\" >NUL\r\n" +
            "if errorlevel 1 (timeout /t 2 /nobreak >NUL & goto retry) else goto start\r\n" +
            ":retry\r\n" +
            $"copy /Y \"{downloaded}\" \"{current}\" >NUL\r\n" +
            ":start\r\n" +
            $"start \"\" \"{current}\"\r\n" +
            "del \"%~f0\"\r\n");
        Process.Start(new ProcessStartInfo("cmd.exe", $"/c \"{script}\"") { CreateNoWindow = true, UseShellExecute = false, WindowStyle = ProcessWindowStyle.Hidden });
        _requestExit();
    }
}
