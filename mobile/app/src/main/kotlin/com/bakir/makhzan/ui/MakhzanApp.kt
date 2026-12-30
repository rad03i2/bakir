package com.bakir.makhzan.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.bakir.makhzan.ReceiptImage
import com.bakir.makhzan.BackgroundGuard
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bakir.makhzan.Boot
import com.bakir.makhzan.MakhzanViewModel
import com.bakir.makhzan.Session
import com.bakir.makhzan.UiSounds
import com.bakir.makhzan.presentation.NoticeTarget
import com.bakir.makhzan.presentation.ProductCatalog
import com.bakir.makhzan.presentation.SoundCue
import com.bakir.makhzan.ui.components.LocalSounds
import com.bakir.makhzan.ui.components.LocalTapCue
import com.bakir.makhzan.ui.components.tapSounds
import kotlinx.coroutines.launch
import com.bakir.makhzan.core.cloud.CloudUser
import com.bakir.makhzan.core.cloud.Perm
import com.bakir.makhzan.core.model.Customer
import com.bakir.makhzan.core.model.OutboundMessage
import com.bakir.makhzan.core.model.Payment
import com.bakir.makhzan.core.model.PaymentKind
import com.bakir.makhzan.core.model.Product
import com.bakir.makhzan.core.model.Transaction
import com.bakir.makhzan.core.model.TransactionType
import com.bakir.makhzan.core.model.Truck
import com.bakir.makhzan.presentation.AppState
import com.bakir.makhzan.presentation.ComposedMessage
import com.bakir.makhzan.presentation.CustomerForm
import com.bakir.makhzan.presentation.PaymentForm
import com.bakir.makhzan.presentation.ProductForm
import com.bakir.makhzan.presentation.TransactionFormLogic
import com.bakir.makhzan.presentation.TruckForm
import com.bakir.makhzan.ui.components.MkBottomBar
import com.bakir.makhzan.ui.components.MkToast
import com.bakir.makhzan.ui.components.NavTab
import com.bakir.makhzan.ui.components.ToastVisuals
import com.bakir.makhzan.ui.screens.CustomerActions
import com.bakir.makhzan.ui.screens.CustomerDetailActions
import com.bakir.makhzan.ui.screens.CustomerDetailScreen
import com.bakir.makhzan.ui.screens.CustomersScreen
import com.bakir.makhzan.ui.screens.HomeActions
import com.bakir.makhzan.ui.screens.HomeScreen
import com.bakir.makhzan.ui.screens.InventoryActions
import com.bakir.makhzan.ui.screens.InventoryScreen
import com.bakir.makhzan.ui.screens.LoginScreen
import com.bakir.makhzan.ui.screens.MoreActions
import com.bakir.makhzan.ui.screens.MoreScreen
import com.bakir.makhzan.ui.screens.RemindersActions
import com.bakir.makhzan.ui.screens.RemindersScreen
import com.bakir.makhzan.ui.screens.TransactionsActions
import com.bakir.makhzan.ui.screens.TransactionsScreen
import com.bakir.makhzan.ui.screens.TruckActions
import com.bakir.makhzan.ui.screens.TruckDetailActions
import com.bakir.makhzan.ui.screens.TruckDetailScreen
import com.bakir.makhzan.ui.screens.TrucksScreen
import com.bakir.makhzan.ui.screens.UsersActions
import com.bakir.makhzan.ui.screens.UsersScreen
import com.bakir.makhzan.ui.sheets.CustomerSheet
import com.bakir.makhzan.ui.sheets.MessageSheet
import com.bakir.makhzan.ui.sheets.PasswordSheet
import com.bakir.makhzan.ui.sheets.PaymentSheet
import com.bakir.makhzan.ui.sheets.ProductSheet
import com.bakir.makhzan.ui.sheets.QuickAddSheet
import com.bakir.makhzan.ui.sheets.TransactionSheet
import com.bakir.makhzan.ui.sheets.TruckSheet
import com.bakir.makhzan.ui.sheets.TruckExpensesSheet
import com.bakir.makhzan.ui.sheets.TruckIntakeSheet
import com.bakir.makhzan.ui.sheets.QuickPaymentSheet
import com.bakir.makhzan.ui.sheets.UserSheet
import com.bakir.makhzan.ui.theme.MakhzanTheme
import com.bakir.makhzan.ui.theme.Mk
import com.bakir.makhzan.ui.theme.Ph

/** النوافذ المفتوحة فوق الشاشة الحالية. */
private sealed interface Overlay {
    data object QuickAdd : Overlay
    data class ProductEditor(val editing: Product?) : Overlay
    data class TransactionEditor(val type: TransactionType, val productId: String?, val editing: Transaction?, val customerId: String? = null, val truckId: String? = null, val booking:com.bakir.makhzan.core.model.Booking?=null) : Overlay
    data class CustomerEditor(val editing: Customer?) : Overlay
    data class PaymentEditor(val customerId: String, val kind: PaymentKind, val editing: Payment?) : Overlay
    data class TruckEditor(val editing: Truck?) : Overlay
    data class Expenses(val truck: Truck, val add: Boolean) : Overlay
    data class TruckIntake(val truck: Truck) : Overlay
    data object QuickPayment : Overlay
    data class Message(val message: ComposedMessage, val existing: OutboundMessage? = null) : Overlay
    data class UserEditor(val editing: CloudUser?) : Overlay
    data class PasswordEditor(val user: CloudUser) : Overlay
    data class Confirm(val message: String, val okText: String, val danger: Boolean, val onConfirm: () -> Unit) : Overlay
}

/** صفحات فرعية تُفتح فوق التبويب الحالي (زر الرجوع يغلقها). */
private sealed interface Page {
    data object Transactions : Page
    data object Trucks : Page
    data class TruckDetail(val id: String) : Page
    data object Cash : Page
    data class Money(val sales: Boolean) : Page
    data class CustomerDetail(val id: String) : Page
    data object Reminders : Page
    data object FollowUp : Page
    data class Bookings(val id:String?=null) : Page
    data object Reports : Page
    data object InventoryTable : Page
    data class TrailerTable(val id: String) : Page
    data class ProductFocus(val name: String) : Page
    data object Notifications : Page
    data class Chat(val peer: String? = null) : Page
    data object Users : Page
}

private enum class Tab(val label: String, val icon: Int, val iconFill: Int) {
    Home("الرئيسية", Ph.House, Ph.HouseFill),
    Inventory("المخزن", Ph.Package, Ph.PackageFill),
    Customers("الزبائن", Ph.Users, Ph.UsersFill),
    More("المزيد", Ph.GearSix, Ph.GearSixFill),
}

@Composable
fun MakhzanApp(vm: MakhzanViewModel, sounds: UiSounds) {
    MakhzanTheme {
        val boot by vm.boot.collectAsStateWithLifecycle()
        CompositionLocalProvider(LocalSounds provides sounds) {
        // tapSounds: صوت نقر موحّد لكل زر وبطاقة في هذه النافذة (الأوراق والحوارات تحمل الخطّاف نفسه داخل محتواها)
        Surface(Modifier.fillMaxSize().tapSounds(), color = Mk.c.bg) {
            when (val b = boot) {
                Boot.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Mk.c.brand) }
                is Boot.Failed -> FailedScreen(b.path)
                Boot.Ready -> Root(vm, sounds)
            }
        }
        }
    }
}

@Composable
private fun Root(vm: MakhzanViewModel, sounds: UiSounds) {
    val session by vm.session.collectAsStateWithLifecycle()
    val askAdopt by vm.askAdopt.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        vm.messages.collect { m ->
            // الصوت فوراً (لا ينتظر زوال رسالة سابقة)، والرسالة تُصطفّ في SnackbarHostState
            sounds.play(m.cue.takeIf { m.text.isEmpty() } ?: SoundCue.forNotice(m.isError, m.cue))
            if (m.text.isNotEmpty()) launch { snackbar.showSnackbar(ToastVisuals(m.text, m.isError)) }
        }
    }
    // نتيجة التحديث اليدوي: النجاح صوتٌ خفيف (المؤشر يكفي)؛ الفشل أو انقطاع الاتصال يُبلَّغ به برسالة
    LaunchedEffect(Unit) {
        vm.refresh.results.collect { r ->
            if (r !is com.bakir.makhzan.presentation.RefreshResult.Offline) sounds.play(if (r.isError) SoundCue.Error else SoundCue.Synced)
            if (r.isError) launch { snackbar.showSnackbar(ToastVisuals(r.text, true)) }
        }
    }
    Box(Modifier.fillMaxSize()) {
        when (val s = session) {
            is Session.SignedOut -> LoginScreen(s.message, s.busy, vm::login)
            Session.SignedIn -> MainScaffold(vm, snackbar, sounds)
        }
        if (session is Session.SignedOut) {
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter)) { MkToast(it) }
        }
    }
    if (askAdopt) {
        AlertDialog(
            onDismissRequest = {},
            modifier = Modifier.tapSounds(),
            containerColor = Mk.c.surface,
            title = { Text("بيانات على هذا الجهاز", fontWeight = FontWeight.Bold) },
            text = { Text("وُجدت بيانات على هذا الجهاز من قبل تسجيل الدخول. هل ترفعها إلى حساب المحل في السحابة؟ (إن اخترت «لا» تُمسح من هذا الجهاز)", color = Mk.c.inkSoft) },
            confirmButton = { TextButton(onClick = { vm.resolveAdopt(true) }) { Text("نعم، ارفعها", color = Mk.c.brand, fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { vm.resolveAdopt(false) }) { Text("لا، امسحها", color = Mk.c.neg) } },
        )
    }
}

@Composable
private fun FailedScreen(path: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("تعذّر فتح البيانات", style = MaterialTheme.typography.titleLarge, color = Mk.c.ink)
            Text(
                "لم يتم تعديل أي شيء. أغلق التطبيق وأعد تشغيله، وإن تكرر الخطأ فاحتفظ بملف البيانات أو اطلب من المدير استرجاعها من السحابة:\n$path",
                Modifier.padding(top = 12.dp), color = Mk.c.inkSoft,
            )
        }
    }
}

@Composable
private fun MainScaffold(vm: MakhzanViewModel, snackbar: SnackbarHostState, sounds: UiSounds) {
    val state: AppState = vm.state.collectAsStateWithLifecycle().value ?: return
    val sync by vm.sync.collectAsStateWithLifecycle()
    val update by vm.updates.ui.collectAsStateWithLifecycle()
    val usersUi by vm.users.collectAsStateWithLifecycle()
    val soundsOn by sounds.enabled.collectAsStateWithLifecycle()
    // الإجراءات المحفوظة (remember) يجب ألا تلتقط نسخة قديمة من الحالة: نقرأها دائماً عبر هذا المرجع
    val current by rememberUpdatedState(state)
    val context = LocalContext.current
    val acc = state.access

    val tabs = remember(acc.me) {
        buildList {
            add(Tab.Home)
            if (acc.canViewProducts) add(Tab.Inventory)
            if (acc.canViewCustomers) add(Tab.Customers)
            add(Tab.More)
        }
    }
    var tabName by rememberSaveable { mutableStateOf(Tab.Home.name) }
    val tab = tabs.firstOrNull { it.name == tabName } ?: Tab.Home
    val pages = remember { mutableStateListOf<Page>() }
    var overlay by remember { mutableStateOf<Overlay?>(null) }
    var awaitingSend by remember { mutableStateOf<Triple<ComposedMessage, String, OutboundMessage?>?>(null) }
    val sendScope = androidx.compose.runtime.rememberCoroutineScope()
    var openingMessage by remember { mutableStateOf(false) }
    fun sendDirect(customer: Customer, statement: Boolean, sms: Boolean) {
        if (openingMessage || awaitingSend != null || !current.access.canFollowUp || !current.access.canSendReminders) return
        val message = if (statement) vm.statement(customer) else vm.reminderFor(customer)
        val digits = com.bakir.makhzan.core.logic.Phone.normalize(message.phone)
        if (digits.isEmpty()) { vm.notify("أضف رقم هاتف صالحاً", true); return }
        openingMessage = true
        sendScope.launch {
            try {
                val card = message.card
                val file = if (!sms && card != null) withContext(Dispatchers.IO) {
                    try { ReceiptImage.savePng(context, card, java.util.UUID.randomUUID().toString()) } catch (_: Exception) { null }
                } else null
                val opened = if (sms) Launch.sms(context, digits, message.text)
                    else (file != null && Launch.whatsappImage(context, file, message.text, digits)) || Launch.openUrl(context, vm.whatsAppLink(message, message.text))
                if (opened) {
                    val queued = if (statement) null else current.db.messages.firstOrNull { !it.deleted && it.customerId == customer.id && it.kind == "reminder" && it.status == "queued" }
                    awaitingSend = Triple(message.copy(channel = if (sms) "sms" else "whatsapp"), message.text, queued)
                }
                else vm.notify("تعذّر فتح تطبيق الرسائل", true)
            } finally { openingMessage = false }
        }
    }

    // الإشعارات خارج التطبيق تحتاج استثناء توفير البطارية: نطلبه مرة بعد الدخول (ويبقى الزر والحالة في «المزيد»)
    var batteryExempt by remember { mutableStateOf(BackgroundGuard.isExempt(context)) }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) { batteryExempt = BackgroundGuard.isExempt(context) }
    LaunchedEffect(Unit) {
        val prefs = context.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE)
        val key = "asked_battery_exempt"
        if (!batteryExempt && !prefs.getBoolean(key, false)) {
            prefs.edit().putBoolean(key, true).apply()
            overlay = Overlay.Confirm(
                "لتصلك إشعارات المحل فوراً حتى والتطبيق مغلق أو الشاشة مطفأة، اسمح للمخزن بالعمل في الخلفية (إيقاف توفير البطارية له). اضغط «السماح» ثم «السماح» في نافذة النظام.",
                "السماح", false,
            ) { Launch.backgroundSettings(context) }
        }
    }

    val homeList = rememberLazyListState()
    val inventoryList = rememberLazyListState()
    val customersList = rememberLazyListState()
    val moreList = rememberLazyListState()

    // نقر إشعار: افتح الصفحة المعنية (إن كانت مسموحة لهذا المستخدم وما زال السجل موجوداً)
    val notifTarget by vm.target.collectAsStateWithLifecycle()
    LaunchedEffect(notifTarget) {
        val t = notifTarget ?: return@LaunchedEffect
        vm.consumeTarget()
        overlay = null
        when (t.kind) {
            "chat" -> { pages.clear(); pages.add(Page.Chat(t.id.ifEmpty { null })) }
            "product" -> if(acc.canViewProducts){
                pages.clear()
                tabName=Tab.Inventory.name
                current.product(t.id)?.let{pages.add(Page.ProductFocus(it.name))}
            }
            "booking" -> if(acc.canViewBookings){pages.clear();pages.add(Page.Bookings(t.id.ifBlank{null}))}
            NoticeTarget.CUSTOMER -> if (acc.canViewCustomers && current.customer(t.id) != null) {
                pages.clear(); tabName = Tab.Customers.name; pages.add(Page.CustomerDetail(t.id))
            }
            NoticeTarget.TRUCK -> if (acc.canViewTrucks && current.truck(t.id) != null) {
                pages.clear(); pages.add(Page.TruckDetail(t.id))
            }
            NoticeTarget.TRANSACTIONS -> if (acc.canViewTransactions) { pages.clear(); pages.add(Page.Transactions) }
            NoticeTarget.TRUCKS -> if (acc.canViewTrucks) { pages.clear(); pages.add(Page.Trucks) }
            NoticeTarget.CUSTOMERS -> if (acc.canViewCustomers) { pages.clear(); tabName = Tab.Customers.name }
            NoticeTarget.INVENTORY -> if (acc.canViewProducts) { pages.clear(); tabName = Tab.Inventory.name }
        }
    }

    BackHandler(enabled = overlay == null && pages.isNotEmpty()) { if (pages.isNotEmpty()) pages.removeAt(pages.lastIndex) }
    BackHandler(enabled = overlay == null && pages.isEmpty() && tab != Tab.Home) { tabName = Tab.Home.name }

    val tapCue = LocalTapCue.current
    fun go(t: Tab) {
        if (t != tab || pages.isNotEmpty()) tapCue.next(SoundCue.Tab) // نقرة تبويب: صوت التبويب بدل النقرة العامة
        pages.clear()
        tabName = t.name
    }

    // صوت الانبثاق لورقة «+» السريعة فقط؛ بقية النوافذ (تريلة، بيع، شراء، تسديد...) بلا صوت فتح: يبقى صوت النقرة وحده
    val quickAddOpen = overlay is Overlay.QuickAdd
    LaunchedEffect(quickAddOpen) { if (quickAddOpen) sounds.play(SoundCue.Open) }

    // ------------------------------------------------------------ عمليات مشتركة
    fun openTransaction(type: TransactionType, productId: String? = null, customerId: String? = null) {
        if (type == TransactionType.Buy) { if (vm.allow(Perm.TRUCKS_CREATE, "إضافة التريلات")) overlay = Overlay.TruckEditor(null); return }
        if (!vm.allow(Perm.SALES_CREATE, "تسجيل البيع")) return
        if (current.activeProducts.isEmpty()) { vm.notify("أضف البضاعة من التريلات أولاً", isError = true); return }
        if (current.activeCustomers.isEmpty()) { vm.notify("أضف زبوناً أو تحقق من صلاحية عرض الزبائن", isError = true); return }
        overlay = Overlay.TransactionEditor(TransactionType.Sell, productId, null, customerId)
    }

    fun editTransaction(tx: Transaction) {
        val perm = if (tx.type == TransactionType.Sell) Perm.SALES_EDIT else if (tx.truckId != null) Perm.TRUCKS_EDIT else Perm.PURCHASES_EDIT
        if (vm.allow(perm, "تعديل هذه الحركة")) overlay = Overlay.TransactionEditor(tx.type, tx.productId, tx, truckId = tx.truckId)
    }

    fun askDeleteTransaction(tx: Transaction) {
        val perm = if (tx.type == TransactionType.Sell) Perm.SALES_DELETE else if (tx.truckId != null) Perm.TRUCKS_DELETE else Perm.PURCHASES_DELETE
        if (!vm.allow(perm, "حذف هذه الحركة")) return
        val check = vm.checkDeleteTransaction(tx)
        if (!check.allowed) vm.notify(check.blockedReason!!, isError = true)
        else overlay = Overlay.Confirm("حذف هذه الحركة؟", "حذف", true) { vm.deleteTransaction(tx) }
    }

    fun askDeleteProduct(p: Product) {
        if (!vm.allow(Perm.PRODUCTS_DELETE, "حذف المنتجات")) return
        val check = vm.checkDeleteProduct(p)
        if (!check.allowed) vm.notify(check.blockedReason!!, isError = true)
        else overlay = Overlay.Confirm("حذف المنتج «${p.name}»؟", "حذف", true) { vm.deleteProduct(p) }
    }

    fun openPayment(customerId: String, kind: PaymentKind = PaymentKind.Payment) {
        if (vm.allow(Perm.PAYMENTS_CREATE, "تسجيل التسديدات")) overlay = Overlay.PaymentEditor(customerId, kind, null)
    }

    fun payFromHome() {
        if (vm.allow(Perm.PAYMENTS_CREATE, "تسجيل التسديدات")) overlay = Overlay.QuickPayment
    }

    fun newTruck() {
        if (vm.allow(Perm.TRUCKS_CREATE, "إضافة التريلات")) overlay = Overlay.TruckEditor(null)
    }

    fun addTruckItem(t: Truck) {
        if (!vm.allow(Perm.TRUCKS_CREATE, "إضافة منتجات للتريلة")) return
        overlay = Overlay.TruckIntake(t)
    }

    fun showMessage(m: ComposedMessage?, existing: OutboundMessage? = null) {
        if (m != null) overlay = Overlay.Message(m, existing)
    }

    fun askDeleteCustomer(c: Customer) {
        if (!vm.allow(Perm.CUSTOMERS_DELETE, "حذف الزبائن")) return
        val check = vm.checkDeleteCustomer(c)
        if (!check.allowed) vm.notify(check.blockedReason!!, isError = true)
        else overlay = Overlay.Confirm("حذف الزبون «${c.name}»؟", "حذف", true) { vm.deleteCustomer(c); if (pages.lastOrNull() is Page.CustomerDetail) if (pages.isNotEmpty()) pages.removeAt(pages.lastIndex) }
    }

    fun askDeleteTruck(t: Truck) {
        if (!vm.allow(Perm.TRUCKS_DELETE, "حذف التريلات")) return
        val check = vm.checkDeleteTruck(t)
        if (!check.allowed) vm.notify(check.blockedReason!!, isError = true)
        else overlay = Overlay.Confirm("حذف هذه التريلة؟", "حذف", true) { vm.deleteTruck(t); if (pages.lastOrNull() is Page.TruckDetail) if (pages.isNotEmpty()) pages.removeAt(pages.lastIndex) }
    }

    val home = remember {
        HomeActions(
            onBuy = { openTransaction(TransactionType.Buy) }, onSell = { openTransaction(TransactionType.Sell) },
            onNewProduct = { if (vm.allow(Perm.CUSTOMERS_CREATE, "إضافة الزبائن")) overlay = Overlay.CustomerEditor(null) },
            onNewTruck = { newTruck() }, onPayment = { payFromHome() },
            onOpenSettings = { go(Tab.More) }, onSeeTransactions = { pages.add(Page.Transactions) },
            onSeeCustomers = { go(Tab.Customers) }, onSeeTrucks = { pages.add(Page.Trucks) },
            onFollowUp = { pages.add(Page.FollowUp) }, onInventory = { pages.add(Page.Reports) },
            onNotifications = { pages.add(Page.Notifications) }, onChat = { pages.add(Page.Chat()) },
            onBookings={pages.add(Page.Bookings())},
            onCash={pages.add(Page.Cash)},
            onMoney={pages.add(Page.Money(it))},
        )
    }

    Scaffold(
        containerColor = Mk.c.bg,
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) { MkToast(it) } },
        bottomBar = {
            MkBottomBar(
                tabs.map { NavTab(it.label, it.icon, it.iconFill) }, tabs.indexOf(tab).coerceAtLeast(0), { go(tabs[it]) },
                onAdd = { tapCue.mute(); overlay = Overlay.QuickAdd }, addOpen = overlay is Overlay.QuickAdd,
            )
        },
    ) { padding ->
        // محتوى الصفحة الفرعية العليا إن وُجدت وإلا التبويب
        val top: Any = pages.lastOrNull() ?: tab
        val refreshing by vm.refresh.refreshing.collectAsStateWithLifecycle()
        val pull = rememberPullToRefreshState()
        // سحب الشاشة للأسفل (كمنصتي إكس وفيسبوك) = مزامنة الآن. يعمل مع كل قائمة قابلة للتمرير تحت الغلاف.
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { if (vm.refresh.refresh()) sounds.play(SoundCue.Refresh) },
            state = pull,
            modifier = Modifier.padding(bottom = padding.calculateBottomPadding()).fillMaxSize(),
            indicator = {
                PullToRefreshDefaults.Indicator(
                    state = pull, isRefreshing = refreshing,
                    modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding(),
                    containerColor = Mk.c.surface, color = Mk.c.brand,
                )
            },
        ) {
            AnimatedContent(
                targetState = top,
                modifier = Modifier.fillMaxSize(),
                transitionSpec = {
                    // تلاشٍ قصير فقط: الانزلاق كان يعيد قياس شاشتين كاملتين كل إطار فيتقطع التبديل
                    fadeIn(tween(120)) togetherWith fadeOut(tween(70))
                },
                label = "pages",
            ) { target ->
                when (target) {
                    Tab.Home -> HomeScreen(state, vm.today, home, listState = homeList, sync = sync)
                    Tab.Inventory, is Page.ProductFocus -> InventoryScreen(
                        state,
                        InventoryActions(
                            onBuy = { openTransaction(TransactionType.Buy, it) }, onSell = { openTransaction(TransactionType.Sell, it) },
                            onEdit = { id -> if (vm.allow(Perm.PRODUCTS_EDIT, "تعديل المنتجات")) current.product(id)?.let { overlay = Overlay.ProductEditor(it) } },
                            onNewProduct = { newTruck() }, onTable = { pages.add(Page.InventoryTable) },
                        ),
                        listState = if (target is Page.ProductFocus) rememberLazyListState() else inventoryList,
                        initialSearch = (target as? Page.ProductFocus)?.name.orEmpty(),
                    )
                    Tab.Customers -> CustomersScreen(
                        state, vm.today,
                        CustomerActions(
                            onCollected = { pages.add(Page.Money(false)) },
                            onOpen = { pages.add(Page.CustomerDetail(it)) },
                            onNew = { if (vm.allow(Perm.CUSTOMERS_CREATE, "إضافة الزبائن")) overlay = Overlay.CustomerEditor(null) },
                            onRemind = { id -> current.customer(id)?.let { showMessage(vm.reminderFor(it)) } },
                            onPay = { openPayment(it) },
                            onOpenReminders = { pages.add(Page.FollowUp) },
                        ),
                        listState = customersList,
                    )
                    Tab.More -> MoreScreen(
                        state, sync, update, vm.currentVersion, vm.deviceCode,
                        soundsOn = soundsOn,
                        actions = MoreActions(
                            onToggleSounds = { sounds.setEnabled(it) },
                                onCheckUpdate = vm::checkUpdate, onInstallUpdate = vm::installUpdate,
                            onOpenTransactions = { pages.add(Page.Transactions) }, onOpenTrucks = { pages.add(Page.Trucks) },
                            onOpenUsers = { pages.add(Page.Users); if (!usersUi.loaded) vm.loadUsers() },
                            onOpenReminders = { pages.add(Page.FollowUp) },
                            onBackgroundSettings = { Launch.backgroundSettings(context) },
                            onAutostartSettings = { Launch.autostartSettings(context) }, batteryExempt = batteryExempt, onSaleMode = vm::setSaleMode, onStockLimit = vm::setStockLimit,
                        ),
                        listState = moreList,
                    )
                    Page.Transactions -> TransactionsScreen(state, vm.today, TransactionsActions(onEdit = { editTransaction(it) }, onBack = { if (pages.isNotEmpty()) pages.removeAt(pages.lastIndex) }))
                    Page.Trucks -> TrucksScreen(state, TruckActions(onOpen = { pages.add(Page.TruckDetail(it)) }, onNew = { newTruck() }, onBack = { if (pages.isNotEmpty()) pages.removeAt(pages.lastIndex) }))
                    is Page.TruckDetail -> TruckDetailScreen(
                        state, target.id,
                        TruckDetailActions(
                            onBack = { if (pages.isNotEmpty()) pages.removeAt(pages.lastIndex) },
                            onEdit = { current.truck(target.id)?.let { if (vm.allow(Perm.TRUCKS_EDIT, "تعديل التريلات")) overlay = Overlay.TruckEditor(it) } },
                            onExpenses = { add -> current.truck(target.id)?.let { overlay = Overlay.Expenses(it, add) } },
                            onAddItem = { current.truck(target.id)?.let(::addTruckItem) },
                            onTable = { pages.add(Page.TrailerTable(target.id)) },
                            onEditItem = { editTransaction(it.model) },
                            onClose = { current.truck(target.id)?.let { t -> vm.setTruckClosed(t, close = true) } },
                            onReopen = { current.truck(target.id)?.let { t -> vm.setTruckClosed(t, close = false) } },
                        ),
                    )
                    is Page.CustomerDetail -> CustomerDetailScreen(
                        state, target.id,
                        CustomerDetailActions(
                            onBack = { if (pages.isNotEmpty()) pages.removeAt(pages.lastIndex) },
                            onEdit = { current.customer(target.id)?.let { if (vm.allow(Perm.CUSTOMERS_EDIT, "تعديل الزبائن")) overlay = Overlay.CustomerEditor(it) } },
                            onPay = { openPayment(target.id) }, onCharge = { openPayment(target.id, PaymentKind.Charge) },
                            onSell = { openTransaction(TransactionType.Sell, customerId = target.id) },
                            onRemind = { current.customer(target.id)?.let { showMessage(vm.reminderFor(it)) } },
                            onStatement = { current.customer(target.id)?.let { showMessage(vm.statement(it)) } },
                            onEntryReceipt = { e -> if (e.sale != null) showMessage(vm.saleReceipt(e.sale!!)) else e.payment?.let { showMessage(vm.paymentReceipt(it)) } },
                            onEntryEdit = { e ->
                                val sale = e.sale
                                val pay = e.payment
                                if (sale != null) editTransaction(sale)
                                else if (pay != null && vm.allow(Perm.PAYMENTS_EDIT, "تعديل التسديدات")) overlay = Overlay.PaymentEditor(pay.customerId, pay.kind, pay)
                            },
                        ),
                    )
                    Page.Reminders -> com.bakir.makhzan.ui.screens.FollowUpTemplatesScreen(
                        state, onBack = { if (pages.isNotEmpty()) pages.removeAt(pages.lastIndex) }, onSave = vm::saveReminderSettings)
                    Page.FollowUp -> com.bakir.makhzan.ui.screens.FollowUpScreen(state,
                        onBack = { if (pages.isNotEmpty()) pages.removeAt(pages.lastIndex) },
                        onCustomer = { pages.add(Page.CustomerDetail(it)) },
                        onSend = ::sendDirect, onSettings = { pages.add(Page.Reminders) })
                    Page.Cash -> com.bakir.makhzan.ui.screens.CashScreen(state,
                        onSale={showMessage(vm.saleReceipt(it))},onPayment={showMessage(vm.paymentReceipt(it))},
                        back={if(pages.isNotEmpty())pages.removeAt(pages.lastIndex)})
                    is Page.Money -> com.bakir.makhzan.ui.screens.MoneyScreen(state,vm.today,target.sales,onCash={pages.add(Page.Cash)},
                        onSale={showMessage(vm.saleReceipt(it))},onPayment={showMessage(vm.paymentReceipt(it))},
                        back={if(pages.isNotEmpty())pages.removeAt(pages.lastIndex)})
                    is Page.Bookings -> com.bakir.makhzan.ui.screens.BookingsScreen(vm,state,target.id,onSale={ b ->
                        if(!vm.allow(Perm.SALES_CREATE,"تسجيل البيع")) Unit
                        else if(b.lines.isEmpty() || b.lines.any{current.product(it.productId)==null} || b.customerId?.let{current.customer(it)}==null) vm.notify("راجع الزبون والمنتجات في الحجز قبل البيع",isError=true)
                        else overlay=Overlay.TransactionEditor(TransactionType.Sell,b.lines.first().productId,null,b.customerId,booking=b)
                    }){if(pages.isNotEmpty())pages.removeAt(pages.lastIndex)}
                    Page.Reports -> com.bakir.makhzan.ui.screens.ReportsScreen(state) { if (pages.isNotEmpty()) pages.removeAt(pages.lastIndex) }
                    is Page.TrailerTable -> com.bakir.makhzan.ui.screens.InventoryTableScreen(state, target.id) { if (pages.isNotEmpty()) pages.removeAt(pages.lastIndex) }
                    Page.InventoryTable -> com.bakir.makhzan.ui.screens.InventoryTableScreen(state) { if (pages.isNotEmpty()) pages.removeAt(pages.lastIndex) }
                    Page.Notifications -> com.bakir.makhzan.ui.screens.ActivityScreen(vm, state, open = { route ->
                        when (route.kind) {
                            "sale" -> current.db.transactions.firstOrNull { it.id == route.id && !it.deleted }?.let { showMessage(vm.saleReceipt(it)) }
                            "payment" -> current.db.payments.firstOrNull { it.id == route.id && !it.deleted }?.let { showMessage(vm.paymentReceipt(it)) }
                            "booking" -> pages.add(Page.Bookings(route.id))
                            "product" -> current.product(route.id)?.let { pages.add(Page.ProductFocus(it.name)) }
                            NoticeTarget.CUSTOMER -> pages.add(Page.CustomerDetail(route.id))
                            NoticeTarget.TRUCK -> pages.add(Page.TruckDetail(route.id))
                            else -> Unit
                        }
                    }) { if (pages.isNotEmpty()) pages.removeAt(pages.lastIndex) }
                    is Page.Chat -> com.bakir.makhzan.ui.screens.ChatScreen(vm, state, target.peer, onBooking={pages.add(Page.Bookings(it))}) { if (pages.isNotEmpty()) pages.removeAt(pages.lastIndex) }
                    Page.Users -> UsersScreen(
                        usersUi,
                        UsersActions(
                            onBack = { if (pages.isNotEmpty()) pages.removeAt(pages.lastIndex) }, onNew = { overlay = Overlay.UserEditor(null) }, onRefresh = vm::loadUsers,
                            onEdit = { overlay = Overlay.UserEditor(it.model) }, onPassword = { overlay = Overlay.PasswordEditor(it.model) },
                            onToggle = { u ->
                                if (u.active) overlay = Overlay.Confirm("تعطيل «${u.name}»؟ لن يستطيع الدخول أو المزامنة.", "تعطيل", true) { vm.toggleUser(u.model, false) }
                                else vm.toggleUser(u.model, true)
                            },
                        ),
                    )
                    else -> Unit
                }
            }
        }
    }

    // ------------------------------------------------------------ النوافذ
    awaitingSend?.let { pending ->
        AlertDialog(onDismissRequest = { awaitingSend = null }, title = { Text("هل أرسلت الرسالة؟") },
            text = { Text("أكد الإرسال بعد إتمامه في تطبيق الرسائل. إذا لم ترسلها سيبقى الحساب في المتابعة.") },
            confirmButton = { TextButton(onClick = { awaitingSend = null; vm.recordSent(pending.first, pending.second, pending.third) }) { Text("نعم، أرسلتها") } },
            dismissButton = { TextButton(onClick = { awaitingSend = null }) { Text("لم أرسل") } })
    }
    when (val o = overlay) {
        null -> Unit
        Overlay.QuickAdd -> QuickAddSheet(
            state,
            onTruck = { newTruck() }, onBuy = { openTransaction(TransactionType.Buy) }, onSell = { openTransaction(TransactionType.Sell) },
            onPayment = { payFromHome() },
            onCustomer = { if (vm.allow(Perm.CUSTOMERS_CREATE, "إضافة الزبائن")) overlay = Overlay.CustomerEditor(null) },
            onProduct = { newTruck() },
            onDismiss = { overlay = null },
        )
        is Overlay.ProductEditor -> ProductSheet(
            title = if (o.editing == null) "منتج جديد" else "تعديل منتج",
            initial = o.editing?.let(ProductForm::from) ?: ProductForm.empty(state.db),
            currency = state.currency,
            onSave = { vm.saveProduct(it, o.editing) },
            onDismiss = { overlay = null },
            onDelete = o.editing?.let { p -> { askDeleteProduct(p) } },
            showBuyPrice = acc.canSeeFinance,
            suggestions = if (o.editing == null) ProductCatalog.available(state.db.products) else emptyList(),
        )
        is Overlay.TransactionEditor -> {
            val truck = o.truckId?.takeIf { o.type == TransactionType.Buy }?.let { state.truck(it) }
            val bookingForms=o.booking?.let{b->b.lines.map{line->
                TransactionFormLogic.newForm(state,TransactionType.Sell,line.productId,vm.today,b.customerId).copy(
                    qty=com.bakir.makhzan.core.logic.Numbers.plain(line.qty),price=com.bakir.makhzan.core.logic.Numbers.plain(line.price),
                    note="حجز ${b.name} · ${b.date} ${b.time}")
            }}.orEmpty()
            TransactionSheet(
                title = if (truck != null) (if (o.editing == null) "إضافة منتج للتريلة" else "تعديل منتج") else if (o.editing == null) "تسجيل بيع" else "تعديل حركة",
                state = state, editing = o.editing, strictSale = o.editing == null && o.type == TransactionType.Sell,
                initial = bookingForms.firstOrNull() ?: o.editing?.let(TransactionFormLogic::fromTransaction) ?: TransactionFormLogic.newForm(state, o.type, o.productId, vm.today, o.customerId, truck),
                initialExtras=bookingForms.drop(1), initialDebt=o.booking?.let{it.payment=="debt"},
                onSave = { form, receipt ->
                    vm.saveTransaction(form, o.editing) { tx ->
                        if (receipt && tx.customerId != null) overlay = Overlay.Message(vm.saleReceipt(tx))
                    }
                },
                onSaveMany = { forms, receipt -> vm.saveSalesBatch(forms) { saved ->
                    if(receipt) saved.firstOrNull()?.customerId?.let { cid -> current.customer(cid)?.let { c -> overlay=Overlay.Message(vm.statement(c)) } }
                } },
                onDismiss = { if (overlay is Overlay.TransactionEditor) overlay = null },
                onDelete = o.editing?.let { tx -> { askDeleteTransaction(tx) } },
            )
        }
        is Overlay.CustomerEditor -> CustomerSheet(
            title = if (o.editing == null) "زبون جديد" else "تعديل زبون",
            initial = o.editing?.let { CustomerForm.from(it, vm.today) } ?: CustomerForm.empty(vm.today),
            categories = state.db.customers.map { it.category.trim() }.filter { it.isNotBlank() }.distinct().sorted(),
            currency = state.currency,
            onSave = { form ->
                vm.saveCustomer(form, o.editing) { c ->
                    if (o.editing == null) {
                        pages.clear(); tabName = Tab.Customers.name
                        pages.add(Page.CustomerDetail(c.id))
                    }
                }
            },
            onDismiss = { if (overlay is Overlay.CustomerEditor) overlay = null },
            onDelete = o.editing?.let { c -> { askDeleteCustomer(c) } },
        )
        is Overlay.PaymentEditor -> state.customer(o.customerId)?.let { customer ->
            PaymentSheet(
                state, customer, o.editing,
                initial = o.editing?.let(PaymentForm::from) ?: PaymentForm.new(state, customer.id, o.kind, vm.today),
                onSave = { form ->
                    vm.savePayment(form, customer.id, o.editing) { p ->
                        if (o.editing == null && p.kind == PaymentKind.Payment && customer.phone.isNotBlank() && current.access.canSendReminders) {
                            vm.paymentReceipt(p)?.let { overlay = Overlay.Message(it) }
                        }
                    }
                },
                onDismiss = { if (overlay is Overlay.PaymentEditor) overlay = null },
                onDelete = o.editing?.let { p ->
                    {
                        if (vm.allow(Perm.PAYMENTS_DELETE, "حذف التسديدات")) overlay = Overlay.Confirm("حذف هذا القيد من حساب الزبون؟", "حذف", true) { vm.deletePayment(p) }
                    }
                },
            )
        }
        is Overlay.TruckEditor -> TruckSheet(
            title = if (o.editing == null) "تريلة جديدة" else "تعديل تريلة",
            initial = o.editing?.let(TruckForm::from) ?: TruckForm.empty(vm.today),
            currency = state.currency, showFinance = acc.canSeeFinance,
            onSave = { form ->
                vm.saveTruck(form, o.editing) { t ->
                    if (o.editing == null) {
                        if (pages.lastOrNull() != Page.Trucks) pages.add(Page.Trucks)
                        pages.add(Page.TruckDetail(t.id))
                        overlay = Overlay.TruckIntake(t)
                    }
                }
            },
            onDismiss = { if (overlay is Overlay.TruckEditor) overlay = null },
            onDelete = o.editing?.let { t -> { askDeleteTruck(t) } },
        )
        is Overlay.Expenses -> TruckExpensesSheet(state, o.truck, o.add,
            onSave = { vm.saveExpenses(o.truck, it) }, onDismiss = { if (overlay == o) overlay = null })
        is Overlay.TruckIntake -> TruckIntakeSheet(state, o.truck, onSave = { vm.saveIntake(o.truck.id, it) }, onDismiss = { if (overlay is Overlay.TruckIntake) overlay = null })
        Overlay.QuickPayment -> QuickPaymentSheet(
            state, vm.today,
            onSave = { customer, form ->
                vm.savePayment(form, customer.id, null) { p ->
                    if (customer.phone.isNotBlank() && current.access.canSendReminders) vm.paymentReceipt(p)?.let { overlay = Overlay.Message(it) }
                }
            },
            onDismiss = { if (overlay is Overlay.QuickPayment) overlay = null },
        )
        is Overlay.Message -> {
            val card = o.message.card
            // صورة الوصل تُرسم خارج الخيط الرئيسي وتُحفظ PNG لمشاركتها
            val image by produceState<Pair<java.io.File, android.graphics.Bitmap>?>(null, o.message) {
                value = if (card == null) null else withContext(Dispatchers.Default) {
                    try {
                        val f = ReceiptImage.savePng(context, card, "${card.kind}-${card.number}-${System.currentTimeMillis() / 1000}")
                        f to android.graphics.BitmapFactory.decodeFile(f.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = 2 })
                    } catch (_: Exception) {
                        null
                    }
                }
            }
            MessageSheet(
                o.message,
                preview = image?.second,
                onSend = { text ->
                    val file = image?.first
                    val digits = com.bakir.makhzan.core.logic.Phone.normalize(o.message.phone)
                    val sent = if (file != null && Launch.whatsappImage(context, file, text, digits)) {
                        true
                    } else {
                        val link = vm.whatsAppLink(o.message, text) // واتساب غير مثبّت أو تعذّرت الصورة: رابط wa.me بالنص
                        link.isNotEmpty() && Launch.openUrl(context, link)
                    }
                    if (sent) {
                        awaitingSend = Triple(o.message, text, o.existing)
                    }
                    sent
                },
                onCopy = { Launch.copy(context, it); vm.notify("تم نسخ النص") },
                onDismiss = { if (overlay is Overlay.Message) overlay = null },
            )
        }
        is Overlay.UserEditor -> {
            var catalog by remember { mutableStateOf<com.bakir.makhzan.core.cloud.PermissionCatalog?>(null) }
            LaunchedEffect(Unit) { catalog = vm.catalog() ?: run { overlay = null; null } }
            catalog?.let { cat ->
                UserSheet(o.editing, cat, onSave = { vm.saveUser(it, o.editing) }, onDismiss = { if (overlay is Overlay.UserEditor) overlay = null })
            }
        }
        is Overlay.PasswordEditor -> PasswordSheet(o.user, onSave = { vm.setPassword(o.user, it) }, onDismiss = { if (overlay is Overlay.PasswordEditor) overlay = null })
        is Overlay.Confirm -> AlertDialog(
            onDismissRequest = { overlay = null },
            modifier = Modifier.tapSounds(),
            containerColor = Mk.c.surface,
            title = { Text("تأكيد", fontWeight = FontWeight.Bold) },
            text = { Text(o.message, color = Mk.c.inkSoft) },
            confirmButton = {
                TextButton(onClick = { overlay = null; o.onConfirm() }) {
                    Text(o.okText, color = if (o.danger) Mk.c.neg else Mk.c.brand, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = { TextButton(onClick = { overlay = null }) { Text("إلغاء", color = Mk.c.inkSoft) } },
        )
    }
}
