package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.cloud.SyncReport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.math.BigDecimal

/** نتيجة تحديث يدوي (سحب الشاشة للأسفل): ما يلزم لإبلاغ المستخدم. مطابق لـ Makhzan.Presentation.Sync.RefreshResult. */
sealed interface RefreshResult {
    /** تمت المزامنة؛ [changes] ما وصل من الآخرين (0 = لا جديد). */
    data class Updated(val changes: Int) : RefreshResult

    data object Offline : RefreshResult

    data class Failed(val message: String) : RefreshResult

    /** لا جلسة مزامنة بعد (لم يُسجَّل الدخول). */
    data object NotSignedIn : RefreshResult

    val isError: Boolean get() = this !is Updated

    /** جملة قصيرة للعرض. */
    val text: String
        get() = when (this) {
            is Updated -> if (changes > 0) "تم التحديث — ${Display.num(BigDecimal(changes))} تغيير جديد" else "البيانات محدَّثة"
            Offline -> "لا يوجد اتصال بالإنترنت"
            is Failed -> message
            NotSignedIn -> "سجّل الدخول أولاً"
        }

    companion object {
        /** يحوّل ناتج دورة مزامنة ([SyncCoordinator.syncNow]) وحالة العرض بعدها إلى نتيجة. */
        fun from(report: SyncReport?, ui: SyncUi): RefreshResult = when {
            report != null -> Updated(report.incoming.size)
            ui.status == SyncStatus.Offline -> Offline
            else -> Failed(ui.error ?: "تعذّر التحديث")
        }
    }
}

/**
 * التحديث اليدوي (سحب الشاشة في أندرويد، F5 أو السحب اللمسي في ويندوز): يشغّل مزامنة واحدة في كل مرة ويُبقي المؤشر ظاهراً
 * حداً أدنى من الوقت (كي لا يومض عند مزامنة سريعة جداً) ثم يعلن [results]. المزامنة التلقائية تبقى لحظية؛ هذا للضرورة فقط.
 * مطابق لـ Makhzan.Presentation.Sync.RefreshController.
 */
class RefreshController(
    private val scope: CoroutineScope,
    private val minVisibleMs: Long = 700,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val run: suspend () -> RefreshResult,
) {
    private val _refreshing = MutableStateFlow(false)

    /** هل التحديث جارٍ (يغذّي مؤشر السحب). */
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private val _results = MutableSharedFlow<RefreshResult>(extraBufferCapacity = 4)

    /** نتيجة كل تحديث بعد انتهائه (للصوت والرسائل). */
    val results: SharedFlow<RefreshResult> = _results.asSharedFlow()

    /** يبدأ تحديثاً. يُرجع false إن كان هناك تحديث جارٍ (يُتجاهل الطلب). */
    fun refresh(): Boolean {
        if (!_refreshing.compareAndSet(false, true)) return false
        scope.launch {
            val started = nowMs()
            val result = try {
                run()
            } catch (e: CancellationException) {
                _refreshing.value = false
                throw e
            } catch (e: Exception) {
                RefreshResult.Failed(e.message ?: "تعذّر التحديث")
            }
            val rest = minVisibleMs - (nowMs() - started)
            if (rest > 0) delay(rest)
            _refreshing.value = false
            _results.emit(result)
        }
        return true
    }
}
