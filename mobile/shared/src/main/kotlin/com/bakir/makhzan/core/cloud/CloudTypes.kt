package com.bakir.makhzan.core.cloud

import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.storage.DecimalSerializer
import kotlinx.serialization.Serializable
import java.math.BigDecimal

/** جلسة الدخول (توكنات Supabase Auth). */
@Serializable
data class SessionInfo(val accessToken: String, val refreshToken: String, val expiresAtMs: Long, val userId: String, val email: String)

/** إعدادات التذكير في المحل (يضبطها من يملك reminders.manage). */
@Serializable
data class ReminderSettings(
    val enabled: Boolean = false,
    val autoSend: Boolean = false,
    @Serializable(with = DecimalSerializer::class) val minBalance: BigDecimal = BigDecimal.ONE,
    val minDays: Int = 7,
    val repeatEveryDays: Int = 7,
    val hourLocal: Int = 9,
    val template: String = "",
    val statementTemplate: String = "",
    val daysTemplate: String = "",
)

@Serializable
data class ReceiptSettings(val footer: String = "شكراً لتعاملكم", val showBalance: Boolean = true)

/** من أنا: الهوية والصلاحيات والمحل (نتيجة api_me). */
@Serializable
data class MeInfo(
    val userId: String = "",
    val email: String = "",
    val fullName: String = "",
    val phone: String = "",
    /** manager | supervisor. */
    val role: String = "supervisor",
    val preset: String = "",
    /** المالك («باكر»): وحده يدير المستخدمين. null = خادم قديم بلا الحقل (يُعامَل كل مدير مالكاً). */
    val isOwner: Boolean? = null,
    val effectivePermissions: List<String> = emptyList(),
    val shopId: String = "",
    val shopName: String = "المخزن",
    val shopPhone: String = "",
    val shopAddress: String = "",
    val timezone: String = "Asia/Baghdad",
    val reminders: ReminderSettings = ReminderSettings(),
    val receipt: ReceiptSettings = ReceiptSettings(),
    val serverMs: Long = 0,
    val minClientVersion: String = "0.0.0",
) {
    val isManager: Boolean get() = role == "manager"
    fun can(permission: String): Boolean = permission in effectivePermissions
}

data class DeviceInfo(val deviceId: String, val code: String)

/** صفحة سحب: السجلات المتغيرة منذ مؤشر زمني. */
data class PullPage(val serverTime: String, val hasMore: Boolean, val nextSince: String?, val data: Database)

@Serializable
data class Rejection(val table: String, val id: String, val code: String, val message: String, val constraint: String? = null)

data class PushResult(val applied: Map<String, Int>, val skipped: Map<String, Int>, val rejected: List<Rejection>)

data class TableStats(val total: Int, val active: Int, val checksum: String)

data class StatsInfo(val tables: Map<String, TableStats>, val negativeStockProducts: Int?, val queuedReminders: Int?)

/** مستخدم في المحل (يراه المدير فقط). */
data class CloudUser(
    val id: String = "",
    val email: String = "",
    val fullName: String = "",
    val phone: String = "",
    val role: String = "supervisor",
    val preset: String = "",
    val permissions: List<String> = emptyList(),
    val effectivePermissions: List<String> = emptyList(),
    val active: Boolean = true,
    val lastSignInAt: String? = null,
    val devices: Int = 0,
) {
    val isManager: Boolean get() = role == "manager"
}

data class NewUser(
    val login: String,
    val password: String,
    val fullName: String,
    val role: String,
    val permissions: List<String>,
    val phone: String = "",
    val preset: String? = null,
)

data class UserPatch(
    val fullName: String? = null,
    val phone: String? = null,
    val role: String? = null,
    val permissions: List<String>? = null,
    val preset: String? = null,
    val active: Boolean? = null,
)

data class PermissionItem(val key: String, val label: String)
data class PermissionGroup(val key: String, val label: String, val permissions: List<PermissionItem>)
data class PermissionPreset(val key: String, val label: String, val permissions: List<String>)
data class PermissionCatalog(val groups: List<PermissionGroup>, val presets: List<PermissionPreset>)

/** تعديل إعدادات المحل (الاسم يبقى كما أُنشئ؛ هنا إعدادات التذكير والوصل فقط). */
data class ShopPatch(val reminders: ReminderSettings? = null, val receipt: ReceiptSettings? = null)

enum class CloudErrorKind {
    /** لا اتصال بالخادم (أو مهلة). */
    Network,

    /** الجلسة منتهية أو غير صالحة (بعد محاولة التجديد). */
    Unauthorized,

    /** الحساب معطَّل أو ليس عضواً في محل. */
    AccountDisabled,

    /** الميزة خارج الصلاحية. */
    Forbidden,

    /** بيانات الدخول خاطئة. */
    BadCredentials,

    /** طلب غير صالح (إدخال أو خلل). */
    Invalid,

    /** تعارض (مثل بريد مستعمل). */
    Conflict,

    /** خطأ من الخادم. */
    Server,
}

class CloudException(
    val kind: CloudErrorKind,
    message: String,
    val code: String? = null,
    val status: Int = 0,
    cause: Throwable? = null,
) : Exception(message, cause) {
    /** رسالة عربية مناسبة للمستخدم. */
    val userMessage: String
        get() = when (kind) {
            CloudErrorKind.Network -> "لا يوجد اتصال بالإنترنت أو بالخادم"
            CloudErrorKind.Unauthorized -> "انتهت جلسة الدخول، سجّل الدخول من جديد"
            CloudErrorKind.AccountDisabled -> "هذا الحساب معطَّل. راجع مدير المحل"
            CloudErrorKind.Forbidden -> "ليست لديك صلاحية لهذه العملية"
            CloudErrorKind.BadCredentials -> "اسم المستخدم أو كلمة المرور غير صحيحة"
            CloudErrorKind.Conflict -> "هذا الاسم مستعمل مسبقاً"
            CloudErrorKind.Invalid -> "طلب غير صالح: $message"
            CloudErrorKind.Server -> "خطأ في الخادم، حاول لاحقاً"
        }
}

/** مصطلحات الواجهة: الخادم يسمّي «الشاحنات» وللعميل «التريلات» (نصوص الصلاحيات تصل من الخادم). */
internal fun fixWording(label: String): String =
    label.replace("الشاحنات", "التريلات").replace("شاحنات", "تريلات").replace("الشاحنة", "التريلة").replace("شاحنة", "تريلة")
