package com.bakir.makhzan.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Sell
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bakir.makhzan.MakhzanViewModel
import com.bakir.makhzan.Boot
import com.bakir.makhzan.core.model.Product
import com.bakir.makhzan.core.model.Transaction
import com.bakir.makhzan.core.model.TransactionType
import com.bakir.makhzan.presentation.AppState
import com.bakir.makhzan.presentation.BackupImport
import com.bakir.makhzan.presentation.ImportParse
import com.bakir.makhzan.presentation.ProductForm
import com.bakir.makhzan.presentation.TransactionFormLogic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class SnackVisuals(override val message: String, val isError: Boolean) : SnackbarVisuals {
    override val actionLabel: String? = null
    override val withDismissAction: Boolean = false
    override val duration = androidx.compose.material3.SnackbarDuration.Short
}

/** النوافذ المفتوحة فوق الشاشة الحالية. */
private sealed interface Overlay {
    data class ProductEditor(val editing: Product?) : Overlay
    data class TransactionEditor(val type: TransactionType, val productId: String?, val editing: Transaction?) : Overlay
    data class Confirm(val message: String, val okText: String, val danger: Boolean, val onConfirm: () -> Unit) : Overlay
}

private data class Tab(val title: String, val icon: ImageVector)

private val Tabs = listOf(
    Tab("الرئيسية", Icons.Filled.Home),
    Tab("المخزن", Icons.Filled.Inventory2),
    Tab("الحركات", Icons.Filled.SwapHoriz),
    Tab("الأصناف", Icons.Filled.Sell),
    Tab("المزيد", Icons.Filled.MoreHoriz),
)

@Composable
fun MakhzanApp(vm: MakhzanViewModel) {
    MakhzanTheme {
        // التطبيق عربي فقط: الاتجاه RTL مهما كانت لغة الجهاز
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            val boot by vm.boot.collectAsStateWithLifecycle()
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                when (val b = boot) {
                    Boot.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    is Boot.Failed -> FailedScreen(b.path)
                    Boot.Ready -> MainScaffold(vm)
                }
            }
        }
    }
}

@Composable
private fun FailedScreen(path: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("تعذّر فتح البيانات", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(
                "لم يتم تعديل أي شيء. أغلق التطبيق وأعد تشغيله، وإن تكرر الخطأ فاحتفظ بملف البيانات:\n$path",
                Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScaffold(vm: MakhzanViewModel) {
    val state: AppState = vm.state.collectAsStateWithLifecycle().value ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var overlay by remember { mutableStateOf<Overlay?>(null) }

    LaunchedEffect(Unit) {
        vm.messages.collect { snackbar.showSnackbar(SnackVisuals(it.text, it.isError)) }
    }
    BackHandler(enabled = tab != 0 && overlay == null) { tab = 0 }

    // ------------------------------------------------------------ عمليات مشتركة
    fun openTransaction(type: TransactionType, productId: String? = null) {
        if (state.activeProducts.isEmpty()) {
            vm.notify("أضف صنفاً أولاً", isError = true)
            overlay = Overlay.ProductEditor(null)
        } else overlay = Overlay.TransactionEditor(type, productId, null)
    }

    fun confirmDeleteTransaction(tx: Transaction) {
        val check = vm.checkDeleteTransaction(tx)
        if (!check.allowed) vm.notify(check.blockedReason!!, isError = true)
        else overlay = Overlay.Confirm("حذف هذه الحركة؟", "حذف", true) { vm.deleteTransaction(tx) }
    }

    fun confirmDeleteProduct(p: Product) {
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

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(state.db.settings.shopName, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1)
                        Text(Tabs[tab].title, fontSize = 12.sp, color = androidx.compose.ui.graphics.Color(0xCCFFFFFF))
                    }
                },
                actions = {
                    Button(
                        onClick = { openTransaction(TransactionType.Buy) },
                        colors = ButtonDefaults.buttonColors(containerColor = androidx.compose.ui.graphics.Color(0x29FFFFFF), contentColor = androidx.compose.ui.graphics.Color.White),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                        modifier = Modifier.padding(end = 8.dp),
                    ) { Text("+ شراء", fontWeight = FontWeight.Bold) }
                    Button(
                        onClick = { openTransaction(TransactionType.Sell) },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary, contentColor = MaterialTheme.colorScheme.onSecondary),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                        modifier = Modifier.padding(end = 10.dp),
                    ) { Text("+ بيع", fontWeight = FontWeight.Bold) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = androidx.compose.ui.graphics.Color(0xFF0F766E), titleContentColor = androidx.compose.ui.graphics.Color.White),
            )
        },
        bottomBar = {
            NavigationBar {
                Tabs.forEachIndexed { i, t ->
                    NavigationBarItem(selected = tab == i, onClick = { tab = i }, icon = { Icon(t.icon, contentDescription = t.title) }, label = { Text(t.title, fontSize = 11.5.sp) })
                }
            }
        },
        snackbarHost = {
            SnackbarHost(snackbar) { data ->
                val err = (data.visuals as? SnackVisuals)?.isError == true
                Snackbar(
                    containerColor = if (err) MaterialTheme.colorScheme.error else androidx.compose.ui.graphics.Color(0xFF10222B),
                    contentColor = androidx.compose.ui.graphics.Color.White,
                ) { Text(data.visuals.message, fontWeight = FontWeight.SemiBold) }
            }
        },
    ) { padding ->
        val mod = Modifier.padding(padding)
        when (tab) {
            0 -> HomeScreen(state, onNewProduct = { overlay = Overlay.ProductEditor(null) }, onLoadDemo = { vm.loadDemo(); tab = 1 }, onSeeAllTransactions = { tab = 2 }, modifier = mod)
            1 -> InventoryScreen(
                state, onBuy = { openTransaction(TransactionType.Buy, it) }, onSell = { openTransaction(TransactionType.Sell, it) },
                onNewProduct = { overlay = Overlay.ProductEditor(null) },
                onExport = { export("المخزن-$day.csv", "text/csv", vm::inventoryCsv, bom = true) }, modifier = mod,
            )
            2 -> TransactionsScreen(
                state, onNew = { openTransaction(TransactionType.Buy) },
                onEdit = { overlay = Overlay.TransactionEditor(it.type, it.productId, it) }, onDelete = ::confirmDeleteTransaction,
                onExport = { export("الحركات-$day.csv", "text/csv", vm::transactionsCsv, bom = true) }, modifier = mod,
            )
            3 -> ProductsScreen(state, onNew = { overlay = Overlay.ProductEditor(null) }, onEdit = { overlay = Overlay.ProductEditor(it) }, onDelete = ::confirmDeleteProduct, modifier = mod)
            else -> MoreScreen(
                state, vm.dataPath,
                onSaveSettings = vm::saveSettings,
                onExportInventory = { export("المخزن-$day.csv", "text/csv", vm::inventoryCsv, bom = true) },
                onExportTransactions = { export("الحركات-$day.csv", "text/csv", vm::transactionsCsv, bom = true) },
                onBackup = { export("makhzan-backup-$day.json", "application/json", vm::backupJson, bom = false) },
                onShareBackup = { export("makhzan-backup-$day.json", "application/json", vm::backupJson, bom = false, share = true) },
                onImport = { importLauncher.launch(arrayOf("application/json", "text/*", "*/*")) },
                onLoadDemo = { vm.loadDemo(); tab = 1 },
                onReset = {
                    overlay = Overlay.Confirm("سيتم مسح كل الأصناف والحركات من هذا الجهاز نهائياً. هل أنت متأكد؟ (يُنصح بأخذ نسخة احتياطية أولاً)", "مسح الكل", true) { vm.reset() }
                },
                modifier = mod,
            )
        }
    }

    // ------------------------------------------------------------ النوافذ
    when (val o = overlay) {
        null -> Unit
        is Overlay.ProductEditor -> ProductSheet(
            title = if (o.editing == null) "صنف جديد" else "تعديل صنف",
            initial = o.editing?.let(ProductForm::from) ?: ProductForm.empty(state.db),
            onSave = { vm.saveProduct(it, o.editing) },
            onDismiss = { overlay = null },
        )
        is Overlay.TransactionEditor -> TransactionSheet(
            title = if (o.editing == null) "حركة جديدة" else "تعديل حركة",
            state = state,
            editing = o.editing,
            initial = o.editing?.let(TransactionFormLogic::fromTransaction) ?: TransactionFormLogic.newForm(state, o.type, o.productId, vm.today),
            onSave = { vm.saveTransaction(it, o.editing) },
            onDismiss = { overlay = null },
        )
        is Overlay.Confirm -> AlertDialog(
            onDismissRequest = { overlay = null },
            title = { Text("تأكيد", fontWeight = FontWeight.Bold) },
            text = { Text(o.message) },
            confirmButton = {
                TextButton(onClick = { overlay = null; o.onConfirm() }) {
                    Text(o.okText, color = if (o.danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = { TextButton(onClick = { overlay = null }) { Text("إلغاء") } },
        )
    }
}
