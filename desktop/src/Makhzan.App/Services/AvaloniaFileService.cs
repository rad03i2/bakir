using System.Text;
using Avalonia.Controls;
using Avalonia.Platform.Storage;
using Makhzan.Presentation.Services;

namespace Makhzan.App.Services;

/// <summary>حفظ واختيار الملفات عبر نوافذ النظام القياسية (ويندوز: نوافذ ويندوز الأصلية).</summary>
public sealed class AvaloniaFileService(Func<TopLevel?> top, string defaultFolder) : IFileService
{
    public async Task<string?> SaveTextAsync(string suggestedName, string content, FileKind kind)
    {
        if (top() is not { } tl)
        {
            return null;
        }

        Directory.CreateDirectory(defaultFolder);
        var csv = kind == FileKind.Csv;
        var file = await tl.StorageProvider.SaveFilePickerAsync(new FilePickerSaveOptions
        {
            SuggestedFileName = suggestedName,
            DefaultExtension = csv ? "csv" : "json",
            SuggestedStartLocation = await tl.StorageProvider.TryGetFolderFromPathAsync(defaultFolder),
            FileTypeChoices = [new FilePickerFileType(csv ? "ملف Excel (CSV)" : "نسخة احتياطية (JSON)") { Patterns = [csv ? "*.csv" : "*.json"] }],
        });
        if (file is null)
        {
            return null;
        }

        // CSV بترميز UTF-8 مع BOM كي يعرض الإكسل العربية صحيحة؛ JSON بلا BOM.
        var enc = new UTF8Encoding(encoderShouldEmitUTF8Identifier: csv);
        await using var stream = await file.OpenWriteAsync();
        stream.SetLength(0);
        await stream.WriteAsync(enc.GetPreamble());
        await stream.WriteAsync(enc.GetBytes(content));
        return file.TryGetLocalPath() ?? file.Name;
    }

    public async Task<string?> PickTextAsync()
    {
        if (top() is not { } tl)
        {
            return null;
        }

        var files = await tl.StorageProvider.OpenFilePickerAsync(new FilePickerOpenOptions
        {
            AllowMultiple = false,
            SuggestedStartLocation = await tl.StorageProvider.TryGetFolderFromPathAsync(defaultFolder),
            FileTypeFilter = [new FilePickerFileType("نسخة احتياطية (JSON)") { Patterns = ["*.json"] }, FilePickerFileTypes.All],
        });
        if (files.Count == 0)
        {
            return null;
        }

        await using var stream = await files[0].OpenReadAsync();
        using var reader = new StreamReader(stream, Encoding.UTF8);
        return await reader.ReadToEndAsync();
    }
}
