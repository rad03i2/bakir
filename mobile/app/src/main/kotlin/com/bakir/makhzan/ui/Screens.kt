package com.bakir.makhzan.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bakir.makhzan.core.model.Product
import com.bakir.makhzan.core.model.Transaction
import com.bakir.makhzan.presentation.AppState
import com.bakir.makhzan.presentation.DashboardBuilder
import com.bakir.makhzan.presentation.Display
import com.bakir.makhzan.presentation.InventoryList
import com.bakir.makhzan.presentation.TransactionFilter
import com.bakir.makhzan.presentation.TransactionList
import com.bakir.makhzan.presentation.TypeFilter
import com.bakir.makhzan.presentation.lastChangeText

private val ScreenPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 24.dp)

// ================================================================== الرئيسية
@Composable
fun HomeScreen(state: AppState, onNewProduct: () -> Unit, onLoadDemo: () -> Unit, onSeeAllTransactions: () -> Unit, modifier: Modifier = Modifier) {
    val data = DashboardBuilder.build(state)
    LazyColumn(modifier.fillMaxSize(), contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!data.hasProducts) {
            item {
                EmptyState("ابدأ بإضافة أصنافك", "أضف الأصناف التي تتاجر بها ثم سجّل عمليات الشراء والبيع، وسيحسب التطبيق المتوفر والباليتات والأرباح تلقائياً.") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Button(onClick = onNewProduct) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(6.dp)); Text("إضافة صنف") }
                        OutlinedButton(onClick = onLoadDemo) { Text("تحميل بيانات تجريبية") }
                    }
                }
            }
            return@LazyColumn
        }

        // المؤشرات: صفّان من بطاقتين
        items(data.kpis.chunked(2)) { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { k ->
                    AppCard(Modifier.weight(1f)) {
                        Row(Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
                            Column(Modifier.weight(1f).padding(14.dp)) {
                                Text(k.label, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    NumText(k.value, fontWeight = FontWeight.ExtraBold, fontSize = 19.sp, color = signColor(k.sign))
                                    if (k.label != "الأصناف") Text(state.currency, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                                }
                                Text(k.hint, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.5.sp)
                            }
                            Box(Modifier.width(4.dp).fillMaxHeight().background(hexColor(k.accent)))
                        }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }

        item {
            AppCard {
                Column(Modifier.padding(16.dp)) {
                    SectionTitle("تنبيهات المخزون")
                    Spacer(Modifier.height(8.dp))
                    if (data.alerts.isEmpty()) Text("لا توجد تنبيهات. 👍", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    data.alerts.forEach { a ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Dot(hexColor(a.color))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(a.name, fontWeight = FontWeight.Bold)
                                Text(a.availableText, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.5.sp)
                            }
                            StatusBadge(a.status, a.statusText)
                        }
                    }
                }
            }
        }

        if (data.bars.isNotEmpty()) {
            item {
                AppCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionTitle("قيمة المخزون حسب الصنف")
                        data.bars.forEach { b ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(b.name, Modifier.width(96.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Box(
                                    Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceVariant),
                                ) {
                                    Box(Modifier.fillMaxWidth(b.ratio).fillMaxHeight().clip(RoundedCornerShape(50)).background(hexColor(b.color)))
                                }
                                Spacer(Modifier.width(8.dp))
                                NumText(b.valueText, Modifier.width(78.dp), fontSize = 12.5.sp, textAlign = TextAlign.Left)
                            }
                        }
                    }
                }
            }
        }

        item {
            AppCard {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        SectionTitle("آخر الحركات", Modifier.weight(1f))
                        androidx.compose.material3.TextButton(onClick = onSeeAllTransactions) { Text("عرض الكل") }
                    }
                    data.recent.forEachIndexed { i, t ->
                        if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        TransactionRow(t)
                    }
                }
            }
        }
    }
}

// ================================================================== المخزن
@Composable
fun InventoryScreen(
    state: AppState,
    onBuy: (String) -> Unit,
    onSell: (String) -> Unit,
    onNewProduct: () -> Unit,
    onExport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val rows = InventoryList.rows(state, query)
    val t = state.report.totals
    LazyColumn(modifier.fillMaxSize(), contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("جدول المخزن", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                OutlinedButton(onClick = onExport, contentPadding = PaddingValues(horizontal = 14.dp)) { Text("تصدير Excel") }
            }
        }
        if (state.report.rows.isEmpty()) {
            item {
                EmptyState("لا توجد أصناف", "أضف صنفاً أولاً ثم سجّل عمليات الشراء والبيع.") {
                    Button(onClick = onNewProduct) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(6.dp)); Text("إضافة صنف") }
                }
            }
            return@LazyColumn
        }
        item { SearchField(query, { query = it }, "ابحث عن صنف…") }
        if (rows.isEmpty()) item { Text("لا نتائج مطابقة.", Modifier.fillMaxWidth().padding(20.dp), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(rows, key = { it.productId }) { r ->
            AppCard {
                Row(Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
                    Column(Modifier.weight(1f)) {
                        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(r.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
                                NumText("شراء ${r.avgBuy} · بيع ${r.avgSell}", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.5.sp)
                            }
                            StatusBadge(r.row.status, r.statusText)
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        StatsRow("المتوفر" to r.available, "الباليتات" to r.pallets, "المباعة" to r.soldQty)
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        StatsRow("المشتراة" to r.boughtQty, "الرصيد" to r.balance, "الربح الفعلي" to r.profit, signs = listOf(0, r.balanceSign, r.profitSign))
                        Row(
                            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(onClick = { onBuy(r.productId) }, Modifier.weight(1f), contentPadding = PaddingValues(0.dp)) { Text("+ شراء") }
                            OutlinedButton(onClick = { onSell(r.productId) }, Modifier.weight(1f), contentPadding = PaddingValues(0.dp)) { Text("+ بيع") }
                        }
                    }
                    Box(Modifier.width(6.dp).fillMaxHeight().background(hexColor(r.color)))
                }
            }
        }
        // صف المجاميع (يقابل صف المجموع في الإكسل)
        item {
            val s = MaterialTheme.semantic
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(s.totalsBg).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("المجموع", color = s.totalsInk, fontWeight = FontWeight.ExtraBold)
                TotalLine("إجمالي الشراء", Display.num(t.boughtTotal))
                TotalLine("إجمالي المبيعات", Display.num(t.soldTotal))
                TotalLine("الرصيد", Display.num(t.balance))
                TotalLine("الربح الفعلي", Display.num(t.profit))
            }
        }
    }
}

@Composable
private fun TotalLine(label: String, value: String) {
    val ink = MaterialTheme.semantic.totalsInk
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = ink, fontWeight = FontWeight.SemiBold)
        NumText(value, color = ink, fontWeight = FontWeight.ExtraBold)
    }
}

@Composable
private fun StatsRow(vararg cells: Pair<String, String>, signs: List<Int> = emptyList()) {
    Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
        cells.forEachIndexed { i, (label, value) ->
            Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 9.dp)) {
                Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.5.sp)
                NumText(value, fontWeight = FontWeight.ExtraBold, color = signColor(signs.getOrElse(i) { 0 }), fontSize = 14.5.sp)
            }
            if (i < cells.size - 1) Box(Modifier.width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
        }
    }
}

// ================================================================== الحركات
@Composable
fun TransactionsScreen(
    state: AppState,
    onNew: () -> Unit,
    onEdit: (Transaction) -> Unit,
    onDelete: (Transaction) -> Unit,
    onExport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var type by rememberSaveable { mutableStateOf(TypeFilter.All) }
    var productId by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val data = TransactionList.build(state, TransactionFilter(type, productId, query))

    LazyColumn(modifier.fillMaxSize(), contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("الحركات", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                OutlinedButton(onClick = onExport, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("Excel") }
                Button(onClick = onNew, contentPadding = PaddingValues(horizontal = 12.dp)) { Icon(Icons.Default.Add, null); Text("حركة") }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf(TypeFilter.All to "الكل", TypeFilter.Buy to "شراء", TypeFilter.Sell to "بيع").forEach { (f, label) ->
                    FilterChip(selected = type == f, onClick = { type = f }, label = { Text(label) })
                }
                ProductFilterMenu(state, productId) { productId = it }
            }
        }
        item { SearchField(query, { query = it }, "بحث: صنف، زبون، ملاحظة…") }
        item {
            AppCard {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text(data.summary, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.5.sp)
                    if (data.items.isEmpty()) Text("لا توجد حركات.", Modifier.fillMaxWidth().padding(24.dp), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    data.items.forEachIndexed { i, t ->
                        if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        TransactionRow(t, onEdit = { onEdit(t.model) }, onDelete = { onDelete(t.model) })
                    }
                }
            }
        }
    }
}

@Composable
private fun ProductFilterMenu(state: AppState, selected: String?, onSelect: (String?) -> Unit) {
    var open by androidx.compose.runtime.remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = selected != null,
            onClick = { open = true },
            label = { Text(state.product(selected ?: "")?.name ?: "كل الأصناف", maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(100.dp)) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("كل الأصناف") }, onClick = { onSelect(null); open = false })
            state.activeProducts.forEach { p -> DropdownMenuItem(text = { Text(p.name) }, onClick = { onSelect(p.id); open = false }) }
        }
    }
}

// ================================================================== الأصناف
@Composable
fun ProductsScreen(state: AppState, onNew: () -> Unit, onEdit: (Product) -> Unit, onDelete: (Product) -> Unit, modifier: Modifier = Modifier) {
    LazyColumn(modifier.fillMaxSize(), contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("الأصناف", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Button(onClick = onNew, contentPadding = PaddingValues(horizontal = 14.dp)) { Icon(Icons.Default.Add, null); Text("صنف جديد") }
            }
        }
        if (state.report.rows.isEmpty()) {
            item { EmptyState("لا توجد أصناف", "أضف أول صنف لتبدأ.") { Button(onClick = onNew) { Text("+ إضافة صنف") } } }
        }
        items(state.report.rows, key = { it.id }) { r ->
            val p = r.product
            AppCard {
                Row(Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
                    Column(Modifier.weight(1f).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(p.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
                            IconButton(onClick = { onEdit(p) }) { Icon(Icons.Default.Edit, "تعديل", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                            IconButton(onClick = { onDelete(p) }) { Icon(Icons.Default.Delete, "حذف", tint = MaterialTheme.colorScheme.error) }
                        }
                        KeyValue("سعر الشراء الافتراضي", Display.num(p.buyPrice))
                        KeyValue("سعر البيع الافتراضي", Display.num(p.sellPrice))
                        KeyValue("الوحدة", p.unit, numeric = false)
                        KeyValue("قطع بالباليتة", if (p.perPallet.signum() > 0) Display.num(p.perPallet) else "-")
                        KeyValue("حد التنبيه", if (p.minStock.signum() > 0) Display.num(p.minStock) else "-")
                        Row(Modifier.fillMaxWidth().padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("المتوفر", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                            StatusBadge(r.status, Display.num(r.available))
                        }
                    }
                    Box(Modifier.width(6.dp).fillMaxHeight().background(hexColor(p.color)))
                }
            }
        }
    }
}

@Composable
private fun KeyValue(key: String, value: String, numeric: Boolean = true) {
    Row(Modifier.fillMaxWidth().padding(end = 12.dp)) {
        Text(key, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
        if (numeric) NumText(value, fontSize = 13.sp) else Text(value, fontSize = 13.sp)
    }
}

// ================================================================== المزيد
@Composable
fun MoreScreen(
    state: AppState,
    dataPath: String,
    onSaveSettings: (String, String) -> Unit,
    onExportInventory: () -> Unit,
    onExportTransactions: () -> Unit,
    onBackup: () -> Unit,
    onShareBackup: () -> Unit,
    onImport: () -> Unit,
    onLoadDemo: () -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var shop by rememberSaveable(state.db.settings.shopName) { mutableStateOf(state.db.settings.shopName) }
    var cur by rememberSaveable(state.db.settings.currency) { mutableStateOf(state.db.settings.currency) }
    val isEmpty = state.activeProducts.isEmpty()
    val version = "0.2.0"

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(ScreenPadding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("المزيد", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)

        AppCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionTitle("بيانات المحل")
                OutlinedTextField(shop, { shop = it }, Modifier.fillMaxWidth(), label = { Text("اسم المحل / المخزن") }, singleLine = true)
                OutlinedTextField(cur, { if (it.length <= 8) cur = it }, Modifier.fillMaxWidth(), label = { Text("رمز العملة") }, singleLine = true)
                Button(onClick = { onSaveSettings(shop, cur) }, Modifier.fillMaxWidth()) { Text("حفظ") }
            }
        }

        AppCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTitle("التصدير والنسخ الاحتياطي")
                OutlinedButton(onClick = onExportInventory, Modifier.fillMaxWidth()) { Text("جدول المخزن (Excel)") }
                OutlinedButton(onClick = onExportTransactions, Modifier.fillMaxWidth()) { Text("الحركات (Excel)") }
                OutlinedButton(onClick = onBackup, Modifier.fillMaxWidth()) { Text("نسخة احتياطية كاملة") }
                OutlinedButton(onClick = onShareBackup, Modifier.fillMaxWidth()) { Text("مشاركة النسخة (واتساب…)") }
            }
        }

        AppCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionTitle("المزامنة بين الأجهزة")
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.primaryContainer).padding(12.dp)) {
                    Text(
                        "المزامنة التلقائية عبر الإنترنت ستُضاف قريباً. حالياً: صدّر نسخة احتياطية من أحد الجهازين ثم ادمجها في الآخر — يُدمج الأحدث ولا يضيع شيء.",
                        color = MaterialTheme.colorScheme.onPrimaryContainer, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, lineHeight = 21.sp,
                    )
                }
                Button(onClick = onImport, Modifier.fillMaxWidth()) { Text("دمج نسخة من جهاز آخر") }
                InfoLine("آخر تعديل", lastChangeText(state.db))
                InfoLine("معرّف هذا الجهاز", state.db.deviceId.take(8))
            }
        }

        AppCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTitle("بيانات وحذف")
                if (isEmpty) OutlinedButton(onClick = onLoadDemo, Modifier.fillMaxWidth()) { Text("تحميل بيانات تجريبية") }
                Button(
                    onClick = onReset, Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.error),
                ) { Text("مسح كل بيانات هذا الجهاز") }
                Spacer(Modifier.height(4.dp))
                InfoLine("النسخة", version)
                InfoLine("المنصة", "تطبيق أندرويد")
                InfoLine("ملف البيانات", dataPath, small = true)
            }
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String, small: Boolean = false) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
        Spacer(Modifier.width(12.dp))
        NumText(value, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = if (small) 11.sp else 13.sp, textAlign = TextAlign.Right)
    }
}
