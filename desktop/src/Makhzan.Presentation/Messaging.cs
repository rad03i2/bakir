using System.Globalization;
using Makhzan.Core.Cloud;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;
using Makhzan.Presentation.Services;

namespace Makhzan.Presentation;

/// <summary>نص جاهز للإرسال مع رقم الزبون ومرجعه (لتسجيل الرسالة بعد الإرسال).</summary>
public sealed record ComposedMessage(string Kind, string Title, string Text, string Phone, string? CustomerId, string? RefType, string? RefId, decimal? Balance);

/// <summary>يبني نصوص الوصولات والتذكيرات من البيانات وإعدادات المحل، ويسجّل الرسائل المرسلة في الطابور (لتزامن بين الأجهزة).</summary>
public sealed class Messaging(AppModel app, ILauncher launcher)
{
    public const string DefaultTemplate = "السلام عليكم {name}،\nنذكّركم بأن رصيدكم المستحق لدى {shop} هو {amount} {currency}.\nنرجو التفضل بالتسديد. شكراً لتعاملكم.";

    private ReceiptSettings ReceiptCfg => app.Me?.Receipt ?? new ReceiptSettings();

    private static string BestPhone(Customer? c) =>
        c is null ? "" : Phone.Normalize(c.Phone).Length > 0 ? c.Phone : c.Phone2;

    public ComposedMessage? SaleReceipt(Transaction tx)
    {
        var c = tx.CustomerId is { } id ? app.FindCustomer(id) : null;
        var product = app.FindProduct(tx.ProductId);
        decimal? balance = c is not null && ReceiptCfg.ShowBalance ? app.AccountOf(c.Id).Balance : null;
        var r = new SaleReceipt(app.ShopName, tx.ReceiptNo, Display.Date(tx.Date), c?.Name ?? tx.Party, product?.Name ?? "؟", product?.Unit ?? "",
            tx.Qty, tx.Price, tx.RoundedTotal, tx.Paid, balance, ReceiptCfg.Footer, Money.Symbol);
        return new ComposedMessage(OutboundMessage.Receipt, "وصل بيع", Receipts.SaleText(r), BestPhone(c), c?.Id, "transaction", tx.Id, balance);
    }

    public ComposedMessage? PaymentReceipt(Payment p)
    {
        var c = app.FindCustomer(p.CustomerId);
        if (c is null)
        {
            return null;
        }

        decimal? balance = ReceiptCfg.ShowBalance ? app.AccountOf(c.Id).Balance : null;
        var r = new PaymentReceipt(app.ShopName, p.ReceiptNo, Display.Date(p.Date), c.Name, p.Kind, p.Method, p.Amount, p.Note, balance, ReceiptCfg.Footer, Money.Symbol);
        var title = p.Kind switch { PaymentKind.Discount => "وصل خصم", PaymentKind.Charge => "إشعار زيادة", _ => "وصل قبض" };
        return new ComposedMessage(OutboundMessage.Receipt, title, Receipts.PaymentText(r), BestPhone(c), c.Id, "payment", p.Id, balance);
    }

    /// <summary>تذكير بالدين الحالي بقالب المحل.</summary>
    public ComposedMessage ReminderFor(Customer c)
    {
        var a = app.AccountOf(c.Id);
        var tpl = app.Me?.Reminders.Template is { Length: > 0 } t ? t : DefaultTemplate;
        var text = Receipts.RenderTemplate(tpl, c.Name, Receipts.Money(a.Balance), Money.Symbol, app.ShopName, a.OverdueDays);
        return new ComposedMessage(OutboundMessage.Reminder, "تذكير بالدين", text, BestPhone(c), c.Id, null, null, a.Balance);
    }

    /// <summary>كشف حساب نصي مختصر (آخر 15 حركة).</summary>
    public ComposedMessage Statement(Customer c)
    {
        var rows = CustomerAccounts.Statement(app.Db, c);
        var a = app.AccountOf(c.Id);
        var lines = new List<string> { $"*{app.ShopName}*", "كشف حساب: " + c.Name, "التاريخ: " + Display.Date(app.Clock.Today), "━━━━━━━━━━" };
        foreach (var r in rows.TakeLast(15))
        {
            var title = r.Kind switch { "opening" => "دين سابق", "sale" => "بيع", "payment" => "تسديد", "discount" => "خصم", _ => "زيادة" };
            var amount = r.Debit > 0 ? "+" + Receipts.Money(r.Debit) : "−" + Receipts.Money(r.Credit);
            lines.Add($"{Display.Date(r.Date)}  {title}  {amount}");
        }

        lines.Add("━━━━━━━━━━");
        lines.Add($"الرصيد الحالي: {Receipts.Money(a.Balance)} {Money.Symbol}");
        return new ComposedMessage(OutboundMessage.Statement, "كشف حساب", string.Join('\n', lines), BestPhone(c), c.Id, null, null, a.Balance);
    }

    public bool CanRecord(string kind) =>
        app.Access.CanSendReminders || (kind != OutboundMessage.Reminder && (app.Access.Can(Perm.SalesCreate) || app.Access.Can(Perm.PaymentsCreate)));

    /// <summary>يفتح واتساب بالنص ثم يسجّل الرسالة «مُرسلة» في الطابور. يُرجع false إن تعذّر فتح الرابط.</summary>
    public async Task<bool> SendWhatsAppAsync(ComposedMessage m, string text, OutboundMessage? existing = null)
    {
        var link = Phone.WaLink(m.Phone, text);
        if (link.Length == 0 || !await launcher.OpenUrlAsync(link).ConfigureAwait(true))
        {
            return false;
        }

        if (!CanRecord(m.Kind))
        {
            return true;
        }

        var sentAt = DateTimeOffset.UtcNow.ToString("o", CultureInfo.InvariantCulture);
        await app.CommitAsync(db => existing is null
            ? db with
            {
                Messages =
                [
                    .. db.Messages,
                    new OutboundMessage
                    {
                        Id = Guid.NewGuid().ToString(), Kind = m.Kind, Mode = "manual", Status = "sent", CustomerId = m.CustomerId,
                        PhoneWa = Phone.Normalize(m.Phone), Body = text, RefType = m.RefType, RefId = m.RefId, SentAt = sentAt, Attempts = 1,
                        BalanceSnapshot = m.Balance, UpdatedAt = app.Now,
                    },
                ],
            }
            : db with
            {
                Messages = [.. db.Messages.Select(x => x.Id == existing.Id
                    ? x with { Status = "sent", SentAt = sentAt, Attempts = x.Attempts + 1, Body = text, UpdatedAt = app.Now }
                    : x)],
            }).ConfigureAwait(true);
        return true;
    }
}
