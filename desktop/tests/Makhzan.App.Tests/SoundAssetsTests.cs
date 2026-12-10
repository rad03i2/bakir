using Avalonia.Headless.XUnit;
using Avalonia.Platform;
using Makhzan.App.Services;
using Makhzan.Presentation.Services;

namespace Makhzan.App.Tests;

/// <summary>الأصوات مضمَّنة في الملف التنفيذي كموارد، ومشغّل ويندوز يتصرف بأمان على غير ويندوز.</summary>
public class SoundAssetsTests
{
    [AvaloniaFact]
    public void Every_sample_is_embedded_as_a_resource()
    {
        foreach (var file in SoundCue.All.Select(c => c.File).Where(f => f is not null).Distinct())
        {
            using var stream = AssetLoader.Open(new Uri($"avares://Makhzan/Assets/Sounds/{file}.wav"));
            using var ms = new MemoryStream();
            stream.CopyTo(ms);
            var b = ms.ToArray();
            Assert.True(b.Length > 2_000, $"{file}.wav فارغ أو ناقص");
            Assert.Equal("RIFF", System.Text.Encoding.ASCII.GetString(b, 0, 4));
            Assert.Equal("WAVE", System.Text.Encoding.ASCII.GetString(b, 8, 4));
        }
    }

    [Fact]
    public void Volume_scaling_multiplies_pcm16_samples_and_leaves_full_volume_untouched()
    {
        static byte[] Wav(params short[] samples)
        {
            var data = samples.SelectMany(s => BitConverter.GetBytes(s)).ToArray();
            using var ms = new MemoryStream();
            using var w = new BinaryWriter(ms);
            w.Write("RIFF"u8.ToArray());
            w.Write(36 + data.Length);
            w.Write("WAVEfmt "u8.ToArray());
            w.Write(16);
            w.Write((short)1);
            w.Write((short)1);
            w.Write(48_000);
            w.Write(96_000);
            w.Write((short)2);
            w.Write((short)16);
            w.Write("data"u8.ToArray());
            w.Write(data.Length);
            w.Write(data);
            return ms.ToArray();
        }

        static short[] Samples(byte[] wav) => Enumerable.Range(0, (wav.Length - 44) / 2).Select(i => BitConverter.ToInt16(wav, 44 + (i * 2))).ToArray();

        var half = Wav(1000, -1000, 32767, -32768);
        WinSoundPlayer.ApplyVolume(half, 0.5f);
        Assert.Equal([500, -500, 16384, -16384], Samples(half));

        var full = Wav(1000, -1000);
        WinSoundPlayer.ApplyVolume(full, 1f);
        Assert.Equal([1000, -1000], Samples(full));
    }

    [Fact]
    public void The_player_is_silent_when_disabled_or_when_not_on_windows_and_remembers_its_setting()
    {
        var saved = new List<bool>();
        var player = new WinSoundPlayer(saved.Add);
        player.Play(SoundCue.Tap); // لا يرمي على لينكس ولا بلا واجهة
        player.Enabled = false;
        player.Enabled = false; // لا إشعار مكرر
        player.Enabled = true;
        Assert.Equal([false, true], saved);
        player.Play(SoundCue.Success);
    }

    [AvaloniaFact]
    public void Samples_decode_to_stereo_float_at_the_mixer_rate_with_volume()
    {
        using var stream = AssetLoader.Open(new Uri("avares://Makhzan/Assets/Sounds/touch.wav"));
        using var ms = new MemoryStream();
        stream.CopyTo(ms);
        var full = WinSoundPlayer.DecodeWav(ms.ToArray(), 1f);
        var half = WinSoundPlayer.DecodeWav(ms.ToArray(), 0.5f);
        Assert.True(full.Length > 1_000 && full.Length % 2 == 0);
        Assert.Equal(full.Length, half.Length);
        Assert.InRange(full.Max(Math.Abs), 0.5f, 1.0f);
        Assert.Equal(full.Max(Math.Abs) / 2, half.Max(Math.Abs), 0.01f);
    }
}
