package com.bakir.makhzan.ui.sheets

import com.bakir.makhzan.ui.components.LocalTapCue
import com.bakir.makhzan.presentation.SoundCue
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.bakir.makhzan.core.cloud.CloudUser
import com.bakir.makhzan.core.cloud.PermissionCatalog
import com.bakir.makhzan.core.model.Customer
import com.bakir.makhzan.core.model.Payment
import com.bakir.makhzan.core.model.PaymentKind
import com.bakir.makhzan.core.model.PaymentMethod
import com.bakir.makhzan.core.model.Truck
import com.bakir.makhzan.core.logic.Phone
import com.bakir.makhzan.core.logic.Receipts
import com.bakir.makhzan.presentation.AppState
import com.bakir.makhzan.presentation.ComposedMessage
import com.bakir.makhzan.presentation.CustomerForm
import com.bakir.makhzan.presentation.CustomerFormResult
import com.bakir.makhzan.presentation.Display
import com.bakir.makhzan.presentation.PaymentForm
import com.bakir.makhzan.presentation.PaymentFormLogic
import com.bakir.makhzan.presentation.PaymentFormResult
import com.bakir.makhzan.presentation.TruckForm
import com.bakir.makhzan.presentation.TruckFormResult
import com.bakir.makhzan.presentation.UserForm
import com.bakir.makhzan.presentation.UserFormErrors
import com.bakir.makhzan.presentation.UserFormLogic
import com.bakir.makhzan.ui.components.DecimalKeyboard
import com.bakir.makhzan.ui.components.FilterPill
import com.bakir.makhzan.ui.components.Ic
import com.bakir.makhzan.ui.components.IconTile
import com.bakir.makhzan.ui.components.MkField
import com.bakir.makhzan.ui.components.NumText
import com.bakir.makhzan.ui.components.SegmentedControl
import com.bakir.makhzan.ui.theme.Mk
import com.bakir.makhzan.ui.theme.Ph
import kotlinx.coroutines.launch

// ================================================================== الزبون
@Composable
fun CustomerSheet(
    title: String,
    initial: CustomerForm,
    currency: String,
    onSave: (CustomerForm) -> CustomerFormResult,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
    categories: List<String> = emptyList(),
) {
    val tapCue = LocalTapCue.current
    val c = Mk.c
    var form by remember { mutableStateOf(initial) }
    var res by remember { mutableStateOf(CustomerFormResult()) }
    EditorSheet(
        title, "الاسم والهاتف (للواتساب) والدين السابق", onDismiss,
        footer = {
            PrimaryButton("حفظ الزبون", Ph.CheckCircleFill, {
                val r = onSave(form)
                if (r.ok) onDismiss() else res = r
            })
        },
    ) {
        MkField(form.name, { form = form.copy(name = it); res = res.copy(nameError = null) }, "اسم الزبون", error = res.nameError, leading = Ph.User, placeholder = "مثال: مطعم الرافدين")
        MkField(form.phone, { form = form.copy(phone = it); res = res.copy(phoneError = null) }, "رقم الهاتف (واتساب)", error = res.phoneError, keyboard = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Phone), numeric = true, leading = Ph.WhatsappLogo, placeholder = "0770 123 4567")
        ContactPhonePicker { number -> form = form.copy(phone = number); res = res.copy(phoneError = null) }
        MkField(form.area, { form = form.copy(area = it) }, "المنطقة")
        MkField(form.category, { form = form.copy(category = it) }, "التصنيف", placeholder = "مطعم، محل…")
        val matches = categories.filter { it.contains(form.category.trim(), ignoreCase = true) && it != form.category }.take(6)
        if (matches.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                matches.forEach { label ->
                    androidx.compose.material3.AssistChip(onClick = { form = form.copy(category = label) }, label = { Text(label) })
                }
            }
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surfaceAlt).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("الدين السابق (قبل استعمال البرنامج)", style = MaterialTheme.typography.titleSmall, color = c.ink)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MkField(form.openingBalance, { form = form.copy(openingBalance = it); res = res.copy(openingError = null) }, "المبلغ", Modifier.weight(1f), error = res.openingError, keyboard = DecimalKeyboard, numeric = true, suffix = currency)
                DateField(form.openingDate, { form = form.copy(openingDate = it) }, "تاريخ الدين", Modifier.weight(1f))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MkField(form.creditLimit, { form = form.copy(creditLimit = it) }, "حدّ الدين (اختياري)", Modifier.weight(1f), keyboard = DecimalKeyboard, numeric = true)
            MkField(form.termDays, { form = form.copy(termDays = it) }, "مهلة السداد (أيام)", Modifier.weight(1f), keyboard = DecimalKeyboard, numeric = true)
        }
        MkField(form.notes, { form = form.copy(notes = it) }, "ملاحظات", leading = Ph.NotePencil)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("تذكير تلقائي بالدين لهذا الزبون", Modifier.weight(1f), color = c.ink, style = MaterialTheme.typography.bodyLarge)
            Switch(form.remindersEnabled, { tapCue.next(if (it) SoundCue.On else SoundCue.Off); form = form.copy(remindersEnabled = it) }, colors = SwitchDefaults.colors(checkedTrackColor = c.brand))
        }
        if (onDelete != null) {
            Spacer(Modifier.height(4.dp))
            DangerLink("حذف الزبون", onDelete)
        }
    }
}

// ================================================================== التسديد والخصم والزيادة
@Composable
fun PaymentSheet(
    state: AppState,
    customer: Customer,
    editing: Payment?,
    initial: PaymentForm,
    onSave: (PaymentForm) -> PaymentFormResult,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    val c = Mk.c
    var form by remember { mutableStateOf(initial) }
    var error by remember { mutableStateOf<String?>(null) }
    val after = PaymentFormLogic.balanceAfter(state, customer.id, form, editing)
    var methodMenu by remember { mutableStateOf(false) }
    EditorSheet(
        PaymentFormLogic.title(form.kind, editing != null), customer.name, onDismiss,
        footer = {
            PrimaryButton("حفظ", Ph.CheckCircleFill, {
                val r = onSave(form)
                if (r.ok) onDismiss() else error = r.amountError
            }, color = if (form.kind == PaymentKind.Charge) c.neg else c.sale)
        },
    ) {
        SegmentedControl(
            listOf(PaymentKind.Payment to "تسديد", PaymentKind.Discount to "خصم", PaymentKind.Charge to "زيادة"), form.kind, { form = form.copy(kind = it) },
            thumbColor = { when (it) { PaymentKind.Payment -> c.sale; PaymentKind.Discount -> c.brand; PaymentKind.Charge -> c.neg } },
        )
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.surfaceAlt).padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("الدين الحالي", Modifier.weight(1f), color = c.inkSoft, style = MaterialTheme.typography.labelLarge)
            NumText(Display.num(state.accountOf(customer.id).balance), fontWeight = FontWeight.Bold, color = c.ink, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.width(6.dp))
            Text(state.currency, color = c.inkFaint, style = MaterialTheme.typography.labelSmall)
        }
        MkField(form.amount, { form = form.copy(amount = it); error = null }, PaymentFormLogic.amountLabel(form.kind), error = error, keyboard = DecimalKeyboard, numeric = true, suffix = state.currency, leading = Ph.HandCoins)
        Text("الرصيد بعد العملية: ${Display.num(after)} ${state.currency}", style = MaterialTheme.typography.bodySmall, color = c.inkSoft, modifier = Modifier.padding(start = 6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (editing != null) DateField(form.date, { form = form.copy(date = it) }, "التاريخ", Modifier.weight(1f))
            else Text("التاريخ التلقائي: ${Display.date(form.date)}", Modifier.weight(1f), color = c.inkSoft)
            if (form.kind == PaymentKind.Payment) {
                Box(Modifier.weight(1f)) {
                    MkField(Receipts.methodText(form.method), {}, "طريقة الدفع", readOnly = true, leading = Ph.Wallet)
                    Box(Modifier.fillMaxWidth().height(56.dp).clickable { methodMenu = true })
                    DropdownMenu(expanded = methodMenu, onDismissRequest = { methodMenu = false }) {
                        listOf(PaymentMethod.Cash, PaymentMethod.Transfer, PaymentMethod.Check, PaymentMethod.Other).forEach { m ->
                            DropdownMenuItem(text = { Text(Receipts.methodText(m)) }, onClick = { form = form.copy(method = m); methodMenu = false })
                        }
                    }
                }
            }
        }
        MkField(form.note, { form = form.copy(note = it) }, "ملاحظة (اختياري)", leading = Ph.NotePencil)
        if (onDelete != null) {
            Spacer(Modifier.height(4.dp))
            DangerLink("حذف هذا القيد", onDelete)
        }
    }
}

// ================================================================== التريلة
@Composable
fun TruckSheet(
    title: String,
    initial: TruckForm,
    currency: String,
    showFinance: Boolean,
    onSave: (TruckForm) -> TruckFormResult,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    var form by remember { mutableStateOf(initial) }
    var timeError by remember { mutableStateOf<String?>(null) }
    var closedError by remember { mutableStateOf<String?>(null) }
    EditorSheet(
        title, "رقمها والسائق والمورد وتواريخها؛ المنتجات تُضاف بعد الحفظ", onDismiss,
        footer = {
            PrimaryButton("حفظ التريلة", Ph.TruckTrailerFill, {
                val r = onSave(form)
                if (r.ok) onDismiss() else { timeError = r.timeError; closedError = r.closedError }
            }, color = Mk.c.purchase)
        },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MkField(form.truckNo, { form = form.copy(truckNo = it) }, "رقم التريلة", Modifier.weight(1f), leading = Ph.TruckTrailer, placeholder = "مثال: 12")
            MkField(form.plate, { form = form.copy(plate = it) }, "رقم اللوحة", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MkField(form.driverName, { form = form.copy(driverName = it) }, "اسم السائق", Modifier.weight(1f), leading = Ph.User)
            MkField(form.driverPhone, { form = form.copy(driverPhone = it) }, "هاتف السائق", Modifier.weight(1f), numeric = true, keyboard = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Phone))
        }
        MkField(form.supplier, { form = form.copy(supplier = it) }, "المورد / المصدر", leading = Ph.Storefront)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            DateField(form.date, { form = form.withEntry(it) }, "تاريخ الدخول", Modifier.weight(1f))
            MkField(form.time, { form = form.copy(time = it); timeError = null }, "وقت الدخول", Modifier.weight(1f), error = timeError, numeric = true, placeholder = "08:30")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            DateField(form.purchaseDate, { form = form.copy(purchaseDate = it) }, "تاريخ الشراء", Modifier.weight(1f))
            OptionalDateField(form.closedDate, { form = form.copy(closedDate = it); closedError = null }, "تاريخ الانتهاء (اختياري)", Modifier.weight(1f), error = closedError)
        }
        Text(
            "يبقى تاريخ الانتهاء فارغاً لتنتهي التريلة تلقائياً يوم نفاد كل كمياتها. وتاريخ منتجات التريلة يتبع تاريخ الشراء.",
            style = MaterialTheme.typography.labelSmall, color = Mk.c.inkSoft,
        )
        if (showFinance) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MkField(form.freight, { form = form.copy(freight = it) }, "الإيجار", Modifier.weight(1f), keyboard = DecimalKeyboard, numeric = true, suffix = currency)
                MkField(form.other, { form = form.copy(other = it) }, "المصروفات", Modifier.weight(1f), keyboard = DecimalKeyboard, numeric = true, suffix = currency)
            }
        }
        MkField(form.note, { form = form.copy(note = it) }, "ملاحظة (اختياري)", leading = Ph.NotePencil)
        if (onDelete != null) {
            Spacer(Modifier.height(4.dp))
            DangerLink("حذف التريلة", onDelete)
        }
    }
}

// ================================================================== معاينة وصل/تذكير قبل الإرسال
@Composable
fun MessageSheet(
    message: ComposedMessage,
    preview: android.graphics.Bitmap?,
    onSend: (String) -> Boolean,
    onCopy: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = Mk.c
    var text by remember { mutableStateOf(message.text) }
    var error by remember { mutableStateOf<String?>(null) }
    val canSend = Phone.normalize(message.phone).isNotEmpty()
    EditorSheet(
        message.title, if (!canSend) "لا يوجد رقم واتساب صالح لهذا الزبون" else if (message.card != null) "تُفتح محادثة الزبون في واتساب والصورة مرفقة، اضغط «إرسال» فقط" else "تُفتح المحادثة في واتساب بهذا النص", onDismiss,
        footer = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryButton("إرسال عبر واتساب", Ph.PaperPlaneTiltFill, {
                    if (!canSend) error = "أضف رقم هاتف صالحاً للزبون أولاً (من تعديل الزبون)"
                    else if (onSend(text)) onDismiss() else error = "تعذّر فتح واتساب. يمكنك نسخ النص وإرساله يدوياً."
                }, color = c.sale)
                OutlinedSheetButton("نسخ النص", Ph.Copy) { onCopy(text) }
            }
        },
    ) {
        if (canSend) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.saleSoft).padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Ic(Ph.WhatsappLogo, size = 22.dp, tint = c.sale)
                NumText(message.phone, color = c.ink, style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (message.card != null) {
            val shot = remember(preview) { preview?.asImageBitmap() }
            if (shot != null) {
                androidx.compose.foundation.Image(
                    shot, "معاينة الوصل",
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).border(1.dp, c.outlineSoft, RoundedCornerShape(18.dp)),
                    contentScale = androidx.compose.ui.layout.ContentScale.FillWidth,
                )
            } else {
                Box(Modifier.fillMaxWidth().height(160.dp).clip(RoundedCornerShape(18.dp)).background(c.surfaceAlt), contentAlignment = Alignment.Center) {
                    Text("جارٍ تجهيز صورة الوصل…", color = c.inkSoft, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        androidx.compose.material3.OutlinedTextField(
            value = text, onValueChange = { text = it; error = null },
            modifier = Modifier.fillMaxWidth().height(if (message.card != null) 180.dp else 260.dp),
            shape = RoundedCornerShape(18.dp), label = { Text(if (message.card != null) "النص المرافق للصورة (يمكنك تعديله)" else "نص الرسالة (يمكنك تعديله)") },
        )
        error?.let { Text(it, color = c.neg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 6.dp)) }
    }
}

// ================================================================== مستخدم (للمدير)
@Composable
fun UserSheet(
    editing: CloudUser?,
    catalog: PermissionCatalog,
    onSave: suspend (UserForm) -> Pair<String?, UserFormErrors?>,
    onDismiss: () -> Unit,
) {
    val tapCue = LocalTapCue.current
    val c = Mk.c
    val scope = rememberCoroutineScope()
    var form by remember { mutableStateOf(editing?.let(UserForm::from) ?: UserForm()) }
    var errors by remember { mutableStateOf(UserFormErrors()) }
    var server by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var presetMenu by remember { mutableStateOf(false) }
    EditorSheet(
        if (editing == null) "مستخدم جديد" else "تعديل مستخدم", "المدير بكل الصلاحيات، والمشرف بما تمنحه فقط", onDismiss,
        footer = {
            PrimaryButton(if (busy) "جارٍ الحفظ…" else "حفظ", Ph.CheckCircleFill, {
                if (busy) return@PrimaryButton
                busy = true
                scope.launch {
                    val (serverError, formErrors) = onSave(form)
                    busy = false
                    if (serverError == null && formErrors == null) onDismiss() else { server = serverError; errors = formErrors ?: UserFormErrors() }
                }
            })
        },
    ) {
        if (editing == null) {
            SegmentedControl(listOf(false to "مشرف", true to "مدير"), form.isManager, { form = form.copy(isManager = it) })
        }
        MkField(form.fullName, { form = form.copy(fullName = it); errors = errors.copy(name = null) }, "الاسم الظاهر", error = errors.name, leading = Ph.User)
        MkField(form.phone, { form = form.copy(phone = it) }, "الهاتف (اختياري)", numeric = true, keyboard = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Phone))
        if (editing == null) {
            MkField(form.login, { form = form.copy(login = it); errors = errors.copy(login = null) }, "اسم الدخول", error = errors.login, numeric = true, leading = Ph.UserGear, placeholder = "ahmed")
            MkField(form.password, { form = form.copy(password = it); errors = errors.copy(password = null) }, "كلمة المرور (8 أحرف فأكثر)", error = errors.password, numeric = true, leading = Ph.LockKey, visual = PasswordVisualTransformation())
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("الحساب فعّال", Modifier.weight(1f), color = c.ink, style = MaterialTheme.typography.bodyLarge)
                Switch(form.active, { tapCue.next(if (it) SoundCue.On else SoundCue.Off); form = form.copy(active = it) }, colors = SwitchDefaults.colors(checkedTrackColor = c.brand))
            }
        }
        if (!form.isManager) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    MkField(catalog.presets.firstOrNull { it.key == form.preset }?.label ?: "ابدأ من قالب جاهز…", {}, "القالب", readOnly = true, leading = Ph.Stack)
                    Box(Modifier.fillMaxWidth().height(56.dp).clickable { presetMenu = true })
                    DropdownMenu(expanded = presetMenu, onDismissRequest = { presetMenu = false }) {
                        catalog.presets.forEach { p -> DropdownMenuItem(text = { Text(p.label) }, onClick = { form = UserFormLogic.applyPreset(form, p); presetMenu = false }) }
                    }
                }
                FilterPill("الكل", false, { form = UserFormLogic.selectAll(form, catalog) })
                FilterPill("لا شيء", false, { form = form.copy(permissions = emptySet(), preset = null) })
            }
            catalog.groups.forEach { g ->
                Text(g.label, style = MaterialTheme.typography.labelLarge, color = c.inkSoft, modifier = Modifier.padding(top = 4.dp))
                g.permissions.filter { it.key != com.bakir.makhzan.core.cloud.Perm.USERS_MANAGE }.forEach { p ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { form = UserFormLogic.togglePermission(form, p.key, p.key !in form.permissions) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(p.key in form.permissions, { tapCue.next(if (it) SoundCue.On else SoundCue.Off); form = UserFormLogic.togglePermission(form, p.key, it) }, colors = CheckboxDefaults.colors(checkedColor = c.brand))
                        Text(p.label, color = c.ink, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        server?.let { Text(it, color = c.neg, style = MaterialTheme.typography.bodyMedium) }
    }
}

// ================================================================== كلمة مرور جديدة
@Composable
fun PasswordSheet(user: CloudUser, onSave: suspend (String) -> String?, onDismiss: () -> Unit) {
    val c = Mk.c
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    EditorSheet(
        "كلمة مرور جديدة", user.fullName.ifEmpty { Display.login(user.email) }, onDismiss,
        footer = {
            PrimaryButton("تغيير كلمة المرور", Ph.Key, {
                scope.launch { val e = onSave(password); if (e == null) onDismiss() else error = e }
            })
        },
    ) {
        MkField(password, { password = it; error = null }, "كلمة المرور الجديدة (8 أحرف فأكثر)", error = error, numeric = true, leading = Ph.LockKey, visual = PasswordVisualTransformation())
        Text("يُبلَّغ المستخدم بها يدوياً؛ لا يوجد بريد استرجاع.", color = c.inkSoft, style = MaterialTheme.typography.bodySmall)
    }
}
