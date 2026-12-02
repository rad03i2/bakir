package com.bakir.makhzan.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import com.bakir.makhzan.core.model.Transaction
import com.bakir.makhzan.core.model.TransactionType
import com.bakir.makhzan.presentation.AppState
import com.bakir.makhzan.presentation.Display
import com.bakir.makhzan.presentation.ProductForm
import com.bakir.makhzan.presentation.ProductFormResult
import com.bakir.makhzan.presentation.ProductPalette
import com.bakir.makhzan.presentation.ProductUnits
import com.bakir.makhzan.presentation.TransactionForm
import com.bakir.makhzan.presentation.TransactionFormErrors
import com.bakir.makhzan.presentation.TransactionFormLogic
import com.bakir.makhzan.presentation.TransactionFormResult
import java.time.Instant
import java.time.ZoneOffset

private val Decimal = KeyboardOptions(keyboardType = KeyboardType.Decimal)

/** غلاف مشترك لنوافذ التحرير السفلية: عنوان + محتوى قابل للتمرير + حفظ/إلغاء. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditorSheet(title: String, onDismiss: () -> Unit, onSave: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding().imePadding().padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            content()
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onSave, Modifier.weight(1f)) { Text("حفظ") }
                OutlinedButton(onClick = onDismiss, Modifier.weight(1f)) { Text("إلغاء") }
            }
        }
    }
}

@Composable
private fun Field(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    error: String? = null,
    keyboard: KeyboardOptions = KeyboardOptions.Default,
    placeholder: String? = null,
) {
    OutlinedTextField(
        value = value, onValueChange = onChange, modifier = modifier.fillMaxWidth(), label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } }, isError = error != null,
        supportingText = error?.let { { Text(it) } }, keyboardOptions = keyboard, singleLine = true, shape = RoundedCornerShape(12.dp),
    )
}

// ================================================================== نموذج الصنف
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProductSheet(title: String, initial: ProductForm, onSave: (ProductForm) -> ProductFormResult, onDismiss: () -> Unit) {
    var form by remember { mutableStateOf(initial) }
    var nameError by remember { mutableStateOf<String?>(null) }

    EditorSheet(title, onDismiss, onSave = {
        val r = onSave(form)
        if (r.ok) onDismiss() else nameError = r.nameError
    }) {
        Field(form.name, { form = form.copy(name = it); nameError = null }, "اسم الصنف", error = nameError, placeholder = "مثال: بطل 500ml")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Field(form.unit, { form = form.copy(unit = it) }, "الوحدة", Modifier.weight(1f))
            Field(form.perPallet, { form = form.copy(perPallet = it) }, "قطع بالباليتة", Modifier.weight(1f), keyboard = Decimal)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ProductUnits.forEach { u -> AssistChip(onClick = { form = form.copy(unit = u) }, label = { Text(u) }) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Field(form.buyPrice, { form = form.copy(buyPrice = it) }, "سعر الشراء الافتراضي", Modifier.weight(1f), keyboard = Decimal)
            Field(form.sellPrice, { form = form.copy(sellPrice = it) }, "سعر البيع الافتراضي", Modifier.weight(1f), keyboard = Decimal)
        }
        Field(form.minStock, { form = form.copy(minStock = it) }, "حد التنبيه (اختياري)", keyboard = Decimal)
        Text("اللون", fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ProductPalette.forEach { hex ->
                val selected = hex == form.color
                Box(
                    Modifier.size(38.dp).clip(CircleShape).clickable { form = form.copy(color = hex) }
                        .background(if (selected) MaterialTheme.colorScheme.onSurface else androidx.compose.ui.graphics.Color.Transparent)
                        .padding(3.dp),
                ) { Box(Modifier.fillMaxWidth().height(32.dp).clip(CircleShape).background(hexColor(hex))) }
            }
        }
    }
}

// ================================================================== نموذج الحركة
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionSheet(
    title: String,
    state: AppState,
    editing: Transaction?,
    initial: TransactionForm,
    onSave: (TransactionForm) -> TransactionFormResult,
    onDismiss: () -> Unit,
) {
    var form by remember { mutableStateOf(initial) }
    var errors by remember { mutableStateOf(TransactionFormErrors()) }
    var pickDate by remember { mutableStateOf(false) }

    val product = form.productId?.let { state.product(it) }
    val available = TransactionFormLogic.available(state.db, form, editing?.id)
    val overdraw = TransactionFormLogic.isOverdraw(state.db, form, editing?.id)

    fun repriced(f: TransactionForm): TransactionForm {
        val p = f.productId?.let { state.product(it) } ?: return f
        return f.copy(price = TransactionFormLogic.defaultPrice(state.db, p, f.type))
    }

    EditorSheet(title, onDismiss, onSave = {
        val r = onSave(form)
        if (r.ok) onDismiss() else errors = r.errors
    }) {
        // شراء / بيع
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            listOf(TransactionType.Buy to "شراء", TransactionType.Sell to "بيع").forEach { (t, label) ->
                val on = form.type == t
                val bg = if (!on) androidx.compose.ui.graphics.Color.Transparent else if (t == TransactionType.Buy) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
                val fg = if (!on) MaterialTheme.colorScheme.onSurfaceVariant else if (t == TransactionType.Buy) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondary
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(9.dp)).background(bg).clickable { form = repriced(form.copy(type = t)) }.padding(vertical = 11.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(label, color = fg, fontWeight = FontWeight.ExtraBold) }
            }
        }

        // الصنف
        var menu by remember { mutableStateOf(false) }
        Box {
            OutlinedTextField(
                value = product?.name ?: "", onValueChange = {}, readOnly = true, modifier = Modifier.fillMaxWidth(), label = { Text("الصنف") },
                trailingIcon = { Icon(Icons.Default.ArrowDropDown, null) }, isError = errors.product != null,
                supportingText = {
                    Text(errors.product ?: available?.let { "المتوفر حالياً: ${Display.num(it)} ${product?.unit ?: ""}" } ?: "")
                },
                singleLine = true, shape = RoundedCornerShape(12.dp),
            )
            Box(Modifier.matchParentSizeCompat().clickable { menu = true })
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                state.activeProducts.forEach { p ->
                    DropdownMenuItem(text = { Text(p.name) }, onClick = { form = repriced(form.copy(productId = p.id)); errors = errors.copy(product = null); menu = false })
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Field(form.qty, { form = form.copy(qty = it); errors = errors.copy(qty = null) }, "الكمية", Modifier.weight(1f), error = errors.qty, keyboard = Decimal)
            Field(form.price, { form = form.copy(price = it); errors = errors.copy(price = null) }, "السعر للوحدة", Modifier.weight(1f), error = errors.price, keyboard = Decimal)
        }

        // الإجمالي (يتحول للأحمر عند تجاوز المتوفر)
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .background(if (overdraw) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("الإجمالي", Modifier.weight(1f), fontWeight = FontWeight.ExtraBold)
            NumText("${Display.num(TransactionFormLogic.total(form))} ${state.currency}", fontWeight = FontWeight.ExtraBold)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f)) {
                OutlinedTextField(
                    value = form.date.toString(), onValueChange = {}, readOnly = true, modifier = Modifier.fillMaxWidth(), label = { Text("التاريخ") },
                    trailingIcon = { Icon(Icons.Default.DateRange, null) }, singleLine = true, shape = RoundedCornerShape(12.dp),
                )
                Box(Modifier.matchParentSizeCompat().clickable { pickDate = true })
            }
            Field(form.party, { form = form.copy(party = it) }, TransactionFormLogic.partyLabel(form.type), Modifier.weight(1f))
        }
        Field(form.note, { form = form.copy(note = it) }, "ملاحظة (اختياري)")
    }

    if (pickDate) {
        val ps = rememberDatePickerState(initialSelectedDateMillis = form.date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    ps.selectedDateMillis?.let { ms -> form = form.copy(date = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()) }
                    pickDate = false
                }) { Text("موافق") }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text("إلغاء") } },
        ) { DatePicker(state = ps) }
    }
}

/** يملأ حجم الأب (بديل matchParentSize المتاح داخل BoxScope فقط). */
@Composable
private fun Modifier.matchParentSizeCompat(): Modifier = this.fillMaxWidth().height(58.dp)

