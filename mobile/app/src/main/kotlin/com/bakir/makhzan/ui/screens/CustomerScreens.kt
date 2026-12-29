package com.bakir.makhzan.ui.screens

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bakir.makhzan.core.cloud.ReminderSettings
import com.bakir.makhzan.core.logic.Numbers
import com.bakir.makhzan.presentation.AppState
import com.bakir.makhzan.presentation.CustomerDetail
import com.bakir.makhzan.presentation.CustomerDetailData
import com.bakir.makhzan.presentation.CustomerFilter
import com.bakir.makhzan.presentation.CustomerItem
import com.bakir.makhzan.presentation.CustomerList
import com.bakir.makhzan.presentation.CustomerSort
import com.bakir.makhzan.presentation.CustomerStats
import com.bakir.makhzan.presentation.SoundCue
import com.bakir.makhzan.ui.components.cardRows
import com.bakir.makhzan.ui.components.LocalTapCue
import com.bakir.makhzan.presentation.Display
import com.bakir.makhzan.presentation.Messaging
import com.bakir.makhzan.presentation.ReminderItem
import com.bakir.makhzan.presentation.Reminders
import com.bakir.makhzan.presentation.StatementItem
import com.bakir.makhzan.ui.components.DecimalKeyboard
import com.bakir.makhzan.ui.components.EmptyState
import com.bakir.makhzan.ui.components.FilterPill
import com.bakir.makhzan.ui.components.Ic
import com.bakir.makhzan.ui.components.IconTile
import com.bakir.makhzan.ui.components.MkField
import com.bakir.makhzan.ui.components.NumText
import com.bakir.makhzan.ui.components.Pill
import com.bakir.makhzan.ui.components.ProductAvatar
import com.bakir.makhzan.ui.components.RoundIconButton
import com.bakir.makhzan.ui.components.ScreenHeader
import com.bakir.makhzan.ui.components.SearchField
import com.bakir.makhzan.ui.components.SectionHeader
import com.bakir.makhzan.ui.components.SurfaceCard
import com.bakir.makhzan.ui.components.pressable
import com.bakir.makhzan.ui.theme.Mk
import com.bakir.makhzan.ui.theme.Ph
import com.bakir.makhzan.ui.theme.signed
import java.math.BigDecimal
import java.time.LocalDate

private val HPad = 18.dp

class CustomerActions(
    val onOpen: (String) -> Unit,
    val onNew: () -> Unit,
    val onRemind: (String) -> Unit,
    val onPay: (String) -> Unit,
    val onOpenReminders: () -> Unit,
    val onCollected: () -> Unit = {},
)

// ================================================================== قائمة الزبائن
@Composable
fun CustomersScreen(state: AppState, today: LocalDate, actions: CustomerActions, modifier: Modifier = Modifier, listState: LazyListState = rememberLazyListState()) {
    val c = Mk.c
    var query by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(CustomerSort.Balance) }
    var filter by rememberSaveable { mutableStateOf(CustomerFilter.All) }
    val stats = remember(state, today) { CustomerList.stats(state.db, state.accounts, today) }
    val rows = remember(state, query, sort, filter) { CustomerList.rows(state.db, state.accounts, query, sort, filter) }
    val counts = remember(state) {
        CustomerFilter.entries.associateWith { f -> CustomerList.rows(state.db, state.accounts, "", CustomerSort.Name, f).size }
    }
    val acc = state.access

    LazyColumn(modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            ScreenHeader("الزبائن", "${Display.num(BigDecimal(stats.total))} زبون · ${Display.num(BigDecimal(stats.withDebt))} عليهم دين", Modifier.statusBarsPadding()) {
                if (acc.canFollowUp) RoundIconButton(Ph.CalendarBlank, "المتابعة", actions.onOpenReminders)
                if (acc.canCreateCustomers) RoundIconButton(Ph.UserPlus, "زبون جديد", actions.onNew, tint = Color.White, bg = c.brand)
            }
        }
        if (stats.total == 0) {
            item {
                SurfaceCard(Modifier.padding(horizontal = HPad)) {
                    EmptyState(Ph.UsersFill, "لا يوجد زبائن بعد", "سجّل زبائنك بأسمائهم وأرقام هواتفهم ودينهم السابق، ثم سجّل المبيعات الآجلة والتسديدات لتتبّع الديون.") {
                        if (acc.canCreateCustomers) com.bakir.makhzan.ui.sheets.PrimaryButton("زبون جديد", Ph.UserPlus, actions.onNew)
                    }
                }
            }
            return@LazyColumn
        }
        item { StatsRow(stats, state.currency, Modifier.padding(horizontal = HPad), actions.onCollected) }
        item {
            Row(Modifier.padding(horizontal = HPad), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SearchField(query, { query = it }, "اسم، هاتف، منطقة، ملاحظة…", Modifier.weight(1f))
                SortButton(sort) { sort = it }
            }
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = HPad), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CustomerFilter.entries.forEach { f -> FilterPill(f.label, filter == f, { filter = f }, count = counts[f]) }
            }
        }
        if (rows.isEmpty()) {
            item { Text("لا نتائج مطابقة.", Modifier.fillMaxWidth().padding(28.dp), textAlign = TextAlign.Center, color = c.inkSoft) }
        }
        items(rows, key = { it.id }) { r -> CustomerCard(r, actions, Modifier.padding(horizontal = HPad)) }
    }
}

@Composable
private fun StatsRow(stats: CustomerStats, currency: String, modifier: Modifier, open: () -> Unit) {
    val c = Mk.c
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        SurfaceCard(Modifier.weight(1.3f), shape = RoundedCornerShape(24.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    IconTile(Ph.Wallet, c.neg, c.negSoft, size = 38.dp, radius = 12.dp, iconSize = 20.dp)
                    Text("إجمالي الديون", style = MaterialTheme.typography.labelLarge, color = c.inkSoft)
                }
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    NumText(Display.num(stats.receivable), color = c.neg, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text(currency, style = MaterialTheme.typography.labelSmall, color = c.inkFaint, modifier = Modifier.padding(bottom = 3.dp))
                }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            MiniStat("متأخرون", Display.num(BigDecimal(stats.overdue)), c.warn, c.warnSoft)
            MiniStat("المقبوض هذا الشهر", Display.num(stats.collectedThisMonth), c.sale, c.saleSoft, Modifier.clickable(onClick=open))
        }
    }
}

@Composable
private fun MiniStat(label: String, value: String, tint: Color, soft: Color, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(soft).padding(horizontal = 14.dp, vertical = 9.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = tint.copy(alpha = 0.9f), maxLines = 1)
        NumText(value, color = tint, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun SortButton(sort: CustomerSort, onSelect: (CustomerSort) -> Unit) {
    val c = Mk.c
    var open by remember { mutableStateOf(false) }
    Box {
        Box(Modifier.size(50.dp).clip(RoundedCornerShape(16.dp)).background(c.surface).clickable { open = true }, contentAlignment = Alignment.Center) {
            Ic(Ph.Funnel, size = 22.dp, tint = c.inkSoft, description = "ترتيب: ${sort.label}")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            CustomerSort.entries.forEach { s ->
                DropdownMenuItem(
                    text = { Text(s.label, fontWeight = if (s == sort) FontWeight.Bold else FontWeight.Normal) },
                    onClick = { onSelect(s); open = false },
                )
            }
        }
    }
}

@Composable
private fun badgeColors(kind: String): Pair<Color, Color> {
    val c = Mk.c
    return when (kind) { "out" -> c.neg to c.negSoft; "low" -> c.warn to c.warnSoft; else -> c.sale to c.saleSoft }
}

@Composable
private fun CustomerCard(r: CustomerItem, actions: CustomerActions, modifier: Modifier) {
    val c = Mk.c
    val (fg, bg) = badgeColors(r.badgeKind)
    SurfaceCard(modifier, onClick = { actions.onOpen(r.id) }) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                com.bakir.makhzan.ui.components.CustomerAvatar(r.model.category, r.name)
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(r.name, style = MaterialTheme.typography.titleMedium, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (r.rank > 0) Pill(r.rankText, c.inkSoft, c.surfaceAlt)
                    }
                    if (r.sub.isNotEmpty()) Text(r.sub, style = MaterialTheme.typography.bodySmall, color = c.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Column(horizontalAlignment = Alignment.End) {
                    NumText(r.balanceText, color = c.signed(-com.bakir.makhzan.presentation.Display.sign(r.account.balance)), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Right)
                    Text(com.bakir.makhzan.core.model.Money.SYMBOL, style = MaterialTheme.typography.labelSmall, color = c.inkFaint)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(r.dueText, fg, bg, dot = true)
                Text(r.lastPaymentText, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = c.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (r.canWhatsApp && r.account.balance.signum() > 0) SmallAction(Ph.WhatsappLogo, c.sale, c.saleSoft, "تذكير واتساب") { actions.onRemind(r.id) }
                SmallAction(Ph.HandCoins, c.brand, c.brandSoft, "تسجيل تسديد") { actions.onPay(r.id) }
            }
        }
    }
}

@Composable
private fun SmallAction(@DrawableRes icon: Int, tint: Color, bg: Color, description: String, onClick: () -> Unit) {
    Box(Modifier.size(40.dp).clip(CircleShape).background(bg).pressable(shape = CircleShape, haptic = true, onClick = onClick), contentAlignment = Alignment.Center) {
        Ic(icon, size = 21.dp, tint = tint, description = description)
    }
}

// ================================================================== تفاصيل الزبون وكشف حسابه
class CustomerDetailActions(
    val onBack: () -> Unit,
    val onEdit: () -> Unit,
    val onPay: () -> Unit,
    val onCharge: () -> Unit,
    val onSell: () -> Unit,
    val onRemind: () -> Unit,
    val onStatement: () -> Unit,
    val onEntryReceipt: (StatementItem) -> Unit,
    val onEntryEdit: (StatementItem) -> Unit,
)

@Composable
fun CustomerDetailScreen(state: AppState, customerId: String, actions: CustomerDetailActions, modifier: Modifier = Modifier, listState: LazyListState = rememberLazyListState()) {
    val c = Mk.c
    val d = remember(state, customerId) { CustomerDetail.build(state, customerId) }
    if (d == null) {
        LaunchedEffect(Unit) { actions.onBack() }
        return
    }
    val acc = state.access
    val gap = 14.dp // التباعد بين العناصر (كان spacedBy على القائمة كلها؛ كشف الحساب صار صفوفاً Lazy متلاصقة فلا تباعد عام)
    LazyColumn(modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 28.dp)) {
        item {
            ScreenHeader(d.name, listOf(d.phoneText, d.subText).filter { it.isNotEmpty() }.joinToString(" · "), Modifier.statusBarsPadding().padding(bottom = gap), onBack = actions.onBack) {
                if (acc.canEditCustomers) RoundIconButton(Ph.PencilSimple, "تعديل", actions.onEdit)
            }
        }
        item { BalanceHero(d, state.currency, Modifier.padding(horizontal = HPad).padding(bottom = gap)) }
        item {
            Column(Modifier.padding(horizontal = HPad).padding(bottom = gap), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (acc.canCreatePayments) ActionTile("تسجيل تسديد", Ph.HandCoins, c.sale, c.saleSoft, actions.onPay, Modifier.weight(1f))
                    if (acc.canSell) ActionTile("بيع", Ph.ShoppingCart, c.purchase, c.purchaseSoft, actions.onSell, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (d.canWhatsApp && acc.canSendReminders) ActionTile("تذكير واتساب", Ph.WhatsappLogo, c.sale, c.saleSoft, actions.onRemind, Modifier.weight(1f))
                    if (d.canWhatsApp) ActionTile("كشف الحساب", Ph.FileText, c.brand, c.brandSoft, actions.onStatement, Modifier.weight(1f))
                }
                if (acc.canCreatePayments) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ActionTile("زيادة على الدين", Ph.PlusCircle, c.inkSoft, c.surfaceAlt, actions.onCharge, Modifier.weight(1f))
                    }
                }
            }
        }
        if (d.notes.isNotEmpty()) item {
            Row(Modifier.padding(horizontal = HPad).padding(bottom = gap).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.warnSoft).padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Ic(Ph.NotePencil, size = 20.dp, tint = c.warn)
                Text(d.notes, color = c.ink, style = MaterialTheme.typography.bodyMedium)
            }
        }
        item { SectionHeader("كشف الحساب", Modifier.padding(horizontal = HPad).padding(bottom = gap), count = d.statement.size.takeIf { it > 0 }) }
        if (d.statement.isEmpty()) {
            item { SurfaceCard(Modifier.padding(horizontal = HPad)) { EmptyState(Ph.Receipt, "لا حركات بعد", "ستظهر هنا المبيعات والتسديدات.") } }
        } else {
            // كل قيد عنصر Lazy مستقل: زبون بمئات القيود لم يعد يجمّد الشاشة عند فتح تفاصيله
            cardRows(d.statement, key = { "e-${it.row.kind}-${it.row.id}" }, modifier = Modifier.padding(horizontal = HPad)) { e ->
                StatementRowView(e, actions, acc.canEditPayments || acc.canEditSales)
            }
        }
    }
}

@Composable
private fun BalanceHero(d: CustomerDetailData, currency: String, modifier: Modifier) {
    val c = Mk.c
    val shape = RoundedCornerShape(28.dp)
    val debt = d.balanceKind == "debt"
    val brush = if (debt) Brush.linearGradient(listOf(Color(0xFF9F1239), Color(0xFFBE123C), Color(0xFFE11D48))) else Brush.linearGradient(listOf(c.heroStart, c.heroMid, c.heroEnd))
    Box(
        modifier.fillMaxWidth().shadow(14.dp, shape, ambientColor = c.heroMid, spotColor = c.heroMid).clip(shape).background(brush)
            .drawBehind { drawCircle(Color.White.copy(alpha = 0.07f), radius = size.width * 0.4f, center = Offset(size.width * 0.1f, -size.height * 0.05f)) },
    ) {
        Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(d.balanceCaption, Modifier.weight(1f), color = Color.White.copy(alpha = 0.92f), style = MaterialTheme.typography.titleSmall)
                if (d.dueText.isNotEmpty()) Pill(d.dueText, Color.White, Color.White.copy(alpha = 0.2f))
            }
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumText(d.balanceText, color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Bold)
                Text(currency, color = Color.White.copy(alpha = 0.78f), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(bottom = 8.dp))
            }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.Black.copy(alpha = 0.16f)).padding(vertical = 12.dp, horizontal = 14.dp)) {
                HeroFact("المشتريات", d.salesText, Modifier.weight(1f))
                HeroFact("المدفوع", d.paidText, Modifier.weight(1f))
                HeroFact("آخر تسديد", d.lastPaymentText, Modifier.weight(1.2f))
            }
            if (d.limitText.isNotEmpty()) Text(d.limitText, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun HeroFact(label: String, value: String, modifier: Modifier) {
    Column(modifier) {
        Text(label, color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall)
        NumText(value, color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun ActionTile(label: String, @DrawableRes icon: Int, tint: Color, soft: Color, onClick: () -> Unit, modifier: Modifier) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier.height(54.dp).background(soft, shape).pressable(shape = shape, haptic = true, onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        Ic(icon, size = 22.dp, tint = tint)
        Spacer(Modifier.width(8.dp))
        Text(label, color = tint, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun StatementRowView(e: StatementItem, actions: CustomerDetailActions, canEdit: Boolean) {
    val c = Mk.c
    val (tint, soft) = when (e.kind) {
        "sale" -> c.purchase to c.purchaseSoft
        "payment", "discount" -> c.sale to c.saleSoft
        "charge", "opening" -> c.neg to c.negSoft
        else -> c.inkSoft to c.surfaceAlt
    }
    Row(
        Modifier.fillMaxWidth().then(if (e.canEdit && canEdit) Modifier.clickable { actions.onEntryEdit(e) } else Modifier).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IconTile(iconFor(e.iconName), tint, soft, size = 42.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(e.title, style = MaterialTheme.typography.titleSmall, color = c.ink)
                NumText(e.dateText, color = c.inkFaint, style = MaterialTheme.typography.labelSmall)
            }
            val sub = listOf(e.detail, e.saleSummary).filter { it.isNotEmpty() }.joinToString(" · ")
            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = c.inkSoft, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Column(horizontalAlignment = Alignment.End) {
            val amount = if (e.debitText.isNotEmpty()) "+" + e.debitText else if (e.creditText.isNotEmpty()) "−" + e.creditText else ""
            if (amount.isNotEmpty()) NumText(amount, color = if (e.debitText.isNotEmpty()) c.neg else c.sale, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Right)
            NumText(e.balanceText, color = c.inkSoft, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Right)
        }
        if (e.kind != "opening") {
            Box(Modifier.size(36.dp).clip(CircleShape).background(c.surfaceAlt).clickable { actions.onEntryReceipt(e) }, contentAlignment = Alignment.Center) {
                Ic(Ph.Receipt, size = 19.dp, tint = c.brand, description = "وصل")
            }
        }
    }
}

@DrawableRes
private fun iconFor(name: String): Int = when (name) {
    "notebook" -> Ph.Notebook
    "arrow-up-right" -> Ph.ArrowUpRight
    "hand-coins" -> Ph.HandCoins
    "percent" -> Ph.Percent
    else -> Ph.PlusCircle
}

// ================================================================== التذكيرات
class RemindersActions(
    val onBack: () -> Unit,
    val onSend: (ReminderItem) -> Unit,
    val onSkip: (ReminderItem) -> Unit,
    val onGenerate: () -> Unit,
    val onSaveSettings: (ReminderSettings) -> Unit,
)

@Composable
fun RemindersScreen(state: AppState, actions: RemindersActions, modifier: Modifier = Modifier, listState: LazyListState = rememberLazyListState()) {
    val c = Mk.c
    val data = remember(state) { Reminders.build(state.db) }
    val acc = state.access
    LazyColumn(modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            ScreenHeader("تذكيرات الديون", data.queueText, Modifier.statusBarsPadding(), onBack = actions.onBack) {
                RoundIconButton(Ph.ArrowsClockwise, "حدّث التذكيرات", actions.onGenerate)
            }
        }
        if (data.queue.isEmpty()) {
            item {
                SurfaceCard(Modifier.padding(horizontal = HPad)) {
                    EmptyState(Ph.BellFill, "لا توجد تذكيرات بانتظار الإرسال", "يولّد النظام تذكيرات يومياً لمن تجاوز دينه مهلة السداد. اضغط «تحديث» لتوليدها الآن.")
                }
            }
        }
        items(data.queue, key = { it.message.id }) { r -> ReminderCard(r, actions, Modifier.padding(horizontal = HPad)) }
        if (data.recent.isNotEmpty()) {
            item { SectionHeader("أُرسلت مؤخراً", Modifier.padding(horizontal = HPad)) }
            item {
                SurfaceCard(Modifier.padding(horizontal = HPad)) {
                    data.recent.forEachIndexed { i, r ->
                        if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = c.outlineSoft)
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            ProductAvatar(r.initial, "#0f766e", size = 40.dp)
                            Column(Modifier.weight(1f)) {
                                Text(r.customerName, style = MaterialTheme.typography.titleSmall, color = c.ink, maxLines = 1)
                                Text(r.preview, style = MaterialTheme.typography.bodySmall, color = c.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Pill(r.modeText, c.inkSoft, c.surfaceAlt)
                        }
                    }
                }
            }
        }
        if (acc.can(com.bakir.makhzan.core.cloud.Perm.REMINDERS_MANAGE)) item { ReminderSettingsCard(state.me?.reminders ?: ReminderSettings(), actions.onSaveSettings, Modifier.padding(horizontal = HPad)) }
    }
}

@Composable
private fun ReminderCard(r: ReminderItem, actions: RemindersActions, modifier: Modifier) {
    val c = Mk.c
    SurfaceCard(modifier) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ProductAvatar(r.initial, "#0f766e", size = 46.dp)
                Column(Modifier.weight(1f)) {
                    Text(r.customerName, style = MaterialTheme.typography.titleMedium, color = c.ink, maxLines = 1)
                    Text(r.preview, style = MaterialTheme.typography.bodySmall, color = c.inkSoft, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (r.amountText.isNotEmpty()) NumText(r.amountText, color = c.neg, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val shape = RoundedCornerShape(15.dp)
                Row(
                    Modifier.weight(1f).height(46.dp).background(if (r.canSend) c.sale else c.surfaceAlt, shape).then(if (r.canSend) Modifier.pressable(shape = shape, haptic = true, onClick = { actions.onSend(r) }) else Modifier),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
                ) {
                    Ic(Ph.WhatsappLogo, size = 21.dp, tint = if (r.canSend) Color.White else c.inkFaint)
                    Spacer(Modifier.width(8.dp))
                    Text(if (r.canSend) "إرسال" else "لا رقم واتساب", color = if (r.canSend) Color.White else c.inkFaint, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
                Row(Modifier.height(46.dp).clip(shape).background(c.surfaceAlt).clickable { actions.onSkip(r) }.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("تخطّي", color = c.inkSoft, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun ReminderSettingsCard(cfg: ReminderSettings, onSave: (ReminderSettings) -> Unit, modifier: Modifier) {
    val c = Mk.c
    var enabled by remember(cfg) { mutableStateOf(cfg.enabled) }
    var autoSend by remember(cfg) { mutableStateOf(cfg.autoSend) }
    var minBalance by remember(cfg) { mutableStateOf(Numbers.plain(cfg.minBalance)) }
    var minDays by remember(cfg) { mutableStateOf(cfg.minDays.toString()) }
    var repeat by remember(cfg) { mutableStateOf(cfg.repeatEveryDays.toString()) }
    var hour by remember(cfg) { mutableStateOf(cfg.hourLocal.toString()) }
    var template by remember(cfg) { mutableStateOf(cfg.template) }
    SurfaceCard(modifier) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                IconTile(Ph.GearSix, c.brand, c.brandSoft, size = 38.dp, radius = 12.dp, iconSize = 20.dp)
                Text("إعدادات التذكير", style = MaterialTheme.typography.titleMedium, color = c.ink)
            }
            SwitchRow("التذكير اليومي مفعّل", enabled) { enabled = it }
            SwitchRow("إرسال تلقائي بلا تدخّل", autoSend) { autoSend = it }
            Text("الإرسال التلقائي الكامل يحتاج حساب Meta Business وقالباً معتمداً؛ دونه تبقى التذكيرات للإرسال اليدوي بنقرة.", style = MaterialTheme.typography.bodySmall, color = c.inkSoft)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MkField(minBalance, { minBalance = it }, "أقل رصيد للتذكير", Modifier.weight(1f), keyboard = DecimalKeyboard, numeric = true)
                MkField(minDays, { minDays = it }, "أيام التأخير", Modifier.weight(1f), keyboard = DecimalKeyboard, numeric = true)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MkField(repeat, { repeat = it }, "التكرار كل (يوم)", Modifier.weight(1f), keyboard = DecimalKeyboard, numeric = true)
                MkField(hour, { hour = it }, "ساعة التوليد (0–23)", Modifier.weight(1f), keyboard = DecimalKeyboard, numeric = true)
            }
            MkField(template, { template = it }, "نص التذكير", placeholder = Messaging.DEFAULT_TEMPLATE.take(30) + "…")
            Text("المتغيرات: {name} الاسم، {amount} المبلغ، {currency} العملة، {shop} المحل، {days} أيام التأخير", style = MaterialTheme.typography.bodySmall, color = c.inkSoft)
            com.bakir.makhzan.ui.sheets.PrimaryButton("حفظ الإعدادات", Ph.CheckCircleFill, {
                onSave(
                    ReminderSettings(
                        enabled, autoSend, Numbers.parse(minBalance).max(BigDecimal.ZERO), Numbers.parse(minDays).toInt().coerceIn(0, 365),
                        Numbers.parse(repeat).toInt().coerceIn(1, 90), Numbers.parse(hour).toInt().coerceIn(0, 23), template.trim().ifEmpty { Messaging.DEFAULT_TEMPLATE },
                    ),
                )
            })
        }
    }
}

@Composable
internal fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = Mk.c
    val tapCue = LocalTapCue.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = c.ink, style = MaterialTheme.typography.bodyLarge)
        Switch(checked, { tapCue.next(if (it) SoundCue.On else SoundCue.Off); onChange(it) }, colors = SwitchDefaults.colors(checkedTrackColor = c.brand))
    }
}
