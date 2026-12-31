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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.material3.OutlinedButton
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
import com.bakir.makhzan.presentation.ProductCatalog
import com.bakir.makhzan.presentation.AppState
import com.bakir.makhzan.presentation.Display
import com.bakir.makhzan.presentation.ProductForm
import com.bakir.makhzan.presentation.ProductSuggestion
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
import com.bakir.makhzan.ui.components.tapSounds
import com.bakir.makhzan.ui.theme.Mk
import com.bakir.makhzan.ui.theme.Ph
import java.time.Instant
import java.time.ZoneOffset

// ================================================================== غلاف مشترك
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EditorSheet(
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
        sheetGesturesEnabled = false,
        containerColor = c.surface,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        dragHandle = {
            Box(Modifier.padding(top = 12.dp, bottom = 4.dp).width(44.dp).height(5.dp).clip(CircleShape).background(c.outline))
        },
    ) {
        Column(Modifier.fillMaxHeight(0.91f).tapSounds()) {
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
internal fun PrimaryButton(text: String, @DrawableRes icon: Int, onClick: () -> Unit, color: Color = Mk.c.brand) {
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
internal fun DangerLink(text: String, onClick: () -> Unit) {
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

// ================================================================== نموذج المنتج
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProductSheet(
    title: String,
    initial: ProductForm,
    currency: String,
    onSave: (ProductForm) -> ProductFormResult,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
    showBuyPrice: Boolean = true,
    suggestions: List<ProductSuggestion> = emptyList(),
) {
    val c = Mk.c
    var form by remember { mutableStateOf(initial) }
    var nameError by remember { mutableStateOf<String?>(null) }

    EditorSheet(
        title, "اسم المنتج وأسعاره الافتراضية ولونه", onDismiss,
        footer = {
            PrimaryButton("حفظ المنتج", Ph.CheckCircleFill, {
                val r = onSave(form)
                if (r.ok) onDismiss() else nameError = r.nameError
            })
        },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ProductAvatar(com.bakir.makhzan.presentation.Display.initial(form.name.ifBlank { "؟" }), form.color, size = 64.dp, icon = com.bakir.makhzan.presentation.ProductCatalog.iconKey(form.name))
            Column {
                Text(form.name.ifBlank { "منتج جديد" }, style = MaterialTheme.typography.titleMedium, color = c.ink)
                Text("هكذا يظهر المنتج في القوائم", style = MaterialTheme.typography.bodySmall, color = c.inkSoft)
            }
        }
        MkField(form.name, { form = form.copy(name = it); nameError = null }, "اسم المنتج", error = nameError, leading = Ph.Tag, placeholder = "مثال: بطل 500ml")
        if (suggestions.isNotEmpty()) {
            Text("اقتراحات جاهزة (اضغط لتعبئة المنتج)", style = MaterialTheme.typography.labelLarge, color = c.inkSoft)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                suggestions.forEach { s ->
                    FilterPill(s.name, form.name.trim() == s.name, {
                        form = form.copy(name = s.name, unit = s.unit, perPallet = s.perPalletText); nameError = null
                    })
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MkField(form.unit, { form = form.copy(unit = it) }, "الوحدة", Modifier.weight(1f))
            MkField(form.perPallet, { form = form.copy(perPallet = it) }, "قطع بالباليتة", Modifier.weight(1f), keyboard = DecimalKeyboard, numeric = true)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ProductUnits.forEach { u -> FilterPill(u, form.unit == u, { form = form.copy(unit = u) }) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (showBuyPrice) MkField(form.buyPrice, { form = form.copy(buyPrice = it) }, "سعر الشراء", Modifier.weight(1f), keyboard = DecimalKeyboard, numeric = true, suffix = currency)
            MkField(form.sellPrice, { form = form.copy(sellPrice = it) }, "سعر البيع", Modifier.weight(1f), keyboard = DecimalKeyboard, numeric = true, suffix = currency)
        }
        Text("تضبط حد قرب النفاد لكل المنتجات من المزيد ثم إعدادات إضافية", style=MaterialTheme.typography.bodySmall, color=c.inkSoft)

        Text("لون المنتج", style = MaterialTheme.typography.labelLarge, color = c.inkSoft)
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
            DangerLink("حذف المنتج", onDelete)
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
    onSave: (TransactionForm, Boolean) -> TransactionFormResult,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
    strictSale: Boolean = false,
    onSaveMany: ((List<TransactionForm>, Boolean) -> TransactionFormResult)? = null,
    initialExtras:List<TransactionForm> = emptyList(),
    initialDebt:Boolean? = null,
) {
    val c = Mk.c
    var form by remember { mutableStateOf(initial) }
    var errors by remember { mutableStateOf(TransactionFormErrors()) }
    var cmenu by remember { mutableStateOf(false) }
    var debtMode by remember { mutableStateOf(initialDebt) }
    var saleError by remember { mutableStateOf<String?>(null) }
    var paidTouched by remember { mutableStateOf(initial.paid.isNotBlank()) }
    val extras = remember { androidx.compose.runtime.mutableStateListOf(*initialExtras.toTypedArray()) }
    val batchTotal = TransactionFormLogic.total(form) + extras.fold(java.math.BigDecimal.ZERO){sum,line -> sum + TransactionFormLogic.total(line)}

    val truck = form.truckId?.let { state.truck(it) }
    val product = form.productId?.let { state.product(it) }
    val available = TransactionFormLogic.available(state.db, form, editing?.id)
    val overdraw = TransactionFormLogic.isOverdraw(state.db, form, editing?.id)
    val isBuy = form.type == TransactionType.Buy
    val trailerMode = !isBuy && ((editing==null && state.db.settings.sellFromTrailers) || editing?.truckId!=null)
    val accent = if (isBuy) c.purchase else c.sale
    val showPrice = TransactionFormLogic.showPrice(state, form)
    val showCustomer = strictSale || TransactionFormLogic.showCustomer(state, form)
    val customerPicked = showCustomer && form.customerId != null
    val warning = TransactionFormLogic.creditWarning(state, form, editing)

    fun repriced(f: TransactionForm): TransactionForm {
        val p = f.productId?.let { state.product(it) } ?: return f
        return f.copy(price = TransactionFormLogic.defaultPrice(state, p, f.type))
    }

    fun save(receipt: Boolean) {
        if (cmenu) { saleError = "اختار الزبون أو أغلق القائمة أولاً"; return }
        if (strictSale && !TransactionFormLogic.validSaleCustomer(state, form)) { saleError = "اختر زبون أو حدد بدون زبون"; return }
        if (strictSale && debtMode == null) { saleError = "حدد البيع نقدي أو دين"; return }
        val actual = if (strictSale) form.copy(paid = if (debtMode == true) "0" else "") else form
        val batch = listOf(actual) + extras.map { it.copy(customerId=actual.customerId,walkIn=actual.walkIn,party=actual.party,date=actual.date,paid=actual.paid,note=actual.note) }
        val r = if(batch.size>1 && onSaveMany!=null) onSaveMany(batch,receipt) else onSave(actual, receipt)
        if (r.ok) onDismiss() else errors = r.errors
    }

    EditorSheet(
        title,
        when {
            truck != null && isBuy -> "منتج من تريلة ${truck.truckNo.ifEmpty { Display.date(truck.arrivedOn) }} — يدخل المخزن تلقائياً"
            isBuy -> "تسجيل شراء بضاعة جديدة"
            else -> "تسجيل عملية بيع"
        },
        onDismiss,
        footer = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryButton(if (isBuy) "حفظ الشراء" else "حفظ البيع", if (isBuy) Ph.ShoppingCart else Ph.HandCoins, {
                    save(false)
                }, color = accent)
                if (customerPicked) {
                    OutlinedSheetButton("حفظ وإرسال الوصل", Ph.Receipt) {
                        save(true)
                    }
                }
            }
        },
    ) {
        // زبون مسجَّل ودفعة جزئية (الباقي دين)
        if (showCustomer) {
            val customers = remember(state.db.customers) { state.activeCustomers.sortedBy { it.name.lowercase() } }
            val chosen = form.customerId?.let { state.customer(it) }
            val anonymous = form.walkIn || (!strictSale && form.customerId == null)
            fun selectCustomer(id: String?) {
                if (id == null) { debtMode = false; paidTouched = false }
                form = form.copy(customerId = id, walkIn = id == null,
                    party = if (id == null) "" else form.party,
                    paid = if (id == null) "" else if (strictSale && debtMode == true) "0" else form.paid)
                saleError = null
                cmenu = false
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.surfaceAlt).clickable { cmenu = !cmenu; saleError = null }.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    IconTile(Ph.Users, c.brand, c.brandSoft, size = 44.dp)
                    Column(Modifier.weight(1f)) {
                        Text("الزبون", style = MaterialTheme.typography.labelSmall, color = c.inkSoft)
                        Text(if (anonymous) "بدون زبون" else chosen?.name ?: "اختر الزبون", style = MaterialTheme.typography.titleSmall, color = if (anonymous) c.neg else c.ink)
                    }
                    Ic(Ph.CaretDown, size = 18.dp, tint = c.inkFaint)
                }
                if (cmenu) {
                    var query by remember { mutableStateOf("") }
                    val results = remember(customers, query) { TransactionFormLogic.searchCustomers(customers, query) }
                    Surface(shape = RoundedCornerShape(22.dp), color = c.surface) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("اختيار الزبون", Modifier.weight(1f), color = c.ink, fontWeight = FontWeight.Bold)
                                Text("إغلاق", Modifier.clickable { cmenu = false; saleError = null }.padding(8.dp), color = c.brand)
                            }
                            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                                placeholder = { Text("بحث بالاسم أو رقم الهاتف") }, shape = RoundedCornerShape(14.dp))
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.negSoft)
                                .clickable { selectCustomer(null) }.padding(14.dp)) {
                                Text("بدون زبون", Modifier.weight(1f), color = c.neg, fontWeight = FontWeight.Bold)
                                Text("نقدي فقط", color = c.neg)
                            }
                            if (results.isEmpty()) Text("ماكو زبون مطابق", color = c.inkSoft)
                            androidx.compose.runtime.key(query) {
                                LazyColumn(Modifier.heightIn(max = 215.dp)) {
                                    items(results, key = { it.id }) { person ->
                                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                            .background(if (person.id == form.customerId) c.brandSoft else c.surface)
                                            .clickable { selectCustomer(person.id) }.padding(12.dp)) {
                                            Text(person.name, color = c.ink, fontWeight = FontWeight.Medium)
                                            val phones = listOf(person.phone, person.phone2).filter { it.isNotBlank() }
                                            if (phones.isNotEmpty()) Text(phones.joinToString("   ") { "\u2066$it\u2069" },
                                                color = c.inkSoft, style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // اختيار المنتج
        var menu by remember { mutableStateOf(false) }
        Box {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.surfaceAlt)
                    .border(1.5.dp, if (errors.product != null) c.neg else Color.Transparent, RoundedCornerShape(18.dp))
                    .clickable { menu = true }.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (product != null) {
                    ProductAvatar(Display.initial(product.name), product.color, size = 44.dp, icon = ProductCatalog.iconKey(product.name))
                } else {
                    IconTile(Ph.Package, c.inkSoft, c.surface, size = 44.dp)
                }
                Column(Modifier.weight(1f)) {
                    Text("المنتج", style = MaterialTheme.typography.labelSmall, color = c.inkSoft)
                    Text(product?.name ?: "اختر المنتج", style = MaterialTheme.typography.titleSmall, color = c.ink)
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
                        leadingIcon = { ProductAvatar(Display.initial(p.name), p.color, size = 32.dp, icon = ProductCatalog.iconKey(p.name)) },
                        onClick = { form = repriced(form.copy(productId = p.id, truckId = if(trailerMode) null else form.truckId)); errors = errors.copy(product = null); menu = false },
                    )
                }
            }
        }
        if (trailerMode) {
            var truckMenu by remember { mutableStateOf(false) }
            val reports = remember(state.db,form.productId,editing?.id) {
                com.bakir.makhzan.core.logic.TrailerReports.compute(state.db.copy(transactions=state.db.transactions.filter { it.id != editing?.id }),state.today)
            }
            Box {
                OutlinedButton({truckMenu=true},Modifier.fillMaxWidth()) { Text(truck?.let { it.truckNo.ifBlank { Display.date(it.arrivedOn) } } ?: "اختر التريلة") }
                DropdownMenu(truckMenu,{truckMenu=false}) {
                    state.db.trucks.filter{!it.deleted}.forEach { t ->
                        val available=reports.firstOrNull{it.truckId==t.id}?.lines?.firstOrNull{it.productId==form.productId}?.availableQty ?: java.math.BigDecimal.ZERO
                        DropdownMenuItem(text={ Text(t.truckNo.ifBlank{Display.date(t.arrivedOn)}+" — "+Display.num(available)) },
                            onClick={form=form.copy(truckId=t.id);truckMenu=false;errors=errors.copy(product=null,qty=null)},enabled=available.signum()>0)
                    }
                }
            }
        }
        errors.product?.let { Text(it, color = c.neg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 6.dp)) }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MkField(form.qty, { form = form.copy(qty = it); errors = errors.copy(qty = null) }, "الكمية", Modifier.weight(1f), error = errors.qty, keyboard = DecimalKeyboard, numeric = true, leading = Ph.Stack)
            if (showPrice) {
                MkField(form.price, { form = form.copy(price = it); errors = errors.copy(price = null) }, "السعر للوحدة", Modifier.weight(1f), error = errors.price, keyboard = DecimalKeyboard, numeric = true, suffix = state.currency)
            }
        }

        if(strictSale && onSaveMany!=null) {
            extras.forEachIndexed { index,line ->
                androidx.compose.runtime.key(index) {
                    ExtraSaleRow(state,line,trailerMode,
                        onChange={extras[index]=it},
                        onRemove={extras.removeAt(index)})
                }
            }
            TextButton({ extras.add(TransactionForm(type=TransactionType.Sell,date=form.date)) },Modifier.fillMaxWidth()) { Text("+ إضافة منتج آخر") }
        }
        // الإجمالي
        if (showPrice) {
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
                NumText(Display.num(batchTotal), color = totalFg, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.width(6.dp))
                Text(state.currency, color = totalFg.copy(alpha = 0.8f), style = MaterialTheme.typography.labelMedium)
            }
        }

        if (customerPicked && showPrice && !strictSale) {
            val total = TransactionFormLogic.total(form)
            val paidText = if (paidTouched) form.paid else if (total.signum() == 0) "" else com.bakir.makhzan.core.logic.Numbers.plain(total)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MkField(paidText, { paidTouched = true; form = form.copy(paid = it); errors = errors.copy(paid = null) }, "المدفوع الآن", Modifier.weight(1f), error = errors.paid, keyboard = DecimalKeyboard, numeric = true, suffix = state.currency)
                Column(
                    Modifier.weight(1f).height(56.dp).clip(RoundedCornerShape(16.dp)).background(if (TransactionFormLogic.remaining(form.copy(paid = paidText)).signum() > 0) c.negSoft else c.saleSoft).padding(horizontal = 14.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text("المتبقي دين", style = MaterialTheme.typography.labelSmall, color = c.inkSoft)
                    NumText(Display.num(TransactionFormLogic.remaining(form.copy(paid = paidText))), fontWeight = FontWeight.Bold, color = c.ink, style = MaterialTheme.typography.titleSmall)
                }
            }
            warning?.let {
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.warnSoft).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Ic(Ph.Warning, size = 20.dp, tint = c.warn)
                    Text(it, color = c.ink, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        if (strictSale) {
            Text("طريقة البيع", style = MaterialTheme.typography.labelLarge, color = c.ink)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(false to "نقدي", true to "دين").forEach { (debt, label) ->
                    val selected = debtMode == debt
                    Box(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(if (selected) c.brandSoft else c.surfaceAlt)
                        .border(if (selected) 1.5.dp else 0.dp, if (selected) c.brand else Color.Transparent, RoundedCornerShape(16.dp))
                        .clickable(enabled = !debt || !form.walkIn) { debtMode = debt; form = form.copy(paid = if (debt) "0" else ""); saleError = null }.padding(16.dp),
                        contentAlignment = Alignment.Center) { Text(label, fontWeight = FontWeight.Bold, color = if (debt && form.walkIn) c.inkFaint else if (selected) c.brand else c.ink) }
                }
            }
            Text("الدين المضاف: ${Display.num(if (debtMode == true) batchTotal else java.math.BigDecimal.ZERO)} ${state.currency}", color = c.inkSoft)
            Text("التاريخ التلقائي: ${Display.date(form.date)}", color = c.inkSoft, style = MaterialTheme.typography.bodySmall)
            saleError?.let { Text(it, color = c.neg, style = MaterialTheme.typography.bodySmall) }
            warning?.let { Text(it, color = c.neg, style = MaterialTheme.typography.bodySmall) }
        }
        if ((!isBuy || truck == null) && !strictSale) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DateField(form.date, { form = form.copy(date = it) }, "التاريخ", Modifier.weight(1f))
                if (!customerPicked) MkField(form.party, { form = form.copy(party = it) }, TransactionFormLogic.partyLabel(form.type), Modifier.weight(1f), leading = Ph.User)
            }
        }
        MkField(form.note, { form = form.copy(note = it) }, "ملاحظة (اختياري)", leading = Ph.NotePencil)

        if (onDelete != null) {
            Spacer(Modifier.height(4.dp))
            DangerLink("حذف هذه الحركة", onDelete)
        }
    }
}

@Composable
private fun ExtraSaleRow(state:AppState,line:TransactionForm,trailerMode:Boolean,onChange:(TransactionForm)->Unit,onRemove:()->Unit) {
    val c=Mk.c
    var productsOpen by remember { mutableStateOf(false) }
    var trucksOpen by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surfaceAlt).padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            Box(Modifier.weight(1f)) {
                OutlinedButton({productsOpen=true},Modifier.fillMaxWidth()) { Text(line.productId?.let{state.product(it)?.name} ?: "اختر المنتج") }
                DropdownMenu(productsOpen,{productsOpen=false}) {
                    state.activeProducts.forEach { p->DropdownMenuItem(text={Text(p.name)},onClick={onChange(line.copy(productId=p.id,price=TransactionFormLogic.defaultPrice(state,p,TransactionType.Sell),truckId=null));productsOpen=false}) }
                }
            }
            if(trailerMode) Box(Modifier.weight(1f)) {
                OutlinedButton({trucksOpen=true},Modifier.fillMaxWidth()) { Text(line.truckId?.let{state.truck(it)?.truckNo} ?: "اختر التريلة") }
                DropdownMenu(trucksOpen,{trucksOpen=false}) {
                    state.db.trucks.filter{!it.deleted}.forEach { t->
                        val qty=state.trailerReports.firstOrNull{it.truckId==t.id}?.lines?.firstOrNull{it.productId==line.productId}?.availableQty ?: java.math.BigDecimal.ZERO
                        DropdownMenuItem(text={Text(t.truckNo.ifBlank{Display.date(t.arrivedOn)}+" — "+Display.num(qty))},enabled=qty.signum()>0,onClick={onChange(line.copy(truckId=t.id));trucksOpen=false})
                    }
                }
            }
        }
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            MkField(line.qty,{onChange(line.copy(qty=it))},"الكمية",Modifier.weight(1f),keyboard=DecimalKeyboard,numeric=true)
            MkField(line.price,{onChange(line.copy(price=it))},"سعر الوحدة",Modifier.weight(1f),keyboard=DecimalKeyboard,numeric=true)
        }
        TextButton(onRemove) { Text("إزالة المنتج",color=c.neg) }
    }
}

/** حقل تاريخ للقراءة فقط ينقر فيفتح منتقي التاريخ. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DateField(value: java.time.LocalDate, onChange: (java.time.LocalDate) -> Unit, label: String, modifier: Modifier = Modifier) {
    var pick by remember { mutableStateOf(false) }
    Box(modifier) {
        MkField(value.toString(), {}, label, readOnly = true, leading = Ph.CalendarBlank, numeric = true)
        Box(Modifier.matchParentSizeCompat().clickable { pick = true })
    }
    if (pick) {
        val ps = rememberDatePickerState(initialSelectedDateMillis = value.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { pick = false },
            modifier = Modifier.tapSounds(),
            confirmButton = {
                TextButton(onClick = {
                    ps.selectedDateMillis?.let { ms -> onChange(Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()) }
                    pick = false
                }) { Text("موافق", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { pick = false }) { Text("إلغاء") } },
        ) { DatePicker(state = ps) }
    }
}

/** حقل تاريخ اختياري: فارغ حتى يُختار تاريخ، وزر «مسح» يعيده فارغاً. */
@Composable
internal fun OptionalDateField(
    value: java.time.LocalDate?, onChange: (java.time.LocalDate?) -> Unit, label: String, modifier: Modifier = Modifier, error: String? = null, placeholder:String="اختياري",
) {
    var pick by remember { mutableStateOf(false) }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.weight(1f)) {
            MkField(value?.toString() ?: "", {}, label, readOnly = true, leading = Ph.CalendarBlank, numeric = true, placeholder = placeholder, error = error)
            Box(Modifier.matchParentSizeCompat().clickable { pick = true })
        }
        if (value != null) Box(Modifier.height(56.dp), contentAlignment = Alignment.Center) { com.bakir.makhzan.ui.components.RoundIconButton(Ph.X, "مسح", { onChange(null) }) }
    }
    if (pick) {
        val start = value ?: java.time.LocalDate.now()
        val ps = rememberDatePickerState(initialSelectedDateMillis = start.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { pick = false },
            modifier = Modifier.tapSounds(),
            confirmButton = {
                TextButton(onClick = {
                    ps.selectedDateMillis?.let { ms -> onChange(Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()) }
                    pick = false
                }) { Text("موافق", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { pick = false }) { Text("إلغاء") } },
        ) { DatePicker(state = ps) }
    }
}

@Composable
internal fun OutlinedSheetButton(text: String, @DrawableRes icon: Int, onClick: () -> Unit) {
    val c = Mk.c
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier.fillMaxWidth().height(52.dp).clip(shape).border(1.5.dp, c.brand, shape).clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        Ic(icon, size = 21.dp, tint = c.brand)
        Spacer(Modifier.width(10.dp))
        Text(text, color = c.brand, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
    }
}

/** يغطي حقل التاريخ كاملاً بطبقة قابلة للنقر (الحقل للقراءة فقط). */
@Composable
internal fun Modifier.matchParentSizeCompat(): Modifier = this.fillMaxWidth().height(56.dp)

// ================================================================== قائمة الإضافة السريعة
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickAddSheet(state: AppState, onTruck: () -> Unit, onBuy: () -> Unit, onSell: () -> Unit, onPayment: () -> Unit, onCustomer: () -> Unit, onProduct: () -> Unit, onDismiss: () -> Unit) {
    val c = Mk.c
    val a = state.access
    EditorSheet("إضافة سريعة", "ماذا تريد أن تسجّل الآن؟", onDismiss, footer = {}) {
        if (a.canCreateTrucks) QuickRow("تريلة جديدة", "سجّل التريلة ثم أضف منتجاتها", Ph.TruckTrailer, c.purchase, c.purchaseSoft, onTruck)
        if (a.canSell) QuickRow("تسجيل بيع", "بيع نقدي أو دين لزبون مسجّل أو نقدي بدون زبون", Ph.HandCoins, c.sale, c.saleSoft, onSell)
        if (a.canCreatePayments && a.canViewCustomers) QuickRow("تسديد من زبون", "سجّل مبلغاً قبضته من دين زبون", Ph.Receipt, c.brand, c.brandSoft, onPayment)
        if (a.canCreateCustomers) QuickRow("زبون جديد", "اسمه وهاتفه ودينه السابق", Ph.UserPlus, c.brand, c.brandSoft, onCustomer)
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

