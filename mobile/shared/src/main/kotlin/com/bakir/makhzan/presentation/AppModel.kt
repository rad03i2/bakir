package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.cloud.Access
import com.bakir.makhzan.core.cloud.MeInfo
import com.bakir.makhzan.core.cloud.ReceiptNumbers
import com.bakir.makhzan.core.cloud.SyncHost
import com.bakir.makhzan.core.cloud.SyncState
import com.bakir.makhzan.core.cloud.SyncStateStore
import com.bakir.makhzan.core.logic.CustomerAccount
import com.bakir.makhzan.core.logic.CustomerAccounts
import com.bakir.makhzan.core.logic.InventoryCalculator
import com.bakir.makhzan.core.logic.InventoryReport
import com.bakir.makhzan.core.logic.TrailerReport
import com.bakir.makhzan.core.logic.TrailerReports
import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.Money
import com.bakir.makhzan.core.model.Customer
import com.bakir.makhzan.core.model.Product
import com.bakir.makhzan.core.model.Truck
import java.math.BigDecimal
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

/** لقطة من حالة التطبيق: البيانات + تقرير المخزن المحسوب منها + هوية المستخدم وصلاحياته. */
data class AppState(val db: Database, val report: InventoryReport, val access: Access = Access.NONE, val today: LocalDate = LocalDate.now()) {
    /** العملة ثابتة: دينار عراقي. */
    val currency: String get() = Money.SYMBOL
    val activeProducts: List<Product> get() = db.products.filter { !it.deleted }
    fun product(id: String): Product? = db.products.firstOrNull { it.id == id && !it.deleted }
    fun customer(id: String): Customer? = db.customers.firstOrNull { it.id == id && !it.deleted }
    fun truck(id: String): Truck? = db.trucks.firstOrNull { it.id == id && !it.deleted }
    val activeCustomers: List<Customer> get() = db.customers.filter { !it.deleted }
    val me: MeInfo? get() = access.me
    val shopName: String get() = ReceiptBrand.NAME

    fun accountOf(customerId: String): CustomerAccount =
        accounts[customerId] ?: CustomerAccount(customerId, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, null, null, null, 0)

    /** حسابات الزبائن (تُحسب عند أول طلب فقط لأنها أثقل من تقرير المخزن). */
    val accounts: Map<String, CustomerAccount> by lazy { CustomerAccounts.computeAll(db, today).associateBy { it.customerId } }

    /**
     * يحسب مسبقاً المشتقات الثقيلة التي تحتاجها الشاشات (حسابات الزبائن وتقارير التريلات) فيُستدعى من خيط خلفي
     * قبل نشر الحالة للواجهة؛ فلا يُحسب شيء منها أثناء الرسم على الخيط الرئيسي. آمن لاستدعائه أكثر من مرة ومن عدة خيوط.
     */
    fun warm(): AppState {
        accounts
        trailerReports
        dashboard
        debtStats
        followUp
        return this
    }

    val followUp: List<FollowUpRow> by lazy { FollowUp.rows(this) }

    /** لوحة الرئيسية (مؤشرات ورسوم) لهذه الحالة. */
    val dashboard: DashboardData by lazy { DashboardBuilder.build(this, today) }

    /** إحصاءات الديون في الرئيسية (null لمن لا يرى الزبائن). */
    val debtStats: CustomerStats? by lazy { if (access.canViewCustomers) CustomerList.stats(db, accounts, today) else null }

    /** تقارير التريلات (FIFO: أثقل ما في الشاشات) تُحسب مرة لكل حالة لا عند كل ضغطة بحث. */
    val trailerReports: List<TrailerReport> by lazy { TrailerReports.compute(db, today) }

    companion object {
        fun of(db: Database, access: Access = Access.NONE, today: LocalDate = LocalDate.now()) =
            AppState(db, InventoryCalculator.compute(db), access, today)
    }
}

/**
 * مصدر الحقيقة الوحيد للبيانات. كل تعديل من المستخدم يمر عبر [commit]: يطبّق التغيير على نسخة غير قابلة للتعديل،
 * يعلّم السجلات المتغيّرة «معلَّقة للرفع»، يعيد الحساب، ويحفظ في الملف. التعديلات القادمة من السحابة تمر عبر [applyRemote]
 * (بلا وسم للرفع). [state] يُراقَب من الواجهة. الحفظ متزامن (blocking) — يستدعيه ViewModel على مجرى الإدخال/الإخراج.
 */
class AppModel(
    private val store: DatabaseStore,
    val clock: Clock,
    initial: Database,
    val syncState: SyncState = SyncState(),
    private val syncStore: SyncStateStore? = null,
) : SyncHost {
    /** قفل البيانات: التعديلات والحفظ (ثقيل: تسلسل JSON + fsync). لا تلمسه الواجهة أبداً. */
    private val lock = Any()

    /** قفل خفيف لطوابع الوقت وحدها: الواجهة تطلب [now] عند كل حفظ نموذج، فلا ينبغي أن تنتظر حفظاً جارياً في الخلفية. */
    private val stampLock = Any()
    private var offset = 0L
    private var lastStamp = 0L
    private val _state = MutableStateFlow(AppState.of(initial, Access(syncState.me), clock.today()))
    val state: StateFlow<AppState> = _state.asStateFlow()

    override val db: Database get() = _state.value.db
    override fun <T> withLocalSnapshot(block: (Database) -> T): T = synchronized(lock) { block(db) }
    val report: InventoryReport get() = _state.value.report
    val access: Access get() = _state.value.access
    val me: MeInfo? get() = access.me

    /** طابع تعديل جديد: وقت الجهاز + فرق ساعة الخادم، ويزداد دائماً. */
    fun now(): Long = synchronized(stampLock) {
        lastStamp = maxOf(clock.nowMs() + offset, lastStamp + 1)
        lastStamp
    }

    /** رقم وصل جديد «رمز-الجهاز-0001». */
    fun nextReceiptNo(): String = ReceiptNumbers.next(db, syncState)

    /** بيانات محلية قديمة (قبل الحسابات): هل فيها سجلات؟ */
    val hasLocalRecords: Boolean
        get() = db.products.isNotEmpty() || db.customers.isNotEmpty() || db.trucks.isNotEmpty() || db.transactions.isNotEmpty() || db.payments.isNotEmpty()

    /** أول دخول مع بيانات قديمة على الجهاز: يعلّم كل سجل للرفع إلى السحابة. */
    fun adoptLocalData(): Unit = synchronized(lock) {
        syncState.markDiff(Database.empty(db.deviceId), db)
        syncStore?.save(syncState)
    }

    /** يمسح كل بيانات المحل من هذا الجهاز (عند الخروج من الحساب). */
    fun wipe(): String? = synchronized(lock) {
        syncState.reset()
        syncStore?.save(syncState)
        _state.value = AppState.of(Database.empty(db.deviceId), Access.NONE, clock.today())
        try {
            store.save(db)
            null
        } catch (e: IOException) {
            "تعذّر حفظ البيانات: ${e.message}"
        }
    }

    /** يطبّق تغييراً من المستخدم ويحفظ. يُرجع رسالة خطأ إن فشل الحفظ (البيانات تبقى محدّثة في الذاكرة). */
    fun commit(change: (Database) -> Database): String? = synchronized(lock) {
        val before = db
        val next = change(before)
        syncState.markDiff(before, next)
        syncStore?.save(syncState) // حالة المزامنة أولاً، ثم البيانات: انقطاع بينهما لا يُضيع التعديل
        replace(next)
    }

    /** يستبدل البيانات (بلا وسم للرفع). */
    fun replace(next: Database): String? {
        _state.value = AppState.of(next, _state.value.access, clock.today())
        return try {
            store.save(next)
            null
        } catch (e: IOException) {
            "تعذّر حفظ البيانات: ${e.message}"
        }
    }

    override suspend fun applyRemote(change: (Database) -> Database) {
        synchronized(lock) { replace(change(db)) }
    }

    override fun setClockOffset(offsetMs: Long) {
        synchronized(stampLock) { offset = offsetMs }
    }

    override fun setMe(identity: MeInfo) {
        synchronized(lock) {
            val shop = identity.shopName
            val next = if (db.settings.shopName != shop) db.copy(settings = db.settings.copy(shopName = shop)) else db
            _state.value = AppState.of(next, Access(identity), clock.today())
            if (next !== db) runCatching { store.save(next) }
        }
    }

    companion object {
        /** يحمّل البيانات (أو يبدأ فارغاً). يرمي [com.bakir.makhzan.core.storage.DataCorruptedException] إن كان الملف تالفاً. */
        fun load(store: DatabaseStore, clock: Clock, syncStore: SyncStateStore? = null): AppModel {
            val state = syncStore?.load() ?: SyncState()
            return AppModel(store, clock, store.load() ?: Database.empty(), state, syncStore)
        }
    }
}
