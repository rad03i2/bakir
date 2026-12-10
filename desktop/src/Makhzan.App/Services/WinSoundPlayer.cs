using System.Runtime.InteropServices;
using Avalonia.Platform;
using Makhzan.Presentation.Services;

namespace Makhzan.App.Services;

/// <summary>
/// أصوات الواجهة في ويندوز عبر winmm (<c>PlaySound</c> من الذاكرة، غير متزامن): بلا مكتبات إضافية ولا ملفات على القرص؛ الملفات الصوتية
/// موارد مضمَّنة (Assets/Sounds) تُنسخ مرة واحدة إلى ذاكرة غير مُدارة عند أول استعمال (يجب أن تبقى صالحة أثناء التشغيل غير المتزامن).
/// PlaySound يقطع الصوت السابق عند بدء الجديد، لذلك <see cref="SoundGate"/> بوضع «حصري»: النقرة لا تقطع صوتاً أهم لم ينتهِ بعد.
/// على غير ويندوز (اختبارات لينكس) لا يفعل شيئاً.
/// </summary>
public sealed class WinSoundPlayer(Action<bool>? onEnabledChanged = null) : ISoundPlayer
{
    private const uint SndAsync = 0x0001;
    private const uint SndNoDefault = 0x0002;
    private const uint SndMemory = 0x0004;

    private readonly SoundGate _gate = new(exclusive: true);
    private readonly Dictionary<string, IntPtr> _memory = [];
    private readonly object _lock = new();
    private bool _enabled = true;

    public bool Enabled
    {
        get => _enabled;
        set
        {
            if (_enabled == value)
            {
                return;
            }

            _enabled = value;
            onEnabledChanged?.Invoke(value);
        }
    }

    public void Play(SoundCue cue)
    {
        ArgumentNullException.ThrowIfNull(cue);
        if (!_enabled || !OperatingSystem.IsWindows() || !_gate.Allow(cue))
        {
            return;
        }

        try
        {
            var ptr = Load(cue);
            if (ptr != IntPtr.Zero)
            {
                PlaySound(ptr, IntPtr.Zero, SndMemory | SndAsync | SndNoDefault);
            }
        }
        catch (Exception ex) when (ex is IOException or DllNotFoundException or EntryPointNotFoundException or InvalidOperationException or ArgumentException or OutOfMemoryException)
        {
            // فشل الصوت لا يوقف العمل
        }
    }

    /// <summary>يحمّل كل الأصوات إلى الذاكرة مسبقاً (عند الإقلاع، خارج خيط الواجهة) كي لا يتأخر أول صوت بعد النقرة.</summary>
    public void Preload()
    {
        foreach (var cue in SoundCue.All)
        {
            try
            {
                Load(cue);
            }
            catch (Exception ex) when (ex is IOException or ArgumentException or OutOfMemoryException)
            {
                // يُحمَّل عند أول استعمال
            }
        }
    }

    private IntPtr Load(SoundCue cue)
    {
        lock (_lock)
        {
            // العيّنة تتشاركها عدة مفاتيح (SoundCue.File)؛ مفتاح بلا عيّنة صامت
            var key = cue.File;
            if (key is null)
            {
                return IntPtr.Zero;
            }

            if (_memory.TryGetValue(key + "@" + cue.Volume, out var existing))
            {
                return existing;
            }

            var uri = new Uri($"avares://Makhzan/Assets/Sounds/{key}.wav");
            if (!AssetLoader.Exists(uri))
            {
                _memory[key + "@" + cue.Volume] = IntPtr.Zero;
                return IntPtr.Zero;
            }

            using var stream = AssetLoader.Open(uri);
            using var ms = new MemoryStream();
            stream.CopyTo(ms);
            var bytes = ms.ToArray();
            ApplyVolume(bytes, cue.Volume);
            var ptr = Marshal.AllocHGlobal(bytes.Length);
            Marshal.Copy(bytes, 0, ptr, bytes.Length);
            _memory[key + "@" + cue.Volume] = ptr;
            return ptr;
        }
    }

    /// <summary>يضرب عيّنات PCM 16 بت في المستوى النسبي (فقط حين يقلّ عن 1؛ مستويات الملفات نفسها متوازنة مسبقاً).</summary>
    internal static void ApplyVolume(byte[] wav, float volume)
    {
        ArgumentNullException.ThrowIfNull(wav);
        if (volume >= 0.999f)
        {
            return;
        }

        var pos = 12;
        while (pos + 8 <= wav.Length)
        {
            var size = BitConverter.ToInt32(wav, pos + 4);
            if (wav[pos] == (byte)'d' && wav[pos + 1] == (byte)'a' && wav[pos + 2] == (byte)'t' && wav[pos + 3] == (byte)'a')
            {
                var end = Math.Min(wav.Length, pos + 8 + size) - 1;
                for (var i = pos + 8; i < end; i += 2)
                {
                    var sample = (short)(wav[i] | (wav[i + 1] << 8));
                    var scaled = (short)Math.Round(sample * volume);
                    wav[i] = (byte)(scaled & 0xFF);
                    wav[i + 1] = (byte)((scaled >> 8) & 0xFF);
                }

                return;
            }

            pos += 8 + size + (size & 1);
        }
    }

    [DllImport("winmm.dll", EntryPoint = "PlaySoundW", ExactSpelling = true)]
    [DefaultDllImportSearchPaths(DllImportSearchPath.System32)]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool PlaySound(IntPtr pszSound, IntPtr hmod, uint fdwSound);
}
