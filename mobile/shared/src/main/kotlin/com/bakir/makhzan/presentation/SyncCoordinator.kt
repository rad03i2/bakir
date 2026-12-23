package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.cloud.CloudErrorKind
import com.bakir.makhzan.core.cloud.CloudException
import com.bakir.makhzan.core.cloud.RealtimeClient
import com.bakir.makhzan.core.cloud.SyncEngine
import com.bakir.makhzan.core.logic.RecordChange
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
data class SyncUi(val status: SyncStatus = SyncStatus.Idle, val pending: Int = 0, val lastSyncMs: Long = 0, val error: String? = null, val live: Boolean = false) {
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
            SyncStatus.Idle -> if (pending > 0) "${Display.num(BigDecimal(pending))} تعديل بانتظار الرفع" else if (live) "متزامن لحظياً" else "متزامن مع السحابة"
        }

    fun lastSyncText(zone: ZoneId = ZoneId.systemDefault()): String =
        if (lastSyncMs == 0L) "لم تتم مزامنة بعد"
        else DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US).format(Instant.ofEpochMilli(lastSyncMs).atZone(zone))
}

/** ما وصل من الآخرين (سجلات جديدة/معدَّلة/محذوفة) ومن غيّرها إن عُرف — يُحوَّل إلى إشعارات. */
data class IncomingChanges(val changes: List<RecordChange>, val by: String?)

/**
 * يشغّل المزامنة بشكل لحظي: كل تعديل محلي يُرفع فوراً (بعد ~30 مللي ثانية لتجميع التعديلات) ثم يُرسَل «إشارة» عبر قناة الوقت الفعلي،
 * وكل إشارة من جهاز آخر تُشغّل سحباً فورياً؛ ودورياً (كل 20 ثانية، وكل 5 ثوانٍ إن انقطع الوقت الفعلي) سحبٌ احتياطي.
 * أخطاء الشبكة تصير حالة «غير متصل» دون إزعاج (التعديلات محفوظة وتُرفع لاحقاً)، و[authLost] يُطلَق عند انتهاء الجلسة أو تعطيل الحساب.
 * مطابق لـ Makhzan.Presentation.Sync.SyncCoordinator.
 */
class SyncCoordinator(
    private val engine: SyncEngine,
    private val app: AppModel,
    private val scope: CoroutineScope,
    private val debounceMs: Long = 30,
    private val periodMs: Long = 20_000,
    private val realtimeFactory: ((String) -> RealtimeClient?)? = null,
    private val userName: () -> String = { app.me?.fullName ?: "" },
) {
    private val _ui = MutableStateFlow(SyncUi(pending = app.syncState.pendingCount, lastSyncMs = app.syncState.lastSyncMs))
    val ui: StateFlow<SyncUi> = _ui.asStateFlow()

    private val _authLost = MutableSharedFlow<CloudException>(extraBufferCapacity = 4)
    val authLost: SharedFlow<CloudException> = _authLost.asSharedFlow()

    /** عدد التعديلات التي رفضها الخادم في آخر مزامنة (خارج صلاحيات المستخدم). */
    private val _rejected = MutableSharedFlow<Int>(extraBufferCapacity = 4)
    val rejected: SharedFlow<Int> = _rejected.asSharedFlow()

    private val _activityChanged = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val activityChanged = _activityChanged.asSharedFlow()
    private val _incoming = MutableSharedFlow<IncomingChanges>(extraBufferCapacity = 16)

    /** وصل من الآخرين تغييرات (للإشعارات). */
    val incoming: SharedFlow<IncomingChanges> = _incoming.asSharedFlow()

    private var jobs: List<Job> = emptyList()
    private var realtime: RealtimeClient? = null
    private val lock = Any()
    private var wantPush = false
    private var wantPull = false
    private var pumping = false
    private var lastBy: String? = null
    private var lastByAt = 0L

    val isLive: Boolean get() = realtime?.isConnected == true

    fun start() {
        stop()
        val loop = scope.launch {
            syncNow()
            connectRealtime()
            while (true) {
                delay(if (isLive) periodMs else minOf(5_000, periodMs))
                if (realtime == null) connectRealtime()
                request(push = false, pull = true)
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

    /** يتصل بقناة المحل عند معرفة معرّفه (من هوية محفوظة أو بعد أول مزامنة). */
    private fun connectRealtime() {
        val factory = realtimeFactory ?: return
        if (realtime != null) return
        val shop = app.me?.shopId?.takeIf { it.isNotEmpty() } ?: return
        val rt = factory(shop) ?: return
        realtime = rt
        jobs = jobs + scope.launch { rt.signals.collect { onSignal(it.by) } } +
            scope.launch {
                var was = false
                rt.connected.collect { live ->
                    _ui.update { it.copy(live = live) }
                    if (live && !was) request(push = false, pull = true) // اللحاق بما فات أثناء الانقطاع
                    was = live
                }
            }
        rt.start()
    }

    private fun onSignal(by: String) {
        synchronized(lock) {
            lastBy = by.ifEmpty { null }
            lastByAt = System.currentTimeMillis()
        }
        request(push = false, pull = true)
    }

    fun stop() {
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        realtime?.stop()
        realtime = null
        _ui.update { it.copy(live = false) }
    }

    /** يجدول رفعاً بعد تأخير قصير جداً (تتجمّع التعديلات المتتالية في دورة واحدة). */
    private fun requestSoon() {
        scope.launch {
            if (debounceMs > 0) delay(debounceMs)
            request(push = true, pull = false)
        }
    }

    /** يطلب دورة سريعة. الطلبات المتزامنة تُدمج في تشغيل واحد متسلسل. */
    private fun request(push: Boolean, pull: Boolean) {
        synchronized(lock) {
            wantPush = wantPush || push
            wantPull = wantPull || pull
            if (pumping) return
            pumping = true
        }
        scope.launch { pump() }
    }

    private suspend fun pump() {
        while (true) {
            val doPull: Boolean
            synchronized(lock) {
                if (!wantPush && !wantPull) {
                    pumping = false
                    return
                }
                doPull = wantPull
                wantPush = false
                wantPull = false
            }
            cycle(full = false, fast = true, pull = doPull)
        }
    }

    /** سحب فوري سريع (عند العودة للتطبيق مثلاً). */
    fun pullNow() = request(push = false, pull = true)

    /** مزامنة كاملة الآن (هوية وصلاحيات وبصمة). يُرجع التقرير أو null عند الفشل (الحالة والخطأ في [ui]). */
    suspend fun syncNow(full: Boolean = false): SyncReport? = cycle(full, fast = false, pull = true)

    private suspend fun cycle(full: Boolean, fast: Boolean, pull: Boolean): SyncReport? {
        if (!fast || app.syncState.pendingCount > 0) _ui.update { it.copy(status = SyncStatus.Syncing) }
        try {
            val report = if (fast) engine.syncFast(pull) else engine.sync(full)
            _ui.update { SyncUi(SyncStatus.Idle, app.syncState.pendingCount, app.syncState.lastSyncMs, null, it.live) }
            if (report.pushed > 0 || report.incoming.isNotEmpty()) _activityChanged.tryEmit(Unit)
            if (report.pushed > 0) realtime?.let { scope.launch { it.broadcast(userName(), report.pushed) } } // أعلِم الأجهزة الأخرى فوراً
            if (!fast) connectRealtime()
            if (report.incoming.isNotEmpty()) {
                val by = synchronized(lock) { if (System.currentTimeMillis() - lastByAt < 60_000) lastBy else null }
                _incoming.tryEmit(IncomingChanges(report.incoming.toList(), by))
            }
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
        } catch (e: RuntimeException) {
            java.util.logging.Logger.getLogger("Makhzan.Sync").log(java.util.logging.Level.WARNING, "Unexpected sync error", e)
            _ui.update { it.copy(status = SyncStatus.Error, error = "تعذّرت المزامنة، ستتم إعادة المحاولة") }
        }
        return null
    }
}
