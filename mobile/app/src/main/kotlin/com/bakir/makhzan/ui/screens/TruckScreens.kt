package com.bakir.makhzan.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bakir.makhzan.presentation.AppState
import com.bakir.makhzan.presentation.Display
import com.bakir.makhzan.presentation.TrailerLineRow
import com.bakir.makhzan.presentation.TruckExpenses
import com.bakir.makhzan.presentation.TruckItem
import com.bakir.makhzan.presentation.TruckItemRow
import com.bakir.makhzan.presentation.TruckList
import com.bakir.makhzan.ui.components.Dot
import com.bakir.makhzan.ui.components.EmptyState
import com.bakir.makhzan.ui.components.Ic
import com.bakir.makhzan.ui.components.IconTile
import com.bakir.makhzan.ui.components.NumText
import com.bakir.makhzan.ui.components.Pill
import com.bakir.makhzan.ui.components.RoundIconButton
import com.bakir.makhzan.ui.components.ScreenHeader
import com.bakir.makhzan.ui.components.SearchField
import com.bakir.makhzan.ui.components.SectionHeader
import com.bakir.makhzan.ui.components.SurfaceCard
import com.bakir.makhzan.ui.components.hexColor
import com.bakir.makhzan.ui.sheets.OutlinedSheetButton
import com.bakir.makhzan.ui.sheets.PrimaryButton
import com.bakir.makhzan.ui.theme.Mk
import com.bakir.makhzan.ui.theme.Ph
import java.math.BigDecimal

private val HPad = 18.dp

class TruckActions(val onOpen: (String) -> Unit, val onNew: () -> Unit, val onBack: () -> Unit)

// ================================================================== سجل التريلات
@Composable
fun TrucksScreen(state: AppState, actions: TruckActions, modifier: Modifier = Modifier, listState: LazyListState = rememberLazyListState()) {
    val c = Mk.c
    var query by rememberSaveable { mutableStateOf("") }
    val finance = state.access.canSeeFinance
    val rows = remember(state, query) { TruckList.rows(state.db, query, finance, state.today, state.trailerReports) }
    val stats = remember(rows, finance) { TruckList.stats(rows, finance) }
    val any = state.db.trucks.any { !it.deleted }
    LazyColumn(modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            ScreenHeader("التريلات", "${stats.countText} · منها ${stats.openCountText} جارية", Modifier.statusBarsPadding(), onBack = actions.onBack) {
                if (state.access.canCreateTrucks) RoundIconButton(Ph.Plus, "تريلة جديدة", actions.onNew, tint = Color.White, bg = c.purchase)
            }
        }
        if (!any) {
            item {
                SurfaceCard(Modifier.padding(horizontal = HPad)) {
                    EmptyState(
                        Ph.TruckTrailerFill, "لا توجد تريلات بعد",
                        "عند وصول تريلة سجّلها هنا ثم أضف منتجاتها (المنتجات والكميات)؛ تدخل كلها المخزن تلقائياً، ويُحسب لكل تريلة ربحها وتواريخها وإيجارها ومصروفاتها بشكل مستقل.",
                    ) {
                        if (state.access.canCreateTrucks) PrimaryButton("تريلة جديدة", Ph.TruckTrailerFill, actions.onNew, color = c.purchase)
                    }
                }
            }
            return@LazyColumn
        }
        if (finance) item {
            Row(Modifier.padding(horizontal = HPad), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TotalChip("جارية الآن", stats.openCountText, c.purchase, c.purchaseSoft, Modifier.weight(1f))
                TotalChip("إجمالي الأرباح", stats.totalProfitText, tagColor(stats.totalProfitTag), c.surface, Modifier.weight(1f))
            }
        }
        item { SearchField(query, { query = it }, "رقم التريلة، اللوحة، السائق، المورد…", Modifier.padding(horizontal = HPad)) }
        if (rows.isEmpty()) item { Text("لا نتائج مطابقة.", Modifier.fillMaxWidth().padding(28.dp), textAlign = TextAlign.Center, color = c.inkSoft) }
        items(rows, key = { it.id }) { r -> TruckCard(r, actions, Modifier.padding(horizontal = HPad)) }
    }
}

/** لون الرقم بحسب إشارته: أخضر للربح وأحمر للخسارة. */
@Composable
private fun tagColor(tag: String): Color = when (tag) {
    "pos" -> Mk.c.sale
    "neg" -> Mk.c.neg
    else -> Mk.c.ink
}

/** شارة الحالة: جارية (أزرق) أو منتهية (رمادي). */
@Composable
private fun StatusPill(r: TruckItem) {
    val c = Mk.c
    if (r.isOpen) Pill(r.statusText, c.purchase, c.purchaseSoft, dot = true) else Pill(r.statusText, c.inkSoft, c.surfaceAlt)
}

@Composable
private fun TruckCard(r: TruckItem, actions: TruckActions, modifier: Modifier) {
    val c = Mk.c
    SurfaceCard(modifier, onClick = { actions.onOpen(r.id) }) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IconTile(Ph.TruckTrailerFill, c.purchase, c.purchaseSoft, size = 52.dp, radius = 17.dp, iconSize = 27.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(r.title, style = MaterialTheme.typography.titleMedium, color = c.ink)
                        StatusPill(r)
                    }
                    Text(r.periodText, style = MaterialTheme.typography.bodySmall, color = c.inkSoft)
                    if (r.sub.isNotEmpty()) Text(r.sub, style = MaterialTheme.typography.labelSmall, color = c.inkFaint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (r.showFinance) {
                HorizontalDivider(color = c.outlineSoft)
                Row(Modifier.fillMaxWidth()) {
                    MiniStat("المشتريات", r.purchasesText, c.ink, Modifier.weight(1f))
                    MiniStat("المبيعات", r.salesText, c.ink, Modifier.weight(1f))
                    MiniStat("الربح", r.profitText, tagColor(r.profitTag), Modifier.weight(1f), bold = true)
                }
            } else {
                Text(r.itemsText, style = MaterialTheme.typography.labelMedium, color = c.inkSoft)
            }
        }
    }
}

@Composable
private fun MiniStat(label: String, value: String, color: Color, modifier: Modifier, bold: Boolean = false) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = Mk.c.inkSoft)
        NumText(value, color = color, fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium, style = MaterialTheme.typography.titleSmall)
    }
}

// ================================================================== تفاصيل تريلة
class TruckDetailActions(
    val onBack: () -> Unit,
    val onEdit: () -> Unit,
    val onAddItem: () -> Unit,
    val onEditItem: (TruckItemRow) -> Unit,
    /** إنهاء التريلة اليوم (تاريخ انتهاء يدوي). */
    val onClose: () -> Unit = {},
    /** إلغاء الانتهاء اليدوي. */
    val onReopen: () -> Unit = {},
    val onExpenses: (Boolean) -> Unit = {},
    val onTable: () -> Unit = {},
)

@Composable
fun TruckDetailScreen(state: AppState, truckId: String, actions: TruckDetailActions, modifier: Modifier = Modifier, listState: LazyListState = rememberLazyListState()) {
    val c = Mk.c
    val d = remember(state, truckId) { TruckList.detail(state, truckId) }
    if (d == null) {
        LaunchedEffect(Unit) { actions.onBack() }
        return
    }
    val it = d.item
    val finance = state.access.canSeeFinance
    LazyColumn(modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            ScreenHeader(it.title, it.periodText, Modifier.statusBarsPadding(), onBack = actions.onBack) {
                RoundIconButton(com.bakir.makhzan.R.drawable.inventory_table, "جدول التريلة", actions.onTable)
                if (state.access.canEditTrucks) RoundIconButton(Ph.PencilSimple, "تعديل", actions.onEdit)
            }
        }
        item {
            Row(Modifier.padding(horizontal = HPad).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatusPill(it)
                Text(it.itemsText, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = c.inkSoft)
            }
        }
        item {
            SurfaceCard(Modifier.padding(horizontal = HPad)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    InfoLine(Ph.Storefront, "المورد", it.supplier)
                    InfoLine(Ph.User, "السائق", listOf(it.driver, it.model.driverPhone).filter { s -> s.isNotEmpty() }.joinToString(" · "))
                    InfoLine(Ph.TruckTrailer, "اللوحة", it.plate)
                    if (it.model.note.isNotEmpty()) InfoLine(Ph.NotePencil, "ملاحظة", it.model.note)
                }
            }
        }
        // ---- التواريخ: دخول وشراء وأول بيع وانتهاء الكمية وانتهاء التريلة والمدة
        item {
            SurfaceCard(Modifier.padding(horizontal = HPad)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row { DateCell("تاريخ الدخول", it.entryText, Modifier.weight(1f)); DateCell("تاريخ الشراء", it.purchaseText, Modifier.weight(1f)) }
                    Row { DateCell("أول بيع", it.firstSaleText, Modifier.weight(1f)); DateCell("انتهاء الكمية", it.quantityEndText, Modifier.weight(1f)) }
                    Row { DateCell("انتهاء التريلة", it.endText, Modifier.weight(1f)); DateCell("المدة", it.daysText, Modifier.weight(1f)) }
                }
            }
        }
        if (d.canClose) item { Box(Modifier.padding(horizontal = HPad)) { OutlinedSheetButton("إنهاء التريلة اليوم", Ph.CheckCircle, actions.onClose) } }
        if (d.canReopen) item { Box(Modifier.padding(horizontal = HPad)) { OutlinedSheetButton("إلغاء الانتهاء اليدوي", Ph.ArrowCounterClockwise, actions.onReopen) } }
        // ---- الحساب المستقل: مشتريات وإيجار ومصروفات ومبيعات وربح
        if (finance) item {
            Column(Modifier.padding(horizontal = HPad), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TotalChip("المشتريات", it.purchasesText, c.ink, c.surface, Modifier.weight(1f))
                    TotalChip("الإيجار", it.rentText, c.warn, c.warnSoft, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TotalChip("المصروفات", it.expensesText, c.warn, c.warnSoft, Modifier.weight(1f).clip(RoundedCornerShape(18.dp))
                        .clickable(enabled = TruckExpenses.canEdit(state.access)) { actions.onExpenses(TruckExpenses.visible(it.model).isEmpty()) })
                    TotalChip("المبيعات", it.salesText, c.sale, c.saleSoft, Modifier.weight(1f))
                }
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(c.brandSoft).padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("الربح", color = c.onBrandSoft, style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("الصافي بعد التكلفة", color = c.onBrandSoft.copy(alpha = 0.8f), style = MaterialTheme.typography.labelSmall)
                            NumText(it.netText, color = tagColor(it.netTag), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    NumText(it.profitText, color = tagColor(it.profitTag), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.headlineSmall)
                }
            }
        }
        if (finance) {
            val expenses = TruckExpenses.visible(it.model)
            val canEdit = TruckExpenses.canEdit(state.access)
            item {
                SectionHeader("مصروفات التريلة", Modifier.padding(horizontal = HPad), count = expenses.size.takeIf { n -> n > 0 },
                    action = if (canEdit) "إضافة مصروف" else null, onAction = { actions.onExpenses(true) })
            }
            item {
                SurfaceCard(Modifier.padding(horizontal = HPad)) {
                    if (expenses.isEmpty()) {
                        Text("لم تُسجّل مصروفات بعد", Modifier.padding(16.dp), color = c.inkSoft, style = MaterialTheme.typography.bodyMedium)
                    }
                    expenses.forEachIndexed { index, row ->
                        if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = c.outlineSoft)
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(row.description, Modifier.weight(1f), color = c.ink, style = MaterialTheme.typography.bodyMedium)
                            NumText(Display.num(row.amount), color = c.warn, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                        }
                    }
                    if (canEdit && expenses.isNotEmpty()) {
                        Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            OutlinedSheetButton("تعديل المصروفات", Ph.PencilSimple) { actions.onExpenses(false) }
                        }
                    }
                }
            }
        }
        // ---- منتجات التريلة (كصفوف كتلة إكسل)
        if (d.lines.isNotEmpty()) {
            item { SectionHeader("منتجات التريلة", Modifier.padding(horizontal = HPad), count = d.lines.size) }
            item {
                SurfaceCard(Modifier.padding(horizontal = HPad)) {
                    d.lines.forEachIndexed { i, r ->
                        if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = c.outlineSoft)
                        LineBlock(r)
                    }
                }
            }
        }
        // ---- منتجات الشراء
        item {
            SectionHeader("منتجات الشراء", Modifier.padding(horizontal = HPad), count = d.items.size.takeIf { n -> n > 0 }, action = if (state.access.canCreateTrucks) "إضافة منتج" else null, onAction = actions.onAddItem)
        }
        if (d.items.isEmpty()) {
            item {
                SurfaceCard(Modifier.padding(horizontal = HPad)) {
                    EmptyState(Ph.Package, "لم تُضف منتجات لهذه التريلة بعد", "أضف المنتجات والكميات التي وصلت؛ تزيد المخزن تلقائياً.") {
                        if (state.access.canCreateTrucks) PrimaryButton("إضافة أول منتج", Ph.Plus, actions.onAddItem, color = c.purchase)
                    }
                }
            }
        } else {
            item {
                SurfaceCard(Modifier.padding(horizontal = HPad)) {
                    d.items.forEachIndexed { i, r ->
                        if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = c.outlineSoft)
                        ItemRow(r) { actions.onEditItem(r) }
                    }
                }
            }
        }
        if (state.access.canCreateTrucks && d.items.isNotEmpty()) item {
            Box(Modifier.padding(horizontal = HPad)) { PrimaryButton("إضافة منتج", Ph.Plus, actions.onAddItem, color = c.purchase) }
        }
    }
}

@Composable
private fun DateCell(label: String, value: String, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = Mk.c.inkSoft)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = Mk.c.ink, fontWeight = FontWeight.SemiBold)
    }
}

/** منتج داخل التريلة: المشترى والمباع والمتوفر (بالباليتات) وشرائح أسعار البيع والربح. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LineBlock(r: TrailerLineRow) {
    val c = Mk.c
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            com.bakir.makhzan.ui.components.ProductAvatar(r.productName.take(1), r.color, size = 40.dp, productName = r.productName)
            Text(r.productName, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (r.showFinance) NumText(r.profitText, color = tagColor(r.profitTag), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
        }
        Row(Modifier.fillMaxWidth()) {
            LineStat("المشترى", r.purchasedText + if (r.avgBuyText.isNotEmpty()) " × ${r.avgBuyText}" else "", Modifier.weight(1.4f))
            LineStat("المباع", r.soldText, Modifier.weight(1f))
            LineStat("المتوفر", r.availableText, Modifier.weight(1.1f), sub = r.palletsText.takeIf { it.isNotEmpty() }?.let { "$it باليتة" })
        }
        if (r.showFinance && r.tierTexts.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    r.tierTexts.forEach { t ->
                        Box(Modifier.clip(RoundedCornerShape(50)).background(c.surfaceAlt).padding(horizontal = 10.dp, vertical = 3.dp)) {
                            NumText(t, color = c.inkSoft, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                NumText(r.salesTotalText, color = c.sale, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun LineStat(label: String, value: String, modifier: Modifier, sub: String? = null) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = Mk.c.inkSoft)
        NumText(value, color = Mk.c.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
        if (sub != null) Text(sub, style = MaterialTheme.typography.labelSmall, color = Mk.c.inkFaint)
    }
}

@Composable
private fun InfoLine(icon: Int, label: String, value: String) {
    if (value.isEmpty()) return
    val c = Mk.c
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Ic(icon, size = 19.dp, tint = c.inkFaint)
        Text(label, style = MaterialTheme.typography.labelMedium, color = c.inkSoft)
        Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = c.ink, textAlign = TextAlign.Start)
    }
}

@Composable
private fun TotalChip(label: String, value: String, tint: Color, bg: Color, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(18.dp)).background(bg).padding(horizontal = 14.dp, vertical = 12.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = tint.copy(alpha = 0.85f))
        NumText(value, color = tint, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun ItemRow(r: TruckItemRow, onClick: () -> Unit) {
    val c = Mk.c
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        com.bakir.makhzan.ui.components.ProductAvatar(r.productName.take(1), r.color, size = 40.dp, productName = r.productName)
        Column(Modifier.weight(1f)) {
            Text(r.productName, style = MaterialTheme.typography.titleSmall, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                NumText(r.qtyText, color = c.inkSoft, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                Text(r.unit, color = c.inkSoft, style = MaterialTheme.typography.bodySmall)
                if (r.priceText.isNotEmpty()) NumText("× ${r.priceText}", color = c.inkFaint, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (r.totalText.isNotEmpty()) NumText(r.totalText, color = c.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Right)
        RoundIconButton(Ph.PencilSimple, "تعديل المنتج", onClick)
    }
}
