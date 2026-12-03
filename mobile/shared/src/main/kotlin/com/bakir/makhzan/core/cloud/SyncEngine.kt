package com.bakir.makhzan.core.cloud

import com.bakir.makhzan.core.logic.DatabaseMerger
import com.bakir.makhzan.core.logic.Tables
import com.bakir.makhzan.core.model.Database
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter

/** الجسر بين محرك المزامنة والتطبيق (AppModel في طبقة العرض). التعديلات القادمة من الخادم لا تُعلَّم «معلَّقة للرفع». */
interface SyncHost {
    val db: Database

    /** يطبّق تغييراً قادماً من الخادم (يحفظ ويُعلم الواجهات) بلا وسم السجلات للرفع. */
    suspend fun applyRemote(change: (Database) -> Database)

    /** فرق ساعة الخادم عن ساعة الجهاز (يُضاف إلى كل طابع تعديل). */
    fun setClockOffset(offsetMs: Long)

    /** هوية المستخدم وصلاحياته وإعدادات المحل بعد كل مزامنة. */
    fun setMe(identity: MeInfo)
}

data class SyncOptions(
    val deviceName: String,
    val platform: String,
    val appVersion: String,
    val nowMs: () -> Long = System::currentTimeMillis,
    val pageSize: Int = 1000,
    val pushChunk: Int = 500,
)

class SyncReport {
    var pushed = 0
    var added = 0
    var updated = 0
    var full = false
    val rejected = ArrayList<Rejection>()
    val checksumMismatch = ArrayList<String>()
    val changed: Boolean get() = added + updated > 0
}

/**
 * محرك المزامنة: يرفع التعديلات المعلَّقة ثم يسحب ما تغيّر (الأحدث يفوز)، ويتحقق من التطابق ببصمة.
 * البروتوكول والقواعد: supabase/README.md («المزامنة»).
 */
class SyncEngine(
    private val cloud: ICloud,
    private val host: SyncHost,
    val state: SyncState,
    private val store: SyncStateStore,
    private val options: SyncOptions,
) {
    private val gate = Mutex()
    private var registered = false

    /** يشغّل دورة مزامنة كاملة. يرمي [CloudException] عند فشل الاتصال أو الصلاحية. */
    suspend fun sync(forceFull: Boolean = false): SyncReport = gate.withLock { run(forceFull) }

    private suspend fun run(forceFull: Boolean): SyncReport {
        val report = SyncReport()
        val me = cloud.me()
        val access = Access(me)
        val fpChanged = state.permissionsFingerprint.isNotEmpty() && state.permissionsFingerprint != access.fingerprint
        state.me = me
        state.permissionsFingerprint = access.fingerprint
        host.setClockOffset(me.serverMs - options.nowMs())
        host.setMe(me)
        wipeInvisible(access)

        if (!registered || state.deviceCode.isEmpty()) {
            val d = cloud.registerDevice(host.db.deviceId, options.deviceName, options.platform, options.appVersion)
            state.deviceCode = d.code
            registered = true
        }

        var full = forceFull || state.cursor == null || fpChanged || state.needFull
        val forced = HashSet<String>()
        pushAll(report, forced)
        if (forced.isNotEmpty()) full = true // رُفضت تعديلات: أعد نسخة الخادم لها
        pull(access, full, forced, report)
        if (full) {
            report.full = true
            pushAll(report, HashSet()) // ما رُفع بالمطابقة الكاملة
        }
        verify(access, report)
        state.needFull = false
        state.lastSyncMs = options.nowMs()
        store.save(state)
        return report
    }

    private suspend fun wipeInvisible(access: Access) {
        val hidden = Tables.ALL.filter { !access.canSee(it) }.toSet()
        if (hidden.isEmpty()) return
        val db = host.db
        val needs = hidden.any {
            when (it) {
                Tables.PRODUCTS -> db.products.isNotEmpty()
                Tables.CUSTOMERS -> db.customers.isNotEmpty()
                Tables.TRUCKS -> db.trucks.isNotEmpty()
                Tables.TRANSACTIONS -> db.transactions.isNotEmpty()
                Tables.PAYMENTS -> db.payments.isNotEmpty()
                else -> db.messages.isNotEmpty()
            }
        }
        if (!needs) return
        host.applyRemote { d ->
            d.copy(
                products = if (Tables.PRODUCTS in hidden) emptyList() else d.products,
                customers = if (Tables.CUSTOMERS in hidden) emptyList() else d.customers,
                trucks = if (Tables.TRUCKS in hidden) emptyList() else d.trucks,
                transactions = if (Tables.TRANSACTIONS in hidden) emptyList() else d.transactions,
                payments = if (Tables.PAYMENTS in hidden) emptyList() else d.payments,
                messages = if (Tables.MESSAGES in hidden) emptyList() else d.messages,
            )
        }
        hidden.forEach(state::clearTable)
    }

    // ------------------------------------------------------------------------------------------ الرفع
    private data class Sent(val table: String, val id: String, val stamp: Long)

    private suspend fun pushAll(report: SyncReport, forced: MutableSet<String>) {
        while (true) {
            val (chunk, sent) = buildChunk()
            if (sent.isEmpty()) return
            val res = cloud.push(host.db.deviceId, chunk)
            val rejected = res.rejected.associateBy { it.table + "/" + it.id }
            var progress = false
            val db = host.db
            for (s in sent) {
                val key = s.table + "/" + s.id
                val rj = rejected[key]
                if (rj != null) {
                    val attempts = (state.attempts[key] ?: 0) + 1
                    if (rj.code == "missing_reference" && attempts < 3) {
                        state.attempts[key] = attempts // قد يصل الأب لاحقاً
                        continue
                    }
                    state.clearDirty(s.table, s.id)
                    forced += key
                    report.rejected += rj
                    progress = true
                    continue
                }
                // لا نمسح العلامة إن تعدّل السجل أثناء الرفع
                if (currentStamp(db, s.table, s.id) != s.stamp) continue
                state.clearDirty(s.table, s.id)
                report.pushed++
                progress = true
            }
            synchronized(state.lock) { state.rejections = (state.rejections + report.rejected).takeLast(50).toMutableList() }
            store.save(state)
            if (!progress) return
        }
    }

    private fun buildChunk(): Pair<Database, List<Sent>> {
        val db = host.db
        val dirty = state.snapshotDirty()
        val sent = ArrayList<Sent>()
        var budget = options.pushChunk
        fun <T> take(table: String, rows: List<T>, id: (T) -> String, stamp: (T) -> Long): List<T> {
            val ids = dirty[table] ?: return emptyList()
            val byId = rows.associateBy(id)
            val result = ArrayList<T>()
            for (i in ids) {
                val row = byId[i]
                if (row == null) {
                    state.clearDirty(table, i) // لم يعد موجوداً محلياً
                    continue
                }
                if (budget <= 0) break
                result += row
                sent += Sent(table, i, stamp(row))
                budget--
            }
            return result
        }
        val chunk = Database(
            products = take(Tables.PRODUCTS, db.products, { it.id }, { it.updatedAt }),
            customers = take(Tables.CUSTOMERS, db.customers, { it.id }, { it.updatedAt }),
            trucks = take(Tables.TRUCKS, db.trucks, { it.id }, { it.updatedAt }),
            transactions = take(Tables.TRANSACTIONS, db.transactions, { it.id }, { it.updatedAt }),
            payments = take(Tables.PAYMENTS, db.payments, { it.id }, { it.updatedAt }),
            messages = take(Tables.MESSAGES, db.messages, { it.id }, { it.updatedAt }),
        )
        return chunk to sent
    }

    private fun currentStamp(db: Database, table: String, id: String): Long = when (table) {
        Tables.PRODUCTS -> db.products.firstOrNull { it.id == id }?.updatedAt
        Tables.CUSTOMERS -> db.customers.firstOrNull { it.id == id }?.updatedAt
        Tables.TRUCKS -> db.trucks.firstOrNull { it.id == id }?.updatedAt
        Tables.TRANSACTIONS -> db.transactions.firstOrNull { it.id == id }?.updatedAt
        Tables.PAYMENTS -> db.payments.firstOrNull { it.id == id }?.updatedAt
        else -> db.messages.firstOrNull { it.id == id }?.updatedAt
    } ?: -1

    // ------------------------------------------------------------------------------------------ السحب
    private fun minusOverlap(cursor: String?): String? {
        if (cursor == null) return null
        return try {
            OffsetDateTime.parse(cursor).minusMinutes(5).format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSSSSxxx"))
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun pull(access: Access, full: Boolean, forced: Set<String>, report: SyncReport) {
        var since: String? = if (full) null else minusOverlap(state.cursor)
        var lastServerTime: String? = null
        val seen: Map<String, HashMap<String, Long>>? = if (full) Tables.ALL.associateWith { HashMap() } else null
        do {
            val page = cloud.pull(since, options.pageSize)
            var merged: com.bakir.makhzan.core.logic.MergeResult? = null
            host.applyRemote { d ->
                val m = DatabaseMerger.merge(d, page.data) { t, id -> "$t/$id" in forced }
                merged = m
                m.database
            }
            report.added += merged?.added ?: 0
            report.updated += merged?.updated ?: 0
            if (seen != null) {
                page.data.products.forEach { seen.getValue(Tables.PRODUCTS)[it.id] = it.updatedAt }
                page.data.customers.forEach { seen.getValue(Tables.CUSTOMERS)[it.id] = it.updatedAt }
                page.data.trucks.forEach { seen.getValue(Tables.TRUCKS)[it.id] = it.updatedAt }
                page.data.transactions.forEach { seen.getValue(Tables.TRANSACTIONS)[it.id] = it.updatedAt }
                page.data.payments.forEach { seen.getValue(Tables.PAYMENTS)[it.id] = it.updatedAt }
                page.data.messages.forEach { seen.getValue(Tables.MESSAGES)[it.id] = it.updatedAt }
            }
            lastServerTime = page.serverTime
            since = if (page.hasMore) page.nextSince else null
        } while (since != null)
        state.cursor = lastServerTime
        if (seen != null) reconcile(access, seen, forced)
    }

    /** بعد سحب كامل: ما ليس على الخادم أو أحدث منه محلياً يُعلَّم للرفع، وما رفضه الخادم ولا نسخة له يُزال محلياً. */
    private suspend fun reconcile(access: Access, seen: Map<String, Map<String, Long>>, forced: Set<String>) {
        val db = host.db
        fun <T> mark(table: String, rows: List<T>, id: (T) -> String, stamp: (T) -> Long) {
            if (!access.canSee(table)) return
            for (r in rows) {
                if ("$table/${id(r)}" in forced) continue
                val server = seen.getValue(table)[id(r)]
                if (server == null || stamp(r) > server) state.markDirty(table, id(r))
            }
        }
        mark(Tables.PRODUCTS, db.products, { it.id }, { it.updatedAt })
        mark(Tables.CUSTOMERS, db.customers, { it.id }, { it.updatedAt })
        mark(Tables.TRUCKS, db.trucks, { it.id }, { it.updatedAt })
        mark(Tables.TRANSACTIONS, db.transactions, { it.id }, { it.updatedAt })
        mark(Tables.PAYMENTS, db.payments, { it.id }, { it.updatedAt })
        mark(Tables.MESSAGES, db.messages, { it.id }, { it.updatedAt })

        val gone = forced.filter { k ->
            val i = k.indexOf('/')
            !seen.getValue(k.substring(0, i)).containsKey(k.substring(i + 1))
        }.toSet()
        if (gone.isNotEmpty()) {
            host.applyRemote { d ->
                d.copy(
                    products = d.products.filter { Tables.PRODUCTS + "/" + it.id !in gone },
                    customers = d.customers.filter { Tables.CUSTOMERS + "/" + it.id !in gone },
                    trucks = d.trucks.filter { Tables.TRUCKS + "/" + it.id !in gone },
                    transactions = d.transactions.filter { Tables.TRANSACTIONS + "/" + it.id !in gone },
                    payments = d.payments.filter { Tables.PAYMENTS + "/" + it.id !in gone },
                    messages = d.messages.filter { Tables.MESSAGES + "/" + it.id !in gone },
                )
            }
        }
    }

    // ------------------------------------------------------------------------------------------ التحقق
    private suspend fun verify(access: Access, report: SyncReport) {
        if (state.pendingCount > 0) return
        var bad = mismatches(access)
        if (bad.isEmpty()) return
        // قد يكون جهاز آخر رفع للتو: اسحب تزايدياً ثم أعد الفحص، وإلا فسحب كامل مرة واحدة
        pull(access, false, emptySet(), report)
        bad = mismatches(access)
        if (bad.isEmpty()) return
        if (!report.full) {
            report.full = true
            pull(access, true, emptySet(), report)
            pushAll(report, HashSet())
            bad = mismatches(access)
        }
        report.checksumMismatch += bad
    }

    private suspend fun mismatches(access: Access): List<String> {
        val stats = cloud.stats()
        val db = host.db
        return Tables.ALL.filter { t -> access.canSee(t) && stats.tables[t]?.let { it.checksum != Checksums.forTable(db, t) } == true }
    }
}
