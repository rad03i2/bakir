package com.bakir.makhzan.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bakir.makhzan.presentation.*
import com.bakir.makhzan.ui.components.*
import com.bakir.makhzan.ui.theme.*
import kotlin.math.roundToInt

@Composable
fun InventoryTableScreen(state: AppState, truckId: String? = null, back: () -> Unit) {
    val c = Mk.c
    var zoom by remember { mutableStateOf(1f) }
    var query by remember { mutableStateOf("") }
    val finance = state.access.canSeeFinance
    val rows = remember(state, query) { InventoryList.rows(state, query, StockFilter.All) }
    val trailer = state.trailerReports.firstOrNull { it.truckId == truckId }
    val headers = if (truckId != null) listOf("المنتج","المشترى","المباع","شرائح البيع","المبيعات","المتوفر","باليتات") +
        (if (finance) listOf("سعر الشراء","الشراء الكلي","الصافي","ربح المباع") else emptyList())
    else listOf("المنتج", "الوحدة", "المشترى", "المباع", "المتوفر", "باليتات", "الحالة", "متوسط البيع", "المبيعات", "القطع بالباليتة", "حد التنبيه", "سعر البيع المحدد") +
        (if (finance) listOf("متوسط الشراء", "المشتريات", "قيمة المخزون", "الرصيد", "الربح", "سعر الشراء المحدد") else emptyList())
    val widths = headers.mapIndexed { i, _ -> if(i == 0) 152 else if(truckId!=null && i==3) 240 else 124 }
    val lines = if (truckId != null) trailer?.lines.orEmpty().filter { line -> state.db.products.firstOrNull { it.id == line.productId }?.name.orEmpty().contains(query,ignoreCase=true) }.map { line ->
        val name = state.db.products.firstOrNull { it.id==line.productId }?.name ?: "منتج"
        listOf(name, Display.num(line.purchasedQty),Display.num(line.soldQty),line.tiers.joinToString("\n") { "${Display.num(it.qty)} × ${Display.num(it.price)} = ${Display.num(it.total)}" }.ifBlank { "—" },Display.num(line.salesTotal),Display.num(line.availableQty),line.pallets?.let(Display::num) ?: "—") +
            if(finance) listOf(Display.num(if(line.purchasedQty.signum()>0) line.purchaseTotal.divide(line.purchasedQty,java.math.MathContext.DECIMAL64) else java.math.BigDecimal.ZERO),Display.num(line.purchaseTotal),Display.num(line.balance),Display.num(line.profit)) else emptyList()
    } else rows.map { r ->
        listOf(r.name, r.row.product.unit, r.boughtQty, r.soldQty, r.available, r.pallets,r.statusText,r.avgSell,Display.num(r.row.soldTotal),Display.num(r.row.product.perPallet),state.db.settings.stockAlertLimit.toString(),Display.num(r.row.product.sellPrice)) +
            if(finance) listOf(r.avgBuy,Display.num(r.row.boughtTotal),Display.num(r.row.stockValue),Display.num(r.row.balance),Display.num(r.row.profit),Display.num(r.row.product.buyPrice)) else emptyList()
    }
    val totals = if(truckId!=null && trailer!=null && query.isBlank()) {
        val all=trailer.lines
        listOf("المجموع", Display.num(all.fold(java.math.BigDecimal.ZERO){a,r->a+r.purchasedQty}), Display.num(all.fold(java.math.BigDecimal.ZERO){a,r->a+r.soldQty}), "—", Display.num(all.fold(java.math.BigDecimal.ZERO){a,r->a+r.salesTotal}), Display.num(all.fold(java.math.BigDecimal.ZERO){a,r->a+r.availableQty}), "—") +
            if(finance) listOf("—",Display.num(all.fold(java.math.BigDecimal.ZERO){a,r->a+r.purchaseTotal}),Display.num(all.fold(java.math.BigDecimal.ZERO){a,r->a+r.balance}),Display.num(all.fold(java.math.BigDecimal.ZERO){a,r->a+r.profit})) else emptyList()
    } else null
    val table = listOf(headers) + lines + listOfNotNull(totals)
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(if(truckId == null) "جدول المنتجات" else "جدول التريلة", "${lines.size} منتج", Modifier.statusBarsPadding(), onBack = back)
        SearchField(query, { query = it }, "ابحث عن منتج", Modifier.padding(horizontal = 16.dp))
        Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ zoom = (zoom - .15f).coerceAtLeast(.65f) }) { Text("−") }
            TextButton({ zoom = 1f }) { Text("${(zoom*100).roundToInt()}%") }
            OutlinedButton({ zoom = (zoom + .15f).coerceAtMost(2f) }) { Text("+") }
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val e = awaitPointerEvent()
                        if (e.changes.count { it.pressed } >= 2) {
                            zoom = (zoom * e.calculateZoom()).coerceIn(.65f, 2f)
                            e.changes.forEach { it.consume() }
                        }
                    } while (e.changes.any { it.pressed })
                }
            }.verticalScroll(rememberScrollState())) {
            @Composable fun Cell(value: String, width: Int, index: Int, fixed: Boolean = false) {
                val rowLines=table[index].maxOf { it.count { ch -> ch=='\n' } + 1 }
                val emphasized=index==0 || (totals!=null && index==table.lastIndex)
                Box(Modifier.width((width * (if(fixed) 1f else zoom)).dp).height(maxOf(56f, (rowLines * 23f + 18f)*zoom).dp)
                    .background(if(emphasized) c.brand else if(fixed) c.brandSoft else if(index%2==0) c.surfaceAlt else c.surface)
                    .padding(7.dp), contentAlignment = Alignment.CenterStart) {
                    Text(value, color=if(emphasized) Color.White else c.ink, fontSize=(12.5f*(if(fixed) 1f else zoom)).sp,
                        fontWeight=if(emphasized||fixed) FontWeight.Bold else FontWeight.Normal,maxLines=maxOf(2,rowLines),overflow=TextOverflow.Ellipsis)
                }
                HorizontalDivider(color=c.outlineSoft,modifier=Modifier.width((width * (if(fixed) 1f else zoom)).dp))
            }
            Row(Modifier.fillMaxWidth()) {
                Column { table.forEachIndexed { index, values -> Cell(values.first(),widths.first(),index,true) } }
                Column(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                    table.forEachIndexed { index, values ->
                        Row { values.drop(1).forEachIndexed { i, value -> Column { Cell(value,widths[i+1],index) } } }
                    }
                }
            }
        }
    }
}
