using System.Diagnostics;
using System.Reflection;
using Makhzan.Core.Updates;
using Makhzan.Presentation.Updates;

namespace Makhzan.App.Services;

/// <summary>
/// تحديث ويندوز: يبحث عن أحدث إصدار على GitHub، ينزّل ملف exe (ويتحقق من بصمته)، ثم يشغّل سكربتاً صغيراً
/// ينتظر إغلاق البرنامج ويستبدل الملف الحالي بالجديد ويعيد تشغيله. البيانات في %APPDATA% فلا تتأثر.
/// </summary>
public sealed class WindowsUpdateService(HttpClient http, Action requestExit, string? repo = null) : IUpdateService
{
    private readonly UpdateChecker _checker = repo is null ? new UpdateChecker(http) : new UpdateChecker(http, repo);

    public string CurrentVersion { get; } = Assembly.GetExecutingAssembly().GetName().Version?.ToString(3) ?? "0.0.0";

    public Task<UpdateCheck> CheckAsync(CancellationToken ct = default) => _checker.CheckAsync(CurrentVersion, ct);

    public async Task DownloadAndInstallAsync(ReleaseInfo release, IProgress<double> progress, CancellationToken ct = default)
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
        requestExit();
    }
}
