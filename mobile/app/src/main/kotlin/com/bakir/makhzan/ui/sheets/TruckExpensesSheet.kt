package com.bakir.makhzan.ui.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bakir.makhzan.core.logic.Numbers
import com.bakir.makhzan.core.model.Truck
import com.bakir.makhzan.presentation.AppState
import com.bakir.makhzan.presentation.Display
import com.bakir.makhzan.presentation.ExpenseDraft
import com.bakir.makhzan.presentation.TruckExpenses
import com.bakir.makhzan.ui.components.DecimalKeyboard
import com.bakir.makhzan.ui.components.MkField
import com.bakir.makhzan.ui.theme.Mk
import com.bakir.makhzan.ui.theme.Ph
import kotlinx.coroutines.launch
import java.util.UUID

private data class ExpenseField(val draft: ExpenseDraft, val key: String = UUID.randomUUID().toString())

@Composable
fun TruckExpensesSheet(
    state: AppState, truck: Truck, add: Boolean,
    onSave: suspend (List<ExpenseDraft>) -> String?, onDismiss: () -> Unit,
) {
    if (!TruckExpenses.canEdit(state.access) || state.truck(truck.id) == null) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    val c = Mk.c
    val scope = rememberCoroutineScope()
    val fields = remember(truck.id, add) {
        mutableStateListOf<ExpenseField>().apply {
            TruckExpenses.visible(truck).forEach { row ->
                add(ExpenseField(ExpenseDraft(row.id, row.description, Numbers.plain(row.amount))))
            }
            if (add || isEmpty()) add(0, ExpenseField(ExpenseDraft()))
        }
    }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val total = fields.filterNot { it.draft.removed }.sumOf { TruckExpenses.parseAmount(it.draft.amount) }
    val deleting = fields.any { it.draft.removed }
    val subtitle = listOf(truck.truckNo, Display.date(truck.arrivedOn), truck.supplier).filter { it.isNotBlank() }.joinToString("  ·  ")
    EditorSheet("مصروفات التريلة", subtitle, { if (!busy) onDismiss() }, footer = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            error?.let { Text(it, color = c.neg, style = MaterialTheme.typography.bodySmall) }
            Row(Modifier.fillMaxWidth().background(c.warnSoft, RoundedCornerShape(16.dp)).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("المجموع دون الإيجار", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = c.ink)
                Text(Display.num(total) + " " + state.currency, fontWeight = FontWeight.Bold, color = c.ink)
            }
            PrimaryButton(if (busy) "جارٍ الحفظ…" else if (deleting) "تأكيد الحذف وحفظ المصروفات" else "حفظ المصروفات", Ph.CheckCircleFill, {
                if (!busy) {
                    busy = true
                    val snapshot = fields.map { it.draft }
                    scope.launch {
                        error = onSave(snapshot)
                        busy = false
                        if (error == null) onDismiss()
                    }
                }
            })
        }
    }) {
        OutlinedSheetButton("إضافة مصروف آخر", Ph.Plus) {
            if (!busy) { fields.add(0, ExpenseField(ExpenseDraft())); error = null }
        }
        fields.forEachIndexed { index, field ->
            key(field.key) {
                val draft = field.draft
                fun update(next: ExpenseDraft) {
                    if (busy) return
                    val pos = fields.indexOfFirst { it.key == field.key }
                    if (pos >= 0) fields[pos] = field.copy(draft = next)
                    error = null
                }
                Column(Modifier.fillMaxWidth().background(if (draft.removed) c.warnSoft else c.surfaceAlt, RoundedCornerShape(20.dp)).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (draft.removed) "سيُحذف عند الحفظ" else "المصروف " + (index + 1),
                            Modifier.weight(1f), color = c.ink, fontWeight = FontWeight.Bold)
                        TextButton(onClick = {
                            if (!busy) {
                                if (draft.id == null) fields.remove(field) else update(draft.copy(removed = !draft.removed))
                                error = null
                            }
                        }) { Text(if (draft.removed) "تراجع" else "حذف", color = if (draft.removed) c.brand else c.neg) }
                    }
                    if (draft.removed) {
                        Text(draft.description + "  ·  " + draft.amount, color = c.inkSoft)
                    } else {
                        MkField(draft.description, { update(draft.copy(description = it.take(160))) }, "وصف المصروف",
                            placeholder = "مثلاً صيانة أو تفويل سيارة", leading = Ph.NotePencil)
                        MkField(draft.amount, { if (it.length <= 24) update(draft.copy(amount = it)) }, "المبلغ",
                            keyboard = DecimalKeyboard, numeric = true, suffix = state.currency, placeholder = "0")
                    }
                }
            }
        }
    }
}
