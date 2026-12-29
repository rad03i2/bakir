package com.bakir.makhzan.core.cloud
data class TeamMember(val id: String, val name: String, val role: String)
data class TeamMessage(val id: String, val sender: String, val name: String, val body: String, val at: String, val cursor: String, val pending: Boolean = false, val bookingId:String="", val bookingKind:String="")
@kotlinx.serialization.Serializable
data class ActivityEntry(
    val id: String, val actor: String, val at: String, val table: String, val op: String, val label: String,
    val rowId: String = "", val customerId: String = "", val truckId: String = "",
    val headline: String = "", val detail: String = "",
) {
    val title: String get() {
        if (headline.isNotBlank()) return headline
        val verb = when (op) { "insert" -> "سجّل"; "delete" -> "حذف"; "restore" -> "استعاد"; else -> "عدّل" }
        val noun = when (table) { "products" -> "منتج"; "customers" -> "زبون"; "transactions" -> "عملية"; "trucks" -> "تريلة"; "payments" -> "قيد"; "bookings" -> "حجز"; else -> "رسالة" }
        return listOf(verb, actor.ifBlank { "النظام" }, noun, label).joinToString(" ").trim()
    }
}

data class ChatInboxMessage(val id: String, val sender: String, val name: String, val group: Boolean, val bookingId:String="", val bookingKind:String="", val summary:String="", val stockProductId:String="")
data class StockLimit(val limit: Int, val revision: Long)
data class ChatInbox(val cursor: String, val items: List<ChatInboxMessage>, val stock: StockLimit?=null)
