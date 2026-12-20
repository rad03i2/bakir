namespace Makhzan.Core.Cloud;

/// <summary>مفاتيح الصلاحيات (مطابقة لـ supabase/README.md).</summary>
public static class Perm
{
    public const string ProductsView = "products.view";
    public const string ProductsCreate = "products.create";
    public const string ProductsEdit = "products.edit";
    public const string ProductsDelete = "products.delete";
    public const string SalesView = "sales.view";
    public const string SalesCreate = "sales.create";
    public const string SalesEdit = "sales.edit";
    public const string SalesDelete = "sales.delete";
    public const string PurchasesView = "purchases.view";
    public const string PurchasesCreate = "purchases.create";
    public const string PurchasesEdit = "purchases.edit";
    public const string PurchasesDelete = "purchases.delete";
    public const string TrucksView = "trucks.view";
    public const string TrucksCreate = "trucks.create";
    public const string TrucksEdit = "trucks.edit";
    public const string TrucksDelete = "trucks.delete";
    public const string CustomersView = "customers.view";
    public const string CustomersCreate = "customers.create";
    public const string CustomersEdit = "customers.edit";
    public const string CustomersDelete = "customers.delete";
    public const string PaymentsView = "payments.view";
    public const string PaymentsCreate = "payments.create";
    public const string PaymentsEdit = "payments.edit";
    public const string PaymentsDelete = "payments.delete";
    public const string RemindersSend = "reminders.send";
    public const string RemindersManage = "reminders.manage";
    public const string FinanceView = "finance.view";
    public const string ReportsView = "reports.view";
    public const string SettingsEdit = "settings.edit";
    public const string UsersManage = "users.manage";
}

/// <summary>أذونات المستخدم الحالي (من api_me). الواجهة تبني القوائم والأزرار عليها، والخادم يفرضها دائماً.</summary>
public sealed class Access(MeInfo? me)
{
    public static Access None { get; } = new(null);

    public MeInfo? Me { get; } = me;

    public bool IsManager => Me?.IsManager == true;

    public bool Can(string permission) => Me?.Can(permission) == true;

    public bool CanViewProducts => Can(Perm.ProductsView);
    public bool CanViewCustomers => Can(Perm.CustomersView);
    public bool CanViewTrucks => Can(Perm.TrucksView);
    public bool CanViewPayments => Can(Perm.PaymentsView);
    public bool CanSeeFinance => Can(Perm.FinanceView);
    public bool CanViewReports => Can(Perm.ReportsView);

    /// <summary>قائمة الحركات: من يرى مبيعاً أو شراءً أو تريلات.</summary>
    public bool CanViewTransactions => Can(Perm.SalesView) || Can(Perm.PurchasesView) || Can(Perm.TrucksView);

    public bool CanViewBookings => Can(Perm.SalesView) && CanViewCustomers && CanViewProducts;
    public bool CanCreateBookings => CanViewBookings && Can(Perm.SalesCreate);
    public bool CanEditBookings => CanViewBookings && Can(Perm.SalesEdit);
    public bool CanSell => Can(Perm.SalesCreate);
    public bool CanBuy => Can(Perm.PurchasesCreate);
    public bool CanFollowUp => CanViewCustomers && CanViewProducts && CanViewPayments;
    public bool CanSendReminders => Can(Perm.RemindersSend) || Can(Perm.RemindersManage);
    /// <summary>«المستخدمون والصلاحيات»: المالك وحده (خادم قديم بلا is_owner: كل مدير).</summary>
    public bool CanManageUsers => IsManager && (Me?.IsOwner ?? true);

    // أزرار الواجهة: الخادم يفرض الصلاحيات دائماً، وهذه لإخفاء ما لا يحق للمستخدم
    public bool CanCreateProducts => Can(Perm.ProductsCreate);
    public bool CanEditProducts => Can(Perm.ProductsEdit);
    public bool CanDeleteProducts => Can(Perm.ProductsDelete);
    public bool CanCreateCustomers => Can(Perm.CustomersCreate);
    public bool CanEditCustomers => Can(Perm.CustomersEdit);
    public bool CanDeleteCustomers => Can(Perm.CustomersDelete);
    public bool CanCreatePayments => Can(Perm.PaymentsCreate);
    public bool CanEditPayments => Can(Perm.PaymentsEdit);
    public bool CanDeletePayments => Can(Perm.PaymentsDelete);
    public bool CanCreateTrucks => Can(Perm.TrucksCreate);
    public bool CanEditTrucks => Can(Perm.TrucksEdit);
    public bool CanDeleteTrucks => Can(Perm.TrucksDelete);
    public bool CanEditSales => Can(Perm.SalesEdit);
    public bool CanDeleteSales => Can(Perm.SalesDelete);
    public bool CanManageReminders => Can(Perm.RemindersManage);

    /// <summary>الجداول المرئية (يعيد السحب صفوفاً لها فقط).</summary>
    public bool CanSee(string table) => table switch
    {
        Logic.Tables.Products or Logic.Tables.Transactions => CanViewProducts,
        Logic.Tables.Customers => CanViewCustomers,
        Logic.Tables.Payments => CanViewPayments,
        Logic.Tables.Trucks => CanViewTrucks,
        Logic.Tables.Messages => CanSendReminders,
        _ => false,
    };

    /// <summary>بصمة الصلاحيات الفعّالة لاكتشاف تغيّرها بين مزامنتين.</summary>
    public string Fingerprint => Me is null ? "" : string.Join(',', Me.EffectivePermissions.Order(StringComparer.Ordinal));
}
