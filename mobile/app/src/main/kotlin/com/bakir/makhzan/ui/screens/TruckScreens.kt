package com.bakir.makhzan.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import com.bakir.makhzan.presentation.TruckItem
import com.bakir.makhzan.presentation.TruckItemRow
import com.bakir.makhzan.presentation.TruckList
import com.bakir.makhzan.ui.components.Dot
import com.bakir.makhzan.ui.components.EmptyState
import com.bakir.makhzan.ui.components.Ic
import com.bakir.makhzan.ui.components.IconTile
import com.bakir.makhzan.ui.components.NumText
import com.bakir.makhzan.ui.components.RoundIconButton
import com.bakir.makhzan.ui.components.ScreenHeader
import com.bakir.makhzan.ui.components.SearchField
import com.bakir.makhzan.ui.components.SectionHeader
import com.bakir.makhzan.ui.components.SurfaceCard
import com.bakir.makhzan.ui.components.hexColor
import com.bakir.makhzan.ui.sheets.PrimaryButton
import com.bakir.makhzan.ui.theme.Mk
import com.bakir.makhzan.ui.theme.Ph
import java.math.BigDecimal

private val HPad = 18.dp

class TruckActions(val onOpen: (String) -> Unit, val onNew: () -> Unit, val onBack: () -> Unit)

// ================================================================== سجل الشاحنات
@Composable
fun TrucksScreen(state: AppState, actions: TruckActions, modifier: Modifier = Modifier, listState: LazyListState = rememberLazyListState()) {
    val c = Mk.c
    var query by rememberSaveable { mutableStateOf("") }
    val finance = state.access.canSeeFinance
    val rows = remember(state, query) { TruckList.rows(state.db, query, finance) }
    val any = state.db.trucks.any { !it.deleted }
    LazyColumn(modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            ScreenHeader("الشاحنات", "${Display.num(BigDecimal(rows.size))} شاحنة", Modifier.statusBarsPadding(), onBack = actions.onBack) {
                if (state.access.canCreateTrucks) RoundIconButton(Ph.Plus, "شاحنة جديدة", actions.onNew, tint = Color.White, bg = c.purchase)
            }
        }
        if (!any) {
            item {
                SurfaceCard(Modifier.padding(horizontal = HPad)) {
                    EmptyState(Ph.TruckFill, "لا توجد شاحنات بعد", "عند وصول شاحنة سجّلها هنا ثم أضف بنودها (الأصناف والكميات)؛ تدخل كلها المخزن تلقائياً.") {
                        if (state.access.canCreateTrucks) PrimaryButton("شاحنة جديدة", Ph.TruckFill, actions.onNew, color = c.purchase)
                    }
                }
            }
            return@LazyColumn
        }
        item { SearchField(query, { query = it }, "رقم الشاحنة، اللوحة، السائق، المورد…", Modifier.padding(horizontal = HPad)) }
        if (rows.isEmpty()) item { Text("لا نتائج مطابقة.", Modifier.fillMaxWidth().padding(28.dp), textAlign = TextAlign.Center, color = c.inkSoft) }
        items(rows, key = { it.id }) { r -> TruckCard(r, actions, Modifier.padding(horizontal = HPad)) }
    }
}

@Composable
private fun TruckCard(r: TruckItem, actions: TruckActions, modifier: Modifier) {
    val c = Mk.c
    SurfaceCard(modifier, onClick = { actions.onOpen(r.id) }) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconTile(Ph.TruckFill, c.purchase, c.purchaseSoft, size = 52.dp, radius = 17.dp, iconSize = 27.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(r.title, style = MaterialTheme.typography.titleMedium, color = c.ink)
                if (r.sub.isNotEmpty()) Text(r.sub, style = MaterialTheme.typography.bodySmall, color = c.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NumText(r.dateText, color = c.inkFaint, style = MaterialTheme.typography.labelSmall)
                    Text(r.itemsText, color = c.inkFaint, style = MaterialTheme.typography.labelSmall)
                }
            }
            if (r.totalText.isNotEmpty()) {
                Column(horizontalAlignment = Alignment.End) {
                    NumText(r.totalText, color = c.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Right)
                    Text(com.bakir.makhzan.core.model.Money.SYMBOL, style = MaterialTheme.typography.labelSmall, color = c.inkFaint)
                }
            }
        }
    }
}

// ================================================================== تفاصيل شاحنة
class TruckDetailActions(
    val onBack: () -> Unit,
    val onEdit: () -> Unit,
    val onAddItem: () -> Unit,
    val onEditItem: (TruckItemRow) -> Unit,
)

@Composable
fun TruckDetailScreen(state: AppState, truckId: String, actions: TruckDetailActions, modifier: Modifier = Modifier, listState: LazyListState = rememberLazyListState()) {
    val c = Mk.c
    val d = remember(state, truckId) { TruckList.detail(state, truckId) }
    if (d == null) {
        LaunchedEffect(Unit) { actions.onBack() }
        return
    }
    val finance = state.access.canSeeFinance
    LazyColumn(modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            ScreenHeader(d.item.title, d.item.dateText, Modifier.statusBarsPadding(), onBack = actions.onBack) {
                if (state.access.canEditTrucks) RoundIconButton(Ph.PencilSimple, "تعديل", actions.onEdit)
            }
        }
        item {
            SurfaceCard(Modifier.padding(horizontal = HPad)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    InfoLine(Ph.Storefront, "المورد", d.item.supplier)
                    InfoLine(Ph.User, "السائق", listOf(d.item.driver, d.item.model.driverPhone).filter { it.isNotEmpty() }.joinToString(" · "))
                    InfoLine(Ph.Truck, "اللوحة", d.item.plate)
                    if (d.item.model.note.isNotEmpty()) InfoLine(Ph.NotePencil, "ملاحظة", d.item.model.note)
                }
            }
        }
        if (finance) item {
            Row(Modifier.padding(horizontal = HPad), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TotalChip("قيمة البضاعة", d.itemsTotalText, c.ink, c.surface, Modifier.weight(1f))
                TotalChip("النقل والتكاليف", d.extraText, c.warn, c.warnSoft, Modifier.weight(1f))
            }
        }
        if (finance) item {
            Row(
                Modifier.padding(horizontal = HPad).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(c.purchaseSoft).padding(horizontal = 20.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("الإجمالي الكلي", Modifier.weight(1f), color = c.purchase, style = MaterialTheme.typography.titleSmall)
                NumText(d.grandText, color = c.purchase, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.headlineSmall)
            }
        }
        item {
            SectionHeader("البنود", Modifier.padding(horizontal = HPad), count = d.items.size.takeIf { it > 0 }, action = if (state.access.canCreateTrucks) "إضافة بند" else null, onAction = actions.onAddItem)
        }
        if (d.items.isEmpty()) {
            item {
                SurfaceCard(Modifier.padding(horizontal = HPad)) {
                    EmptyState(Ph.Package, "لم تُضف بنود لهذه الشاحنة بعد", "أضف الأصناف والكميات التي وصلت؛ تزيد المخزن تلقائياً.") {
                        if (state.access.canCreateTrucks) PrimaryButton("إضافة أول بند", Ph.Plus, actions.onAddItem, color = c.purchase)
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
            PrimaryButton("إضافة بند", Ph.Plus, actions.onAddItem, color = c.purchase)
        }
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
        Dot(hexColor(r.color), 12.dp)
        Column(Modifier.weight(1f)) {
            Text(r.productName, style = MaterialTheme.typography.titleSmall, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                NumText(r.qtyText, color = c.inkSoft, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                Text(r.unit, color = c.inkSoft, style = MaterialTheme.typography.bodySmall)
                if (r.priceText.isNotEmpty()) NumText("× ${r.priceText}", color = c.inkFaint, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (r.totalText.isNotEmpty()) NumText(r.totalText, color = c.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Right)
        RoundIconButton(Ph.PencilSimple, "تعديل البند", onClick)
    }
}
