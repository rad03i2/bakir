using Makhzan.Presentation;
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

    public async Task<bool> CopyImageAsync(ReceiptCard card)
    {
        try
        {
            if (top()?.Clipboard is not { } clipboard)
            {
                return false;
            }

            using var bmp = ReceiptImageRenderer.Render(card);
            await clipboard.SetBitmapAsync(bmp).ConfigureAwait(true);
            return true;
        }
        catch (Exception ex) when (ex is InvalidOperationException or NotSupportedException or System.Runtime.InteropServices.ExternalException or IOException)
        {
            return false;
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
