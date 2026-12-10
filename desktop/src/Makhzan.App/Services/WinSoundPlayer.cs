using System.Runtime.InteropServices;
using Avalonia.Platform;
using NAudio.Wave;
using NAudio.Wave.SampleProviders;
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

    private const int MixRate = 44_100;

    // وضع المزج (NAudio): جهاز الصوت يبقى مفتوحاً طوال التشغيل فيبدأ الصوت فوراً؛ PlaySound يفتح الجهاز عند كل صوت فيتأخر عشرات المللي ثانية
    private readonly SoundGate _mixGate = new(exclusive: false);
    private readonly SoundGate _gate = new(exclusive: true); // احتياط PlaySound: يقطع الصوت السابق
    private readonly Dictionary<string, float[]> _decoded = [];
    private MixingSampleProvider? _mixer;
    private WaveOutEvent? _device;
    private bool _mixerFailed;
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
        if (!_enabled || !OperatingSystem.IsWindows())
        {
            return;
        }

        try
        {
            if (EnsureMixer() is { } mixer)
            {
                if (_mixGate.Allow(cue) && Decode(cue) is { } pcm)
                {
                    mixer.AddMixerInput(new Playing(pcm));
                }

                return;
            }

            if (!_gate.Allow(cue))
            {
                return;
            }

            var ptr = Load(cue);
            if (ptr != IntPtr.Zero)
            {
                PlaySound(ptr, IntPtr.Zero, SndMemory | SndAsync | SndNoDefault);
            }
        }
        catch (Exception ex) when (ex is IOException or DllNotFoundException or EntryPointNotFoundException or InvalidOperationException or ArgumentException or OutOfMemoryException or InvalidOperationException or NAudio.MmException)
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
                if (EnsureMixer() is not null)
                {
                    _ = Decode(cue);
                }
                else
                {
                    Load(cue);
                }
            }
            catch (Exception ex) when (ex is IOException or ArgumentException or OutOfMemoryException)
            {
                // يُحمَّل عند أول استعمال
            }
        }
    }

    private MixingSampleProvider? EnsureMixer()
    {
        if (_mixer is not null || _mixerFailed || !OperatingSystem.IsWindows())
        {
            return _mixer;
        }

        lock (_lock)
        {
            if (_mixer is not null || _mixerFailed)
            {
                return _mixer;
            }

            try
            {
                var mixer = new MixingSampleProvider(WaveFormat.CreateIeeeFloatWaveFormat(MixRate, 2)) { ReadFully = true };
                var device = new WaveOutEvent { DesiredLatency = 60, NumberOfBuffers = 3 };
                device.Init(mixer);
                device.Play();
                _device = device;
                _mixer = mixer;
            }
            catch (Exception ex) when (ex is InvalidOperationException or NAudio.MmException or DllNotFoundException or EntryPointNotFoundException)
            {
                _mixerFailed = true; // لا جهاز صوت أو تعذّر فتحه: نرجع إلى PlaySound
            }

            return _mixer;
        }
    }

    /// <summary>يفكّ عيّنة WAV (PCM 16 بت) إلى float ستيريو بتردد المازج، مضروبة في مستوى المفتاح. null = صامت.</summary>
    private float[]? Decode(SoundCue cue)
    {
        var file = cue.File;
        if (file is null)
        {
            return null;
        }

        lock (_lock)
        {
            var key = file + "@" + cue.Volume;
            if (_decoded.TryGetValue(key, out var done))
            {
                return done.Length == 0 ? null : done;
            }

            var uri = new Uri($"avares://Makhzan/Assets/Sounds/{file}.wav");
            float[] result = [];
            if (AssetLoader.Exists(uri))
            {
                using var stream = AssetLoader.Open(uri);
                using var ms = new MemoryStream();
                stream.CopyTo(ms);
                result = DecodeWav(ms.ToArray(), cue.Volume);
            }

            _decoded[key] = result;
            return result.Length == 0 ? null : result;
        }
    }

    internal static float[] DecodeWav(byte[] wav, float volume)
    {
        ArgumentNullException.ThrowIfNull(wav);
        int channels = 1, rate = MixRate;
        var pos = 12;
        while (pos + 8 <= wav.Length)
        {
            var size = BitConverter.ToInt32(wav, pos + 4);
            var id = System.Text.Encoding.ASCII.GetString(wav, pos, 4);
            if (id == "fmt ")
            {
                channels = BitConverter.ToInt16(wav, pos + 10);
                rate = BitConverter.ToInt32(wav, pos + 12);
            }
            else if (id == "data")
            {
                var frames = Math.Min(size, wav.Length - pos - 8) / (2 * channels);
                var outFrames = (int)((long)frames * MixRate / rate);
                var data = new float[outFrames * 2];
                for (var i = 0; i < outFrames; i++)
                {
                    var src = (double)i * rate / MixRate;
                    var i0 = (int)src;
                    var i1 = Math.Min(i0 + 1, frames - 1);
                    var frac = (float)(src - i0);
                    float At(int frame)
                    {
                        var sum = 0f;
                        for (var c = 0; c < channels; c++)
                        {
                            sum += BitConverter.ToInt16(wav, pos + 8 + (((frame * channels) + c) * 2)) / 32768f;
                        }

                        return sum / channels;
                    }

                    var v = ((At(i0) * (1 - frac)) + (At(i1) * frac)) * volume;
                    data[i * 2] = v;
                    data[(i * 2) + 1] = v;
                }

                return data;
            }

            pos += 8 + size + (size & 1);
        }

        return [];
    }

    /// <summary>تشغيل واحد لعيّنة مفكوكة داخل المازج.</summary>
    private sealed class Playing(float[] pcm) : ISampleProvider
    {
        private int _pos;

        public WaveFormat WaveFormat { get; } = WaveFormat.CreateIeeeFloatWaveFormat(MixRate, 2);

        public int Read(float[] buffer, int offset, int count)
        {
            var n = Math.Min(count, pcm.Length - _pos);
            Array.Copy(pcm, _pos, buffer, offset, n);
            _pos += n;
            return n;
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
