package com.bakir.makhzan.core.cloud

import com.bakir.makhzan.core.model.Database

/** عنوان مشروع Supabase والمفتاح العام (publishable) — معرِّفات عامة وليست أسراراً. */
data class CloudConfig(val url: String, val key: String) {
    companion object {
        const val USERNAME_DOMAIN = "users.makhzan.invalid"

        /** مشروع الإنتاج. */
        val PRODUCTION = CloudConfig(
            "https://lyhmuifjxwuutgnukugf.supabase.co",
            "sb_publishable_j449jC9kw0dTkUeDY2TN2w_gPrsmOXi",
        )

        /** اسم المستخدم بلا @ يُحوَّل إلى بريد داخلي (يطابق ما تنشئه دالة admin-users). */
        fun loginEmail(login: String): String {
            val l = login.trim()
            return if ('@' in l) l.lowercase() else "${l.lowercase()}@$USERNAME_DOMAIN"
        }
    }
}

/** واجهة الخادم السحابي بأنواع قوية. كل الأخطاء تُرمى [CloudException]. */
interface ICloud {
    suspend fun syncBookings(pending: List<com.bakir.makhzan.core.model.Booking>): List<com.bakir.makhzan.core.model.Booking> = emptyList()
    suspend fun setStockLimit(limit: Int): StockLimit = throw UnsupportedOperationException()
    suspend fun teamInbox(after: String?): ChatInbox = ChatInbox(after.orEmpty(), emptyList())
    suspend fun teamMembers(): List<TeamMember> = emptyList()
    suspend fun teamMessages(peer: String?, before: String? = null): List<TeamMessage> = emptyList()
    suspend fun sendTeamMessage(id: String, peer: String?, body: String) { error("Messaging unavailable") }
    suspend fun activityFeed(before: Long? = null): List<ActivityEntry> = emptyList()
    suspend fun me(): MeInfo
    suspend fun registerDevice(deviceId: String, name: String, platform: String, appVersion: String): DeviceInfo
    suspend fun pull(since: String?, limit: Int): PullPage

    /** يرفع السجلات المتغيرة (حتى 500 صف). [changes] يحوي القوائم المرسلة فقط. */
    suspend fun push(deviceId: String, changes: Database): PushResult
    suspend fun stats(): StatsInfo

    /** يولّد طابور التذكيرات الآن ويعيد عدد ما أُنشئ. */
    suspend fun generateReminders(ignoreRepeat: Boolean): Int
    suspend fun listUsers(): List<CloudUser>
    suspend fun catalog(): PermissionCatalog
    suspend fun createUser(user: NewUser): CloudUser
    suspend fun updateUser(userId: String, patch: UserPatch): CloudUser
    suspend fun setPassword(userId: String, password: String)
    suspend fun updateShop(patch: ShopPatch)
}

/** تسجيل الدخول والخروج وحفظ الجلسة. */
interface ICloudAuth {
    /** هل توجد جلسة محفوظة (لا يتطلب اتصالاً). */
    val hasSession: Boolean
    val currentEmail: String?
    suspend fun login(login: String, password: String): SessionInfo
    suspend fun logout()
}

/** تخزين الجلسة (على أندرويد Keystore، وفي الاختبارات ذاكرة). */
interface SessionStore {
    fun load(): SessionInfo?
    fun save(session: SessionInfo)
    fun clear()
}

class MemorySessionStore : SessionStore {
    private var s: SessionInfo? = null
    override fun load() = s
    override fun save(session: SessionInfo) { s = session }
    override fun clear() { s = null }
}
