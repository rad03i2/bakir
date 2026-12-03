using System.Diagnostics;
using Avalonia.Controls;
using Avalonia.Input.Platform;
using Makhzan.Presentation.Services;

namespace Makhzan.App.Services;

/// <summary>فتح الروابط (واتساب والمتصفح) ونسخ النص إلى الحافظة.</summary>
public sealed class AvaloniaLauncher(Func<TopLevel?> top) : ILauncher
{
    public Task<bool> OpenUrlAsync(string url)
    {
        if (!Uri.TryCreate(url, UriKind.Absolute, out var uri) || uri.Scheme is not ("https" or "http" or "whatsapp"))
        {
            return Task.FromResult(false);
        }

        try
        {
            using var p = Process.Start(new ProcessStartInfo(uri.AbsoluteUri) { UseShellExecute = true });
            return Task.FromResult(true);
        }
        catch (Exception ex) when (ex is System.ComponentModel.Win32Exception or InvalidOperationException or PlatformNotSupportedException)
        {
            return Task.FromResult(false);
        }
    }

    public async Task CopyTextAsync(string text)
    {
        if (top()?.Clipboard is { } clipboard)
        {
            await clipboard.SetTextAsync(text).ConfigureAwait(true);
        }
    }
}
