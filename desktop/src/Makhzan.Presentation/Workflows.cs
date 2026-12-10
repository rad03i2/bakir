using Makhzan.Core.Cloud;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;
using Makhzan.Presentation.Editors;
using Makhzan.Presentation.Services;

namespace Makhzan.Presentation;

/// <summary>
/// العمليات المشتركة (إضافة/تعديل/حذف) بقواعدها: تستعملها كل الصفحات فتتصرف جميعها بنفس الطريقة
/// (منع الكمية السالبة، ومنع حذف ما عليه حركات). الخادم يفرض الصلاحيات دائماً؛ هنا رسائل مبكرة فقط.
/// </summary>
public sealed class Workflows(AppModel app, IDialogService dialogs, INotificationService notify, Messaging messaging, ILauncher launcher, INavigator navigator)
{
    public Messaging Messaging { get; } = messaging;

    private bool Allow(string permission, string what)
    {
        if (app.Access.Can(permission))
        {
            return true;
        }

        notify.Show($"ليست لديك صلاحية {what}", isError: true);
        return false;
    }

    // ------------------------------------------------------------------------------------------ الحركات
    public async Task NewTransactionAsync(TransactionType type, string? productId = null, string? customerId = null)
    {
        if (!Allow(type == TransactionType.Buy ? Perm.PurchasesCreate : Perm.SalesCreate, type == TransactionType.Buy ? "تسجيل الشراء" : "تسجيل البيع"))
        {
            return;
        }

        if (app.ActiveProducts.Count == 0)
        {
            notify.Show("أضف منتجاً أولاً", isError: true);
            await NewProductAsync().ConfigureAwait(true);
            return;
        }

        var editor = new TransactionEditorViewModel(app, type, productId, editing: null, customerId);
        if (await dialogs.ShowEditorAsync(editor).ConfigureAwait(true))
        {
            notify.Show(type == TransactionType.Buy ? "تم تسجيل الشراء" : "تم تسجيل البيع", cue: SoundCue.Add);
            if (editor.OpenReceiptAfterSave && editor.Saved is { } tx)
            {
                await ShowSaleReceiptAsync(tx).ConfigureAwait(true);
            }
        }
    }

    public async Task EditTransactionAsync(Transaction tx)
    {
        var perm = tx.Type == TransactionType.Sell ? Perm.SalesEdit : tx.TruckId is not null ? Perm.TrucksEdit : Perm.PurchasesEdit;
        if (!Allow(perm, "تعديل هذه الحركة"))
        {
            return;
        }

        var truck = tx.TruckId is { } tid ? app.FindTruck(tid) : null;
        var editor = new TransactionEditorViewModel(app, tx.Type, tx.ProductId, tx, truck: truck);
        if (await dialogs.ShowEditorAsync(editor).ConfigureAwait(true))
        {
            notify.Show("تم تحديث الحركة");
            if (editor.OpenReceiptAfterSave && editor.Saved is { } saved)
            {
                await ShowSaleReceiptAsync(saved).ConfigureAwait(true);
            }
        }
    }

    public async Task DeleteTransactionAsync(Transaction tx)
    {
        var perm = tx.Type == TransactionType.Sell ? Perm.SalesDelete : tx.TruckId is not null ? Perm.TrucksDelete : Perm.PurchasesDelete;
        if (!Allow(perm, "حذف هذه الحركة"))
        {
            return;
        }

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
        notify.Show("تم حذف الحركة", cue: SoundCue.Delete);
    }

    // ------------------------------------------------------------------------------------------ المنتجات
    public async Task NewProductAsync()
    {
        if (!Allow(Perm.ProductsCreate, "إضافة المنتجات"))
        {
            return;
        }

        if (await dialogs.ShowEditorAsync(new ProductEditorViewModel(app, editing: null)).ConfigureAwait(true))
        {
            notify.Show("تمت إضافة المنتج", cue: SoundCue.Add);
        }
    }

    public async Task EditProductAsync(Product p)
    {
        if (!Allow(Perm.ProductsEdit, "تعديل المنتجات"))
        {
            return;
        }

        if (await dialogs.ShowEditorAsync(new ProductEditorViewModel(app, p)).ConfigureAwait(true))
        {
            notify.Show("تم تحديث المنتج");
        }
    }

    public async Task DeleteProductAsync(Product p)
    {
        if (!Allow(Perm.ProductsDelete, "حذف المنتجات"))
        {
            return;
        }

        if (app.Db.Transactions.Any(t => !t.Deleted && t.ProductId == p.Id))
        {
            notify.Show("لا يمكن حذف منتج عليه حركات. احذف حركاته أولاً.", isError: true);
            return;
        }

        if (!await dialogs.ConfirmAsync($"حذف المنتج «{p.Name}»؟", "حذف", danger: true).ConfigureAwait(true))
        {
            return;
        }

        await app.CommitAsync(db => db with
        {
            Products = [.. db.Products.Select(x => x.Id == p.Id ? x with { Deleted = true, UpdatedAt = app.Now } : x)],
        }).ConfigureAwait(true);
        notify.Show("تم حذف المنتج", cue: SoundCue.Delete);
    }

    // ------------------------------------------------------------------------------------------ الزبائن
    public async Task NewCustomerAsync(bool openAfter = false)
    {
        if (!Allow(Perm.CustomersCreate, "إضافة الزبائن"))
        {
            return;
        }

        var editor = new CustomerEditorViewModel(app, editing: null);
        if (await dialogs.ShowEditorAsync(editor).ConfigureAwait(true))
        {
            notify.Show("تمت إضافة الزبون", cue: SoundCue.Add);
            if (openAfter && editor.Saved is { } c)
            {
                navigator.OpenCustomer(c.Id);
            }
        }
    }

    public async Task EditCustomerAsync(Customer c)
    {
        if (!Allow(Perm.CustomersEdit, "تعديل الزبائن"))
        {
            return;
        }

        if (await dialogs.ShowEditorAsync(new CustomerEditorViewModel(app, c)).ConfigureAwait(true))
        {
            notify.Show("تم تحديث الزبون");
        }
    }

    /// <summary>يُحذف الزبون الذي لا حركات ولا دين سابق عليه فقط (وإلا يضيع كشف حسابه).</summary>
    public async Task<bool> DeleteCustomerAsync(Customer c)
    {
        if (!Allow(Perm.CustomersDelete, "حذف الزبائن"))
        {
            return false;
        }

        if (c.OpeningBalance > 0 || app.Db.Transactions.Any(t => !t.Deleted && t.CustomerId == c.Id) || app.Db.Payments.Any(p => !p.Deleted && p.CustomerId == c.Id))
        {
            notify.Show("لا يمكن حذف زبون له دين سابق أو حركات. احذف حركاته أولاً أو اتركه.", isError: true);
            return false;
        }

        if (!await dialogs.ConfirmAsync($"حذف الزبون «{c.Name}»؟", "حذف", danger: true).ConfigureAwait(true))
        {
            return false;
        }

        await app.CommitAsync(db => db with
        {
            Customers = [.. db.Customers.Select(x => x.Id == c.Id ? x with { Deleted = true, UpdatedAt = app.Now } : x)],
        }).ConfigureAwait(true);
        notify.Show("تم حذف الزبون", cue: SoundCue.Delete);
        return true;
    }

    // ------------------------------------------------------------------------------------------ الدفعات
    public async Task NewPaymentAsync(Customer c, PaymentKind kind = PaymentKind.Payment)
    {
        if (!Allow(Perm.PaymentsCreate, "تسجيل التسديدات"))
        {
            return;
        }

        var editor = new PaymentEditorViewModel(app, c, kind, editing: null);
        if (await dialogs.ShowEditorAsync(editor).ConfigureAwait(true))
        {
            notify.Show(editor.Saved?.Kind switch { PaymentKind.Discount => "تم تسجيل الخصم", PaymentKind.Charge => "تم تسجيل الزيادة", _ => "تم تسجيل التسديد" }, cue: editor.Saved?.Kind is null or PaymentKind.Payment ? SoundCue.Payment : null);
            if (editor.Saved is { } p && p.Kind == PaymentKind.Payment && Core.Logic.Phone.Normalize(c.Phone).Length > 0 && app.Access.CanSendReminders)
            {
                await ShowPaymentReceiptAsync(p).ConfigureAwait(true);
            }
        }
    }

    public async Task EditPaymentAsync(Payment p)
    {
        if (!Allow(Perm.PaymentsEdit, "تعديل التسديدات") || app.FindCustomer(p.CustomerId) is not { } c)
        {
            return;
        }

        if (await dialogs.ShowEditorAsync(new PaymentEditorViewModel(app, c, p.Kind, p)).ConfigureAwait(true))
        {
            notify.Show("تم تحديث القيد");
        }
    }

    public async Task DeletePaymentAsync(Payment p)
    {
        if (!Allow(Perm.PaymentsDelete, "حذف التسديدات"))
        {
            return;
        }

        if (!await dialogs.ConfirmAsync("حذف هذا القيد من حساب الزبون؟", "حذف", danger: true).ConfigureAwait(true))
        {
            return;
        }

        await app.CommitAsync(db => db with
        {
            Payments = [.. db.Payments.Select(x => x.Id == p.Id ? x with { Deleted = true, UpdatedAt = app.Now } : x)],
        }).ConfigureAwait(true);
        notify.Show("تم حذف القيد", cue: SoundCue.Delete);
    }

    // ------------------------------------------------------------------------------------------ التريلات
    public async Task NewTruckAsync()
    {
        if (!Allow(Perm.TrucksCreate, "إضافة التريلات"))
        {
            return;
        }

        var editor = new TruckEditorViewModel(app, editing: null);
        if (await dialogs.ShowEditorAsync(editor).ConfigureAwait(true) && editor.Saved is { } t)
        {
            notify.Show("تمت إضافة التريلة — أضف منتجاتها الآن", cue: SoundCue.Add);
            navigator.OpenTruck(t.Id); // تفتح تفاصيلها لإضافة المنتجات فوراً
        }
    }

    public async Task EditTruckAsync(Truck t)
    {
        if (!Allow(Perm.TrucksEdit, "تعديل التريلات"))
        {
            return;
        }

        if (await dialogs.ShowEditorAsync(new TruckEditorViewModel(app, t)).ConfigureAwait(true))
        {
            notify.Show("تم تحديث التريلة");
        }
    }

    /// <summary>إنهاء التريلة يدوياً (تاريخ انتهاء = اليوم أو يوم دخولها إن كان لاحقاً) أو إعادة فتحها.</summary>
    public async Task SetTruckClosedAsync(Truck t, bool close)
    {
        if (!Allow(Perm.TrucksEdit, "تعديل التريلات"))
        {
            return;
        }

        var closedOn = close ? (app.Clock.Today < t.ArrivedOn ? t.ArrivedOn : app.Clock.Today) : (DateOnly?)null;
        var updated = t with { Extra = t.Extra with { ClosedOn = closedOn }, UpdatedAt = app.Now };
        await app.CommitAsync(db => db with
        {
            Trucks = [.. db.Trucks.Select(x => x.Id == t.Id ? updated : x)],
        }).ConfigureAwait(true);
        notify.Show(close ? "أُنهيت التريلة" : "أُعيد فتح التريلة");
    }

    /// <summary>تُحذف التريلة بعد حذف منتجاتها (حتى لا تتأثر كميات المخزون بلا قصد).</summary>
    public async Task<bool> DeleteTruckAsync(Truck t)
    {
        if (!Allow(Perm.TrucksDelete, "حذف التريلات"))
        {
            return false;
        }

        if (TruckTotals.Items(app.Db, t.Id).Any())
        {
            notify.Show("لا يمكن حذف تريلة لها منتجات. احذف منتجاتها أولاً.", isError: true);
            return false;
        }

        if (!await dialogs.ConfirmAsync("حذف هذه التريلة؟", "حذف", danger: true).ConfigureAwait(true))
        {
            return false;
        }

        await app.CommitAsync(db => db with
        {
            Trucks = [.. db.Trucks.Select(x => x.Id == t.Id ? x with { Deleted = true, UpdatedAt = app.Now } : x)],
        }).ConfigureAwait(true);
        notify.Show("تم حذف التريلة", cue: SoundCue.Delete);
        return true;
    }

    public async Task AddTruckItemAsync(Truck t)
    {
        if (!Allow(Perm.TrucksCreate, "إضافة منتجات للتريلة"))
        {
            return;
        }

        if (app.ActiveProducts.Count == 0)
        {
            notify.Show("أضف منتجاً أولاً", isError: true);
            await NewProductAsync().ConfigureAwait(true);
            return;
        }

        if (await dialogs.ShowEditorAsync(new TransactionEditorViewModel(app, TransactionType.Buy, null, editing: null, truck: t)).ConfigureAwait(true))
        {
            notify.Show("أُضيف المنتج وزاد المخزون", cue: SoundCue.Add);
        }
    }

    // ------------------------------------------------------------------------------------------ الرسائل
    public Task ShowSaleReceiptAsync(Transaction tx) =>
        Messaging.SaleReceipt(tx) is { } m ? ShowMessageAsync(m) : Task.CompletedTask;

    public Task ShowPaymentReceiptAsync(Payment p) =>
        Messaging.PaymentReceipt(p) is { } m ? ShowMessageAsync(m) : Task.CompletedTask;

    public Task ShowReminderAsync(Customer c) => ShowMessageAsync(Messaging.ReminderFor(c));

    public Task ShowStatementAsync(Customer c) => ShowMessageAsync(Messaging.Statement(c));

    public async Task ShowMessageAsync(ComposedMessage m, OutboundMessage? existing = null)
    {
        if (await dialogs.ShowEditorAsync(new ReceiptViewModel(Messaging, m, launcher, notify, existing)).ConfigureAwait(true))
        {
            notify.Show("فُتحت المحادثة في واتساب");
        }
    }
}
