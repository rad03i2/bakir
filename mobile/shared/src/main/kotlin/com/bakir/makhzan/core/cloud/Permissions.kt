package com.bakir.makhzan.core.cloud

import com.bakir.makhzan.core.logic.Tables

/** مفاتيح الصلاحيات (مطابقة لـ supabase/README.md). */
object Perm {
    const val PRODUCTS_VIEW = "products.view"
    const val PRODUCTS_CREATE = "products.create"
    const val PRODUCTS_EDIT = "products.edit"
    const val PRODUCTS_DELETE = "products.delete"
    const val SALES_VIEW = "sales.view"
    const val SALES_CREATE = "sales.create"
    const val SALES_EDIT = "sales.edit"
    const val SALES_DELETE = "sales.delete"
    const val PURCHASES_VIEW = "purchases.view"
    const val PURCHASES_CREATE = "purchases.create"
    const val PURCHASES_EDIT = "purchases.edit"
    const val PURCHASES_DELETE = "purchases.delete"
    const val TRUCKS_VIEW = "trucks.view"
    const val TRUCKS_CREATE = "trucks.create"
    const val TRUCKS_EDIT = "trucks.edit"
    const val TRUCKS_DELETE = "trucks.delete"
    const val CUSTOMERS_VIEW = "customers.view"
    const val CUSTOMERS_CREATE = "customers.create"
    const val CUSTOMERS_EDIT = "customers.edit"
    const val CUSTOMERS_DELETE = "customers.delete"
    const val PAYMENTS_VIEW = "payments.view"
    const val PAYMENTS_CREATE = "payments.create"
    const val PAYMENTS_EDIT = "payments.edit"
    const val PAYMENTS_DELETE = "payments.delete"
    const val REMINDERS_SEND = "reminders.send"
    const val REMINDERS_MANAGE = "reminders.manage"
    const val FINANCE_VIEW = "finance.view"
    const val REPORTS_VIEW = "reports.view"
    const val SETTINGS_EDIT = "settings.edit"
    const val USERS_MANAGE = "users.manage"
}

/** أذونات المستخدم الحالي (من api_me). الواجهة تبني القوائم والأزرار عليها، والخادم يفرضها دائماً. */
class Access(val me: MeInfo?) {
    val isManager: Boolean get() = me?.isManager == true
    fun can(permission: String): Boolean = me?.can(permission) == true

    val canViewProducts get() = can(Perm.PRODUCTS_VIEW)
    val canViewCustomers get() = can(Perm.CUSTOMERS_VIEW)
    val canViewTrucks get() = can(Perm.TRUCKS_VIEW)
    val canViewPayments get() = can(Perm.PAYMENTS_VIEW)
    val canSeeFinance get() = can(Perm.FINANCE_VIEW)
    val canViewReports get() = can(Perm.REPORTS_VIEW)

    /** قائمة الحركات: من يرى مبيعاً أو شراءً أو تريلات. */
    val canViewTransactions get() = can(Perm.SALES_VIEW) || can(Perm.PURCHASES_VIEW) || can(Perm.TRUCKS_VIEW)
    val canViewBookings get() = can(Perm.SALES_VIEW) && canViewCustomers && canViewProducts
    val canCreateBookings get() = canViewBookings && can(Perm.SALES_CREATE)
    val canEditBookings get() = canViewBookings && can(Perm.SALES_EDIT)
    val canSell get() = can(Perm.SALES_CREATE)
    val canBuy get() = can(Perm.PURCHASES_CREATE)
    val canFollowUp get() = canViewCustomers && canViewProducts && canViewPayments
    val canSendReminders get() = can(Perm.REMINDERS_SEND) || can(Perm.REMINDERS_MANAGE)
    /** «المستخدمون والصلاحيات»: المالك وحده (خادم قديم بلا is_owner: كل مدير). */
    val canManageUsers get() = isManager && (me?.isOwner ?: true)

    // أزرار الواجهة: الخادم يفرض الصلاحيات دائماً، وهذه لإخفاء ما لا يحق للمستخدم
    val canCreateProducts get() = can(Perm.PRODUCTS_CREATE)
    val canEditProducts get() = can(Perm.PRODUCTS_EDIT)
    val canDeleteProducts get() = can(Perm.PRODUCTS_DELETE)
    val canCreateCustomers get() = can(Perm.CUSTOMERS_CREATE)
    val canEditCustomers get() = can(Perm.CUSTOMERS_EDIT)
    val canDeleteCustomers get() = can(Perm.CUSTOMERS_DELETE)
    val canCreatePayments get() = can(Perm.PAYMENTS_CREATE)
    val canEditPayments get() = can(Perm.PAYMENTS_EDIT)
    val canDeletePayments get() = can(Perm.PAYMENTS_DELETE)
    val canCreateTrucks get() = can(Perm.TRUCKS_CREATE)
    val canEditTrucks get() = can(Perm.TRUCKS_EDIT)
    val canDeleteTrucks get() = can(Perm.TRUCKS_DELETE)
    val canEditSales get() = can(Perm.SALES_EDIT)
    val canDeleteSales get() = can(Perm.SALES_DELETE)
    val canManageReminders get() = can(Perm.REMINDERS_MANAGE)

    /** الجداول المرئية (يعيد السحب صفوفاً لها فقط). */
    fun canSee(table: String): Boolean = when (table) {
        Tables.PRODUCTS, Tables.TRANSACTIONS -> canViewProducts
        Tables.CUSTOMERS -> canViewCustomers
        Tables.PAYMENTS -> canViewPayments
        Tables.TRUCKS -> canViewTrucks
        Tables.MESSAGES -> canSendReminders
        else -> false
    }

    /** بصمة الصلاحيات الفعّالة لاكتشاف تغيّرها بين مزامنتين. */
    val fingerprint: String get() = me?.effectivePermissions?.sorted()?.joinToString(",") ?: ""

    companion object {
        val NONE = Access(null)
    }
}
