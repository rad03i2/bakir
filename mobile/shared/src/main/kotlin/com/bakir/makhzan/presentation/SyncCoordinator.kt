package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.cloud.CloudErrorKind
import com.bakir.makhzan.core.cloud.CloudException
import com.bakir.makhzan.core.cloud.SyncEngine
import com.bakir.makhzan.core.cloud.SyncReport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class SyncStatus { Idle, Syncing, Offline, Error }

/** حالة المزامنة للعرض (شريط الحالة في «المزيد» وأيقونة الرأس). */
data class SyncUi(val status: SyncStatus = SyncStatus.Idle, val pending: Int = 0, val lastSyncMs: Long = 0, val error: String? = null) {
    /** اسم أيقونة Phosphor المناسبة للحالة. */
    val icon: String
        get() = when (status) {
            SyncStatus.Syncing -> "arrows-clockwise"
            SyncStatus.Offline -> "cloud-slash"
            SyncStatus.Error -> "warning-circle"
            SyncStatus.Idle -> if (pending > 0) "cloud-arrow-up" else "cloud-check"
        }

    val statusText: String
        get() = when (status) {
            SyncStatus.Syncing -> "جارٍ المزامنة…"
            SyncStatus.Offline -> if (pending > 0) "غير متصل — ${Display.num(BigDecimal(pending))} تعديل سيُرفع عند عودة الاتصال" else "غير متصل — تعمل على نسخة هذا الجهاز"
            SyncStatus.Error -> error ?: "تعذّرت المزامنة"
            SyncStatus.Idle -> if (pending > 0) "${Display.num(BigDecimal(pending))} تعديل بانتظار الرفع" else "متزامن مع السحابة"
        }

    fun lastSyncText(zone: ZoneId = ZoneId.systemDefault()): String =
        if (lastSyncMs == 0L) "لم تتم مزامنة بعد"
        else DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US).format(Instant.ofEpochMilli(lastSyncMs).atZone(zone))
}

/**
 * يشغّل المزامنة تلقائياً: عند كل تعديل محلي (بتأخير قصير لتجميع التعديلات)، ودورياً، وعند الطلب. أخطاء الشبكة تصير
 * حالة «غير متصل» دون إزعاج (التعديلات محفوظة وتُرفع لاحقاً)، و[authLost] يُطلَق عند انتهاء الجلسة أو تعطيل الحساب.
 * مطابق لـ Makhzan.Presentation.Sync.SyncCoordinator.
 */
class SyncCoordinator(
    private val engine: SyncEngine,
    private val app: AppModel,
    private val scope: CoroutineScope,
    private val debounceMs: Long = 1500,
    private val periodMs: Long = 30_000,
) {
    private val _ui = MutableStateFlow(SyncUi(pending = app.syncState.pendingCount, lastSyncMs = app.syncState.lastSyncMs))
    val ui: StateFlow<SyncUi> = _ui.asStateFlow()

    private val _authLost = MutableSharedFlow<CloudException>(extraBufferCapacity = 4)
    val authLost: SharedFlow<CloudException> = _authLost.asSharedFlow()

    /** عدد التعديلات التي رفضها الخادم في آخر مزامنة (خارج صلاحيات المستخدم). */
    private val _rejected = MutableSharedFlow<Int>(extraBufferCapacity = 4)
    val rejected: SharedFlow<Int> = _rejected.asSharedFlow()

    private var jobs: List<Job> = emptyList()
    private var debouncing = false

    fun start() {
        stop()
        val loop = scope.launch {
            syncNow()
            while (true) {
                delay(periodMs)
                syncNow()
            }
        }
        val watcher = scope.launch {
            app.state.collect {
                val p = app.syncState.pendingCount
                _ui.update { s -> if (s.pending == p) s else s.copy(pending = p) }
                if (p > 0) requestSoon()
            }
        }
        jobs = listOf(loop, watcher)
    }

    fun stop() {
        jobs.forEach { it.cancel() }
        jobs = emptyList()
    }

    /** يجدول مزامنة بعد تأخير قصير (تتجمّع التعديلات المتتالية في مزامنة واحدة). */
    private fun requestSoon() {
        if (debouncing) return
        debouncing = true
        scope.launch {
            delay(debounceMs)
            debouncing = false
            syncNow()
        }
    }

    /** مزامنة الآن. يُرجع التقرير أو null عند الفشل (الحالة والخطأ في [ui]). */
    suspend fun syncNow(full: Boolean = false): SyncReport? {
        _ui.update { it.copy(status = SyncStatus.Syncing) }
        try {
            val report = engine.sync(full)
            _ui.value = SyncUi(SyncStatus.Idle, app.syncState.pendingCount, app.syncState.lastSyncMs, null)
            if (report.rejected.isNotEmpty()) _rejected.tryEmit(report.rejected.size)
            return report
        } catch (e: CancellationException) {
            throw e
        } catch (e: CloudException) {
            when (e.kind) {
                CloudErrorKind.Network -> _ui.update { it.copy(status = SyncStatus.Offline, pending = app.syncState.pendingCount) }
                CloudErrorKind.Unauthorized, CloudErrorKind.AccountDisabled -> {
                    _ui.update { it.copy(status = SyncStatus.Error, error = e.userMessage) }
                    _authLost.tryEmit(e)
                }
                else -> _ui.update { it.copy(status = SyncStatus.Error, error = e.userMessage) }
            }
        } catch (e: IOException) {
            _ui.update { it.copy(status = SyncStatus.Error, error = "خطأ غير متوقع في المزامنة: ${e.message}") }
        }
        return null
    }
}
