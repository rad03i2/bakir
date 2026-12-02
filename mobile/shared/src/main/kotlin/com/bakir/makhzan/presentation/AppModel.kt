package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.logic.InventoryCalculator
import com.bakir.makhzan.core.logic.InventoryReport
import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.Product
import com.bakir.makhzan.core.storage.DatabaseStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException
import java.time.LocalDate

interface Clock {
    /** الوقت الحالي بالمللي ثانية (طابع التعديل للمزامنة). */
    fun nowMs(): Long
    fun today(): LocalDate
}

/** ساعة النظام: كل استدعاء يعطي قيمة أكبر من السابقة فيتميّز آخر تعديل دائماً. */
class SystemClock : Clock {
    private var last = 0L

    @Synchronized
    override fun nowMs(): Long {
        val next = maxOf(System.currentTimeMillis(), last + 1)
        last = next
        return next
    }

    override fun today(): LocalDate = LocalDate.now()
}

/** لقطة من حالة التطبيق: البيانات + تقرير المخزن المحسوب منها. */
data class AppState(val db: Database, val report: InventoryReport) {
    val currency: String get() = db.settings.currency
    val activeProducts: List<Product> get() = db.products.filter { !it.deleted }
    fun product(id: String): Product? = db.products.firstOrNull { it.id == id && !it.deleted }

    companion object {
        fun of(db: Database) = AppState(db, InventoryCalculator.compute(db))
    }
}

/**
 * مصدر الحقيقة الوحيد للبيانات. كل تعديل يمر عبر [commit]: يطبّق التغيير على نسخة غير قابلة للتعديل،
 * يعيد الحساب، ويحفظ في الملف. [state] يُراقَب من الواجهة.
 * الحفظ متزامن (blocking) — يستدعيه ViewModel على مجرى الإدخال/الإخراج.
 */
class AppModel(private val store: DatabaseStore, val clock: Clock, initial: Database) {
    private val _state = MutableStateFlow(AppState.of(initial))
    val state: StateFlow<AppState> = _state.asStateFlow()

    val db: Database get() = _state.value.db
    val report: InventoryReport get() = _state.value.report
    fun now(): Long = clock.nowMs()

    /** يطبّق التغيير ويحفظ. يُرجع رسالة خطأ إن فشل الحفظ (البيانات تبقى محدّثة في الذاكرة). */
    fun commit(change: (Database) -> Database): String? = replace(change(db))

    fun replace(next: Database): String? {
        _state.value = AppState.of(next)
        return try {
            store.save(next)
            null
        } catch (e: IOException) {
            "تعذّر حفظ البيانات: ${e.message}"
        }
    }

    companion object {
        /** يحمّل البيانات (أو يبدأ فارغاً). يرمي [com.bakir.makhzan.core.storage.DataCorruptedException] إن كان الملف تالفاً. */
        fun load(store: DatabaseStore, clock: Clock): AppModel = AppModel(store, clock, store.load() ?: Database.empty())
    }
}
