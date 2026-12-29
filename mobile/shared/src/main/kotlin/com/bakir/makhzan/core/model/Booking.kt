package com.bakir.makhzan.core.model

import com.bakir.makhzan.core.logic.Numbers
import com.bakir.makhzan.core.logic.Phone
import com.bakir.makhzan.core.storage.DecimalSerializer
import kotlinx.serialization.Serializable
import java.math.BigDecimal
import java.time.*

@Serializable
data class BookingLine(val productId: String = "", val name: String = "",
    @Serializable(with=DecimalSerializer::class) val qty: BigDecimal=BigDecimal.ZERO,
    @Serializable(with=DecimalSerializer::class) val price: BigDecimal=BigDecimal.ZERO) {
    val total get() = Numbers.r2(qty*price)
}
@Serializable
data class Booking(
    val id:String="", val customerId:String?=null, val name:String="", val phone:String="", val location:String="",
    val date:String="", val time:String="", val payment:String="cash", val status:String="confirmed",
    val lines:List<BookingLine> = emptyList(), val reminders:List<Int> = listOf(60,0), val actor:String="",
    val updatedAt:Long=0, val pending:Boolean=false, val stockError:String="", val rejectedAt:Long=0
) {
    val total get() = lines.fold(BigDecimal.ZERO){a,l->a+l.total}
    val arrival:Instant? get() = runCatching { LocalDate.parse(date).atTime(LocalTime.parse(time)).atZone(ZoneId.of("Asia/Baghdad")).toInstant() }.getOrNull()
    val statusText get() = when(status) {"conflict"->"غير مؤكد · راجع الكمية";"delivered"->"تم التسليم";"cancelled"->"ملغى";else->"مؤكد"}
}
object BookingRules {
    /** Physical stock stays unchanged until sale. Only outstanding commitments reduce bookable stock. */
    fun available(stock: Map<String,BigDecimal>, bookings: List<Booking>, editing: String?): Map<String,BigDecimal> {
        val free = stock.toMutableMap()
        for (b in bookings) if (b.status=="confirmed" && b.id!=editing) {
            for (line in b.lines) free.computeIfPresent(line.productId) { _, n -> (n-line.qty).max(BigDecimal.ZERO) }
        }
        return free.mapValues { it.value.max(BigDecimal.ZERO) }
    }

    fun requested(lines: List<BookingLine>) = lines.groupingBy { it.productId }
        .fold(BigDecimal.ZERO) { n, line -> n + line.qty.max(BigDecimal.ZERO) }

    fun shortage(free: Map<String,BigDecimal>, lines: List<BookingLine>): String? {
        val totals=requested(lines)
        for (line in lines) {
            val qty=totals.getValue(line.productId)
            val limit=free[line.productId] ?: BigDecimal.ZERO
            if (line.productId.isNotEmpty() && qty>limit)
                return "كمية " + line.name + " المطلوبة " + Numbers.plain(qty) + " تتجاوز المتاح للحجز " + Numbers.plain(limit)
        }
        return null
    }
    fun validate(b:Booking):String? = when {
        b.name.isBlank() || b.name.length>200 -> "اسم الزبون مطلوب"
        Phone.normalize(b.phone).isEmpty() -> "أدخل رقم هاتف صحيحًا"
        b.location.isBlank() || b.location.length>500 -> "الموقع مطلوب"
        b.arrival==null || !b.time.matches(Regex("[0-2][0-9]:[0-5][0-9]")) -> "حدد التاريخ وساعة الوصول"
        b.payment !in listOf("cash","debt") || b.customerId.isNullOrBlank() -> "حدد الزبون وطريقة الدفع"
        b.lines.size !in 1..40 || b.lines.any { it.productId.isBlank() || it.name.isBlank() || it.qty.signum()<=0 || it.price.signum()<=0 || it.qty>BigDecimal("1000000000") || it.price>BigDecimal("1000000000") } -> "حدد المنتج والعدد والسعر لكل بند"
        b.status !in listOf("confirmed","delivered","cancelled") -> "حالة الحجز غير صالحة"
        b.reminders.size !in 1..6 || b.reminders.distinct().size!=b.reminders.size || b.reminders.any { it !in 0..10080 } -> "حدد توقيت التذكير"
        else -> null
    }
    fun merge(local:List<Booking>,remote:List<Booking>):List<Booking>{
        val result=local.associateBy{it.id}.toMutableMap()
        for(b in remote){val old=result[b.id];if(if(b.rejectedAt>0) old!=null && old.pending && old.updatedAt==b.rejectedAt else old==null || b.updatedAt>old.updatedAt || b.updatedAt==old.updatedAt&&old.pending)result[b.id]=b.copy(pending=false)}
        return result.values.sortedWith(compareBy({it.date},{it.time}))
    }
}
