package com.bakir.makhzan.core.cloud

import com.bakir.makhzan.core.logic.Tables
import com.bakir.makhzan.core.model.Customer
import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.OutboundMessage
import com.bakir.makhzan.core.model.Payment
import com.bakir.makhzan.core.model.Product
import com.bakir.makhzan.core.model.Transaction
import com.bakir.makhzan.core.model.Truck
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.IOException
import java.math.BigDecimal
import java.net.HttpURLConnection

data class HttpResult(val status: Int, val body: String)

/** نقل HTTP قابل للاستبدال في الاختبارات. يرمي [IOException] عند انقطاع الاتصال. */
interface HttpTransport {
    suspend fun execute(method: String, url: String, headers: Map<String, String>, body: String?): HttpResult
}

/** تنفيذ حقيقي عبر HttpURLConnection (يعمل على أندرويد وJVM). */
class UrlConnectionTransport(private val timeoutMs: Int = 30_000) : HttpTransport {
    override suspend fun execute(method: String, url: String, headers: Map<String, String>, body: String?): HttpResult =
        withContext(Dispatchers.IO) {
            val c = java.net.URI(url).toURL().openConnection() as HttpURLConnection
            try {
                c.requestMethod = method
                c.connectTimeout = timeoutMs
                c.readTimeout = timeoutMs
                headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
                if (body != null) {
                    c.doOutput = true
                    c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
                val status = c.responseCode
                val stream = if (status >= 400) c.errorStream else c.inputStream
                HttpResult(status, stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: "")
            } finally {
                c.disconnect()
            }
        }
}

/**
 * عميل Supabase عبر HTTP: الدخول (Auth)، دوال RPC (`/rest/v1/rpc`)، ودالة Edge للمستخدمين.
 * يجدّد التوكن تلقائياً (قبل انتهائه أو عند 401 مرة واحدة)، ويحوّل الأخطاء إلى [CloudException].
 * العقد موثَّق في supabase/README.md.
 */
class SupabaseCloud(
    private val http: HttpTransport,
    private val config: CloudConfig,
    private val sessions: SessionStore,
    private val nowMs: () -> Long = System::currentTimeMillis,
) : ICloud, ICloudAuth {
    private val refreshLock = Mutex()
    private var session: SessionInfo? = sessions.load()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    override val hasSession: Boolean get() = session != null
    override val currentEmail: String? get() = session?.email

    // ------------------------------------------------------------------------------------------ الدخول
    override suspend fun login(login: String, password: String): SessionInfo {
        val body = buildJsonObject { put("email", CloudConfig.loginEmail(login)); put("password", password) }
        val res = raw("POST", "/auth/v1/token?grant_type=password", body, null)
        if (res.status !in 200..299) {
            val code = field(res.body, "error_code") ?: field(res.body, "code")
            if (code == "user_banned") throw CloudException(CloudErrorKind.AccountDisabled, "user banned", code, res.status)
            throw if (res.status == 400 || res.status == 401) {
                CloudException(CloudErrorKind.BadCredentials, field(res.body, "msg") ?: "invalid credentials", code, res.status)
            } else {
                map(res.status, res.body)
            }
        }
        val s = parseSession(res.body)
        session = s
        sessions.save(s)
        return s
    }

    override suspend fun logout() {
        session = null
        sessions.clear()
    }

    private fun parseSession(text: String): SessionInfo {
        val r = json.parseToJsonElement(text).jsonObject
        val user = r["user"] as? JsonObject
        val expiresIn = r["expires_in"]?.jsonPrimitive?.longOrNull ?: 3600L
        return SessionInfo(
            r.getValue("access_token").jsonPrimitive.content,
            r.getValue("refresh_token").jsonPrimitive.content,
            nowMs() + expiresIn * 1000,
            user?.get("id")?.jsonPrimitive?.contentOrNull ?: "",
            user?.get("email")?.jsonPrimitive?.contentOrNull ?: "",
        )
    }

    private suspend fun token(forceRefresh: Boolean): String {
        val s = session ?: throw CloudException(CloudErrorKind.Unauthorized, "no session")
        if (!forceRefresh && s.expiresAtMs - nowMs() > 60_000) return s.accessToken
        return refreshLock.withLock {
            val cur = session ?: throw CloudException(CloudErrorKind.Unauthorized, "no session")
            if (!forceRefresh && cur.expiresAtMs - nowMs() > 60_000) return@withLock cur.accessToken // جدّدها طلب آخر للتو
            val res = raw("POST", "/auth/v1/token?grant_type=refresh_token", buildJsonObject { put("refresh_token", cur.refreshToken) }, null)
            if (res.status !in 200..299) {
                if (res.status in 400..499) {
                    session = null
                    sessions.clear()
                    val code = field(res.body, "error_code")
                    throw CloudException(
                        if (code == "user_banned") CloudErrorKind.AccountDisabled else CloudErrorKind.Unauthorized,
                        "refresh failed", code, res.status,
                    )
                }
                throw map(res.status, res.body)
            }
            val ns = parseSession(res.body)
            session = ns
            sessions.save(ns)
            ns.accessToken
        }
    }

    // ------------------------------------------------------------------------------------------ النقل
    private suspend fun raw(method: String, path: String, body: JsonElement?, bearer: String?): HttpResult {
        val headers = HashMap<String, String>()
        headers["apikey"] = config.key
        if (path == "/rest/v1/rpc/api_register_device") {
            headers["X-Makhzan-Date"] = java.time.Instant.ofEpochMilli(nowMs())
                .atOffset(java.time.ZoneOffset.ofHours(3)).toLocalDate().toString()
        }
        if (bearer != null) headers["Authorization"] = "Bearer $bearer"
        if (body != null) headers["Content-Type"] = "application/json"
        return try {
            http.execute(method, config.url.trimEnd('/') + path, headers, body?.toString())
        } catch (e: IOException) {
            throw CloudException(CloudErrorKind.Network, e.message ?: "network", null, 0, e)
        }
    }

    /** طلب موثَّق: يجدّد التوكن عند 401 ويعيد المحاولة مرة واحدة. */
    private suspend fun authed(method: String, path: String, body: JsonElement?): HttpResult {
        var attempt = 0
        while (true) {
            val res = raw(method, path, body, token(forceRefresh = attempt > 0))
            // رفض من قاعدة البيانات (SQLSTATE 42501) وليس من بوابة الـJWT: لا إعادة
            if (res.status == 401 && attempt == 0 && field(res.body, "code") != "42501") {
                attempt++
                continue
            }
            return res
        }
    }

    private suspend fun rpc(name: String, args: JsonObject = JsonObject(emptyMap())): JsonElement {
        val res = authed("POST", "/rest/v1/rpc/$name", args)
        if (res.status !in 200..299) throw map(res.status, res.body)
        return if (res.body.isBlank()) JsonNull else json.parseToJsonElement(res.body)
    }

    private suspend fun edge(function: String, body: JsonObject): JsonObject {
        val res = authed("POST", "/functions/v1/$function", body)
        val root = try {
            json.parseToJsonElement(res.body).jsonObject
        } catch (e: Exception) {
            throw map(res.status, res.body)
        }
        if (res.status in 200..299 && root["ok"]?.jsonPrimitive?.booleanOrNull == true) return root
        val err = root["error"] as? JsonObject
        val code = err?.get("code")?.jsonPrimitive?.contentOrNull
        val msg = err?.get("message")?.jsonPrimitive?.contentOrNull ?: res.body
        throw when (code) {
            "unauthenticated" -> CloudException(CloudErrorKind.Unauthorized, msg, code, res.status)
            "forbidden" -> CloudException(CloudErrorKind.Forbidden, msg, code, res.status)
            "email_exists", "conflict" -> CloudException(CloudErrorKind.Conflict, msg, code, res.status)
            "invalid", "auth_error", "not_found" -> CloudException(CloudErrorKind.Invalid, msg, code, res.status)
            else -> CloudException(CloudErrorKind.Server, msg, code, res.status)
        }
    }

    private fun field(text: String, name: String): String? = try {
        (json.parseToJsonElement(text) as? JsonObject)?.get(name)?.jsonPrimitive?.contentOrNull
    } catch (_: Exception) {
        null
    }

    /** خطأ PostgREST/البوابة ← [CloudException] (الجدول في supabase/README.md). */
    private fun map(status: Int, text: String): CloudException {
        val code = field(text, "code")
        val msg = field(text, "message") ?: field(text, "msg") ?: text
        if (code == "42501" || status == 401 || status == 403) {
            return when {
                "account_disabled" in msg || "not_a_member" in msg -> CloudException(CloudErrorKind.AccountDisabled, msg, code, status)
                "permission_denied" in msg -> CloudException(CloudErrorKind.Forbidden, msg, code, status)
                else -> CloudException(CloudErrorKind.Unauthorized, msg, code, status)
            }
        }
        return when (status) {
            400 -> CloudException(CloudErrorKind.Invalid, msg, code, status)
            409 -> CloudException(CloudErrorKind.Conflict, msg, code, status)
            else -> CloudException(CloudErrorKind.Server, msg, code, status)
        }
    }

    // ------------------------------------------------------------------------------------------ الواجهة
    override suspend fun syncBookings(pending: List<com.bakir.makhzan.core.model.Booking>): List<com.bakir.makhzan.core.model.Booking> {
        val serializer = ListSerializer(com.bakir.makhzan.core.model.Booking.serializer())
        val codec = com.bakir.makhzan.core.storage.MakhzanJson.format
        return codec.decodeFromJsonElement(serializer, rpc("api_bookings_sync",buildJsonObject { put("p_items",codec.encodeToJsonElement(serializer,pending)) }))
    }
    private fun readLimit(r:JsonObject):StockLimit? {
        val value=r["stock_limit"]?.jsonPrimitive?.intOrNull ?: return null
        return StockLimit(value,r["stock_revision"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L)
    }
    override suspend fun setStockLimit(limit:Int):StockLimit =
        requireNotNull(readLimit(rpc("api_set_stock_limit",buildJsonObject{put("p_limit",limit)}).jsonObject))

    override suspend fun teamInbox(after: String?): ChatInbox {
        val r = rpc("api_chat_inbox", buildJsonObject { put("p_after", after) }).jsonObject
        return ChatInbox(r.str("cursor"), r.getValue("items").jsonArray.map {
            val o = it.jsonObject
            ChatInboxMessage(o.str("id"), o.str("sender"), o.str("name"), o.getValue("group").jsonPrimitive.booleanOrNull ?: false,o.str("booking_id"),o.str("booking_kind"),o.str("summary"),o.str("stock_product_id"))
        }, readLimit(r))
    }
    override suspend fun teamMembers(): List<TeamMember> = rpc("api_chat_members").jsonArray.map {
        val o = it.jsonObject; TeamMember(o.str("id"), o.str("name"), o.str("role"))
    }
    override suspend fun teamMessages(peer: String?, before: String?): List<TeamMessage> =
        rpc("api_chat_read", buildJsonObject { put("p_peer", peer); put("p_before", before) }).jsonArray.map {
            val o = it.jsonObject; TeamMessage(o.str("id"), o.str("sender"), o.str("name"), o.str("body"), o.str("at"), o.str("cursor"),false,o.str("booking_id"),o.str("booking_kind"))
        }
    override suspend fun sendTeamMessage(id: String, peer: String?, body: String) {
        rpc("api_chat_send", buildJsonObject { put("p_id", id); put("p_peer", peer); put("p_body", body) })
    }
    override suspend fun activityFeed(before: Long?): List<ActivityEntry> =
        rpc("api_activity_feed", buildJsonObject { put("p_before", before) }).jsonArray.map {
            val o = it.jsonObject; ActivityEntry(o.str("id"), o.str("actor_name"), o.str("at"), o.str("table"), o.str("op"), o.str("label"),
                o.str("row_id"), o.str("customer_id"), o.str("truck_id"), o.str("headline"), o.str("detail"))
        }

    override suspend fun me(): MeInfo {
        val r = rpc("api_me").jsonObject
        val u = r.getValue("user").jsonObject
        val s = r.getValue("shop").jsonObject
        val st = s.getValue("settings").jsonObject
        val rem = st.getValue("reminders").jsonObject
        val rec = st.getValue("receipt").jsonObject
        return MeInfo(
            userId = u.str("id"), email = u.str("email"), fullName = u.str("full_name"), phone = u.str("phone"),
            role = u.str("role"), preset = u.str("preset"), isOwner = (u["is_owner"] as? JsonPrimitive)?.booleanOrNull,
            effectivePermissions = u.strings("effective_permissions"),
            shopId = s.str("id"), shopName = s.str("name"), shopPhone = s.str("phone"), shopAddress = s.str("address"),
            timezone = s.str("timezone"),
            reminders = ReminderSettings(
                rem.bool("enabled"), rem.bool("auto_send"), rem.dec("min_balance"), rem.dec("min_days").toInt(),
                rem.dec("repeat_every_days").toInt(), rem.dec("hour_local").toInt(), rem.str("template"), rem.str("statement_template"), rem.str("days_template"),
            ),
            receipt = ReceiptSettings(rec.str("footer"), rec.bool("show_balance")),
            serverMs = r.getValue("server_ms").jsonPrimitive.long,
            minClientVersion = (r["config"] as? JsonObject)?.get("min_client_version")?.jsonPrimitive?.contentOrNull ?: "0.0.0",
        )
    }

    override suspend fun registerDevice(deviceId: String, name: String, platform: String, appVersion: String): DeviceInfo {
        val r = rpc(
            "api_register_device",
            buildJsonObject { put("p_device_id", deviceId); put("p_name", name); put("p_platform", platform); put("p_app_version", appVersion) },
        ).jsonObject
        return DeviceInfo(r.str("device_id"), r.str("code"))
    }

    override suspend fun pull(since: String?, limit: Int): PullPage {
        val r = rpc("api_sync_pull", buildJsonObject { put("p_since", since); put("p_limit", limit) }).jsonObject
        fun <T> rows(key: String, ser: kotlinx.serialization.KSerializer<T>): List<T> =
            (r[key] as? JsonArray)?.let { CloudJson.format.decodeFromJsonElement(ListSerializer(ser), it) } ?: emptyList()
        val data = Database(
            products = rows(Tables.PRODUCTS, Product.serializer()),
            customers = rows(Tables.CUSTOMERS, Customer.serializer()),
            trucks = rows(Tables.TRUCKS, Truck.serializer()),
            transactions = rows(Tables.TRANSACTIONS, Transaction.serializer()),
            payments = rows(Tables.PAYMENTS, Payment.serializer()),
            messages = rows(Tables.MESSAGES, OutboundMessage.serializer()),
        )
        val next = (r["next_since"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
        return PullPage(r.str("server_time"), r.bool("has_more"), next, data)
    }

    override suspend fun push(deviceId: String, changes: Database): PushResult {
        val ch = buildJsonObject {
            put("device_id", deviceId)
            fun <T> put(key: String, rows: List<T>, ser: kotlinx.serialization.KSerializer<T>) {
                if (rows.isNotEmpty()) put(key, CloudJson.format.encodeToJsonElement(ListSerializer(ser), rows))
            }
            put(Tables.PRODUCTS, changes.products, Product.serializer())
            put(Tables.CUSTOMERS, changes.customers, Customer.serializer())
            put(Tables.TRUCKS, changes.trucks, Truck.serializer())
            put(Tables.TRANSACTIONS, changes.transactions, Transaction.serializer())
            put(Tables.PAYMENTS, changes.payments, Payment.serializer())
            put(Tables.MESSAGES, changes.messages, OutboundMessage.serializer())
        }
        val r = rpc("api_sync_push", buildJsonObject { put("p_changes", ch) }).jsonObject
        fun counts(key: String) = r.getValue(key).jsonObject.mapValues { it.value.jsonPrimitive.int }
        val rejected = r.getValue("rejected").jsonArray.map {
            val o = it.jsonObject
            Rejection(o.str("table"), o.str("id"), o.str("code"), o.str("message"), (o["constraint"] as? JsonPrimitive)?.takeIf { c -> c !is JsonNull }?.contentOrNull)
        }
        return PushResult(counts("applied"), counts("skipped"), rejected)
    }

    override suspend fun stats(): StatsInfo {
        val r = rpc("api_stats").jsonObject
        val tables = r.getValue("tables").jsonObject.mapValues {
            val o = it.value.jsonObject
            TableStats(o.getValue("total").jsonPrimitive.int, o.getValue("active").jsonPrimitive.int, o.str("checksum"))
        }
        fun optInt(k: String) = (r[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.intOrNull
        return StatsInfo(tables, optInt("negative_stock_products"), optInt("queued_reminders"))
    }

    override suspend fun generateReminders(ignoreRepeat: Boolean): Int =
        rpc("api_generate_reminders_now", buildJsonObject { put("p_ignore_repeat", ignoreRepeat) }).jsonObject.getValue("created").jsonPrimitive.int

    override suspend fun listUsers(): List<CloudUser> = rpc("api_list_users").jsonArray.map { parseUser(it.jsonObject) }

    override suspend fun catalog(): PermissionCatalog {
        val r = rpc("api_permission_catalog").jsonObject
        val groups = r.getValue("groups").jsonArray.map { g ->
            val o = g.jsonObject
            PermissionGroup(o.str("key"), fixWording(o.str("label")), o.getValue("permissions").jsonArray.map { PermissionItem(it.jsonObject.str("key"), it.jsonObject.str("label")) })
        }
        val presets = r.getValue("presets").jsonArray.map { PermissionPreset(it.jsonObject.str("key"), fixWording(it.jsonObject.str("label")), it.jsonObject.strings("permissions")) }
        return PermissionCatalog(groups, presets)
    }

    override suspend fun createUser(user: NewUser): CloudUser {
        val body = buildJsonObject {
            put("action", "create")
            put(if ('@' in user.login) "email" else "username", user.login.trim().lowercase())
            put("password", user.password)
            put("full_name", user.fullName)
            put("role", user.role)
            put("permissions", JsonArray(user.permissions.map { JsonPrimitive(it) }))
            put("phone", user.phone)
            user.preset?.let { put("preset", it) }
        }
        return parseUser(edge("admin-users", body).getValue("user").jsonObject)
    }

    override suspend fun updateUser(userId: String, patch: UserPatch): CloudUser {
        val body = buildJsonObject {
            put("action", "update")
            put("user_id", userId)
            patch.fullName?.let { put("full_name", it) }
            patch.phone?.let { put("phone", it) }
            patch.role?.let { put("role", it) }
            patch.permissions?.let { p -> put("permissions", JsonArray(p.map { JsonPrimitive(it) })) }
            patch.preset?.let { put("preset", it) }
            patch.active?.let { put("active", it) }
        }
        return parseUser(edge("admin-users", body).getValue("user").jsonObject)
    }

    override suspend fun setPassword(userId: String, password: String) {
        edge("admin-users", buildJsonObject { put("action", "set_password"); put("user_id", userId); put("password", password) })
    }

    override suspend fun updateShop(patch: ShopPatch) {
        val p = buildJsonObject {
            patch.reminders?.let { r ->
                put(
                    "reminders",
                    buildJsonObject {
                        put("enabled", r.enabled); put("auto_send", r.autoSend)
                        put("min_balance", JsonPrimitive(r.minBalance)); put("min_days", r.minDays)
                        put("repeat_every_days", r.repeatEveryDays); put("hour_local", r.hourLocal); put("template", r.template); put("statement_template",r.statementTemplate); put("days_template",r.daysTemplate)
                    },
                )
            }
            patch.receipt?.let { c -> put("receipt", buildJsonObject { put("footer", c.footer); put("show_balance", c.showBalance) }) }
        }
        rpc("api_update_shop", buildJsonObject { put("p_patch", p) })
    }

    // ------------------------------------------------------------------------------------------ تحليل
    private fun JsonObject.str(k: String): String = (get(k) as? JsonPrimitive)?.takeIf { it.isString }?.content ?: ""
    private fun JsonObject.bool(k: String): Boolean = (get(k) as? JsonPrimitive)?.booleanOrNull ?: false
    private fun JsonObject.dec(k: String): BigDecimal = (get(k) as? JsonPrimitive)?.takeIf { !it.isString && it !is JsonNull }?.content?.toBigDecimalOrNull() ?: BigDecimal.ZERO
    private fun JsonObject.strings(k: String): List<String> = (get(k) as? JsonArray)?.map { it.jsonPrimitive.content } ?: emptyList()

    private fun parseUser(u: JsonObject) = CloudUser(
        id = u.str("id"), email = u.str("email"), fullName = u.str("full_name"), phone = u.str("phone"),
        role = u.str("role"), preset = u.str("preset"), permissions = u.strings("permissions"),
        effectivePermissions = u.strings("effective_permissions"),
        active = (u["active"] as? JsonPrimitive)?.booleanOrNull != false,
        lastSignInAt = (u["last_sign_in_at"] as? JsonPrimitive)?.takeIf { it.isString }?.content,
        devices = (u["devices"] as? JsonPrimitive)?.intOrNull ?: 0,
    )
}
