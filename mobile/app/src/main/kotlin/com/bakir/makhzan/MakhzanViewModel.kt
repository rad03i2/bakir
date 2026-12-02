package com.bakir.makhzan

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bakir.makhzan.core.logic.CsvExporter
import com.bakir.makhzan.core.logic.DemoData
import com.bakir.makhzan.core.logic.MergeResult
import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.Product
import com.bakir.makhzan.core.model.Transaction
import com.bakir.makhzan.core.storage.DataCorruptedException
import com.bakir.makhzan.core.storage.FileDatabaseStore
import com.bakir.makhzan.core.storage.MakhzanJson
import com.bakir.makhzan.presentation.AppModel
import com.bakir.makhzan.presentation.AppState
import com.bakir.makhzan.presentation.DeleteCheck
import com.bakir.makhzan.presentation.DeleteRules
import com.bakir.makhzan.presentation.ProductForm
import com.bakir.makhzan.presentation.ProductFormLogic
import com.bakir.makhzan.presentation.ProductFormResult
import com.bakir.makhzan.presentation.SystemClock
import com.bakir.makhzan.presentation.TransactionForm
import com.bakir.makhzan.presentation.TransactionFormLogic
import com.bakir.makhzan.presentation.TransactionFormResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

/** رسالة عابرة تُعرض كـ Snackbar. */
data class UiMessage(val text: String, val isError: Boolean = false)

/** مراحل الإقلاع: تحميل البيانات من الملف. */
sealed interface Boot {
    data object Loading : Boot
    data object Ready : Boot
    data class Failed(val path: String) : Boot
}

/**
 * يربط واجهة Compose بـ [AppModel] (المنطق المشترك المُختبَر). التحقق يتم فورياً (دوال نقية)،
 * أما الكتابة إلى القرص فعلى مجرى الإدخال/الإخراج كي لا تتجمد الواجهة.
 */
class MakhzanViewModel(application: Application) : AndroidViewModel(application) {
    private val _boot = MutableStateFlow<Boot>(Boot.Loading)
    val boot: StateFlow<Boot> = _boot.asStateFlow()

    private val _state = MutableStateFlow<AppState?>(null)
    val state: StateFlow<AppState?> = _state.asStateFlow()

    private val _messages = MutableSharedFlow<UiMessage>(extraBufferCapacity = 16)
    val messages: SharedFlow<UiMessage> = _messages.asSharedFlow()

    private var model: AppModel? = null
    val dataPath: String get() = "${getApplication<Application>().filesDir.path}/data.json"

    init {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                // نفس المسار والصيغة في النسخة القديمة (files/data.json): التحديث فوقها يحفظ البيانات.
                val m = AppModel.load(FileDatabaseStore(application.filesDir), SystemClock())
                model = m
                _state.value = m.state.value
                _boot.value = Boot.Ready
                m.state.collect { _state.value = it }
            } catch (e: DataCorruptedException) {
                _boot.value = Boot.Failed(e.path)
            }
        }
    }

    fun notify(text: String, isError: Boolean = false) {
        _messages.tryEmit(UiMessage(text, isError))
    }

    val today get() = model?.clock?.today() ?: java.time.LocalDate.now()

    private fun commit(change: (Database) -> Database) {
        val m = model ?: return
        viewModelScope.launch(Dispatchers.IO) { m.commit(change)?.let { notify(it, isError = true) } }
    }

    // ------------------------------------------------------------ الأصناف
    fun saveProduct(form: ProductForm, editing: Product?): ProductFormResult {
        val m = model ?: return ProductFormResult()
        val r = ProductFormLogic.validate(form, m.db, editing, m.now(), ::newId)
        r.product?.let { p ->
            commit { ProductFormLogic.save(it, p) }
            notify(if (editing == null) "تمت إضافة الصنف" else "تم تحديث الصنف")
        }
        return r
    }

    fun checkDeleteProduct(p: Product): DeleteCheck = model?.let { DeleteRules.checkProduct(it.db, p.id) } ?: DeleteCheck()

    fun deleteProduct(p: Product) {
        val m = model ?: return
        commit { DeleteRules.deleteProduct(it, p.id, m.now()) }
        notify("تم حذف الصنف")
    }

    // ------------------------------------------------------------ الحركات
    fun saveTransaction(form: TransactionForm, editing: Transaction?): TransactionFormResult {
        val m = model ?: return TransactionFormResult()
        val r = TransactionFormLogic.validate(m.state.value, form, editing, m.now(), ::newId)
        r.transaction?.let { tx ->
            commit { TransactionFormLogic.save(it, tx) }
            notify(if (editing != null) "تم تحديث الحركة" else if (tx.type == com.bakir.makhzan.core.model.TransactionType.Buy) "تم تسجيل الشراء" else "تم تسجيل البيع")
        }
        return r
    }

    fun checkDeleteTransaction(tx: Transaction): DeleteCheck = model?.let { DeleteRules.checkTransaction(it.state.value, tx) } ?: DeleteCheck()

    fun deleteTransaction(tx: Transaction) {
        val m = model ?: return
        commit { DeleteRules.deleteTransaction(it, tx.id, m.now()) }
        notify("تم حذف الحركة")
    }

    // ------------------------------------------------------------ الإعدادات والبيانات
    fun saveSettings(shop: String, currency: String) {
        val m = model ?: return
        commit { it.copy(settings = it.settings.copy(shopName = shop.trim().ifEmpty { "المخزن" }, currency = currency.trim().ifEmpty { "IQD" }, updatedAt = m.now())) }
        notify("تم حفظ الإعدادات")
    }

    fun loadDemo() {
        val m = model ?: return
        commit { DemoData.addTo(it, m.now(), m.clock.today()) }
        notify("تم تحميل بيانات تجريبية من نموذج الإكسل")
    }

    fun reset() {
        val m = model ?: return
        commit { Database.empty(it.deviceId) }
        notify("تم مسح البيانات")
    }

    fun applyMerge(result: MergeResult) {
        val m = model ?: return
        viewModelScope.launch(Dispatchers.IO) {
            m.replace(result.database)?.let { notify(it, isError = true) }
            notify("تم الدمج: ${result.added} جديد، ${result.updated} محدّث")
        }
    }

    // ------------------------------------------------------------ التصدير
    fun inventoryCsv(): String = CsvExporter.inventory(model?.db ?: Database.empty())
    fun transactionsCsv(): String = CsvExporter.transactions(model?.db ?: Database.empty())
    fun backupJson(): String = MakhzanJson.serialize(model?.db ?: Database.empty())
    val currentDb: Database get() = model?.db ?: Database.empty()

    private fun newId(): String = UUID.randomUUID().toString()
}
