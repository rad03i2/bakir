using System.Security.Cryptography;

namespace Makhzan.App.Services;

/// <summary>Optional local UI lock. Stores only a salted password verifier, not the password or cloud credentials.</summary>
internal static class AppLockStore
{
    private static string? _path;
    private static int _failures;
    private static long _nextAttempt;
    internal static void Initialize(string dataDir) => _path = Path.Combine(dataDir,"app-lock.dat");
    public static bool Enabled => _path is not null && File.Exists(_path);
    private static byte[] Derive(string secret,byte[] salt) => Rfc2898DeriveBytes.Pbkdf2(secret,salt,150_000,HashAlgorithmName.SHA256,32);
    public static bool Configure(string secret)
    {
        if(_path is null || secret.Length is <6 or >128) return false;
        try {
            var salt=RandomNumberGenerator.GetBytes(24);
            var record=Convert.ToBase64String(salt)+":"+Convert.ToBase64String(Derive(secret,salt));
            Directory.CreateDirectory(Path.GetDirectoryName(_path)!);
            var temp=_path+".new";File.WriteAllText(temp,record);File.Move(temp,_path,true);
            return true;
        } catch { return false; }
    }
    public static string? Verify(string secret)
    {
        if(Environment.TickCount64<_nextAttempt)return "انتظر قليلاً قبل إعادة المحاولة";
        try{
            if(_path is null)return "القفل غير مفعّل";
            var parts=File.ReadAllText(_path).Split(':');
            if(secret.Length<=128 && CryptographicOperations.FixedTimeEquals(Derive(secret,Convert.FromBase64String(parts[0])),Convert.FromBase64String(parts[1])))
            {_failures=0;_nextAttempt=0;return null;}
        }catch {return "تعذّر قراءة إعداد قفل التطبيق";}
        _failures++;
        if(_failures>=3)_nextAttempt=Environment.TickCount64+Math.Min(_failures-2,12)*5000L;
        return "كلمة المرور غير صحيحة";
    }
    public static bool Disable()
    {
        try {if(_path is null)return false;File.Delete(_path);return true;}catch{return false;}
    }
}
