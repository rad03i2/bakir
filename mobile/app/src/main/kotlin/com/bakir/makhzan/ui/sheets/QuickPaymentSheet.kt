package com.bakir.makhzan.ui.sheets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.clickable
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bakir.makhzan.core.model.Customer
import com.bakir.makhzan.core.model.PaymentKind
import com.bakir.makhzan.presentation.AppState
import com.bakir.makhzan.presentation.Display
import com.bakir.makhzan.presentation.PaymentForm
import com.bakir.makhzan.presentation.PaymentFormLogic
import com.bakir.makhzan.presentation.PaymentFormResult
import com.bakir.makhzan.ui.components.DecimalKeyboard
import com.bakir.makhzan.ui.components.MkField
import com.bakir.makhzan.ui.theme.Mk
import com.bakir.makhzan.ui.theme.Ph
import java.time.LocalDate

@Composable
fun QuickPaymentSheet(state: AppState, today: LocalDate, onSave: (Customer, PaymentForm) -> PaymentFormResult, onDismiss: () -> Unit) {
    val c = Mk.c
    var customerId by remember { mutableStateOf<String?>(null) }
    val customer = customerId?.let { state.customer(it) }
    var form by remember { mutableStateOf(PaymentForm(kind = PaymentKind.Payment, date = today)) }
    var error by remember { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    EditorSheet("تسجيل تسديد", null, onDismiss, footer = {
        PrimaryButton("حفظ التسديد", Ph.CheckCircleFill, {
            if (customer == null) error = "اختر الزبون المسدّد"
            else {
                val result = onSave(customer, form.copy(date = today))
                if (result.ok) onDismiss() else error = result.amountError
            }
        }, color = c.sale)
    }) {
        Box {
            MkField(customer?.name ?: "", {}, "الزبون المسدّد", readOnly = true, placeholder = "اختر الزبون", leading = Ph.Users)
            Box(Modifier.fillMaxWidth().height(56.dp).clickable { menu = true })
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                state.activeCustomers.sortedBy { it.name }.forEach { item ->
                    DropdownMenuItem(text = { Text(item.name) }, onClick = {
                        customerId = item.id
                        form = PaymentForm.new(state, item.id, PaymentKind.Payment, today)
                        error = null
                        menu = false
                    })
                }
            }
        }
        if (customer != null) {
            Text("الدين الحالي: ${Display.num(state.accountOf(customer.id).balance)} ${state.currency}", color = c.ink, style = MaterialTheme.typography.titleMedium)
            MkField(form.amount, { form = form.copy(amount = it); error = null }, "المبلغ المسدّد", keyboard = DecimalKeyboard, numeric = true, suffix = state.currency)
            Text("المبلغ المتبقي: ${Display.num(PaymentFormLogic.balanceAfter(state, customer.id, form, null))} ${state.currency}", color = c.sale, style = MaterialTheme.typography.titleMedium)
            Text("التاريخ التلقائي: ${Display.date(today)}", color = c.inkSoft)
            MkField(form.note, { form = form.copy(note = it) }, "ملاحظة (اختياري)")
        }
        error?.let { Text(it, color = c.neg) }
    }
}
