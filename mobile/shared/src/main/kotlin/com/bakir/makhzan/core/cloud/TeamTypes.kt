package com.bakir.makhzan.core.cloud
data class TeamMember(val id: String, val name: String, val role: String)
data class TeamMessage(val id: String, val sender: String, val name: String, val body: String, val at: String, val cursor: String, val pending: Boolean = false, val bookingId:String="", val bookingKind:String="")
data class ActivityEntry(val id: String, val actor: String, val at: String, val table: String, val op: String, val label: String) {
    val title: String get() = (when (op) { "insert" -> "إضافة"; "delete" -> "حذف"; "restore" -> "استعادة"; else -> "تعديل" }) +
        " · " + (when (table) { "products" -> "منتج"; "customers" -> "زبون"; "transactions" -> "حركة"; "trucks" -> "تريلة"; "payments" -> "حساب"; "bookings" -> "حجز"; else -> "رسالة" }) + if (label.isNotBlank()) " · $label" else ""
}

data class ChatInboxMessage(val id: String, val sender: String, val name: String, val group: Boolean, val bookingId:String="", val bookingKind:String="", val summary:String="")
data class ChatInbox(val cursor: String, val items: List<ChatInboxMessage>)
