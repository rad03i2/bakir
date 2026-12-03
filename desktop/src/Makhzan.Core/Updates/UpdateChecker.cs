using System.Globalization;
using System.Security.Cryptography;
using System.Text.Json;

namespace Makhzan.Core.Updates;

/// <summary>إصدار منشور على GitHub مع روابط التنزيل لكل منصة.</summary>
public sealed record ReleaseInfo(string Version, string Tag, string Notes, string? WindowsUrl, string? AndroidUrl, string? SumsUrl, string PageUrl)
{
    public string? UrlFor(string platform) => platform == "android" ? AndroidUrl : WindowsUrl;
}

public sealed record UpdateCheck(bool IsNewer, ReleaseInfo? Latest, string Current);

/// <summary>
/// يبحث عن أحدث إصدار على GitHub (Releases) ويقارنه بالحالي، وينزّله مع التحقق من SHA-256 إن وُجد ملف SHA256SUMS.txt.
/// الاختيار: ملف ينتهي بـ «-windows-x64.exe» لويندوز، و«.apk» لأندرويد.
/// </summary>
public sealed class UpdateChecker(HttpClient http, string repo = "rad03i2/bakir")
{
    public static string ApiUrl(string repo) => $"https://api.github.com/repos/{repo}/releases/latest";

    /// <summary>يقارن «0.4.0» و«v0.3.9»: true إن كان <paramref name="latest"/> أحدث. المدخل غير الصالح = ليس أحدث.</summary>
    public static bool IsNewer(string current, string latest) =>
        TryParse(current, out var c) && TryParse(latest, out var l) && l > c;

    public static bool TryParse(string? text, out Version version)
    {
        version = new Version(0, 0, 0);
        if (string.IsNullOrWhiteSpace(text))
        {
            return false;
        }

        var t = text.Trim().TrimStart('v', 'V');
        var cut = t.IndexOfAny(['-', '+', ' ']);
        if (cut >= 0)
        {
            t = t[..cut];
        }

        if (!Version.TryParse(t, out var v) || v.Major < 0)
        {
            return false;
        }

        version = new Version(v.Major, Math.Max(v.Minor, 0), Math.Max(v.Build, 0));
        return true;
    }

    /// <summary>يحلّل رد GitHub «releases/latest». يُرجع null إن لم يكن إصداراً صالحاً (مسودة أو بلا وسم).</summary>
    public static ReleaseInfo? ParseRelease(string json)
    {
        try
        {
            using var doc = JsonDocument.Parse(json);
            var r = doc.RootElement;
            if (r.ValueKind != JsonValueKind.Object || !r.TryGetProperty("tag_name", out var tagEl) || tagEl.GetString() is not { Length: > 0 } tag)
            {
                return null;
            }

            if (r.TryGetProperty("draft", out var d) && d.ValueKind == JsonValueKind.True)
            {
                return null;
            }

            string? win = null, apk = null, sums = null;
            if (r.TryGetProperty("assets", out var assets) && assets.ValueKind == JsonValueKind.Array)
            {
                foreach (var a in assets.EnumerateArray())
                {
                    var name = a.TryGetProperty("name", out var n) ? n.GetString() ?? "" : "";
                    var url = a.TryGetProperty("browser_download_url", out var u) ? u.GetString() : null;
                    if (url is null)
                    {
                        continue;
                    }

                    if (name.EndsWith("-windows-x64.exe", StringComparison.OrdinalIgnoreCase))
                    {
                        win ??= url;
                    }
                    else if (name.EndsWith(".apk", StringComparison.OrdinalIgnoreCase))
                    {
                        apk ??= url;
                    }
                    else if (name.Equals("SHA256SUMS.txt", StringComparison.OrdinalIgnoreCase))
                    {
                        sums = url;
                    }
                }
            }

            return new ReleaseInfo(
                tag.TrimStart('v', 'V'), tag, r.TryGetProperty("body", out var b) ? b.GetString() ?? "" : "",
                win, apk, sums, r.TryGetProperty("html_url", out var h) ? h.GetString() ?? "" : "");
        }
        catch (JsonException)
        {
            return null;
        }
    }

    public async Task<UpdateCheck> CheckAsync(string currentVersion, CancellationToken ct = default)
    {
        using var req = new HttpRequestMessage(HttpMethod.Get, ApiUrl(repo));
        req.Headers.TryAddWithoutValidation("Accept", "application/vnd.github+json");
        req.Headers.TryAddWithoutValidation("User-Agent", "Makhzan-Updater");
        using var res = await http.SendAsync(req, ct).ConfigureAwait(false);
        if (!res.IsSuccessStatusCode)
        {
            throw new HttpRequestException($"GitHub: {(int)res.StatusCode}");
        }

        var latest = ParseRelease(await res.Content.ReadAsStringAsync(ct).ConfigureAwait(false));
        return new UpdateCheck(latest is not null && IsNewer(currentVersion, latest.Version), latest, currentVersion);
    }

    /// <summary>ينزّل الملف إلى <paramref name="destination"/> (عبر ملف مؤقت) ويتحقق من SHA-256 إن وُجد ملف المجاميع.</summary>
    public async Task DownloadAsync(ReleaseInfo release, string platform, string destination, IProgress<double>? progress = null, CancellationToken ct = default)
    {
        var url = release.UrlFor(platform) ?? throw new InvalidOperationException("لا يوجد ملف لهذه المنصة في الإصدار");
        string? expected = null;
        if (release.SumsUrl is { } sumsUrl)
        {
            var sums = await http.GetStringAsync(sumsUrl, ct).ConfigureAwait(false);
            expected = FindHash(sums, Path.GetFileName(new Uri(url).LocalPath));
        }

        var tmp = destination + ".part";
        Directory.CreateDirectory(Path.GetDirectoryName(Path.GetFullPath(destination))!);
        using (var res = await http.GetAsync(url, HttpCompletionOption.ResponseHeadersRead, ct).ConfigureAwait(false))
        {
            res.EnsureSuccessStatusCode();
            var total = res.Content.Headers.ContentLength;
            await using var src = await res.Content.ReadAsStreamAsync(ct).ConfigureAwait(false);
            await using var dst = new FileStream(tmp, FileMode.Create, FileAccess.Write, FileShare.None, 81920, useAsync: true);
            var buf = new byte[81920];
            long done = 0;
            int n;
            while ((n = await src.ReadAsync(buf, ct).ConfigureAwait(false)) > 0)
            {
                await dst.WriteAsync(buf.AsMemory(0, n), ct).ConfigureAwait(false);
                done += n;
                if (total is > 0)
                {
                    progress?.Report((double)done / total.Value);
                }
            }
        }

        if (expected is not null)
        {
            var actual = await Sha256Async(tmp, ct).ConfigureAwait(false);
            if (!string.Equals(actual, expected, StringComparison.OrdinalIgnoreCase))
            {
                File.Delete(tmp);
                throw new InvalidDataException("الملف المنزَّل تالف أو غير مطابق للبصمة المنشورة");
            }
        }

        File.Move(tmp, destination, overwrite: true);
        progress?.Report(1);
    }

    /// <summary>يقرأ بصمة ملف من محتوى SHA256SUMS.txt (سطر: «بصمة  اسم-الملف»).</summary>
    public static string? FindHash(string sums, string fileName)
    {
        foreach (var raw in sums.Split('\n'))
        {
            var line = raw.Trim();
            var i = line.IndexOf(' ', StringComparison.Ordinal);
            if (i < 64 || line[..i].Length != 64)
            {
                continue;
            }

            var name = line[i..].Trim().TrimStart('*');
            if (string.Equals(Path.GetFileName(name), fileName, StringComparison.OrdinalIgnoreCase))
            {
                return line[..i].ToLower(CultureInfo.InvariantCulture);
            }
        }

        return null;
    }

    public static async Task<string> Sha256Async(string path, CancellationToken ct = default)
    {
        await using var fs = File.OpenRead(path);
        return Convert.ToHexStringLower(await SHA256.HashDataAsync(fs, ct).ConfigureAwait(false));
    }
}
