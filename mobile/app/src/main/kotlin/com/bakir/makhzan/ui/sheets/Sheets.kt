package com.bakir.makhzan.ui.sheets

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
import com.bakir.makhzan.ui.components.DecimalKeyboard
import com.bakir.makhzan.ui.components.FilterPill
import com.bakir.makhzan.ui.components.Ic
import com.bakir.makhzan.ui.components.IconTile
import com.bakir.makhzan.ui.components.MkField
import com.bakir.makhzan.ui.components.NumText
import com.bakir.makhzan.ui.components.Pill
import com.bakir.makhzan.ui.components.ProductAvatar
import com.bakir.makhzan.ui.components.SegmentedControl
import com.bakir.makhzan.ui.components.hexColor
import com.bakir.makhzan.ui.components.pressable
import com.bakir.makhzan.ui.theme.Mk
import com.bakir.makhzan.ui.theme.Ph
import java.time.Instant
import java.time.ZoneOffset

// ================================================================== غلاف مشترك
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditorSheet(
    title: String,
    subtitle: String?,
    onDismiss: () -> Unit,
    footer: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Mk.c
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.surface,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        dragHandle = {
            Box(Modifier.padding(top = 12.dp, bottom = 4.dp).width(44.dp).height(5.dp).clip(CircleShape).background(c.outline))
        },
    ) {
        Column(Modifier.navigationBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.headlineSmall, color = c.ink)
                    if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.inkSoft)
                }
                Box(Modifier.size(40.dp).clip(CircleShape).background(c.surfaceAlt).clickable(onClick = onDismiss), contentAlignment = Alignment.Center) {
                    Ic(Ph.X, size = 18.dp, tint = c.inkSoft, description = "إغلاق")
                }
            }
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp), content = content,
            )
            Box(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 14.dp)) { footer() }
        }
    }
}

@Composable
private fun PrimaryButton(text: String, @DrawableRes icon: Int, onClick: () -> Unit, color: Color = Mk.c.brand) {
    Button(
        onClick = onClick, modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(18.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White),
    ) {
        Ic(icon, size = 22.dp, tint = Color.White)
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun DangerLink(text: String, onClick: () -> Unit) {
    val c = Mk.c
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.negSoft).clickable(onClick = onClick).padding(vertical = 14.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        Ic(Ph.Trash, size = 20.dp, tint = c.neg)
        Spacer(Modifier.width(8.dp))
        Text(text, color = c.neg, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
    }
}

// ================================================================== نموذج الصنف
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProductSheet(
    title: String,
    initial: ProductForm,
    currency: String,
    onSave: (ProductForm) -> ProductFormResult,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    val c = Mk.c
    var form by remember { mutableStateOf(initial) }
    var nameError by remember { mutableStateOf<String?>(null) }

    EditorSheet(
        title, "اسم الصنف وأسعاره الافتراضية ولونه", onDismiss,
        footer = {
            PrimaryButton("حفظ الصنف", Ph.CheckCircleFill, {
                val r = onSave(form)
                if (r.ok) onDismiss() else nameError = r.nameError
            })
        },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ProductAvatar(com.bakir.makhzan.presentation.Display.initial(form.name.ifBlank { "؟" }), form.color, size = 64.dp)
            Column {
                Text(form.name.ifBlank { "صنف جديد" }, style = MaterialTheme.typography.titleMedium, color = c.ink)
                Text("هكذا يظهر الصنف في القوائم", style = MaterialTheme.typography.bodySmall, color = c.inkSoft)
            }
        }
        MkField(form.name, { form = form.copy(name = it); nameError = null }, "اسم الصنف", error = nameError, leading = Ph.Tag, placeholder = "مثال: بطل 500ml")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MkField(form.unit, { form = form.copy(unit = it) }, "الوحدة", Modifier.weight(1f))
            MkField(form.perPallet, { form = form.copy(perPallet = it) }, "قطع بالباليتة", Modifier.weight(1f), keyboard = DecimalKeyboard, numeric = true)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ProductUnits.forEach { u -> FilterPill(u, form.unit == u, { form = form.copy(unit = u) }) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MkField(form.buyPrice, { form = form.copy(buyPrice = it) }, "سعر الشراء", Modifier.weight(1f), keyboard = DecimalKeyboard, numeric = true, suffix = currency)
            MkField(form.sellPrice, { form = form.copy(sellPrice = it) }, "سعر البيع", Modifier.weight(1f), keyboard = DecimalKeyboard, numeric = true, suffix = currency)
        }
        MkField(form.minStock, { form = form.copy(minStock = it) }, "حد التنبيه (اختياري)", keyboard = DecimalKeyboard, numeric = true, leading = Ph.Bell)

        Text("لون الصنف", style = MaterialTheme.typography.labelLarge, color = c.inkSoft)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ProductPalette.forEach { hex ->
                val selected = hex == form.color
                Box(
                    Modifier.size(42.dp).clip(CircleShape).background(hexColor(hex)).clickable { form = form.copy(color = hex) }
                        .then(if (selected) Modifier.border(3.dp, c.surface, CircleShape).border(5.dp, hexColor(hex), CircleShape) else Modifier),
                    contentAlignment = Alignment.Center,
                ) { if (selected) Ic(Ph.Check, size = 20.dp, tint = Color.White) }
            }
        }
        if (onDelete != null) {
            Spacer(Modifier.height(4.dp))
            DangerLink("حذف الصنف", onDelete)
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
    onDelete: (() -> Unit)? = null,
) {
    val c = Mk.c
    var form by remember { mutableStateOf(initial) }
    var errors by remember { mutableStateOf(TransactionFormErrors()) }
    var pickDate by remember { mutableStateOf(false) }

    val product = form.productId?.let { state.product(it) }
    val available = TransactionFormLogic.available(state.db, form, editing?.id)
    val overdraw = TransactionFormLogic.isOverdraw(state.db, form, editing?.id)
    val isBuy = form.type == TransactionType.Buy
    val accent = if (isBuy) c.purchase else c.sale

    fun repriced(f: TransactionForm): TransactionForm {
        val p = f.productId?.let { state.product(it) } ?: return f
        return f.copy(price = TransactionFormLogic.defaultPrice(state.db, p, f.type))
    }

    EditorSheet(
        title, if (isBuy) "تسجيل شراء بضاعة جديدة" else "تسجيل عملية بيع", onDismiss,
        footer = {
            PrimaryButton(if (isBuy) "حفظ الشراء" else "حفظ البيع", if (isBuy) Ph.ShoppingCart else Ph.HandCoins, {
                val r = onSave(form)
                if (r.ok) onDismiss() else errors = r.errors
            }, color = accent)
        },
    ) {
        SegmentedControl(
            listOf(TransactionType.Buy to "شراء", TransactionType.Sell to "بيع"), form.type, { form = repriced(form.copy(type = it)) },
            thumbColor = { if (it == TransactionType.Buy) c.purchase else c.sale },
        )

        // اختيار الصنف
        var menu by remember { mutableStateOf(false) }
        Box {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.surfaceAlt)
                    .border(1.5.dp, if (errors.product != null) c.neg else Color.Transparent, RoundedCornerShape(18.dp))
                    .clickable { menu = true }.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (product != null) {
                    ProductAvatar(Display.initial(product.name), product.color, size = 44.dp)
                } else {
                    IconTile(Ph.Package, c.inkSoft, c.surface, size = 44.dp)
                }
                Column(Modifier.weight(1f)) {
                    Text("الصنف", style = MaterialTheme.typography.labelSmall, color = c.inkSoft)
                    Text(product?.name ?: "اختر الصنف", style = MaterialTheme.typography.titleSmall, color = c.ink)
                }
                if (available != null && product != null) {
                    Pill("المتوفر ${Display.num(available)}", if (overdraw) c.neg else c.sale, if (overdraw) c.negSoft else c.saleSoft)
                }
                Ic(Ph.CaretDown, size = 18.dp, tint = c.inkFaint)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                state.activeProducts.forEach { p ->
                    DropdownMenuItem(
                        text = { Text(p.name) },
                        leadingIcon = { ProductAvatar(Display.initial(p.name), p.color, size = 32.dp) },
                        onClick = { form = repriced(form.copy(productId = p.id)); errors = errors.copy(product = null); menu = false },
                    )
                }
            }
        }
        errors.product?.let { Text(it, color = c.neg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 6.dp)) }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MkField(form.qty, { form = form.copy(qty = it); errors = errors.copy(qty = null) }, "الكمية", Modifier.weight(1f), error = errors.qty, keyboard = DecimalKeyboard, numeric = true, leading = Ph.Stack)
            MkField(form.price, { form = form.copy(price = it); errors = errors.copy(price = null) }, "السعر للوحدة", Modifier.weight(1f), error = errors.price, keyboard = DecimalKeyboard, numeric = true, suffix = state.currency)
        }

        // الإجمالي
        val totalBg = if (overdraw) c.negSoft else if (isBuy) c.purchaseSoft else c.saleSoft
        val totalFg = if (overdraw) c.neg else accent
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(totalBg).padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("الإجمالي", style = MaterialTheme.typography.labelMedium, color = totalFg.copy(alpha = 0.8f))
                if (overdraw) Text("أكبر من المتوفر", style = MaterialTheme.typography.labelSmall, color = c.neg)
            }
            NumText(Display.num(TransactionFormLogic.total(form)), color = totalFg, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.width(6.dp))
            Text(state.currency, color = totalFg.copy(alpha = 0.8f), style = MaterialTheme.typography.labelMedium)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f)) {
                MkField(form.date.toString(), {}, "التاريخ", readOnly = true, leading = Ph.CalendarBlank, numeric = true)
                Box(Modifier.matchParentSizeCompat().clickable { pickDate = true })
            }
            MkField(form.party, { form = form.copy(party = it) }, TransactionFormLogic.partyLabel(form.type), Modifier.weight(1f), leading = Ph.User)
        }
        MkField(form.note, { form = form.copy(note = it) }, "ملاحظة (اختياري)", leading = Ph.NotePencil)

        if (onDelete != null) {
            Spacer(Modifier.height(4.dp))
            DangerLink("حذف هذه الحركة", onDelete)
        }
    }

    if (pickDate) {
        val ps = rememberDatePickerState(initialSelectedDateMillis = form.date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    ps.selectedDateMillis?.let { ms -> form = form.copy(date = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()) }
                    pickDate = false
                }) { Text("موافق", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text("إلغاء") } },
        ) { DatePicker(state = ps) }
    }
}

/** يغطي حقل التاريخ كاملاً بطبقة قابلة للنقر (الحقل للقراءة فقط). */
@Composable
private fun Modifier.matchParentSizeCompat(): Modifier = this.fillMaxWidth().height(56.dp)

// ================================================================== قائمة الإضافة السريعة
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickAddSheet(onBuy: () -> Unit, onSell: () -> Unit, onProduct: () -> Unit, onDismiss: () -> Unit) {
    val c = Mk.c
    EditorSheet("إضافة سريعة", "ماذا تريد أن تسجّل الآن؟", onDismiss, footer = {}) {
        QuickRow("تسجيل شراء", "بضاعة جديدة دخلت المخزن", Ph.ShoppingCart, c.purchase, c.purchaseSoft, onBuy)
        QuickRow("تسجيل بيع", "عملية بيع لزبون", Ph.HandCoins, c.sale, c.saleSoft, onSell)
        QuickRow("صنف جديد", "أضف منتجاً إلى قائمة الأصناف", Ph.Package, c.brand, c.brandSoft, onProduct)
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun QuickRow(title: String, subtitle: String, @DrawableRes icon: Int, tint: Color, soft: Color, onClick: () -> Unit) {
    val c = Mk.c
    val shape = RoundedCornerShape(22.dp)
    Row(
        Modifier.fillMaxWidth().background(c.surfaceAlt, shape).pressable(shape = shape, haptic = true, onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        IconTile(icon, tint, soft, size = 54.dp, radius = 18.dp, iconSize = 26.dp)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = c.ink)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.inkSoft)
        }
        Ic(Ph.CaretLeft, size = 20.dp, tint = c.inkFaint)
    }
}

