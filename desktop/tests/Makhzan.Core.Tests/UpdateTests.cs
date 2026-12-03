using System.Net;
using System.Security.Cryptography;
using System.Text;
using Makhzan.Core.Updates;

namespace Makhzan.Core.Tests;

public sealed class UpdateTests
{
    private const string Release = """
        {"tag_name":"v0.4.1","draft":false,"body":"تحسينات","html_url":"https://github.com/rad03i2/bakir/releases/tag/v0.4.1",
         "assets":[{"name":"Makhzan-0.4.1-windows-x64.exe","browser_download_url":"https://dl/Makhzan-0.4.1-windows-x64.exe"},
                   {"name":"Makhzan-0.4.1.apk","browser_download_url":"https://dl/Makhzan-0.4.1.apk"},
                   {"name":"SHA256SUMS.txt","browser_download_url":"https://dl/sums"}]}
        """;

    [Theory]
    [InlineData("0.4.0", "0.4.1", true)]
    [InlineData("0.4.0", "v0.5.0", true)]
    [InlineData("0.4.1", "0.4.1", false)]
    [InlineData("0.10.0", "0.9.9", false)]
    [InlineData("0.4.0", "1.0", true)]
    [InlineData("0.4.0", "abc", false)]
    [InlineData("", "0.4.1", false)]
    [InlineData("0.4.0", "0.4.1-beta", true)]
    public void Versions_compare_numerically(string current, string latest, bool newer) =>
        Assert.Equal(newer, UpdateChecker.IsNewer(current, latest));

    [Fact]
    public void Release_json_is_parsed_and_assets_are_picked_per_platform()
    {
        var r = UpdateChecker.ParseRelease(Release)!;
        Assert.Equal("0.4.1", r.Version);
        Assert.Equal("v0.4.1", r.Tag);
        Assert.Equal("https://dl/Makhzan-0.4.1-windows-x64.exe", r.UrlFor("windows"));
        Assert.Equal("https://dl/Makhzan-0.4.1.apk", r.UrlFor("android"));
        Assert.Equal("https://dl/sums", r.SumsUrl);
        Assert.Null(UpdateChecker.ParseRelease("""{"tag_name":"v1","draft":true}"""));
        Assert.Null(UpdateChecker.ParseRelease("{}"));
        Assert.Null(UpdateChecker.ParseRelease("not json"));
        Assert.Null(UpdateChecker.ParseRelease("""{"tag_name":"v1","assets":[{"name":"x.zip","browser_download_url":"u"}]}""")!.WindowsUrl);
    }

    [Fact]
    public void Sums_file_lookup()
    {
        var sums = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa  Makhzan-0.4.1.apk\r\n" +
                   "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB *Makhzan-0.4.1-windows-x64.exe\n";
        Assert.Equal(new string('a', 64), UpdateChecker.FindHash(sums, "Makhzan-0.4.1.apk"));
        Assert.Equal(new string('b', 64), UpdateChecker.FindHash(sums, "makhzan-0.4.1-windows-x64.exe"));
        Assert.Null(UpdateChecker.FindHash(sums, "x.exe"));
    }

    private sealed class Handler(Func<string, HttpResponseMessage> reply) : HttpMessageHandler
    {
        protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken) =>
            Task.FromResult(reply(request.RequestUri!.ToString()));
    }

    [Fact]
    public async Task Check_and_verified_download()
    {
        var payload = Encoding.UTF8.GetBytes("MZ-fake-exe-content");
#pragma warning disable CA5351, CA1308
        var hash = Convert.ToHexStringLower(SHA256.HashData(payload));
#pragma warning restore CA5351, CA1308
        using var http = new HttpClient(new Handler(url => url switch
        {
            var u when u.StartsWith("https://api.github.com/repos/rad03i2/bakir/releases/latest", StringComparison.Ordinal) =>
                new HttpResponseMessage(HttpStatusCode.OK) { Content = new StringContent(Release) },
            "https://dl/sums" => new HttpResponseMessage(HttpStatusCode.OK) { Content = new StringContent($"{hash}  Makhzan-0.4.1-windows-x64.exe\n") },
            "https://dl/Makhzan-0.4.1-windows-x64.exe" => new HttpResponseMessage(HttpStatusCode.OK) { Content = new ByteArrayContent(payload) },
            _ => new HttpResponseMessage(HttpStatusCode.NotFound),
        }));
        var checker = new UpdateChecker(http);
        var check = await checker.CheckAsync("0.4.0");
        Assert.True(check.IsNewer);
        Assert.False((await checker.CheckAsync("0.4.1")).IsNewer);

        var dir = Path.Combine(Path.GetTempPath(), "mk-upd-" + Guid.NewGuid().ToString("N"));
        try
        {
            var dest = Path.Combine(dir, "new.exe");
            double last = 0;
            await checker.DownloadAsync(check.Latest!, "windows", dest, new Progress<double>(p => last = p));
            Assert.Equal(payload, await File.ReadAllBytesAsync(dest));
            Assert.False(File.Exists(dest + ".part"));

            // بصمة مختلفة: يُرفض ولا يُترك ملف
            var bad = check.Latest! with { SumsUrl = "https://dl/sums-bad" };
            using var http2 = new HttpClient(new Handler(url => url switch
            {
                "https://dl/sums-bad" => new HttpResponseMessage(HttpStatusCode.OK) { Content = new StringContent(new string('0', 64) + "  Makhzan-0.4.1-windows-x64.exe") },
                "https://dl/Makhzan-0.4.1-windows-x64.exe" => new HttpResponseMessage(HttpStatusCode.OK) { Content = new ByteArrayContent(payload) },
                _ => new HttpResponseMessage(HttpStatusCode.NotFound),
            }));
            var dest2 = Path.Combine(dir, "bad.exe");
            await Assert.ThrowsAsync<InvalidDataException>(() => new UpdateChecker(http2).DownloadAsync(bad, "windows", dest2));
            Assert.False(File.Exists(dest2));
            Assert.False(File.Exists(dest2 + ".part"));
        }
        finally
        {
            if (Directory.Exists(dir))
            {
                Directory.Delete(dir, recursive: true);
            }
        }
    }

    [Fact]
    public async Task Http_failure_is_reported()
    {
        using var http = new HttpClient(new Handler(_ => new HttpResponseMessage(HttpStatusCode.Forbidden)));
        await Assert.ThrowsAsync<HttpRequestException>(() => new UpdateChecker(http).CheckAsync("0.4.0"));
    }
}
