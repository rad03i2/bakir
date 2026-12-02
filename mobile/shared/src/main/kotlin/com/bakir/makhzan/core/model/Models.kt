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

/** إعدادات المحل. [updatedAt] لدمج الإعدادات بين الأجهزة. */
@Serializable
data class Settings(
    val shopName: String = "المخزن",
    val currency: String = "IQD",
    @Serializable(with = LenientLongSerializer::class) val updatedAt: Long = 0,
)

/** صنف. الحذف "ناعم" ([deleted]) كي ينتشر الحذف عند الدمج. */
@Serializable
data class Product(
    val id: String = "",
    val name: String = "",
    val unit: String = "قطعة",
    /** عدد القطع في الباليتة (0 = غير محدد). */
    @Serializable(with = DecimalSerializer::class) val perPallet: BigDecimal = BigDecimal.ZERO,
    @Serializable(with = DecimalSerializer::class) val buyPrice: BigDecimal = BigDecimal.ZERO,
    @Serializable(with = DecimalSerializer::class) val sellPrice: BigDecimal = BigDecimal.ZERO,
    /** حد التنبيه: إذا قلّ المتوفر عنه يظهر الصنف "قارب على النفاد" (0 = بلا تنبيه). */
    @Serializable(with = DecimalSerializer::class) val minStock: BigDecimal = BigDecimal.ZERO,
    val color: String = "#0f766e",
    @Serializable(with = LenientLongSerializer::class) val updatedAt: Long = 0,
    val deleted: Boolean = false,
)

/** حركة شراء أو بيع. الأسعار تختلف من حركة لأخرى للصنف الواحد. */
@Serializable
data class Transaction(
    val id: String = "",
    val type: TransactionType = TransactionType.Buy,
    val productId: String = "",
    @Serializable(with = DecimalSerializer::class) val qty: BigDecimal = BigDecimal.ZERO,
    @Serializable(with = DecimalSerializer::class) val price: BigDecimal = BigDecimal.ZERO,
    @Serializable(with = LenientDateSerializer::class) val date: LocalDate = LocalDate.now(),
    /** المورد (للشراء) أو الزبون (للبيع). */
    val party: String = "",
    val note: String = "",
    @Serializable(with = LenientLongSerializer::class) val updatedAt: Long = 0,
    val deleted: Boolean = false,
) {
    val total: BigDecimal get() = qty.multiply(price)
}

/**
 * كامل بيانات المحل. الشكل مطابق لملف النسخة الاحتياطية في تطبيق ويندوز وكل الإصدارات،
 * فيمكن نقل الملف بين الأجهزة ودمجه.
 */
@Serializable
data class Database(
    val version: Int = CURRENT_VERSION,
    val deviceId: String = UUID.randomUUID().toString(),
    val settings: Settings = Settings(),
    val products: List<Product> = emptyList(),
    val transactions: List<Transaction> = emptyList(),
) {
    companion object {
        const val CURRENT_VERSION = 1

        fun empty(deviceId: String? = null): Database =
            if (deviceId == null) Database() else Database(deviceId = deviceId)
    }
}
