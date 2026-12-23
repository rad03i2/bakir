package com.bakir.makhzan.core.cloud.testing

import com.bakir.makhzan.core.cloud.Access
import com.bakir.makhzan.core.cloud.CloudConfig
import com.bakir.makhzan.core.cloud.CloudErrorKind
import com.bakir.makhzan.core.cloud.CloudException
import com.bakir.makhzan.core.cloud.CloudUser
import com.bakir.makhzan.core.cloud.Checksums
import com.bakir.makhzan.core.cloud.DeviceInfo
import com.bakir.makhzan.core.cloud.ICloud
import com.bakir.makhzan.core.cloud.MeInfo
import com.bakir.makhzan.core.cloud.NewUser
import com.bakir.makhzan.core.cloud.PermissionCatalog
import com.bakir.makhzan.core.cloud.PermissionGroup
import com.bakir.makhzan.core.cloud.PermissionItem
import com.bakir.makhzan.core.cloud.PermissionPreset
import com.bakir.makhzan.core.cloud.PullPage
import com.bakir.makhzan.core.cloud.PushResult
import com.bakir.makhzan.core.cloud.ReminderSettings
import com.bakir.makhzan.core.cloud.Rejection
import com.bakir.makhzan.core.cloud.ShopPatch
import com.bakir.makhzan.core.cloud.StatsInfo
import com.bakir.makhzan.core.cloud.TableStats
import com.bakir.makhzan.core.cloud.UserPatch
import com.bakir.makhzan.core.logic.Tables
import com.bakir.makhzan.core.model.Customer
import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.OutboundMessage
import com.bakir.makhzan.core.model.Payment
import com.bakir.makhzan.core.model.Product
import com.bakir.makhzan.core.model.Transaction
import com.bakir.makhzan.core.model.TransactionType
import com.bakir.makhzan.core.model.Truck
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * خادم Supabase في الذاكرة (للاختبار): جداول بتوقيت خادم متزايد، الأحدث يفوز، صلاحيات، إخفاء أسعار الشراء،
 * ترقيم صفحات، وبصمات تحقق. [clientFor] يعطي واجهة [ICloud] لمستخدم معيّن (جهاز).
 */
class InMemoryCloud {
    private val base = OffsetDateTime.of(2026, 12, 1, 0, 0, 0, 0, ZoneOffset.UTC)
    private var ts = 0L
    private var deviceCount = 0

    @Volatile var online = true

    /** خطأ يُرمى من كل الطلبات (لمحاكاة جلسة منتهية أو حساب معطَّل). */
    @Volatile var failure: CloudException? = null
    var pushCalls = 0
    var pullCalls = 0
    var serverOffsetMs = 0L
    var reminders = ReminderSettings()

    val users = HashMap<String, MeInfo>()
    val logins = HashMap<String, Pair<String, Boolean>>()
    val deviceCodes = HashMap<String, String>()
    val tables: Map<String, MutableMap<String, Pair<Any, Long>>> = Tables.ALL.associateWith { HashMap<String, Pair<Any, Long>>() }

    private fun stamp(t: Long): String =
        base.plusNanos(t * 1000).format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSSSSxxx"))

    private fun parseTs(iso: String): Long = java.time.Duration.between(base, OffsetDateTime.parse(iso)).let { it.seconds * 1_000_000 + it.nano / 1000 }

    @Synchronized
    fun clientFor(me: MeInfo): ICloud {
        users[me.email] = me
        return Client(me.email)
    }

    /** يضع صفاً على الخادم مباشرة (ما يرفعه جهاز آخر). */
    @Synchronized
    fun seed(table: String, id: String, row: Any) {
        tables.getValue(table)[id] = row to ++ts
    }

    @Synchronized
    fun snapshot(): Database = build(tables, masked = false)

    @Suppress("UNCHECKED_CAST")
    private fun build(t: Map<String, Map<String, Pair<Any, Long>>>, masked: Boolean, visible: (String) -> Boolean = { true }): Database {
        fun <T> rows(name: String): List<T> = if (!visible(name)) emptyList() else t.getValue(name).values.sortedBy { it.second }.map { it.first as T }
        val db = Database(
            products = rows(Tables.PRODUCTS), customers = rows(Tables.CUSTOMERS), trucks = rows(Tables.TRUCKS),
            transactions = rows(Tables.TRANSACTIONS), payments = rows(Tables.PAYMENTS), messages = rows(Tables.MESSAGES),
        )
        return if (!masked) db else db.copy(
            products = db.products.map { it.copy(buyPrice = java.math.BigDecimal.ZERO) },
            trucks = db.trucks.map { it.copy(freightCost = java.math.BigDecimal.ZERO, otherCosts = java.math.BigDecimal.ZERO, extra = it.extra.copy(expenses = emptyList())) },
            transactions = db.transactions.map { if (it.type == TransactionType.Buy) it.copy(price = java.math.BigDecimal.ZERO) else it },
        )
    }

    private fun resource(t: Transaction) = when {
        t.type == TransactionType.Sell -> "sales"
        t.truckId != null -> "trucks"
        else -> "purchases"
    }

    private inner class Client(private val email: String) : ICloud {
        private val me: MeInfo get() = users.getValue(email)

        private fun gate() {
            failure?.let { throw it }
            if (!online) throw CloudException(CloudErrorKind.Network, "offline")
        }

        override suspend fun me(): MeInfo {
            gate()
            return me.copy(serverMs = System.currentTimeMillis() + serverOffsetMs, reminders = reminders)
        }

        override suspend fun registerDevice(deviceId: String, name: String, platform: String, appVersion: String): DeviceInfo = synchronized(this@InMemoryCloud) {
            gate()
            val code = deviceCodes.getOrPut(deviceId) { ('A' + deviceCount++).toString() }
            return@synchronized DeviceInfo(deviceId, code)
        }

        override suspend fun pull(since: String?, limit: Int): PullPage = synchronized(this@InMemoryCloud) {
            gate()
            pullCalls++
            val access = Access(me)
            val from = if (since == null) Long.MIN_VALUE else parseTs(since)
            val picked = Tables.ALL.associateWith { HashMap<String, Pair<Any, Long>>() }
            var edge: Long? = null
            var more = false
            for (t in Tables.ALL) {
                if (!access.canSee(t)) continue
                val rows = tables.getValue(t).filter { it.value.second >= from }.entries.sortedBy { it.value.second }
                val take = rows.take(limit)
                take.forEach { picked.getValue(t)[it.key] = it.value }
                if (rows.size > limit) {
                    more = true
                    val e = take.last().value.second + 1
                    edge = edge?.let { minOf(it, e) } ?: e
                }
            }
            val data = build(picked, masked = !access.canSeeFinance) { access.canSee(it) }
            return@synchronized PullPage(stamp(ts), more, edge?.let(::stamp), data)
        }

        override suspend fun push(deviceId: String, changes: Database): PushResult = synchronized(this@InMemoryCloud) {
            gate()
            pushCalls++
            val total = changes.products.size + changes.customers.size + changes.trucks.size + changes.transactions.size + changes.payments.size + changes.messages.size
            if (total > 500) throw CloudException(CloudErrorKind.Invalid, "too_many_rows")
            val access = Access(me)
            val applied = Tables.ALL.associateWith { 0 }.toMutableMap()
            val skipped = Tables.ALL.associateWith { 0 }.toMutableMap()
            val rejected = ArrayList<Rejection>()

            @Suppress("UNCHECKED_CAST")
            fun <T : Any> apply(table: String, rows: List<T>, id: (T) -> String, stampOf: (T) -> Long, deleted: (T) -> Boolean, res: (T) -> String, missing: (T) -> String? = { null }) {
                for (r in rows) {
                    val key = id(r)
                    val cur = tables.getValue(table)[key]
                    val action = when {
                        cur == null -> "create"
                        deleted(r) && !deleted(cur.first as T) -> "delete"
                        else -> "edit"
                    }
                    val perm = res(r) + "." + action
                    if (!access.can(perm) && !(table == Tables.MESSAGES && access.canSendReminders)) {
                        rejected += Rejection(table, key, "permission_denied", "permission_denied: $perm")
                        continue
                    }
                    missing(r)?.let { rejected += Rejection(table, key, "missing_reference", it); continue }
                    if (cur != null && stampOf(r) <= stampOf(cur.first as T)) { skipped[table] = skipped.getValue(table) + 1; continue }
                    var store: Any = r
                    if (r is Transaction && cur != null && !access.canSeeFinance && (cur.first as Transaction).type == TransactionType.Buy) {
                        store = r.copy(price = (cur.first as Transaction).price)
                    }
                    tables.getValue(table)[key] = store to ++ts
                    applied[table] = applied.getValue(table) + 1
                }
            }
            fun has(table: String, id: String) = tables.getValue(table).containsKey(id)
            apply(Tables.PRODUCTS, changes.products, Product::id, Product::updatedAt, Product::deleted, { "products" })
            apply(Tables.CUSTOMERS, changes.customers, Customer::id, Customer::updatedAt, Customer::deleted, { "customers" })
            apply(Tables.TRUCKS, changes.trucks, Truck::id, Truck::updatedAt, Truck::deleted, { "trucks" })
            apply(Tables.TRANSACTIONS, changes.transactions, Transaction::id, Transaction::updatedAt, Transaction::deleted, ::resource) {
                when {
                    !has(Tables.PRODUCTS, it.productId) -> "product missing"
                    it.truckId != null && !has(Tables.TRUCKS, it.truckId) -> "truck missing"
                    it.customerId != null && !has(Tables.CUSTOMERS, it.customerId) -> "customer missing"
                    else -> null
                }
            }
            apply(Tables.PAYMENTS, changes.payments, Payment::id, Payment::updatedAt, Payment::deleted, { "payments" }) { if (!has(Tables.CUSTOMERS, it.customerId)) "customer missing" else null }
            apply(Tables.MESSAGES, changes.messages, OutboundMessage::id, OutboundMessage::updatedAt, OutboundMessage::deleted, { "reminders" })
            return@synchronized PushResult(applied, skipped, rejected)
        }

        override suspend fun stats(): StatsInfo = synchronized(this@InMemoryCloud) {
            gate()
            val access = Access(me)
            val db = snapshot()
            val t = Tables.ALL.filter(access::canSee).associateWith { TableStats(tables.getValue(it).size, tables.getValue(it).size, Checksums.forTable(db, it)) }
            return@synchronized StatsInfo(t, null, null)
        }

        override suspend fun generateReminders(ignoreRepeat: Boolean): Int { gate(); return 0 }

        override suspend fun listUsers(): List<CloudUser> {
            gate()
            return users.values.map {
                CloudUser(id = it.userId, email = it.email, fullName = it.fullName, role = it.role, permissions = it.effectivePermissions,
                    effectivePermissions = it.effectivePermissions, active = logins[it.email]?.second ?: true)
            }
        }

        override suspend fun catalog() = PermissionCatalog(
            listOf(PermissionGroup("products", "المنتجات", listOf(PermissionItem("products.view", "عرض"), PermissionItem("products.create", "إضافة")))),
            listOf(PermissionPreset("cashier", "كاشير", listOf("products.view", "sales.view", "sales.create"))),
        )

        override suspend fun createUser(user: NewUser): CloudUser {
            gate()
            val email = CloudConfig.loginEmail(user.login)
            if (users.containsKey(email)) throw CloudException(CloudErrorKind.Conflict, "exists")
            val me = if (user.role == "manager") manager(email).copy(fullName = user.fullName, isOwner = false) else supervisor(email, *user.permissions.toTypedArray()).copy(fullName = user.fullName)
            users[email] = me
            logins[email] = user.password to true
            return CloudUser(id = me.userId, email = email, fullName = user.fullName, role = user.role, permissions = user.permissions, effectivePermissions = me.effectivePermissions)
        }

        override suspend fun updateUser(userId: String, patch: UserPatch): CloudUser {
            gate()
            val u = users.values.first { it.userId == userId }
            val next = u.copy(fullName = patch.fullName ?: u.fullName, role = patch.role ?: u.role, effectivePermissions = patch.permissions ?: u.effectivePermissions)
            users[u.email] = next
            patch.active?.let { a -> logins[u.email]?.let { l -> logins[u.email] = l.first to a } }
            return CloudUser(id = userId, email = u.email, fullName = next.fullName, role = next.role, active = patch.active ?: true)
        }

        override suspend fun setPassword(userId: String, password: String) {
            gate()
            val u = users.values.first { it.userId == userId }
            logins[u.email] = password to true
        }

        override suspend fun updateShop(patch: ShopPatch) {
            gate()
            patch.reminders?.let { reminders = it }
        }
    }

    companion object {
        val ALL_PERMS = listOf(
            "products.view", "products.create", "products.edit", "products.delete", "sales.view", "sales.create", "sales.edit", "sales.delete",
            "purchases.view", "purchases.create", "purchases.edit", "purchases.delete", "trucks.view", "trucks.create", "trucks.edit", "trucks.delete",
            "customers.view", "customers.create", "customers.edit", "customers.delete", "payments.view", "payments.create", "payments.edit", "payments.delete",
            "reminders.send", "reminders.manage", "finance.view", "reports.view", "settings.edit", "users.manage",
        )

        fun manager(email: String = "m@x", shop: String = "محل") =
            MeInfo(userId = "u-$email", email = email, fullName = "مدير", role = "manager", isOwner = true, shopId = "shop", shopName = shop, effectivePermissions = ALL_PERMS)

        fun supervisor(email: String, vararg perms: String) =
            MeInfo(userId = "u-$email", email = email, fullName = email, role = "supervisor", shopId = "shop", shopName = "محل", effectivePermissions = perms.toList())
    }
}
