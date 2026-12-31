package com.bakir.makhzan.ui.screens

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bakir.makhzan.presentation.TrailerInventory
import com.bakir.makhzan.presentation.ProductCatalog
import com.bakir.makhzan.presentation.AppState
import com.bakir.makhzan.presentation.Display
import com.bakir.makhzan.presentation.InventoryItem
import com.bakir.makhzan.presentation.InventoryList
import com.bakir.makhzan.presentation.StockFilter
import com.bakir.makhzan.ui.components.EmptyState
import com.bakir.makhzan.ui.components.FilterPill
import com.bakir.makhzan.ui.components.Ic
import com.bakir.makhzan.ui.components.LevelBar
import com.bakir.makhzan.ui.components.NumText
import com.bakir.makhzan.ui.components.Pill
import com.bakir.makhzan.ui.components.ProductAvatar
import com.bakir.makhzan.ui.components.RoundIconButton
import com.bakir.makhzan.ui.components.ScreenHeader
import com.bakir.makhzan.ui.components.SearchField
import com.bakir.makhzan.ui.components.SurfaceCard
import com.bakir.makhzan.ui.components.pressable
import com.bakir.makhzan.ui.theme.Mk
import com.bakir.makhzan.ui.theme.Ph
import com.bakir.makhzan.ui.theme.signed
import com.bakir.makhzan.ui.theme.status
import java.math.BigDecimal

class InventoryActions(
    val onBuy: (String) -> Unit,
    val onSell: (String) -> Unit,
    val onEdit: (String) -> Unit,
    val onNewProduct: () -> Unit,
    val onTable: () -> Unit = {},
)

private val HPad = 18.dp

@Composable
fun InventoryScreen(state: AppState, actions: InventoryActions, modifier: Modifier = Modifier, listState: LazyListState = rememberLazyListState(), initialSearch: String = "") {
    var query by rememberSaveable(initialSearch) { mutableStateOf(initialSearch) }
    var filter by rememberSaveable { mutableStateOf(StockFilter.All) }
    var truckId by rememberSaveable { mutableStateOf<String?>(null) }
    val scoped = remember(state, truckId) { TrailerInventory.filtered(state, truckId?.takeIf { state.truck(it) != null }) }
    val counts = remember(scoped) { InventoryList.counts(scoped) }
    val rows = remember(scoped, query, filter) { InventoryList.rows(scoped, query, filter) }
    val t = scoped.report.totals
    val finance = state.access.canSeeFinance

    LazyColumn(modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            ScreenHeader(
                "المخزن", "${Display.num(BigDecimal(counts.all))} منتج" + if (finance) " · قيمة المخزون ${Display.num(t.stockValue)} ${state.currency}" else "",
                Modifier.statusBarsPadding(),
            ) { RoundIconButton(com.bakir.makhzan.R.drawable.inventory_table, "جدول المنتجات", actions.onTable) }
        }
        if (state.report.rows.isEmpty()) {
            item {
                SurfaceCard(Modifier.padding(horizontal = HPad)) {
                    EmptyState(Ph.PackageFill, "لا توجد منتجات", "أضف البضاعة الواردة من التريلات لتبدأ البيع.")
                }
            }
            return@LazyColumn
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = HPad), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterPill("كل التريلات",truckId == null,{ truckId=null })
                state.db.trucks.filter { !it.deleted }.forEach { truck ->
                    FilterPill(truck.truckNo.ifBlank { Display.date(truck.arrivedOn) },truckId==truck.id,{truckId=truck.id})
                }
            }
        }
        item { SearchField(query, { query = it }, "ابحث عن منتج…", Modifier.padding(horizontal = HPad)) }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = HPad), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterPill("الكل", filter == StockFilter.All, { filter = StockFilter.All }, count = counts.all)
                FilterPill("متوفر", filter == StockFilter.Available, { filter = StockFilter.Available }, count = counts.available)
                FilterPill("قارب على النفاد", filter == StockFilter.Low, { filter = StockFilter.Low }, count = counts.low)
                FilterPill("نفد", filter == StockFilter.Out, { filter = StockFilter.Out }, count = counts.out)
            }
        }
        if (rows.isEmpty()) {
            item { Text("لا نتائج مطابقة.", Modifier.fillMaxWidth().padding(28.dp), textAlign = TextAlign.Center, color = Mk.c.inkSoft) }
        }
        items(rows, key = { it.productId }) { r ->
            InventoryCard(r, state.currency, finance, false, state.access.canSell, actions, Modifier.padding(horizontal = HPad))
        }
        if (finance) item { TotalsCard(scoped, Modifier.padding(horizontal = HPad)) }
    }
}

@Composable
private fun InventoryCard(r: InventoryItem, currency: String, finance: Boolean, canBuy: Boolean, canSell: Boolean, actions: InventoryActions, modifier: Modifier) {
    val c = Mk.c
    val (fg, bg) = c.status(r.row.status)
    SurfaceCard(modifier, onClick = { actions.onEdit(r.productId) }) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ProductAvatar(r.initial, r.color, size = 50.dp, productName = r.name)
                Column(Modifier.weight(1f)) {
                    Text(r.name, style = MaterialTheme.typography.titleMedium, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    // نص مختلط (عربي + أرقام): اتجاه افتراضي RTL، لا NumText
                    if (finance) Text("شراء ${r.avgBuy}  ·  بيع ${r.avgSell}  $currency", style = MaterialTheme.typography.bodySmall, color = c.inkSoft, maxLines = 1)
                    else Text("بيع ${r.avgSell}  $currency", style = MaterialTheme.typography.bodySmall, color = c.inkSoft, maxLines = 1)
                }
                Pill(r.statusText, fg, bg, dot = true)
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("المتوفر", style = MaterialTheme.typography.labelMedium, color = c.inkSoft, modifier = Modifier.weight(1f))
                    Text(
                        androidx.compose.ui.text.buildAnnotatedString {
                            withStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.Bold, color = c.ink)) { append(r.available) }
                            withStyle(androidx.compose.ui.text.SpanStyle(color = c.inkFaint)) { append("  من ${r.boughtQty}") }
                        },
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                LevelBar(r.fill, fg)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Metric("الباليتات", r.pallets, c.ink, Modifier.weight(1f))
                if (finance) Metric("الرصيد", r.balance, c.signed(r.balanceSign), Modifier.weight(1f))
                if (finance) Metric("الربح الفعلي", r.profit, c.signed(r.profitSign), Modifier.weight(1f))
                if (!finance) Metric("المباع", r.soldQty, c.ink, Modifier.weight(1f))
            }

            if (canBuy || canSell) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (canSell) ActionButton("بيع", Ph.HandCoins, c.sale, c.saleSoft, { actions.onSell(r.productId) }, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Metric(label: String, value: String, color: Color, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(Mk.c.surfaceAlt).padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = Mk.c.inkSoft, maxLines = 1)
        NumText(value, color = color, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun ActionButton(label: String, @DrawableRes icon: Int, tint: Color, soft: Color, onClick: () -> Unit, modifier: Modifier) {
    val shape = RoundedCornerShape(15.dp)
    Row(
        modifier.height(46.dp).background(soft, shape).pressable(shape = shape, haptic = true, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        Ic(icon, size = 20.dp, tint = tint)
        Spacer(Modifier.width(8.dp))
        Text(label, color = tint, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun TotalsCard(state: AppState, modifier: Modifier) {
    val t = state.report.totals
    val shape = RoundedCornerShape(26.dp)
    val ink = Color(0xFFFFE066)
    Column(
        modifier.fillMaxWidth().clip(shape).background(Brush.linearGradient(listOf(Color(0xFF0F1D31), Color(0xFF1A3350)))).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(Color.White.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                Ic(Ph.ScalesFill, size = 19.dp, tint = ink)
            }
            Text("المجموع", color = ink, style = MaterialTheme.typography.titleMedium)
        }
        TotalLine("إجمالي الشراء", Display.num(t.boughtTotal), Color.White)
        TotalLine("إجمالي المبيعات", Display.num(t.soldTotal), Color.White)
        TotalLine("الرصيد", Display.num(t.balance), if (t.balance.signum() < 0) Color(0xFFFF9AAE) else Color(0xFF6EE7B7))
        TotalLine("الربح الفعلي", Display.num(t.profit), if (t.profit.signum() < 0) Color(0xFFFF9AAE) else Color(0xFF6EE7B7))
    }
}

@Composable
private fun TotalLine(label: String, value: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = Color.White.copy(alpha = 0.72f), style = MaterialTheme.typography.bodyMedium)
        NumText(value, color = color, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
    }
}

