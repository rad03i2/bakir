package com.bakir.makhzan.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bakir.makhzan.presentation.*
import com.bakir.makhzan.ui.components.*
import com.bakir.makhzan.ui.theme.*
import java.math.BigDecimal

@Composable
fun ReportsScreen(state: AppState, back: () -> Unit) {
    val c = Mk.c
    var period by remember { mutableStateOf(1) }
    val today = state.today
    val month = today.withDayOfMonth(1)
    val start = when(period) { 0 -> today.minusDays(6); 2 -> month.minusMonths(1); 3 -> today.withDayOfYear(1); else -> month }
    val end = if(period == 2) month.minusDays(1) else today
    val days = java.time.temporal.ChronoUnit.DAYS.between(start,end)+1
    val result = remember(state.db,start,end) { PeriodReports.compute(state.db,start,end) }
    val previous = remember(state.db,start,end) { PeriodReports.compute(state.db,start.minusDays(days),start.minusDays(1)) }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { ScreenHeader("التقارير", Display.date(start) + " — " + Display.date(end), Modifier.statusBarsPadding(), onBack = back) }
        if (!state.access.canSeeFinance || !state.access.canViewReports) return@LazyColumn
        item { Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal=18.dp), horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            listOf("آخر 7 أيام","هذا الشهر","الشهر السابق","هذا العام").forEachIndexed { i,label -> FilterPill(label,period==i,{period=i}) }
        } }
        item { Column(Modifier.padding(horizontal=18.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.heroStart).padding(20.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text("مجمل ربح الفترة",color=Color.White.copy(alpha=.8f))
            Text(Display.num(result.grossProfit)+" د.ع",style=MaterialTheme.typography.headlineLarge,color=Color.White,fontWeight=FontWeight.Bold)
            Text("الفترة السابقة: "+Display.num(previous.grossProfit)+" د.ع",color=Color.White)
        } }
        item { SurfaceCard(Modifier.padding(horizontal=18.dp)) { Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            listOf("المبيعات" to result.sales, "المشتريات" to result.purchases,"المبيعات السابقة" to previous.sales, "الكمية المباعة" to result.soldUnits).forEach { (label,value) ->
                Row(Modifier.fillMaxWidth()) { Text(label,Modifier.weight(1f),color=c.inkSoft); Text(Display.num(value),color=c.ink,fontWeight=FontWeight.Bold) }
            }
            Text("عدد الحركات: ${result.operations}",color=c.inkSoft)
        } } }
        item { SurfaceCard(Modifier.padding(horizontal=18.dp)) { Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
            Text("المبيعات حسب المنتج",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold,color=c.ink)
            val max=result.products.maxOfOrNull { it.second }?.max(BigDecimal.ONE) ?: BigDecimal.ONE
            if(result.products.isEmpty()) Text("لا توجد مبيعات في هذه الفترة",color=c.inkSoft)
            result.products.forEach { (name, amount) ->
                Row(Modifier.fillMaxWidth()) { Text(name,Modifier.weight(1f),color=c.ink); Text(Display.num(amount),color=c.ink,fontWeight=FontWeight.Bold) }
                Box(Modifier.fillMaxWidth().height(9.dp).clip(RoundedCornerShape(9.dp)).background(c.surfaceAlt)) {
                    Box(Modifier.fillMaxWidth(amount.divide(max, java.math.MathContext.DECIMAL64).toFloat().coerceIn(0f,1f)).fillMaxHeight().background(c.sale))
                }
            }
        } } }
        item { Text("مجمل الربح = المبيعات − تكلفة الدفعات المباعة (قبل المصروفات). للحركات القديمة غير المغطاة يُستخدم متوسط الشراء.",Modifier.padding(horizontal=18.dp),color=c.inkSoft,style=MaterialTheme.typography.bodySmall) }
    }
}
