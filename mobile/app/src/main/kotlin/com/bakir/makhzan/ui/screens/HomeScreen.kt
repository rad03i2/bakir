package com.bakir.makhzan.ui.screens

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import com.bakir.makhzan.R
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bakir.makhzan.presentation.ProductCatalog
import com.bakir.makhzan.presentation.AlertItem
import com.bakir.makhzan.presentation.AppState
import com.bakir.makhzan.presentation.ArabicDates
import com.bakir.makhzan.presentation.CustomerList
import com.bakir.makhzan.presentation.CustomerStats
import com.bakir.makhzan.presentation.DashboardBuilder
import com.bakir.makhzan.presentation.SyncStatus
import com.bakir.makhzan.presentation.SyncUi
import com.bakir.makhzan.presentation.DashboardData
import com.bakir.makhzan.presentation.Display
import com.bakir.makhzan.ui.components.Dot
import com.bakir.makhzan.ui.components.DonutChart
import com.bakir.makhzan.ui.components.EmptyState
import com.bakir.makhzan.ui.components.Ic
import com.bakir.makhzan.ui.components.IconTile
import com.bakir.makhzan.ui.components.LevelBar
import com.bakir.makhzan.ui.components.NumText
import com.bakir.makhzan.ui.components.Pill
import com.bakir.makhzan.ui.components.ProductAvatar
import com.bakir.makhzan.ui.components.RoundIconButton
import com.bakir.makhzan.ui.components.SectionHeader
import com.bakir.makhzan.ui.components.SurfaceCard
import com.bakir.makhzan.ui.components.TransactionRow
import com.bakir.makhzan.ui.components.WeekBars
import com.bakir.makhzan.ui.components.hexColor
import com.bakir.makhzan.ui.components.pressable
import com.bakir.makhzan.ui.theme.Mk
import com.bakir.makhzan.ui.theme.Ph
import com.bakir.makhzan.ui.theme.status
import java.math.BigDecimal
import java.time.LocalDate

class HomeActions(
    val onBuy: () -> Unit,
    val onSell: () -> Unit,
    val onNewProduct: () -> Unit,
    val onNewTruck: () -> Unit,
    val onPayment: () -> Unit,
    val onOpenSettings: () -> Unit,
    val onSeeTransactions: () -> Unit,
    val onSeeCustomers: () -> Unit,
    val onSeeTrucks: () -> Unit,
    val onFollowUp: () -> Unit = {},
    val onInventory: () -> Unit = {},
    val onNotifications: () -> Unit = {},
    val onChat: () -> Unit = {},
    val onBookings: () -> Unit = {},
    val onMoney: (Boolean) -> Unit = {},
    val onCash: () -> Unit = {},
)

private val HPad = 18.dp

@Composable
fun HomeScreen(state: AppState, today: LocalDate, actions: HomeActions, modifier: Modifier = Modifier, listState: LazyListState = rememberLazyListState(), sync: SyncUi = SyncUi()) {
    // محسوبة مسبقاً في الخلفية (AppState.warm)؛ تُحسب هنا فقط إن اختلف «اليوم» عن يوم إنشاء الحالة
    val fresh = today == state.today
    val data = remember(state, today) { if (fresh) state.dashboard else DashboardBuilder.build(state, today) }
    val finance = state.access.canSeeFinance
    val debts = remember(state, today) { if (fresh) state.debtStats else if (state.access.canViewCustomers) CustomerList.stats(state.db, state.accounts, today) else null }
    LazyColumn(modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { HomeHeader(state.shopName, today, actions.onNotifications, actions.onChat, sync) }
        if (!data.hasProducts) {
            item {
                SurfaceCard(Modifier.padding(horizontal = HPad)) {
                    EmptyState(Ph.PackageFill, "ابدأ بتسجيل تريلة", "سجّل التريلة الواصلة ومنتجاتها، وسيحسب التطبيق المتوفر والديون والأرباح تلقائياً.") {
                        if (state.access.canCreateTrucks) {
                            Button(onClick = actions.onNewTruck, shape = RoundedCornerShape(16.dp), contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp)) {
                                Ic(Ph.Plus, size = 18.dp, tint = Color.White); Spacer(Modifier.width(8.dp)); Text("تريلة جديدة", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
            item { QuickActions(state, actions, Modifier.padding(horizontal = HPad)) }
            return@LazyColumn
        }

        if (finance) item { HeroCard(data, state, actions.onCash, Modifier.padding(horizontal = HPad)) { actions.onMoney(true) } }
        item { QuickActions(state, actions, Modifier.padding(horizontal = HPad)) }

        if (debts != null && debts.total > 0) item { DebtsCard(debts, state.currency, Modifier.padding(horizontal = HPad)) { actions.onMoney(false) } }
        if (finance) item { StatRow(state, Modifier.padding(horizontal = HPad)) }
        if (finance) item { WeekCard(data, Modifier.padding(horizontal = HPad)) }
        item { AlertsSection(data.alerts) }
        if (finance) item { DistributionCard(data, state, Modifier.padding(horizontal = HPad)) }
        if (state.access.canViewTransactions) item { RecentCard(data, finance, actions.onSeeTransactions, Modifier.padding(horizontal = HPad)) }
    }
}

// ---------------------------------------------------------------- الرأس
@Composable
private fun HomeHeader(shop: String, today: LocalDate, onNotifications: () -> Unit, onChat: () -> Unit, sync: SyncUi) {
    val c = Mk.c
    Row(Modifier.statusBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.ava_logo), contentDescription = null, modifier = Modifier.size(48.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(shop, style = MaterialTheme.typography.titleLarge, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(ArabicDates.dateLine(today), style = MaterialTheme.typography.bodySmall, color = c.inkSoft)
        }
        if (sync.status == SyncStatus.Offline || sync.status == SyncStatus.Error) Ic(Ph.CloudSlash, size = 19.dp, tint = c.neg, description = sync.statusText)
        RoundIconButton(Ph.Bell, "الإشعارات", onNotifications)
        Spacer(Modifier.width(6.dp))
        RoundIconButton(R.drawable.team_chat, "الرسائل", onChat)
    }
}

// ---------------------------------------------------------------- بطاقة البطل
@Composable
private fun HeroCard(data: DashboardData, state: AppState, cash: () -> Unit, modifier: Modifier, open: () -> Unit) {
    val c = Mk.c
    val t = state.report.totals
    val shape = RoundedCornerShape(30.dp)
    Box(
        modifier.fillMaxWidth()
            .shadow(16.dp, shape, ambientColor = c.heroMid, spotColor = c.heroMid)
            .clip(shape)
            .background(Brush.linearGradient(listOf(c.heroStart, c.heroMid, c.heroEnd)))
            .drawBehind {
                drawCircle(Color.White.copy(alpha = 0.07f), radius = size.width * 0.42f, center = Offset(size.width * 0.08f, -size.height * 0.05f))
                drawCircle(Color.White.copy(alpha = 0.05f), radius = size.width * 0.30f, center = Offset(size.width * 0.94f, size.height * 1.02f))
            },
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("قيمة المخزون الحالية", color = Color.White.copy(alpha = 0.92f), style = MaterialTheme.typography.titleSmall)
                    Text("المتوفر بسعر الشراء", color = Color.White.copy(alpha = 0.62f), style = MaterialTheme.typography.bodySmall)
                }
                if(com.bakir.makhzan.presentation.CashReceipts.allowed(state.access)) {
                    Text("المقبوضات",Modifier.clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha=.16f))
                        .clickable(onClick=cash).padding(horizontal=12.dp,vertical=10.dp),color=Color.White,
                        style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.Bold)
                    Spacer(Modifier.width(8.dp))
                }
                Box(Modifier.size(36.dp).clip(RoundedCornerShape(15.dp)).background(Color.White.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                    Ic(Ph.PackageFill, size = 25.dp, tint = Color.White)
                }
            }
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumText(Display.num(t.stockValue), color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold)
                Text(state.currency, color = Color.White.copy(alpha = 0.78f), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(bottom = 9.dp))
            }
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color.Black.copy(alpha = 0.16f)).padding(vertical = 8.dp, horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HeroStat("إجمالي الشراء", t.boughtTotal, Ph.ArrowDownLeft, Modifier.weight(1f))
                Box(Modifier.width(1.dp).height(38.dp).background(Color.White.copy(alpha = 0.22f)))
                HeroStat("إجمالي المبيعات", t.soldTotal, Ph.ArrowUpRight, Modifier.weight(1f).clickable(onClick=open).padding(start = 16.dp))
            }
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("استرجعتَ ${Display.ltr("${data.recoveryPercent}%")} من رأس المال", color = Color.White.copy(alpha = 0.92f), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                    Ic(Ph.ChartLineUp, size = 18.dp, tint = Color.White.copy(alpha = 0.8f))
                }
                LevelBar(data.recovery.coerceIn(0f, 1f), Color.White, track = Color.White.copy(alpha = 0.22f), height = 8.dp)
            }
        }
    }
}

@Composable
private fun HeroStat(label: String, value: BigDecimal, @DrawableRes icon: Int, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(32.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Ic(icon, size = 17.dp, tint = Color.White)
        }
        Column {
            Text(label, color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall)
            NumText(Display.num(value), color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
        }
    }
}

// ---------------------------------------------------------------- إجراءات سريعة
@Composable
private fun QuickActions(state: AppState, actions: HomeActions, modifier: Modifier = Modifier) {
    val c = Mk.c
    val a = state.access
    // التريلات أولاً (الأكثر استعمالاً)، ثم بيع وشراء وتسديد؛ بحسب الصلاحيات (الباقي من زر «+»)
    val items = buildList {
        if (a.canViewTrucks) add(Triple("التريلات", Ph.TruckTrailer, actions.onSeeTrucks) to (c.purchase to c.purchaseSoft))
        if (a.canSell) add(Triple("بيع", Ph.HandCoins, actions.onSell) to (c.sale to c.saleSoft))
        if (a.canCreatePayments && a.canViewCustomers) add(Triple("تسديد", Ph.Receipt, actions.onPayment) to (c.brand to c.brandSoft))
        if (a.canCreateCustomers) add(Triple("زبون جديد", Ph.UserPlus, actions.onNewProduct) to (c.warn to c.warnSoft))
        if (a.canFollowUp) add(Triple("المتابعة", Ph.CalendarBlank, actions.onFollowUp) to (c.neg to c.negSoft))
        if (a.canSeeFinance && a.canViewReports) add(Triple("التقارير", Ph.ChartLineUp, actions.onInventory) to (c.brand to c.brandSoft))
        if (a.canViewTransactions) add(Triple("الحركات", Ph.ArrowsLeftRight, actions.onSeeTransactions) to (c.purchase to c.purchaseSoft))
        if (a.canViewBookings) add(Triple("الحجوزات", Ph.CalendarBlank, actions.onBookings) to (c.sale to c.saleSoft))
    }
    if (items.isEmpty()) return
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items.chunked(4).forEach { group ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                group.forEach { (info, colors) -> QuickAction(info.first, info.second, colors.first, colors.second, info.third, Modifier.weight(1f)) }
                repeat(4-group.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun QuickAction(label: String, @DrawableRes icon: Int, tint: Color, soft: Color, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.pressable(shape = RoundedCornerShape(20.dp), onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        IconTile(icon, tint, soft, size = 45.dp, radius = 15.dp, iconSize = 23.dp)
        Text(label, style = MaterialTheme.typography.labelMedium, color = Mk.c.ink, maxLines = 1)
    }
}

// ---------------------------------------------------------------- الرصيد والربح
@Composable
private fun StatRow(state: AppState, modifier: Modifier = Modifier) {
    val t = state.report.totals
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        StatCard("الرصيد", t.balance, Display.sign(t.balance), Ph.Wallet, "المبيعات − الشراء", state.currency, Modifier.weight(1f))
        StatCard("الربح الفعلي", t.profit, Display.sign(t.profit), if (t.profit.signum() >= 0) Ph.TrendUp else Ph.TrendDown, "على ما بِعتَه فقط", state.currency, Modifier.weight(1f))
    }
}

@Composable
private fun StatCard(title: String, value: BigDecimal, sign: Int, @DrawableRes icon: Int, hint: String, currency: String, modifier: Modifier) {
    val c = Mk.c
    val tint = if (sign == 0) c.ink else if (sign > 0) c.sale else c.neg
    val soft = if (sign == 0) c.surfaceAlt else if (sign > 0) c.saleSoft else c.negSoft
    SurfaceCard(modifier, shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                IconTile(icon, tint, soft, size = 40.dp, radius = 13.dp, iconSize = 21.dp)
                Text(title, style = MaterialTheme.typography.labelLarge, color = c.inkSoft)
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    NumText(Display.num(value), color = tint, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                    Text(currency, style = MaterialTheme.typography.labelSmall, color = c.inkFaint, modifier = Modifier.padding(bottom = 4.dp))
                }
                Text(hint, style = MaterialTheme.typography.bodySmall, color = c.inkSoft)
            }
        }
    }
}

// ---------------------------------------------------------------- نشاط الأسبوع
@Composable
private fun WeekCard(data: DashboardData, modifier: Modifier = Modifier) {
    val c = Mk.c
    val week = data.week ?: return
    SurfaceCard(modifier) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("نشاط آخر 7 أيام", style = MaterialTheme.typography.titleMedium, color = c.ink)
                    Text("المبيعات والمشتريات اليومية", style = MaterialTheme.typography.bodySmall, color = c.inkSoft)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Legend("بيع", c.sale); Legend("شراء", c.purchase)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MiniTotal("مبيعات الأسبوع", week.salesTotal, c.sale, c.saleSoft, Modifier.weight(1f))
                MiniTotal("مشتريات الأسبوع", week.purchasesTotal, c.purchase, c.purchaseSoft, Modifier.weight(1f))
            }
            if (week.hasActivity) WeekBars(week)
            else Text("لا توجد حركات خلال آخر 7 أيام.", color = c.inkSoft, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 18.dp))
        }
    }
}

@Composable
private fun Legend(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Dot(color, 9.dp)
        Text(label, style = MaterialTheme.typography.labelMedium, color = Mk.c.inkSoft)
    }
}

@Composable
private fun MiniTotal(label: String, value: BigDecimal, tint: Color, soft: Color, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(soft).padding(horizontal = 14.dp, vertical = 11.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = tint.copy(alpha = 0.85f))
        NumText(Display.num(value), color = tint, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
    }
}

// ---------------------------------------------------------------- التنبيهات
@Composable
private fun AlertsSection(alerts: List<AlertItem>) {
    val c = Mk.c
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader("تنبيهات المخزون", Modifier.padding(horizontal = HPad), count = alerts.size.takeIf { it > 0 })
        if (alerts.isEmpty()) {
            SurfaceCard(Modifier.padding(horizontal = HPad)) {
                Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    IconTile(Ph.SealCheckFill, c.sale, c.saleSoft, size = 46.dp)
                    Column {
                        Text("كل منتجاتك بحالة جيدة", style = MaterialTheme.typography.titleSmall, color = c.ink)
                        Text("لا توجد منتجات قاربت على النفاد.", style = MaterialTheme.typography.bodySmall, color = c.inkSoft)
                    }
                }
            }
        } else {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = HPad), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                alerts.forEach { AlertCard(it) }
            }
        }
    }
}

@Composable
private fun AlertCard(a: AlertItem) {
    val c = Mk.c
    val (fg, bg) = c.status(a.status)
    SurfaceCard(Modifier.width(236.dp), shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ProductAvatar(Display.initial(a.name), a.color, size = 44.dp, productName = a.name)
                Column(Modifier.weight(1f)) {
                    Text(a.name, style = MaterialTheme.typography.titleSmall, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(a.availableText, style = MaterialTheme.typography.bodySmall, color = c.inkSoft, maxLines = 1)
                }
            }
            Pill(a.statusText, fg, bg, dot = true)
        }
    }
}

// ---------------------------------------------------------------- توزيع المخزون
@Composable
private fun DistributionCard(data: DashboardData, state: AppState, modifier: Modifier = Modifier) {
    val c = Mk.c
    if (data.slices.isEmpty()) return
    SurfaceCard(modifier) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Column {
                Text("توزيع قيمة المخزون", style = MaterialTheme.typography.titleMedium, color = c.ink)
                Text("حسب المنتج", style = MaterialTheme.typography.bodySmall, color = c.inkSoft)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                DonutChart(data.slices, size = 128.dp, stroke = 17.dp) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        NumText(Display.num(BigDecimal(state.report.totals.productCount)), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.headlineSmall, color = c.ink)
                        Text("منتجات", style = MaterialTheme.typography.labelSmall, color = c.inkSoft)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    data.slices.forEach { s ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Dot(hexColor(s.color), 10.dp)
                            Text(s.name, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            NumText("${(s.fraction * 100).toInt()}%", color = c.inkSoft, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- ديون الزبائن
@Composable
private fun DebtsCard(stats: CustomerStats, currency: String, modifier: Modifier, open: () -> Unit) {
    val c = Mk.c
    SurfaceCard(modifier, shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IconTile(Ph.Wallet, c.neg, c.negSoft, size = 46.dp, radius = 15.dp)
                Column(Modifier.weight(1f)) {
                    Text("ديون الزبائن", style = MaterialTheme.typography.titleMedium, color = c.ink)
                    Text("${Display.num(BigDecimal(stats.withDebt))} زبون عليهم دين", style = MaterialTheme.typography.bodySmall, color = c.inkSoft)
                }
            }
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                NumText(Display.num(stats.receivable), color = c.neg, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Text(currency, style = MaterialTheme.typography.labelMedium, color = c.inkFaint, modifier = Modifier.padding(bottom = 5.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MiniTotal("المقبوض هذا الشهر", stats.collectedThisMonth, c.sale, c.saleSoft, Modifier.weight(1f).clickable(onClick=open))
                Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(c.warnSoft).padding(horizontal = 14.dp, vertical = 11.dp)) {
                    Text("متأخرون عن السداد", style = MaterialTheme.typography.labelSmall, color = c.warn.copy(alpha = 0.9f))
                    NumText(Display.num(BigDecimal(stats.overdue)), color = c.warn, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable
internal fun SyncBadge(sync: SyncUi, onClick: () -> Unit) {
    val c = Mk.c
    val (tint, bg) = when (sync.status) {
        SyncStatus.Error -> c.neg to c.negSoft
        SyncStatus.Offline -> c.warn to c.warnSoft
        else -> if (sync.pending > 0) c.warn to c.warnSoft else c.sale to c.saleSoft
    }
    val icon = when (sync.status) {
        SyncStatus.Syncing -> Ph.ArrowsClockwise
        SyncStatus.Offline -> Ph.CloudSlash
        SyncStatus.Error -> Ph.WarningCircle
        SyncStatus.Idle -> if (sync.pending > 0) Ph.CloudArrowUp else Ph.CloudCheck
    }
    Box(Modifier.size(44.dp).clip(CircleShape).background(bg).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Ic(icon, size = 22.dp, tint = tint, description = sync.statusText)
    }
}

// ---------------------------------------------------------------- آخر الحركات
@Composable
private fun RecentCard(data: DashboardData, showFinance: Boolean, onSeeAll: () -> Unit, modifier: Modifier = Modifier) {
    val c = Mk.c
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader("آخر الحركات", action = "عرض الكل", onAction = onSeeAll)
        SurfaceCard {
            data.recent.forEachIndexed { i, t ->
                if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = c.outlineSoft)
                TransactionRow(t, showDate = true, showFinance = showFinance)
            }
            if (data.recent.isEmpty()) Text("لا توجد حركات بعد.", Modifier.padding(20.dp), color = c.inkSoft)
        }
    }
}
