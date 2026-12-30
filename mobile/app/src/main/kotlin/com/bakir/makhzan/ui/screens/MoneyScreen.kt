package com.bakir.makhzan.ui.screens

import androidx.compose.foundation.clickable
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
import com.bakir.makhzan.core.cloud.Perm
import com.bakir.makhzan.core.logic.Numbers
import com.bakir.makhzan.core.model.*
import com.bakir.makhzan.presentation.AppState
import com.bakir.makhzan.presentation.Display
import com.bakir.makhzan.ui.components.*
import com.bakir.makhzan.ui.theme.Mk
import java.math.BigDecimal
import java.time.LocalDate

private data class MoneyRow(val name:String, val detail:String, val amount:BigDecimal, val date:LocalDate,
    val stamp:Long, val sale:Transaction?=null, val payment:Payment?=null)

@Composable
fun MoneyScreen(state:AppState, today:LocalDate, initialSales:Boolean,
    onSale:(Transaction)->Unit, onPayment:(Payment)->Unit, back:()->Unit, onCash:()->Unit={}) {
    val c=Mk.c
    val access=state.access
    val paymentsAllowed=access.canViewCustomers && access.canViewPayments
    val salesAllowed=access.can(Perm.SALES_VIEW) && access.canViewProducts
    var sales by rememberSaveable(initialSales){mutableStateOf(initialSales)}
    var search by rememberSaveable(sales){mutableStateOf("")}
    val allowed=if(sales)salesAllowed else paymentsAllowed
    val rows=remember(state,today,sales,allowed) {
        val names=if(access.canViewCustomers)state.activeCustomers.associate{it.id to it.name} else emptyMap()
        val products=state.activeProducts.associate{it.id to it.name}
        val result=if(!allowed) emptyList() else if(sales) state.db.transactions.mapNotNull { tx ->
            if(tx.deleted || tx.type!=TransactionType.Sell) return@mapNotNull null
            val product=products[tx.productId]?:return@mapNotNull null
            val name=tx.customerId?.let{names[it]} ?: if(tx.customerId!=null && !access.canViewCustomers)"بيع آجل"
                else tx.party.ifBlank { if(tx.customerId==null)"بيع نقدي" else "زبون سابق" }
            MoneyRow(name,product+" × "+Display.num(tx.qty)+" · "+Display.num(tx.price)+" د.ع"+
                (if(tx.receiptNo.isBlank())"" else " · وصل "+tx.receiptNo),tx.total,tx.date,tx.updatedAt,sale=tx)
        } else state.db.payments.mapNotNull { p ->
            if(p.deleted || p.kind!=PaymentKind.Payment || p.date.year!=today.year || p.date.month!=today.month)return@mapNotNull null
            val name=names[p.customerId]?:return@mapNotNull null
            MoneyRow(name,if(p.receiptNo.isBlank())"تسديد" else "وصل "+p.receiptNo,p.amount,p.date,p.updatedAt,payment=p)
        }
        result.sortedWith(compareByDescending<MoneyRow>{it.date}.thenByDescending{it.stamp})
    }
    val visible=remember(rows,search){rows.filter{it.name.contains(search.trim(),true)||it.detail.contains(search.trim(),true)}}
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("المقبوض والمبيعات","",Modifier.statusBarsPadding(),onBack=back) {
            if(com.bakir.makhzan.presentation.CashReceipts.allowed(access)) TextButton(onClick=onCash){Text("المقبوضات")}
        }
        Column(Modifier.fillMaxWidth().padding(horizontal=16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) controls@{
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                if(paymentsAllowed) FilterChip(!sales,{sales=false},{Text("المقبوض هذا الشهر")})
                if(salesAllowed) FilterChip(sales,{sales=true},{Text("إجمالي المبيعات")})
            }
            if(!allowed) { Text("لا توجد صلاحية لعرض هذه التفاصيل"); return@controls }
            SurfaceCard { Row(Modifier.fillMaxWidth().padding(16.dp),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f)){
                    Text(if(sales)"مبيعات كل الفترات" else "تسديدات "+today.monthValue+" / "+today.year,color=c.inkSoft)
                    Text(visible.size.toString()+" حركة",style=MaterialTheme.typography.bodySmall)
                }
                Text(Display.num(Numbers.r2(visible.fold(BigDecimal.ZERO){n,r->n+r.amount}))+" د.ع",
                    style=MaterialTheme.typography.titleLarge,color=c.brand,fontWeight=FontWeight.Bold)
            }}
            OutlinedTextField(search,{search=it},Modifier.fillMaxWidth(),singleLine=true,
                label={Text(if(sales)"الزبون أو المنتج أو الوصل" else "الزبون أو الوصل")})
        }
        if(allowed) LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
            if(visible.isEmpty())item { Text(if(search.isBlank())"لا توجد حركات" else "لا توجد نتائج مطابقة",color=c.inkSoft) }
            items(visible) { row ->
                val open=row.sale?.customerId==null||paymentsAllowed
                SurfaceCard(Modifier.clickable(enabled=open){row.sale?.let(onSale);row.payment?.let(onPayment)}){
                    Row(Modifier.fillMaxWidth().padding(16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
                            Text(row.name,fontWeight=FontWeight.Bold)
                            Text(row.detail,style=MaterialTheme.typography.bodySmall,color=c.inkSoft)
                            Text(row.date.toString(),style=MaterialTheme.typography.bodySmall,color=c.inkSoft)
                        }
                        Text(Display.num(row.amount)+" د.ع",color=c.sale,fontWeight=FontWeight.Bold)
                    }
                }
            }
        }
    }
}
