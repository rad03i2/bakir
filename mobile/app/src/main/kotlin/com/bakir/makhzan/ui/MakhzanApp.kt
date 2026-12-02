package com.bakir.makhzan.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.bakir.makhzan.core.model.Product
import com.bakir.makhzan.core.model.Transaction
import com.bakir.makhzan.core.model.TransactionType
import com.bakir.makhzan.presentation.AppState
import com.bakir.makhzan.presentation.BackupImport
import com.bakir.makhzan.presentation.ImportParse
import com.bakir.makhzan.presentation.ProductForm
import com.bakir.makhzan.presentation.TransactionFormLogic
import com.bakir.makhzan.ui.components.MkBottomBar
import com.bakir.makhzan.ui.components.MkToast
import com.bakir.makhzan.ui.components.NavTab
import com.bakir.makhzan.ui.components.ToastVisuals
import com.bakir.makhzan.ui.screens.HomeActions
import com.bakir.makhzan.ui.screens.HomeScreen
import com.bakir.makhzan.ui.screens.InventoryActions
import com.bakir.makhzan.ui.screens.InventoryScreen
import com.bakir.makhzan.ui.screens.MoreActions
import com.bakir.makhzan.ui.screens.MoreScreen
import com.bakir.makhzan.ui.screens.TransactionsActions
import com.bakir.makhzan.ui.screens.TransactionsScreen
import com.bakir.makhzan.ui.sheets.ProductSheet
import com.bakir.makhzan.ui.sheets.QuickAddSheet
import com.bakir.makhzan.ui.sheets.TransactionSheet
import com.bakir.makhzan.ui.theme.Mk
import com.bakir.makhzan.ui.theme.MakhzanTheme
import com.bakir.makhzan.ui.theme.Motion
import com.bakir.makhzan.ui.theme.Ph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** النوافذ المفتوحة فوق الشاشة الحالية. */
private sealed interface Overlay {
    data object QuickAdd : Overlay
    data class ProductEditor(val editing: Product?) : Overlay
    data class TransactionEditor(val type: TransactionType, val productId: String?, val editing: Transaction?) : Overlay
    data class Confirm(val message: String, val okText: String, val danger: Boolean, val onConfirm: () -> Unit) : Overlay
}

private val Tabs = listOf(
    NavTab("الرئيسية", Ph.House, Ph.HouseFill),
    NavTab("المخزن", Ph.Package, Ph.PackageFill),
    NavTab("الحركات", Ph.ArrowsLeftRight, Ph.ArrowsLeftRightFill),
    NavTab("المزيد", Ph.GearSix, Ph.GearSixFill),
)

@Composable
fun MakhzanApp(vm: MakhzanViewModel) {
    MakhzanTheme {
        val boot by vm.boot.collectAsStateWithLifecycle()
        Surface(Modifier.fillMaxSize(), color = Mk.c.bg) {
            when (val b = boot) {
                Boot.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Mk.c.brand) }
                is Boot.Failed -> FailedScreen(b.path)
                Boot.Ready -> MainScaffold(vm)
            }
        }
    }
}

@Composable
private fun FailedScreen(path: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("تعذّر فتح البيانات", style = MaterialTheme.typography.titleLarge, color = Mk.c.ink)
            Text(
                "لم يتم تعديل أي شيء. أغلق التطبيق وأعد تشغيله، وإن تكرر الخطأ فاحتفظ بملف البيانات:\n$path",
                Modifier.padding(top = 12.dp), color = Mk.c.inkSoft,
            )
        }
    }
}

@Composable
private fun MainScaffold(vm: MakhzanViewModel) {
    val state: AppState = vm.state.collectAsStateWithLifecycle().value ?: return
    // الإجراءات المحفوظة (remember) يجب ألا تلتقط نسخة قديمة من الحالة: نقرأها دائماً عبر هذا المرجع
    val current by rememberUpdatedState(state)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var overlay by remember { mutableStateOf<Overlay?>(null) }

    // حالة التمرير لكل تبويب تبقى عند التنقل
    val homeList = rememberLazyListState()
    val inventoryList = rememberLazyListState()
    val transactionsList = rememberLazyListState()
    val moreList = rememberLazyListState()

    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(ToastVisuals(it.text, it.isError)) } }
    BackHandler(enabled = tab != 0 && overlay == null) { tab = 0 }

    // ------------------------------------------------------------ عمليات مشتركة
    fun openTransaction(type: TransactionType, productId: String? = null) {
        if (current.activeProducts.isEmpty()) {
            vm.notify("أضف صنفاً أولاً", isError = true)
            overlay = Overlay.ProductEditor(null)
        } else overlay = Overlay.TransactionEditor(type, productId, null)
    }

    fun askDeleteTransaction(tx: Transaction) {
        val check = vm.checkDeleteTransaction(tx)
        if (!check.allowed) vm.notify(check.blockedReason!!, isError = true)
        else overlay = Overlay.Confirm("حذف هذه الحركة؟", "حذف", true) { vm.deleteTransaction(tx) }
    }

    fun askDeleteProduct(p: Product) {
        val check = vm.checkDeleteProduct(p)
        if (!check.allowed) vm.notify(check.blockedReason!!, isError = true)
        else overlay = Overlay.Confirm("حذف الصنف «${p.name}»؟", "حذف", true) { vm.deleteProduct(p) }
    }

    fun export(name: String, mime: String, content: () -> String, bom: Boolean, share: Boolean = false) {
        scope.launch {
            try {
                val uri = withContext(Dispatchers.IO) { FileOps.saveToDownloads(context, name, mime, content(), bom) }
                vm.notify("تم الحفظ في: التنزيلات/Makhzan/$name")
                if (share) FileOps.share(context, uri, mime)
            } catch (e: Exception) {
                vm.notify("تعذّر الحفظ: ${e.message}", isError = true)
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = try {
                withContext(Dispatchers.IO) { FileOps.readText(context, uri) }
            } catch (e: Exception) {
                vm.notify("تعذّر قراءة الملف: ${e.message}", isError = true)
                return@launch
            }
            when (val parsed = BackupImport.parse(text)) {
                is ImportParse.Invalid -> vm.notify(parsed.message, isError = true)
                is ImportParse.Valid -> {
                    val merge = BackupImport.merge(vm.currentDb, parsed.remote)
                    if (!merge.hasChanges) vm.notify("لا جديد في هذه النسخة — بياناتك محدّثة")
                    else overlay = Overlay.Confirm(BackupImport.confirmText(merge), "دمج", false) { vm.applyMerge(merge) }
                }
            }
        }
    }

    val day = vm.today.toString()
    val exportInventory = { export("المخزن-$day.csv", "text/csv", vm::inventoryCsv, bom = true) }
    val exportTransactions = { export("الحركات-$day.csv", "text/csv", vm::transactionsCsv, bom = true) }

    val home = remember {
        HomeActions(
            onBuy = { openTransaction(TransactionType.Buy) }, onSell = { openTransaction(TransactionType.Sell) },
            onNewProduct = { overlay = Overlay.ProductEditor(null) }, onExport = { exportInventory() },
            onOpenSettings = { tab = 3 }, onSeeTransactions = { tab = 2 }, onLoadDemo = { vm.loadDemo(); tab = 1 },
        )
    }

    Scaffold(
        containerColor = Mk.c.bg,
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) { MkToast(it) } },
        bottomBar = {
            MkBottomBar(Tabs, tab, { tab = it }, onAdd = { overlay = Overlay.QuickAdd }, addOpen = overlay is Overlay.QuickAdd)
        },
    ) { padding ->
        AnimatedContent(
            targetState = tab,
            modifier = Modifier.padding(bottom = padding.calculateBottomPadding()).fillMaxSize(),
            transitionSpec = {
                // RTL: التبويب الأعلى ترتيباً على اليسار، فيدخل المحتوى الجديد من جهته
                val dir = if (targetState > initialState) -1 else 1
                (fadeIn(tween(240, delayMillis = 70)) + slideInHorizontally(Motion.normal()) { dir * it / 14 }) togetherWith
                    (fadeOut(tween(110)) + slideOutHorizontally(Motion.fast()) { -dir * it / 14 })
            },
            label = "tabs",
        ) { t ->
            when (t) {
                0 -> HomeScreen(state, vm.today, home, listState = homeList)
                1 -> InventoryScreen(
                    state,
                    InventoryActions(
                        onBuy = { openTransaction(TransactionType.Buy, it) }, onSell = { openTransaction(TransactionType.Sell, it) },
                        onEdit = { id -> current.product(id)?.let { overlay = Overlay.ProductEditor(it) } },
                        onNewProduct = { overlay = Overlay.ProductEditor(null) }, onExport = { exportInventory() },
                    ),
                    listState = inventoryList,
                )
                2 -> TransactionsScreen(
                    state, vm.today,
                    TransactionsActions(onEdit = { overlay = Overlay.TransactionEditor(it.type, it.productId, it) }, onExport = { exportTransactions() }),
                    listState = transactionsList,
                )
                else -> MoreScreen(
                    state, vm.dataPath,
                    MoreActions(
                        onSaveSettings = vm::saveSettings, onExportInventory = { exportInventory() }, onExportTransactions = { exportTransactions() },
                        onBackup = { export("makhzan-backup-$day.json", "application/json", vm::backupJson, bom = false) },
                        onShareBackup = { export("makhzan-backup-$day.json", "application/json", vm::backupJson, bom = false, share = true) },
                        onImport = { importLauncher.launch(arrayOf("application/json", "text/*", "*/*")) },
                        onLoadDemo = { vm.loadDemo(); tab = 1 },
                        onReset = {
                            overlay = Overlay.Confirm("سيتم مسح كل الأصناف والحركات من هذا الجهاز نهائياً. هل أنت متأكد؟ (يُنصح بأخذ نسخة احتياطية أولاً)", "مسح الكل", true) { vm.reset() }
                        },
                    ),
                    listState = moreList,
                )
            }
        }
    }

    // ------------------------------------------------------------ النوافذ
    when (val o = overlay) {
        null -> Unit
        Overlay.QuickAdd -> QuickAddSheet(
            onBuy = { openTransaction(TransactionType.Buy) },
            onSell = { openTransaction(TransactionType.Sell) },
            onProduct = { overlay = Overlay.ProductEditor(null) },
            onDismiss = { overlay = null },
        )
        is Overlay.ProductEditor -> ProductSheet(
            title = if (o.editing == null) "صنف جديد" else "تعديل صنف",
            initial = o.editing?.let(ProductForm::from) ?: ProductForm.empty(state.db),
            currency = state.currency,
            onSave = { vm.saveProduct(it, o.editing) },
            onDismiss = { overlay = null },
            onDelete = o.editing?.let { p -> { askDeleteProduct(p) } },
        )
        is Overlay.TransactionEditor -> TransactionSheet(
            title = if (o.editing == null) "حركة جديدة" else "تعديل حركة",
            state = state, editing = o.editing,
            initial = o.editing?.let(TransactionFormLogic::fromTransaction) ?: TransactionFormLogic.newForm(state, o.type, o.productId, vm.today),
            onSave = { vm.saveTransaction(it, o.editing) },
            onDismiss = { overlay = null },
            onDelete = o.editing?.let { tx -> { askDeleteTransaction(tx) } },
        )
        is Overlay.Confirm -> AlertDialog(
            onDismissRequest = { overlay = null },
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
