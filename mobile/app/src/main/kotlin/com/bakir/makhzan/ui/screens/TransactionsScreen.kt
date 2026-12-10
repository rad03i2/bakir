package com.bakir.makhzan.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.bakir.makhzan.core.model.Transaction
import com.bakir.makhzan.presentation.AppState
import com.bakir.makhzan.presentation.Display
import com.bakir.makhzan.presentation.TransactionFilter
import com.bakir.makhzan.presentation.TransactionGroup
import com.bakir.makhzan.presentation.TransactionList
import com.bakir.makhzan.presentation.TypeFilter
import com.bakir.makhzan.presentation.groups
import com.bakir.makhzan.ui.components.EmptyState
import com.bakir.makhzan.ui.components.cardRows
import com.bakir.makhzan.ui.components.FilterPill
import com.bakir.makhzan.ui.components.NumText
import com.bakir.makhzan.ui.components.Pill
import com.bakir.makhzan.ui.components.RoundIconButton
import com.bakir.makhzan.ui.components.ScreenHeader
import com.bakir.makhzan.ui.components.SearchField
import com.bakir.makhzan.ui.components.SegmentedControl
import com.bakir.makhzan.ui.components.SurfaceCard
import com.bakir.makhzan.ui.components.TransactionRow
import com.bakir.makhzan.ui.theme.Mk
import com.bakir.makhzan.ui.theme.Ph
import java.math.BigDecimal
import java.time.LocalDate

class TransactionsActions(val onEdit: (Transaction) -> Unit, val onBack: () -> Unit)

private val HPad = 18.dp

/** التباعد الرأسي بين عناصر الصفحة (كان spacedBy(12.dp) على القائمة كلها). */
private val Gap = 12.dp

@Composable
fun TransactionsScreen(state: AppState, today: LocalDate, actions: TransactionsActions, modifier: Modifier = Modifier, listState: LazyListState = rememberLazyListState()) {
    val c = Mk.c
    var type by rememberSaveable { mutableStateOf(TypeFilter.All) }
    var productId by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val finance = state.access.canSeeFinance
    val filter = TransactionFilter(type, productId, query)
    val groups = remember(state, filter, today) { TransactionList.groups(state, filter, today) }
    val summary = remember(state, filter) { TransactionList.build(state, filter).summary }

    // بلا تباعد عام بين العناصر: كل صف حركة عنصر Lazy مستقل (انظر cardRows) فيُعطى التباعد لكل عنصر بـ padding
    LazyColumn(modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 28.dp)) {
        item {
            ScreenHeader("الحركات", if (finance) summary else "${Display.num(BigDecimal(groups.sumOf { it.items.size }))} حركة", Modifier.statusBarsPadding().padding(bottom = Gap), onBack = actions.onBack)
        }
        item {
            SegmentedControl(
                listOf(TypeFilter.All to "الكل", TypeFilter.Buy to "شراء", TypeFilter.Sell to "بيع"), type, { type = it },
                Modifier.padding(horizontal = HPad).padding(bottom = Gap),
                thumbColor = { when (it) { TypeFilter.Buy -> c.purchase; TypeFilter.Sell -> c.sale; else -> c.brand } },
            )
        }
        item {
            Row(Modifier.padding(horizontal = HPad).padding(bottom = Gap), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SearchField(query, { query = it }, "بحث: منتج، زبون، ملاحظة…", Modifier.weight(1f))
                ProductFilterButton(state, productId) { productId = it }
            }
        }
        if (groups.isEmpty()) {
            item {
                SurfaceCard(Modifier.padding(horizontal = HPad).padding(bottom = Gap)) {
                    EmptyState(Ph.ReceiptFill, "لا توجد حركات", "سجّل أول عملية شراء أو بيع من زر «+» بالأسفل.")
                }
            }
        }
        groups.forEach { g ->
            item(key = "h-${g.date}") { GroupHeader(g, state.currency, finance, Modifier.padding(horizontal = HPad + 4.dp).padding(bottom = Gap)) }
            cardRows(g.items, key = { "t-${it.model.id}" }, modifier = Modifier.padding(horizontal = HPad), bottomGap = Gap) { t ->
                TransactionRow(t, onClick = { actions.onEdit(t.model) }, showFinance = finance)
            }
        }
    }
}

@Composable
private fun GroupHeader(g: TransactionGroup, currency: String, finance: Boolean, modifier: Modifier) {
    val c = Mk.c
    Row(modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(g.label, style = MaterialTheme.typography.titleSmall, color = c.ink)
        Spacer(Modifier.width(8.dp))
        Pill(Display.num(BigDecimal(g.items.size)), c.inkSoft, c.surfaceAlt)
        Spacer(Modifier.weight(1f))
        if (!finance) return@Row
        val net = g.net
        val color = if (net.signum() > 0) c.sale else if (net.signum() < 0) c.neg else c.inkSoft
        NumText((if (net.signum() > 0) "+" else "") + Display.num(net) + " " + currency, color = color, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Right)
    }
}

@Composable
private fun ProductFilterButton(state: AppState, selected: String?, onSelect: (String?) -> Unit) {
    val c = Mk.c
    var open by remember { mutableStateOf(false) }
    Box {
        Box(
            Modifier.size(50.dp).clip(RoundedCornerShape(16.dp)).background(if (selected != null) c.brand else c.surface)
                .clickable { open = true },
            contentAlignment = Alignment.Center,
        ) {
            com.bakir.makhzan.ui.components.Ic(
                if (selected != null) Ph.FunnelFill else Ph.Funnel, size = 22.dp,
                tint = if (selected != null) androidx.compose.ui.graphics.Color.White else c.inkSoft, description = "تصفية بالمنتج",
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("كل المنتجات") }, onClick = { onSelect(null); open = false })
            state.activeProducts.forEach { p -> DropdownMenuItem(text = { Text(p.name) }, onClick = { onSelect(p.id); open = false }) }
        }
    }
}
