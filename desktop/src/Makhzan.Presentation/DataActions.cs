using System.Text.Json;
using Makhzan.Core.Logic;
using Makhzan.Core.Storage;
using Makhzan.Presentation.Services;

namespace Makhzan.Presentation;

/// <summary>عمليات البيانات: تصدير، نسخة احتياطية، دمج نسخة من جهاز آخر، بيانات تجريبية، ومسح.</summary>
public sealed class DataActions(
    AppModel app,
    IDialogService dialogs,
    IFileService files,
    INotificationService notify,
    INavigator navigator)
{
    private string Today => app.Clock.Today.ToString("yyyy-MM-dd", System.Globalization.CultureInfo.InvariantCulture);

    public Task ExportInventoryAsync() => SaveAsync($"المخزن-{Today}.csv", CsvExporter.Inventory(app.Db), FileKind.Csv);

    public Task ExportTransactionsAsync() => SaveAsync($"الحركات-{Today}.csv", CsvExporter.Transactions(app.Db), FileKind.Csv);

    public Task BackupAsync() => SaveAsync($"makhzan-backup-{Today}.json", MakhzanJson.Serialize(app.Db), FileKind.Json);

    private async Task SaveAsync(string name, string content, FileKind kind)
    {
        try
        {
            if (await files.SaveTextAsync(name, content, kind).ConfigureAwait(true) is { } path)
            {
                notify.Show("تم الحفظ في: " + path);
            }
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
            notify.Show("تعذّر الحفظ: " + ex.Message, isError: true);
        }
    }

    /// <summary>يختار ملف نسخة احتياطية ويدمجه (الأحدث يفوز، ولا يضيع شيء).</summary>
    public async Task ImportMergeAsync()
    {
        string? text;
        try
        {
            text = await files.PickTextAsync().ConfigureAwait(true);
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
            notify.Show("تعذّر قراءة الملف: " + ex.Message, isError: true);
            return;
        }

        if (text is null)
        {
            return;
        }

        Core.Model.Database remote;
        try
        {
            using var doc = JsonDocument.Parse(text.TrimStart('﻿'));
            if (doc.RootElement.ValueKind != JsonValueKind.Object
                || !doc.RootElement.TryGetProperty("products", out var ps) || ps.ValueKind != JsonValueKind.Array
                || !doc.RootElement.TryGetProperty("transactions", out var ts) || ts.ValueKind != JsonValueKind.Array)
            {
                notify.Show("الملف ليس نسخة احتياطية من هذا البرنامج", isError: true);
                return;
            }

            remote = MakhzanJson.Deserialize(text.TrimStart('﻿'));
        }
        catch (JsonException)
        {
            notify.Show("الملف ليس نسخة احتياطية صالحة", isError: true);
            return;
        }

        var result = DatabaseMerger.Merge(app.Db, remote);
        if (!result.HasChanges)
        {
            notify.Show("لا جديد في هذه النسخة — بياناتك محدّثة");
            return;
        }

        var ok = await dialogs.ConfirmAsync(
            $"سيُضاف {result.Added} سجل جديد ويُحدَّث {result.Updated} سجل (الأحدث يفوز). متابعة؟", "دمج").ConfigureAwait(true);
        if (!ok)
        {
            return;
        }

        await app.ReplaceAsync(result.Database).ConfigureAwait(true);
        notify.Show($"تم الدمج: {result.Added} جديد، {result.Updated} محدّث");
    }

    public async Task LoadDemoAsync()
    {
        await app.CommitAsync(db => DemoData.AddTo(db, app.Now, app.Clock.Today)).ConfigureAwait(true);
        navigator.GoTo(PageId.Inventory);
        notify.Show("تم تحميل بيانات تجريبية من نموذج الإكسل");
    }

    public async Task ResetAsync()
    {
        var ok = await dialogs.ConfirmAsync(
            "سيتم مسح كل الأصناف والحركات من هذا الجهاز نهائياً. هل أنت متأكد؟ (يُنصح بأخذ نسخة احتياطية أولاً)",
            "مسح الكل", danger: true).ConfigureAwait(true);
        if (!ok)
        {
            return;
        }

        await app.ReplaceAsync(Core.Model.Database.Empty(app.Db.DeviceId)).ConfigureAwait(true);
        notify.Show("تم مسح البيانات");
    }
}
