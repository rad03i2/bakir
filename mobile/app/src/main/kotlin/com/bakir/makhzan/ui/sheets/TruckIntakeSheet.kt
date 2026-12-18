package com.bakir.makhzan.ui.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bakir.makhzan.core.logic.Numbers
import com.bakir.makhzan.core.model.Truck
import com.bakir.makhzan.presentation.AppState
import com.bakir.makhzan.presentation.Display
import com.bakir.makhzan.presentation.IntakeLine
import com.bakir.makhzan.presentation.ProductCatalog
import com.bakir.makhzan.presentation.TruckIntake
import com.bakir.makhzan.ui.components.DecimalKeyboard
import com.bakir.makhzan.ui.components.MkField
import com.bakir.makhzan.ui.theme.Mk
import com.bakir.makhzan.ui.theme.Ph
import kotlinx.coroutines.launch
import java.math.BigDecimal

private data class Draft(val key: Int, val line: IntakeLine = IntakeLine())

@Composable
fun TruckIntakeSheet(state: AppState, truck: Truck, onSave: suspend (List<IntakeLine>) -> String?, onDismiss: () -> Unit) {
    val c = Mk.c
    val scope = rememberCoroutineScope()
    val rows = remember(truck.id) { mutableStateListOf(Draft(0)) }
    var nextKey by remember(truck.id) { mutableStateOf(1) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val finance = state.access.canSeeFinance
    val buy = rows.fold(BigDecimal.ZERO) { sum, r -> sum + TruckIntake.total(r.line.quantity, r.line.buyPrice) }
    val sell = rows.fold(BigDecimal.ZERO) { sum, r -> sum + TruckIntake.total(r.line.quantity, r.line.sellPrice) }

    EditorSheet("إضافة منتجات التريلة", truck.truckNo.ifBlank { Display.date(truck.arrivedOn) }, { if (!busy) onDismiss() }, footer = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (finance) Text("إجمالي الشراء: ${Display.num(buy)} ${state.currency}", color = c.ink, fontWeight = FontWeight.SemiBold)
            Text("إجمالي البيع المتوقع: ${Display.num(sell)} ${state.currency}", color = c.sale, fontWeight = FontWeight.Bold)
            error?.let { Text(it, color = c.neg, style = MaterialTheme.typography.bodySmall) }
            PrimaryButton(if (busy) "جارٍ الحفظ…" else "حفظ جميع المنتجات", Ph.CheckCircleFill, {
                if (!busy) {
                    busy = true
                    val snapshot = rows.map { it.line }
                    scope.launch {
                        error = onSave(snapshot)
                        busy = false
                        if (error == null) onDismiss()
                    }
                }
            })
        }
    }) {
        rows.forEachIndexed { index, row ->
            key(row.key) {
                IntakeCard(state, row.line, index + 1, rows.size > 1,
                    onChange = { line ->
                        if (!busy) {
                            val at = rows.indexOfFirst { it.key == row.key }
                            if (at >= 0) rows[at] = row.copy(line = line)
                            error = null
                        }
                    },
                    onRemove = { if (!busy && rows.size > 1) rows.removeAll { it.key == row.key } },
                )
            }
        }
        OutlinedSheetButton("إضافة حقل منتج آخر", Ph.Plus) {
            if (!busy) rows.add(Draft(nextKey++))
        }
    }
}

@Composable
private fun IntakeCard(state: AppState, line: IntakeLine, position: Int, canRemove: Boolean, onChange: (IntakeLine) -> Unit, onRemove: () -> Unit) {
    val c = Mk.c
    var menu by remember { mutableStateOf(false) }
    val names = remember(state.db.products) {
        (state.activeProducts.map { it.name } + ProductCatalog.suggestions.map { it.name }).distinct().sorted()
    }
    fun named(name: String): IntakeLine {
        val existing = state.activeProducts.firstOrNull { it.name.trim().equals(name.trim(), ignoreCase = true) }
        val suggested = ProductCatalog.suggestions.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }
        return if (existing != null) line.copy(name = name, buyPrice = if (state.access.canSeeFinance && existing.buyPrice.signum() > 0) Numbers.plain(existing.buyPrice) else "",
            sellPrice = if (existing.sellPrice.signum() > 0) Numbers.plain(existing.sellPrice) else "",
            perPallet = if (existing.perPallet.signum() > 0) Numbers.plain(existing.perPallet) else "")
        else if (suggested != null) line.copy(name = name, perPallet = suggested.perPalletText) else line.copy(name = name)
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surfaceAlt).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row {
            Text("المنتج $position", Modifier.weight(1f), color = c.ink, fontWeight = FontWeight.Bold)
            if (canRemove) TextButton(onClick = onRemove) { Text("حذف الحقل", color = c.neg) }
        }
        MkField(line.name, { onChange(named(it)) }, "اسم المنتج", leading = Ph.Package)
        Box {
            TextButton(onClick = { menu = true }) { Text("اختيار منتج محفوظ أو مقترح", color = c.brand) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                names.forEach { name -> DropdownMenuItem(text = { Text(name) }, onClick = { onChange(named(name)); menu = false }) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MkField(line.quantity, { onChange(line.copy(quantity = it.take(16))) }, "الكمية الواردة", Modifier.weight(1f), keyboard = DecimalKeyboard, numeric = true)
            MkField(line.perPallet, { onChange(line.copy(perPallet = it.take(16))) }, "قطع / باليتة", Modifier.weight(1f), keyboard = DecimalKeyboard, numeric = true)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.access.canSeeFinance) MkField(line.buyPrice, { onChange(line.copy(buyPrice = it.take(16))) }, "سعر الشراء", Modifier.weight(1f), keyboard = DecimalKeyboard, numeric = true)
            MkField(line.sellPrice, { onChange(line.copy(sellPrice = it.take(16))) }, "سعر البيع", Modifier.weight(1f), keyboard = DecimalKeyboard, numeric = true)
        }
        if (state.access.canSeeFinance) Text("الشراء الكلي: ${Display.num(TruckIntake.total(line.quantity, line.buyPrice))} ${state.currency}", color = c.inkSoft, style = MaterialTheme.typography.bodySmall)
        Text("البيع الكلي المتوقع: ${Display.num(TruckIntake.total(line.quantity, line.sellPrice))} ${state.currency}", color = c.sale, style = MaterialTheme.typography.bodyMedium)
    }
}
