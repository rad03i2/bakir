package com.bakir.makhzan.core.cloud

import com.bakir.makhzan.core.logic.Tables
import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.storage.MakhzanJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID

/**
 * حالة المزامنة على هذا الجهاز (تُحفظ في sync.json): مؤشر السحب، السجلات المعلَّقة للرفع، رمز الجهاز، وآخر هوية معروفة
 * (لتبقى الصلاحيات معروفة دون اتصال). كل الدوال آمنة للاستدعاء من أكثر من مجرى.
 */
@Serializable
class SyncState {
    @Transient
    val lock = Any()

    var cursor: String? = null

    /** رمز الجهاز من الخادم (A..Z) لترقيم الوصولات. */
    var deviceCode: String = ""
    var receiptSeq: Int = 0
    var permissionsFingerprint: String = ""
    var me: MeInfo? = null
    var lastSyncMs: Long = 0
    var needFull: Boolean = false

    /** جدول ← معرّفات سجلات تغيّرت محلياً ولم تُرفع بعد. */
    var dirty: MutableMap<String, MutableList<String>> = HashMap()

    /** محاولات «مرجع مفقود» لكل «جدول/معرّف» (بعد 3 تُعدّ مرفوضة). */
    var attempts: MutableMap<String, Int> = HashMap()

    /** آخر ما رفضه الخادم (للعرض للمستخدم). */
    var rejections: MutableList<Rejection> = ArrayList()

    val pendingCount: Int get() = synchronized(lock) { dirty.values.sumOf { it.size } }

    fun markDirty(table: String, id: String) = synchronized(lock) {
        val list = dirty.getOrPut(table) { ArrayList() }
        if (id !in list) list.add(id)
    }

    fun clearDirty(table: String, id: String) = synchronized(lock) {
        dirty[table]?.let {
            it.remove(id)
            if (it.isEmpty()) dirty.remove(table)
        }
        attempts.remove("$table/$id")
    }

    fun clearTable(table: String) = synchronized(lock) { dirty.remove(table); Unit }

    /** يقارن نسختين ويعلّم كل سجل جديد أو متغيّر (السجلات غير قابلة للتعديل فالمقارنة بالقيمة). */
    fun markDiff(before: Database, after: Database) {
        diff(Tables.PRODUCTS, before.products, after.products) { it.id }
        diff(Tables.CUSTOMERS, before.customers, after.customers) { it.id }
        diff(Tables.TRUCKS, before.trucks, after.trucks) { it.id }
        diff(Tables.TRANSACTIONS, before.transactions, after.transactions) { it.id }
        diff(Tables.PAYMENTS, before.payments, after.payments) { it.id }
        diff(Tables.MESSAGES, before.messages, after.messages) { it.id }
    }

    private fun <T> diff(table: String, before: List<T>, after: List<T>, id: (T) -> String) {
        if (before === after) return
        val old = HashMap<String, T>(before.size)
        for (x in before) old[id(x)] = x
        for (x in after) {
            val prev = old[id(x)]
            if (prev == null || prev != x) markDirty(table, id(x))
        }
    }

    fun snapshotDirty(): Map<String, List<String>> = synchronized(lock) { dirty.mapValues { it.value.toList() } }

    /** يصفّر كل شيء (عند الخروج من الحساب). */
    fun reset() = synchronized(lock) {
        cursor = null; deviceCode = ""; receiptSeq = 0; permissionsFingerprint = ""; me = null
        lastSyncMs = 0; needFull = false; dirty.clear(); attempts.clear(); rejections.clear()
    }
}

interface SyncStateStore {
    fun load(): SyncState
    fun save(state: SyncState)
}

class MemorySyncStateStore : SyncStateStore {
    private var json: String? = null
    override fun load(): SyncState = json?.let { MakhzanJson.format.decodeFromString(SyncState.serializer(), it) } ?: SyncState()
    override fun save(state: SyncState) {
        json = synchronized(state.lock) { MakhzanJson.format.encodeToString(SyncState.serializer(), state) }
    }
}

/** sync.json بجانب data.json، بكتابة ذرّية. ملف تالف = حالة جديدة (تُعاد مزامنة كاملة). */
class FileSyncStateStore(private val directory: File) : SyncStateStore {
    private val io = Any()
    val file: File get() = File(directory, "sync.json")

    override fun load(): SyncState = synchronized(io) {
        try {
            if (file.exists()) MakhzanJson.format.decodeFromString(SyncState.serializer(), file.readText(Charsets.UTF_8)) else SyncState()
        } catch (_: Exception) {
            SyncState().also { it.needFull = true }
        }
    }

    override fun save(state: SyncState) {
        val json = synchronized(state.lock) { MakhzanJson.format.encodeToString(SyncState.serializer(), state) }
        synchronized(io) {
            directory.mkdirs()
            val tmp = File(directory, "sync-${UUID.randomUUID()}.tmp")
            try {
                tmp.writeText(json, Charsets.UTF_8)
                try {
                    Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            } catch (_: IOException) {
                // فشل حفظ حالة المزامنة لا يُفشل العمل؛ تُعاد المطابقة عند التشغيل التالي
            } finally {
                tmp.delete()
            }
        }
    }
}

/** أرقام الوصولات: «رمز-الجهاز-0001». العدّاد محلي لكل جهاز فلا يتعارض بين الأجهزة. */
object ReceiptNumbers {
    fun next(db: Database, state: SyncState): String {
        val code = state.deviceCode.ifEmpty { "L" }
        val prefix = "$code-"
        var max = 0
        for (no in db.transactions.map { it.receiptNo } + db.payments.map { it.receiptNo }) {
            if (no.startsWith(prefix)) no.substring(prefix.length).toIntOrNull()?.let { if (it > max) max = it }
        }
        return synchronized(state.lock) {
            state.receiptSeq = maxOf(state.receiptSeq, max) + 1
            "$prefix${state.receiptSeq.toString().padStart(4, '0')}"
        }
    }
}

/** بصمة تحقق من تطابق النسخة المحلية مع الخادم (مطابقة لـ api_stats): md5 لـ «id:updated_at:t|f» مرتَّبة بالمعرّف. */
object Checksums {
    data class Row(val id: String, val updatedAt: Long, val deleted: Boolean)

    fun of(rows: List<Row>): String {
        val text = rows.sortedBy { it.id }.joinToString(",") { "${it.id}:${it.updatedAt}:${if (it.deleted) 't' else 'f'}" }
        return MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    fun forTable(db: Database, table: String): String = when (table) {
        Tables.PRODUCTS -> of(db.products.map { Row(it.id, it.updatedAt, it.deleted) })
        Tables.CUSTOMERS -> of(db.customers.map { Row(it.id, it.updatedAt, it.deleted) })
        Tables.TRUCKS -> of(db.trucks.map { Row(it.id, it.updatedAt, it.deleted) })
        Tables.TRANSACTIONS -> of(db.transactions.map { Row(it.id, it.updatedAt, it.deleted) })
        Tables.PAYMENTS -> of(db.payments.map { Row(it.id, it.updatedAt, it.deleted) })
        Tables.MESSAGES -> of(db.messages.map { Row(it.id, it.updatedAt, it.deleted) })
        else -> ""
    }
}
