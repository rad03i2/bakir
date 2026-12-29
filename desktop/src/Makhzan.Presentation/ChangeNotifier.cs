using Makhzan.Core.Logic;
using Makhzan.Core.Model;

namespace Makhzan.Presentation;

/// <summary>
/// وجهة النقر على إشعار: الصفحة التي يفتحها التطبيق. تُخزَّن نصاً (<see cref="Key"/>) لتمرّ كما هي بين الطبقات.
/// مطابق لـ NoticeTarget في Kotlin.
/// </summary>
public sealed record NoticeTarget(string Kind, string Id = "")
{
    public const string CustomerKind = "customer";
    public const string TruckKind = "truck";
    public const string TransactionsKind = "transactions";
    public const string InventoryKind = "inventory";
    public const string CustomersKind = "customers";
    public const string TrucksKind = "trucks";

    public string Key => Id.Length == 0 ? Kind : Kind + ":" + Id;

    public static NoticeTarget ForCustomer(string id) => new(CustomerKind, id);

    public static NoticeTarget ForTruck(string id) => new(TruckKind, id);

    /// <summary>يقرأ مفتاحاً نصياً؛ null إن كان فارغاً أو غير معروف.</summary>
    public static NoticeTarget? Parse(string? key)
    {
        if (string.IsNullOrWhiteSpace(key))
        {
            return null;
        }

        var i = key.IndexOf(':', StringComparison.Ordinal);
        var kind = i < 0 ? key : key[..i];
        var id = i < 0 ? "" : key[(i + 1)..];
        return kind switch
        {
            "chat" or "booking" or "product" => new NoticeTarget(kind, id),
            CustomerKind or TruckKind => id.Length == 0 ? null : new NoticeTarget(kind, id),
            TransactionsKind or InventoryKind or CustomersKind or TrucksKind => id.Length == 0 ? new NoticeTarget(kind) : null,
            _ => null,
        };
    }
}

/// <summary>إشعار جاهز للعرض: عنوان قصير ونص، و<see cref="Target"/> مفتاح الصفحة التي يفتحها النقر عليه (فارغ = الرئيسية).</summary>
public sealed record ChangeNotice(string Title, string Body, string Target = "")
{
    /// <summary>سطر واحد للإشعار المنبثق داخل التطبيق.</summary>
    public string OneLine => Body.Length == 0 ? Title : Title + ": " + Body;

    /// <summary>الوجهة بعد التحليل (null = الرئيسية).</summary>
    public NoticeTarget? Destination => NoticeTarget.Parse(Target);
}

/// <summary>
/// يحوّل ما وصل من الأجهزة الأخرى (سجلات جديدة/معدَّلة/محذوفة) إلى إشعارات مفهومة بالعربية، بحسب صلاحيات المستخدم الحالي
/// (لا يُذكر ما لا يراه). عند كثرة التغييرات يُجمَع في إشعار واحد. مطابق لـ ChangeNotifier في Kotlin.
/// </summary>
public static class ChangeNotifier
{
    public const int MaxIndividual = 3;

    public static IReadOnlyList<ChangeNotice> Describe(AppModel app, IReadOnlyList<RecordChange> changes, string? by)
    {
        var visible = changes.Where(c => app.Access.CanSee(c.Table)).ToList();
        if (visible.Count == 0)
        {
            return [];
        }

        var author = string.IsNullOrWhiteSpace(by) ? null : by.Trim();
        var notices = visible.Select(c => One(app, c)).Where(n => n is not null).Select(n => n!).ToList();
        if (notices.Count == 0)
        {
            return [];
        }

        if (notices.Count > MaxIndividual)
        {
            var title = $"{Display.Num(notices.Count)} تغييرات جديدة";
            return [new ChangeNotice(title, author is null ? "تحقق من الصفحات المتأثرة" : $"من {author}")];
        }

        return author is null ? notices : [.. notices.Select(n => n with { Title = $"{author}: {n.Title}" })];
    }

    private static ChangeNotice? One(AppModel app, RecordChange c)
    {
        switch (c.Table)
        {
            case Tables.Transactions:
            {
                var t = app.Db.Transactions.FirstOrDefault(x => x.Id == c.Id);
                if (t is null)
                {
                    return null;
                }

                var product = app.Db.Products.FirstOrDefault(p => p.Id == t.ProductId)?.Name ?? "منتج";
                var qty = Display.Num(t.Qty);
                var truck = t.TruckId is { } tid ? app.Db.Trucks.FirstOrDefault(x => x.Id == tid) : null;
                var kind = t.Type == TransactionType.Sell ? "بيع" : truck is not null ? "منتج تريلة" : "شراء";
                var what = $"{product} × {qty}";
                if (t.Type == TransactionType.Sell && t.CustomerId is { } cid && app.FindCustomer(cid) is { } cust)
                {
                    what += " — " + cust.Name;
                }

                if (truck is not null)
                {
                    what += " — " + TruckName(truck);
                }

                var target = truck is not null
                    ? NoticeTarget.ForTruck(truck.Id)
                    : t.Type == TransactionType.Sell && t.CustomerId is { } sold && app.FindCustomer(sold) is not null
                        ? NoticeTarget.ForCustomer(sold)
                        : new NoticeTarget(NoticeTarget.TransactionsKind);
                if (c.Deleted)
                {
                    return new ChangeNotice($"حذف {kind}", what, target.Key);
                }

                return new ChangeNotice(c.IsNew ? $"{kind} جديد" : $"تعديل {kind}", what, target.Key);
            }

            case Tables.Payments:
            {
                var p = app.Db.Payments.FirstOrDefault(x => x.Id == c.Id);
                if (p is null)
                {
                    return null;
                }

                var who = app.Db.Customers.FirstOrDefault(x => x.Id == p.CustomerId)?.Name ?? "زبون";
                var kind = p.Kind switch { PaymentKind.Discount => "خصم", PaymentKind.Charge => "زيادة على الدين", _ => "تسديد" };
                var body = $"{who}: {Display.Money(p.Amount)}";
                var target = (app.FindCustomer(p.CustomerId) is not null ? NoticeTarget.ForCustomer(p.CustomerId) : new NoticeTarget(NoticeTarget.CustomersKind)).Key;
                return c.Deleted ? new ChangeNotice($"حذف {kind}", body, target) : new ChangeNotice(c.IsNew ? $"{kind} جديد" : $"تعديل {kind}", body, target);
            }

            case Tables.Customers:
            {
                var x = app.Db.Customers.FirstOrDefault(y => y.Id == c.Id);
                return x is null ? null : new ChangeNotice(c.Deleted ? "حذف زبون" : c.IsNew ? "زبون جديد" : "تعديل زبون", x.Name, (c.Deleted ? new NoticeTarget(NoticeTarget.CustomersKind) : NoticeTarget.ForCustomer(x.Id)).Key);
            }

            case Tables.Trucks:
            {
                var x = app.Db.Trucks.FirstOrDefault(y => y.Id == c.Id);
                return x is null ? null : new ChangeNotice(c.Deleted ? "حذف تريلة" : c.IsNew ? "تريلة جديدة" : "تعديل تريلة", TruckName(x) + (x.Supplier.Length > 0 ? " · " + x.Supplier : ""), (c.Deleted ? new NoticeTarget(NoticeTarget.TrucksKind) : NoticeTarget.ForTruck(x.Id)).Key);
            }

            case Tables.Products:
            {
                var x = app.Db.Products.FirstOrDefault(y => y.Id == c.Id);
                return x is null ? null : new ChangeNotice(c.Deleted ? "حذف منتج" : c.IsNew ? "منتج جديد" : "تعديل منتج", x.Name, NoticeTarget.InventoryKind);
            }

            case Tables.Messages:
            {
                var m = app.Db.Messages.FirstOrDefault(x => x.Id == c.Id);
                if (m is null || m.Status != "sent") return null;
                var name = m.CustomerId is { } cid ? app.FindCustomer(cid)?.Name ?? "زبون" : "زبون";
                return new ChangeNotice(m.Channel == "sms" ? "رسالة SMS مرسلة" : "رسالة مرسلة", name,
                    m.CustomerId is { } customerId ? NoticeTarget.ForCustomer(customerId).Key : NoticeTarget.CustomersKind);
            }

            default:
                return null;
        }
    }

    private static string TruckName(Truck t) => t.TruckNo.Length > 0 ? $"تريلة {t.TruckNo}" : $"تريلة {Display.Date(t.ArrivedOn)}";
}
