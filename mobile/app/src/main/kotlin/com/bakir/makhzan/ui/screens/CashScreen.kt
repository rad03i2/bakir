package com.bakir.makhzan.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bakir.makhzan.core.model.Payment
import com.bakir.makhzan.core.model.Transaction
import com.bakir.makhzan.presentation.AppState
import com.bakir.makhzan.presentation.CashReceipts
import com.bakir.makhzan.presentation.Display
import com.bakir.makhzan.ui.components.ScreenHeader
import com.bakir.makhzan.ui.components.SurfaceCard
import com.bakir.makhzan.ui.sheets.DateField
import com.bakir.makhzan.ui.theme.Mk
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneId

@Composable
private fun CashChoice(options:List<String>, selected:Int, modifier:Modifier, choose:(Int)->Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(onClick={open=true},modifier=Modifier.fillMaxWidth(),contentPadding=PaddingValues(6.dp)) {
            Text(options[selected]+"  ▾")
        }
        DropdownMenu(expanded=open,onDismissRequest={open=false}) {
            options.forEachIndexed { i,name ->
                DropdownMenuItem(text={Text(name)},onClick={open=false;choose(i)})
            }
        }
    }
}

@Composable
fun CashScreen(state:AppState,onSale:(Transaction)->Unit,onPayment:(Payment)->Unit,back:()->Unit,
    today:LocalDate=LocalDate.now(ZoneId.of("Asia/Baghdad"))) {
    val c=Mk.c
    if(!CashReceipts.allowed(state.access)){
        ScreenHeader("المقبوضات","لا توجد صلاحية",Modifier.statusBarsPadding(),onBack=back)
        return
    }
    var period by rememberSaveable { mutableStateOf(3) }
    var kind by rememberSaveable { mutableStateOf(0) }
    var search by rememberSaveable { mutableStateOf("") }
    var start by rememberSaveable { mutableStateOf(today.withDayOfMonth(1).toEpochDay()) }
    var end by rememberSaveable { mutableStateOf(today.toEpochDay()) }
    val from=LocalDate.ofEpochDay(start)
    val to=LocalDate.ofEpochDay(end)
    val all=remember(state.db){CashReceipts.entries(state.db)}
    val rows=remember(all,period,kind,search,from,to,today){
        val dates=CashReceipts.range(period,today,from,to)
        val query=search.trim()
        all.filter{it.date in dates && (kind!=1 || it.sale!=null) && (kind!=2 || it.payment!=null) &&
            (it.name.contains(query,true)||it.detail.contains(query,true))}
    }
    val sales=rows.fold(BigDecimal.ZERO){n,r->if(r.sale!=null)n+r.amount else n}
    val debts=rows.fold(BigDecimal.ZERO){n,r->if(r.payment!=null)n+r.amount else n}
    Column(Modifier.fillMaxSize()){
        ScreenHeader("المقبوضات","المبالغ المستلمة فعلياً",Modifier.statusBarsPadding(),onBack=back)
        LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
            item{Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                CashChoice(CashReceipts.periods,period,Modifier.weight(1f)){period=it}
                CashChoice(CashReceipts.kinds,kind,Modifier.weight(1f)){kind=it}
            }}
            if(period==7)item { Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                DateField(from,{start=it.toEpochDay()},"من",Modifier.weight(1f))
                DateField(to,{end=it.toEpochDay()},"إلى",Modifier.weight(1f))
            }}
            if(period==7 && from>to){
                item{Text("تاريخ البداية بعد تاريخ النهاية",color=c.neg)}
                return@LazyColumn
            }
            item{SurfaceCard(containerColor=c.brandSoft){
                Column(Modifier.fillMaxWidth().padding(17.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                        Text("إجمالي المقبوضات",fontWeight=FontWeight.Bold,color=c.ink)
                        Text(rows.size.toString()+" حركة",color=c.inkSoft)
                    }
                    Text(Display.num(sales+debts)+" د.ع",style=MaterialTheme.typography.headlineSmall,color=c.brand,fontWeight=FontWeight.Bold)
                    HorizontalDivider(color=c.outlineSoft)
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        Column(Modifier.weight(1f)){Text("من البيع",color=c.inkSoft);Text(Display.num(sales)+" د.ع",fontWeight=FontWeight.Bold,color=c.ink)}
                        Column(Modifier.weight(1f)){Text("تسديد الديون",color=c.inkSoft);Text(Display.num(debts)+" د.ع",fontWeight=FontWeight.Bold,color=c.ink)}
                    }
                }
            }}
            item{OutlinedTextField(search,{search=it},Modifier.fillMaxWidth(),singleLine=true,label={Text("بحث بالزبون أو المنتج أو الوصل")})}
            if(rows.isEmpty())item{Text("لا توجد مقبوضات مطابقة",color=c.inkSoft)}
            items(rows){r->
                SurfaceCard(onClick={r.sale?.let(onSale);r.payment?.let(onPayment)}){
                    Row(Modifier.fillMaxWidth().padding(16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)){
                            Text(r.name,color=c.ink,fontWeight=FontWeight.Bold)
                            Text(r.detail,color=c.inkSoft,style=MaterialTheme.typography.bodySmall)
                            Text(r.date.toString(),color=c.inkSoft,style=MaterialTheme.typography.bodySmall)
                        }
                        Text(Display.num(r.amount)+" د.ع",color=c.sale,fontWeight=FontWeight.Bold)
                    }
                }
            }
        }
    }
}
