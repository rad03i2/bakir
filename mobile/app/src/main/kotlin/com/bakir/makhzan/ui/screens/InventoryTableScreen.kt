package com.bakir.makhzan.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
fun InventoryTableScreen(state: AppState, back: () -> Unit) {
    val c = Mk.c
    var zoom by remember { mutableStateOf(1f) }
    var query by remember { mutableStateOf("") }
    val finance = state.access.canSeeFinance
    val rows = remember(state, query) { InventoryList.rows(state, query, StockFilter.All) }
    val headers = listOf("المنتج", "الوحدة", "المشترى", "المباع", "المتوفر", "باليتات", "الحالة", "متوسط البيع", "المبيعات", "القطع بالباليتة", "حد التنبيه", "سعر البيع المحدد") +
        if (finance) listOf("متوسط الشراء", "المشتريات", "قيمة المخزون", "الرصيد", "الربح", "سعر الشراء المحدد") else emptyList()
    val widths = listOf(180, 85, 100, 100, 105, 100, 120, 120, 140, 135, 120, 140) +
        if (finance) listOf(120, 140, 140, 140, 140, 150) else emptyList()
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("جدول المنتجات", "${rows.size} منتج", Modifier.statusBarsPadding(), onBack = back)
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
            }.horizontalScroll(rememberScrollState())) {
            Column(Modifier.width((widths.sum() * zoom).dp)) {
                @Composable fun Line(values: List<String>, head: Boolean = false, alternate: Boolean = false) {
                    Row(Modifier.background(if (head) c.brand else if (alternate) c.surfaceAlt else c.surface)) {
                        values.forEachIndexed { i, value ->
                            Text(value, Modifier.width((widths[i]*zoom).dp).padding((10*zoom).dp),
                                color = if (head) Color.White else c.ink,
                                fontSize = (13*zoom).sp, fontWeight = if (head || i == 0) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                    HorizontalDivider(color = c.outlineSoft)
                }
                Line(headers, head = true)
                LazyColumn {
                    itemsIndexed(rows, key = { _, r -> r.productId }) { index, r ->
                        Line(listOf(r.name, r.row.product.unit, r.boughtQty, r.soldQty, r.available, r.pallets,
                            r.statusText, r.avgSell, Display.num(r.row.soldTotal), Display.num(r.row.product.perPallet), Display.num(r.row.product.minStock), Display.num(r.row.product.sellPrice)) +
                            if (finance) listOf(r.avgBuy, Display.num(r.row.boughtTotal), Display.num(r.row.stockValue),
                                Display.num(r.row.balance), Display.num(r.row.profit), Display.num(r.row.product.buyPrice)) else emptyList(), alternate = index % 2 != 0)
                    }
                }
            }
        }
    }
}
