using Makhzan.Core.Logic;
using Makhzan.Core.Model;

namespace Makhzan.Presentation;

/// <summary>إشعار جاهز للعرض: عنوان قصير ونص.</summary>
public sealed record ChangeNotice(string Title, string Body)
{
    /// <summary>سطر واحد للإشعار المنبثق داخل التطبيق.</summary>
    public string OneLine => Body.Length == 0 ? Title : Title + ": " + Body;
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

        return author is null ? notices : [.. notices.Select(n => n with { Body = n.Body.Length == 0 ? $"من {author}" : $"{n.Body} — {author}" })];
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

                var product = app.Db.Products.FirstOrDefault(p => p.Id == t.ProductId)?.Name ?? "صنف";
                var qty = Display.Num(t.Qty);
                var truck = t.TruckId is { } tid ? app.Db.Trucks.FirstOrDefault(x => x.Id == tid) : null;
                var kind = t.Type == TransactionType.Sell ? "بيع" : truck is not null ? "بند تريلة" : "شراء";
                var what = $"{product} × {qty}";
                if (t.Type == TransactionType.Sell && t.CustomerId is { } cid && app.FindCustomer(cid) is { } cust)
                {
                    what += " — " + cust.Name;
                }

                if (truck is not null)
                {
                    what += " — " + TruckName(truck);
                }

                if (c.Deleted)
                {
                    return new ChangeNotice($"حذف {kind}", what);
                }

                return new ChangeNotice(c.IsNew ? $"{kind} جديد" : $"تعديل {kind}", what);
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
                return c.Deleted ? new ChangeNotice($"حذف {kind}", body) : new ChangeNotice(c.IsNew ? $"{kind} جديد" : $"تعديل {kind}", body);
            }

            case Tables.Customers:
            {
                var x = app.Db.Customers.FirstOrDefault(y => y.Id == c.Id);
                return x is null ? null : new ChangeNotice(c.Deleted ? "حذف زبون" : c.IsNew ? "زبون جديد" : "تعديل زبون", x.Name);
            }

            case Tables.Trucks:
            {
                var x = app.Db.Trucks.FirstOrDefault(y => y.Id == c.Id);
                return x is null ? null : new ChangeNotice(c.Deleted ? "حذف تريلة" : c.IsNew ? "تريلة جديدة" : "تعديل تريلة", TruckName(x) + (x.Supplier.Length > 0 ? " · " + x.Supplier : ""));
            }

            case Tables.Products:
            {
                var x = app.Db.Products.FirstOrDefault(y => y.Id == c.Id);
                return x is null ? null : new ChangeNotice(c.Deleted ? "حذف صنف" : c.IsNew ? "صنف جديد" : "تعديل صنف", x.Name);
            }

            default:
                return null;
        }
    }

    private static string TruckName(Truck t) => t.TruckNo.Length > 0 ? $"تريلة {t.TruckNo}" : $"تريلة {Display.Date(t.ArrivedOn)}";
}
