using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using Makhzan.Core.Cloud;

namespace Makhzan.App.Services;

/// <summary>
/// يحفظ جلسة الدخول مشفّرة بحساب ويندوز الحالي (DPAPI) في session.bin: لا يُقرأ الملف من حساب آخر ولا من جهاز آخر.
/// خارج ويندوز (اختبارات لينكس فقط) تُحفظ بلا تشفير في ملف بصلاحيات المالك.
/// </summary>
public sealed class DpapiSessionStore(string directory) : ISessionStore
{
    private static readonly byte[] Entropy = Encoding.UTF8.GetBytes("makhzan-session-v1");

    private string FilePath => Path.Combine(directory, "session.bin");

    public SessionInfo? Load()
    {
        try
        {
            if (!File.Exists(FilePath))
            {
                return null;
            }

            var raw = File.ReadAllBytes(FilePath);
            var bytes = OperatingSystem.IsWindows() ? ProtectedData.Unprotect(raw, Entropy, DataProtectionScope.CurrentUser) : raw;
            return JsonSerializer.Deserialize<SessionInfo>(bytes, CloudJson.Options);
        }
        catch (Exception ex) when (ex is IOException or CryptographicException or JsonException or UnauthorizedAccessException)
        {
            return null; // ملف تالف أو من حساب آخر: يُطلب الدخول من جديد
        }
    }

    public void Save(SessionInfo session)
    {
        Directory.CreateDirectory(directory);
        var bytes = JsonSerializer.SerializeToUtf8Bytes(session, CloudJson.Options);
        if (OperatingSystem.IsWindows())
        {
            bytes = ProtectedData.Protect(bytes, Entropy, DataProtectionScope.CurrentUser);
        }

        var tmp = FilePath + ".tmp";
        File.WriteAllBytes(tmp, bytes);
        if (!OperatingSystem.IsWindows())
        {
            File.SetUnixFileMode(tmp, UnixFileMode.UserRead | UnixFileMode.UserWrite);
        }

        File.Move(tmp, FilePath, overwrite: true);
    }

    public void Clear()
    {
        try
        {
            File.Delete(FilePath);
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
            // لا شيء: سيُستبدل الملف عند الدخول التالي
        }
    }
}
