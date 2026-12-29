package com.bakir.makhzan.core.model

import com.bakir.makhzan.core.storage.DecimalSerializer
import com.bakir.makhzan.core.storage.LenientDateSerializer
import com.bakir.makhzan.core.storage.LenientLongSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID

/** نوع الحركة: شراء يزيد المخزون وبيع ينقصه. */
@Serializable
enum class TransactionType {
    @SerialName("buy")
    Buy,

    @SerialName("sell")
    Sell,
}

/** نوع قيد في حساب الزبون: تسديد، أو خصم/إعفاء، أو زيادة على الدين. */
@Serializable
enum class PaymentKind {
    @SerialName("payment")
    Payment,

    @SerialName("discount")
    Discount,

    @SerialName("charge")
    Charge,
}

@Serializable
enum class PaymentMethod {
    @SerialName("cash")
    Cash,

    @SerialName("transfer")
    Transfer,

    @SerialName("check")
    Check,

    @SerialName("other")
    Other,
}

/** العملة ثابتة: دينار عراقي، رمزها «د.ع». */
object Money {
    const val SYMBOL = "د.ع"
}

/** إعدادات المحل (اسم المحل يأتي من السحابة ولا يُعدَّل من التطبيق). [updatedAt] لدمج الإعدادات. */
@Serializable
data class Settings(
    val shopName: String = "المخزن",
    @Serializable(with = LenientLongSerializer::class) val updatedAt: Long = 0,
    val sellFromTrailers: Boolean = false,
    val stockAlertLimit: Int = 10,
    val stockAlertRevision: Long = 0,
)

/** منتج. الحذف "ناعم" ([deleted]) كي ينتشر الحذف عند الدمج. */
@Serializable
data class Product(
    val id: String = "",
    val name: String = "",
    val unit: String = "قطعة",
    /** عدد القطع في الباليتة (0 = غير محدد). */
    @Serializable(with = DecimalSerializer::class) val perPallet: BigDecimal = BigDecimal.ZERO,
    @Serializable(with = DecimalSerializer::class) val buyPrice: BigDecimal = BigDecimal.ZERO,
    @Serializable(with = DecimalSerializer::class) val sellPrice: BigDecimal = BigDecimal.ZERO,
    /** حد التنبيه: إذا قلّ المتوفر عنه يظهر المنتج "قارب على النفاد" (0 = بلا تنبيه). */
    @Serializable(with = DecimalSerializer::class) val minStock: BigDecimal = BigDecimal.ZERO,
    val color: String = "#0f766e",
    @Serializable(with = LenientLongSerializer::class) val updatedAt: Long = 0,
    val deleted: Boolean = false,
)

/** حركة شراء أو بيع. الأسعار تختلف من حركة لأخرى للمنتج الواحد. */
@Serializable
data class Transaction(
    val id: String = "",
    val type: TransactionType = TransactionType.Buy,
    val productId: String = "",
    @Serializable(with = DecimalSerializer::class) val qty: BigDecimal = BigDecimal.ZERO,
    @Serializable(with = DecimalSerializer::class) val price: BigDecimal = BigDecimal.ZERO,
    @Serializable(with = LenientDateSerializer::class) val date: LocalDate = LocalDate.now(),
    /** المورد (للشراء) أو الزبون (للبيع) نصاً حراً. */
    val party: String = "",
    val note: String = "",
    /** بيع لزبون مسجَّل (للدين). */
    val customerId: String? = null,
    /** المبلغ المدفوع عند البيع. null = دُفع كاملاً. الدين = الإجمالي − المدفوع. */
    @Serializable(with = DecimalSerializer::class) val paidAmount: BigDecimal? = null,
    /** منتج ضمن تريلة (شراء فقط). */
    val truckId: String? = null,
    val receiptNo: String = "",
    val deviceId: String? = null,
    @Serializable(with = LenientLongSerializer::class) val updatedAt: Long = 0,
    val deleted: Boolean = false,
) {
    val total: BigDecimal get() = qty.multiply(price)

    /** الإجمالي مقرَّباً لخانتين (أساس حساب الدين). */
    val roundedTotal: BigDecimal get() = com.bakir.makhzan.core.logic.Numbers.r2(qty.multiply(price))

    /** المدفوع فعلياً عند البيع (غير المحدد = كامل الإجمالي). */
    val paid: BigDecimal get() = paidAmount ?: roundedTotal

    /** الباقي ديناً على الزبون من هذا البيع. */
    val remaining: BigDecimal get() = roundedTotal.subtract(paid)
}

/** زبون مسجَّل: بياناته ودينه السابق (قبل استعمال البرنامج) ومهلة السداد. */
@Serializable
data class Customer(
    val id: String = "",
    val name: String = "",
    val phone: String = "",
    val phone2: String = "",
    val address: String = "",
    val area: String = "",
    val category: String = "",
    val notes: String = "",
    /** الدين السابق (يحتاج [openingDate]). */
    @Serializable(with = DecimalSerializer::class) val openingBalance: BigDecimal = BigDecimal.ZERO,
    @Serializable(with = LenientDateSerializer::class) val openingDate: LocalDate? = null,
    /** 0 = بلا حد. */
    @Serializable(with = DecimalSerializer::class) val creditLimit: BigDecimal = BigDecimal.ZERO,
    /** مهلة السداد بالأيام بعد تاريخ الدين. */
    val paymentTermDays: Int = 0,
    val remindersEnabled: Boolean = true,
    @Serializable(with = LenientLongSerializer::class) val updatedAt: Long = 0,
    val deleted: Boolean = false,
)

/** قيد في حساب زبون: تسديد أو خصم أو زيادة. */
@Serializable
data class Payment(
    val id: String = "",
    val customerId: String = "",
    @Serializable(with = DecimalSerializer::class) val amount: BigDecimal = BigDecimal.ZERO,
    val kind: PaymentKind = PaymentKind.Payment,
    val method: PaymentMethod = PaymentMethod.Cash,
    @Serializable(with = LenientDateSerializer::class) val date: LocalDate = LocalDate.now(),
    val note: String = "",
    val receiptNo: String = "",
    val deviceId: String? = null,
    @Serializable(with = LenientLongSerializer::class) val updatedAt: Long = 0,
    val deleted: Boolean = false,
)

@Serializable
data class TruckExpense(
    val id: String,
    val description: String,
    @Serializable(with = DecimalSerializer::class) val amount: BigDecimal,
    val updatedAt: Long,
    val deleted: Boolean = false,
)

/**
 * حقول التريلة الإضافية. تُزامَن داخل عمود `extra` (jsonb) الموجود أصلاً في الخادم، فلا تحتاج أي تغيير في الباكند.
 */
@Serializable
data class TruckExtra(
    /** تاريخ شراء التريلة (قد يسبق وصولها). null = يوم الوصول. */
    @Serializable(with = LenientDateSerializer::class) val purchasedOn: LocalDate? = null,
    /** تاريخ إغلاق التريلة يدوياً (انتهاء دورتها). null = يُحسب تلقائياً من نفاد كميتها. */
    @Serializable(with = LenientDateSerializer::class) val closedOn: LocalDate? = null,
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val expenses: List<TruckExpense> = emptyList(),
)

/**
 * تريلة (شاحنة نقل) = وصول بضاعة. منتجاتها حركات شراء ([Transaction.truckId]) فتدخل المخزون تلقائياً.
 * ولكل تريلة حسابها المستقل: تاريخ دخول وشراء وانتهاء، وإيجار ومصروفات، وربحها (انظر `TrailerReports`).
 */
@Serializable
data class Truck(
    val id: String = "",
    val truckNo: String = "",
    val plate: String = "",
    val driverName: String = "",
    val driverPhone: String = "",
    val supplier: String = "",
    @Serializable(with = LenientDateSerializer::class) val arrivedOn: LocalDate = LocalDate.now(),
    /** «HH:mm» أو null. */
    val arrivedTime: String? = null,
    /** الإيجار (أجرة النقل). يُحجب عمّن لا يملك finance.view. */
    @Serializable(with = DecimalSerializer::class) val freightCost: BigDecimal = BigDecimal.ZERO,
    /** المصروفات الأخرى للتريلة. يُحجب عمّن لا يملك finance.view. */
    @Serializable(with = DecimalSerializer::class) val otherCosts: BigDecimal = BigDecimal.ZERO,
    val note: String = "",
    @Serializable(with = LenientLongSerializer::class) val updatedAt: Long = 0,
    val deleted: Boolean = false,
    /** تاريخ الشراء والإغلاق اليدوي (يصل من الخادم ككائن `extra`). */
    val extra: TruckExtra = TruckExtra(),
) {
    /** تاريخ شراء التريلة: المحدَّد يدوياً أو يوم وصولها. */
    val purchaseDate: LocalDate get() = extra.purchasedOn ?: arrivedOn
}

/** رسالة في طابور الإرسال (تذكير ديون أو وصل). الإرسال اليدوي عبر wa.me، والتلقائي عبر الخادم. */
@Serializable
data class OutboundMessage(
    val id: String = "",
    /** reminder | receipt | statement | custom. */
    val kind: String = REMINDER,
    /** manual | auto. */
    val mode: String = "manual",
    /** queued | sending | sent | failed | skipped | cancelled. */
    val status: String = "queued",
    val customerId: String? = null,
    val phoneWa: String = "",
    val body: String = "",
    val refType: String? = null,
    val refId: String? = null,
    /** نص زمني من الخادم (معتم). */
    val scheduledFor: String? = null,
    val sentAt: String? = null,
    val attempts: Int = 0,
    val error: String? = null,
    @Serializable(with = DecimalSerializer::class) val balanceSnapshot: BigDecimal? = null,
    @Serializable(with = LenientLongSerializer::class) val updatedAt: Long = 0,
    val deleted: Boolean = false,
    val channel: String = "whatsapp",
) {
    companion object {
        const val REMINDER = "reminder"
        const val RECEIPT = "receipt"
        const val STATEMENT = "statement"
        const val CUSTOM = "custom"
    }
}

/**
 * كامل بيانات المحل على هذا الجهاز (نسخة محلية كاملة تتزامن مع السحابة).
 * كل سجل: معرّف + `updatedAt` (الأحدث يفوز) + حذف ناعم.
 */
@Serializable
data class Database(
    val version: Int = CURRENT_VERSION,
    val deviceId: String = UUID.randomUUID().toString(),
    val settings: Settings = Settings(),
    val products: List<Product> = emptyList(),
    val transactions: List<Transaction> = emptyList(),
    val customers: List<Customer> = emptyList(),
    val payments: List<Payment> = emptyList(),
    val trucks: List<Truck> = emptyList(),
    val messages: List<OutboundMessage> = emptyList(),
    val bookings: List<Booking> = emptyList(),
) {
    companion object {
        const val CURRENT_VERSION = 2

        fun empty(deviceId: String? = null): Database =
            if (deviceId == null) Database() else Database(deviceId = deviceId)
    }
}
