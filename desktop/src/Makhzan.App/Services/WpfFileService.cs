using System.IO;
using System.Text;
using Makhzan.Presentation.Services;
using Microsoft.Win32;

namespace Makhzan.App.Services;

/// <summary>حفظ واختيار الملفات عبر نوافذ ويندوز القياسية.</summary>
public sealed class WpfFileService(string defaultFolder) : IFileService
{
    public Task<string?> SaveTextAsync(string suggestedName, string content, FileKind kind)
    {
        Directory.CreateDirectory(defaultFolder);
        var dlg = new SaveFileDialog
        {
            FileName = suggestedName,
            InitialDirectory = defaultFolder,
            AddExtension = true,
            Filter = kind == FileKind.Csv ? "ملف Excel (*.csv)|*.csv" : "نسخة احتياطية (*.json)|*.json",
            OverwritePrompt = true,
        };
        if (dlg.ShowDialog() != true)
        {
            return Task.FromResult<string?>(null);
        }

        // CSV بترميز UTF-8 مع BOM كي يعرض الإكسل العربية صحيحة؛ JSON بلا BOM.
        File.WriteAllText(dlg.FileName, content, new UTF8Encoding(encoderShouldEmitUTF8Identifier: kind == FileKind.Csv));
        return Task.FromResult<string?>(dlg.FileName);
    }

    public Task<string?> PickTextAsync()
    {
        var dlg = new OpenFileDialog
        {
            Filter = "نسخة احتياطية (*.json)|*.json|كل الملفات (*.*)|*.*",
            InitialDirectory = Directory.Exists(defaultFolder) ? defaultFolder : "",
        };
        return Task.FromResult(dlg.ShowDialog() == true ? File.ReadAllText(dlg.FileName, Encoding.UTF8) : null);
    }
}
