using Makhzan.Core.Logic;
using Makhzan.Core.Model;
using Makhzan.Presentation.Editors;
using Makhzan.Presentation.Services;

namespace Makhzan.Presentation;

/// <summary>
/// العمليات المشتركة (إضافة/تعديل/حذف حركة أو صنف) بقواعدها: تستعملها كل الصفحات
/// فتتصرف جميعها بنفس الطريقة (منع الكمية السالبة، ومنع حذف صنف عليه حركات).
/// </summary>
public sealed class Workflows(AppModel app, IDialogService dialogs, INotificationService notify)
{
    public async Task NewTransactionAsync(TransactionType type, string? productId = null)
    {
        if (app.ActiveProducts.Count == 0)
        {
            notify.Show("أضف صنفاً أولاً", isError: true);
            await NewProductAsync().ConfigureAwait(true);
            return;
        }

        if (await dialogs.ShowEditorAsync(new TransactionEditorViewModel(app, type, productId, editing: null)).ConfigureAwait(true))
        {
            notify.Show(type == TransactionType.Buy ? "تم تسجيل الشراء" : "تم تسجيل البيع");
        }
    }

    public async Task EditTransactionAsync(Transaction tx)
    {
        if (await dialogs.ShowEditorAsync(new TransactionEditorViewModel(app, tx.Type, tx.ProductId, tx)).ConfigureAwait(true))
        {
            notify.Show("تم تحديث الحركة");
        }
    }

    public async Task DeleteTransactionAsync(Transaction tx)
    {
        var gone = tx with { Deleted = true };
        if (Ledger.ProductGoingNegative(app.Db, gone) is { } pid)
        {
            var name = app.FindProduct(pid)?.Name ?? "؟";
            notify.Show($"لا يمكن حذف هذه الحركة: سيصبح متوفر «{name}» سالباً. احذف حركات البيع أولاً.", isError: true);
            return;
        }

        if (!await dialogs.ConfirmAsync("حذف هذه الحركة؟", "حذف", danger: true).ConfigureAwait(true))
        {
            return;
        }

        await app.CommitAsync(db => db with
        {
            Transactions = [.. db.Transactions.Select(t => t.Id == tx.Id ? gone with { UpdatedAt = app.Now } : t)],
        }).ConfigureAwait(true);
        notify.Show("تم حذف الحركة");
    }

    public async Task NewProductAsync()
    {
        if (await dialogs.ShowEditorAsync(new ProductEditorViewModel(app, editing: null)).ConfigureAwait(true))
        {
            notify.Show("تمت إضافة الصنف");
        }
    }

    public async Task EditProductAsync(Product p)
    {
        if (await dialogs.ShowEditorAsync(new ProductEditorViewModel(app, p)).ConfigureAwait(true))
        {
            notify.Show("تم تحديث الصنف");
        }
    }

    public async Task DeleteProductAsync(Product p)
    {
        if (app.Db.Transactions.Any(t => !t.Deleted && t.ProductId == p.Id))
        {
            notify.Show("لا يمكن حذف صنف عليه حركات. احذف حركاته أولاً.", isError: true);
            return;
        }

        if (!await dialogs.ConfirmAsync($"حذف الصنف «{p.Name}»؟", "حذف", danger: true).ConfigureAwait(true))
        {
            return;
        }

        await app.CommitAsync(db => db with
        {
            Products = [.. db.Products.Select(x => x.Id == p.Id ? x with { Deleted = true, UpdatedAt = app.Now } : x)],
        }).ConfigureAwait(true);
        notify.Show("تم حذف الصنف");
    }
}
