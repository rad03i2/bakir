package com.bakir.makhzan.ui.screens

import com.bakir.makhzan.core.logic.Phone
import androidx.compose.ui.text.style.TextDirection
import java.math.BigDecimal
import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.bakir.makhzan.MakhzanViewModel
import com.bakir.makhzan.core.model.*
import com.bakir.makhzan.core.logic.Numbers
import com.bakir.makhzan.presentation.AppState
import com.bakir.makhzan.presentation.Display
import com.bakir.makhzan.ui.components.*
import com.bakir.makhzan.ui.sheets.OptionalDateField
import com.bakir.makhzan.ui.sheets.ContactPhonePicker
import com.bakir.makhzan.ui.theme.Mk
import com.bakir.makhzan.ui.theme.Ph
import java.time.*
import java.util.Locale

private val monthNames = listOf("كانون الثاني","شباط","آذار","نيسان","أيار","حزيران","تموز","آب","أيلول","تشرين الأول","تشرين الثاني","كانون الأول")
private data class DraftLine(val product:Product?=null,val qty:String="",val price:String="")
private val reminderOptions = listOf(0 to "عند الموعد",30 to "قبل 30 دقيقة",60 to "قبل ساعة",120 to "قبل ساعتين",1440 to "قبل يوم",2880 to "قبل يومين")

@Composable
fun BookingsScreen(vm:MakhzanViewModel,state:AppState,initialId:String?,onSale:(Booking)->Unit={},back:()->Unit){
    val c=Mk.c
    val today=LocalDate.now(ZoneId.of("Asia/Baghdad"))
    var month by remember { mutableStateOf(YearMonth.from(today)) }
    var day by remember { mutableStateOf<LocalDate?>(null) }
    var status by remember { mutableStateOf("confirmed") }
    var search by remember { mutableStateOf("") }
    var focused by rememberSaveable(initialId){mutableStateOf(initialId)}
    var editing by remember { mutableStateOf<Booking?>(null) }
    var new by remember { mutableStateOf(false) }
    val all=state.db.bookings
    val selected=all.firstOrNull{it.id==focused}
    if(!state.access.canViewBookings){Column { ScreenHeader("الحجوزات","",Modifier.statusBarsPadding(),onBack=back); Text("لا توجد صلاحية عرض الحجوزات",Modifier.padding(20.dp)) };return}
    if(new||editing!=null){
        BookingEditor(vm,state,editing,day,{new=false;editing=null}) { id -> new=false;editing=null;focused=id }
        return
    }
    if(focused!=null){
        Column(Modifier.fillMaxSize()){
            ScreenHeader("تفاصيل الحجز",selected?.statusText?:"",Modifier.statusBarsPadding(), onBack={focused=null})
            if(selected==null){Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){Text("بانتظار مزامنة تفاصيل الحجز")};return@Column}
            val b=selected
            var confirm by remember { mutableStateOf<String?>(null) }
            LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                item{SurfaceCard { Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                        IconTile(Ph.CalendarBlank,c.brand,c.brandSoft,size=52.dp); Column(Modifier.weight(1f)){Text(b.name,style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold);Text("${b.date} · ${b.time}",color=c.brand)}
                        Pill(b.statusText,c.brand,c.brandSoft)
                    }
                    Text("الهاتف: \u2066${Phone.local(b.phone)}\u2069");Text("الموقع: ${b.location}");Text("الدفع: "+if(b.payment=="debt")"دين" else "نقد")
                    if(b.stockError.isNotEmpty())Text(b.stockError,color=c.neg,fontWeight=FontWeight.Bold)
                    if(b.pending)Text("محفوظ محلياً · بانتظار المزامنة",color=c.warn)
                }}}
                item{Text("المنتجات المطلوبة",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)}
                items(b.lines){line-> SurfaceCard { Row(Modifier.padding(15.dp),verticalAlignment=Alignment.CenterVertically){
                    Column(Modifier.weight(1f)){Text(line.name,fontWeight=FontWeight.SemiBold);Text("${Display.num(line.qty)} × ${Display.num(line.price)}",color=c.inkSoft)}
                    Text("${Display.num(line.total)} د.ع",fontWeight=FontWeight.Bold,color=c.brand)
                }}}
                item{SurfaceCard { Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    Text("الإجمالي",color=c.inkSoft);Text("${Display.num(b.total)} د.ع",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold,color=c.brand)
                    HorizontalDivider();Text("التذكيرات",fontWeight=FontWeight.Bold);Text(b.reminders.sortedDescending().joinToString(" · "){n->reminderOptions.firstOrNull{it.first==n}?.second?:"قبل $n دقيقة"})
                    Text("آخر تعديل: ${b.actor}",color=c.inkSoft)
                }}}
                if(b.status=="confirmed"&&state.access.canSell)item{Button({onSale(b)},Modifier.fillMaxWidth()){Text("تسجيل البيع من الحجز")}}
                if(b.status=="conflict"&&state.access.canCreateBookings)item{
                    Button({editing=b},Modifier.fillMaxWidth()){Text("مراجعة الكمية وإعادة الحجز")}
                }
                if(b.status=="confirmed"&&state.access.canEditBookings)item{
                    Button({editing=b},Modifier.fillMaxWidth()){Text("تعديل الحجز")}
                    Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){
                        OutlinedButton({confirm="delivered"},Modifier.weight(1f)){Text("تم التسليم")}
                        OutlinedButton({confirm="cancelled"},Modifier.weight(1f)){Text("إلغاء الحجز")}
                    }
                    Text("الحجز لا يسجل بيعًا أو دينًا. عند التسليم افتح البيع من الحجز لتعبئة بياناته، ثم أكد التسليم.",style=MaterialTheme.typography.bodySmall,color=c.inkSoft)
                }
            }
            confirm?.let{k->AlertDialog(onDismissRequest={confirm=null},title={Text(if(k=="delivered")"تأكيد التسليم" else "إلغاء الحجز؟")},text={Text(if(k=="delivered")"هل تم تسليم الطلب؟ لا يغيّر ذلك الحساب أو المخزون." else "لن تصلك تذكيرات لهذا الحجز بعد الإلغاء.")},confirmButton={TextButton({vm.saveBooking(b.copy(status=k)){confirm=null}}){Text("تأكيد")}},dismissButton={TextButton({confirm=null}){Text("رجوع")}})}
        }
        return
    }
    val confirmed=all.filter{it.status=="confirmed"}
    val visible=all.filter{(status=="all"||it.status==status||status=="confirmed"&&it.status=="conflict")&& it.date.startsWith(month.toString()) && (day==null||it.date==day.toString()) && (it.name.contains(search,ignoreCase=true)||it.phone.contains(search)||it.location.contains(search,ignoreCase=true))}.sortedWith(compareBy({it.date},{it.time}))
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(bottom=24.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
        item{ScreenHeader("الحجوزات","تقويم الطلبات ومواعيد الوصول",Modifier.statusBarsPadding(),onBack=back)}
        item{SurfaceCard(Modifier.padding(horizontal=16.dp)){Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){Text("الحجوزات القادمة",style=MaterialTheme.typography.titleMedium,color=c.inkSoft);Text(confirmed.count{it.date>=today.toString()}.toString(),style=MaterialTheme.typography.displaySmall,fontWeight=FontWeight.Bold,color=c.brand)}
                if(state.access.canCreateBookings) Button({new=true}){Ic(Ph.Plus,size=18.dp);Spacer(Modifier.width(5.dp));Text("حجز جديد")}
            }
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(c.brandSoft).padding(12.dp)){Text("اليوم",color=c.inkSoft);Text(confirmed.count{it.date==today.toString()}.toString(),fontWeight=FontWeight.Bold,style=MaterialTheme.typography.titleLarge,color=c.brand)}
                Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(c.surfaceAlt).padding(12.dp)){Text("تم التسليم",color=c.inkSoft);Text(all.count{it.status=="delivered"}.toString(),fontWeight=FontWeight.Bold,style=MaterialTheme.typography.titleLarge)}
            }
        }}}
        item{SurfaceCard(Modifier.padding(horizontal=16.dp)){Column(Modifier.padding(13.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
                TextButton({month=month.minusMonths(1);day=null}){Text("‹",style=MaterialTheme.typography.headlineSmall)}
                Text("${monthNames[month.monthValue-1]} ${month.year}",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
                TextButton({month=month.plusMonths(1);day=null}){Text("›",style=MaterialTheme.typography.headlineSmall)}
            }
            Row(Modifier.fillMaxWidth()){listOf("س","ح","ن","ث","ر","خ","ج").forEach{d->Box(Modifier.weight(1f),contentAlignment=Alignment.Center){Text(d,color=c.inkSoft,style=MaterialTheme.typography.labelMedium)}}}
            val offset=(month.atDay(1).dayOfWeek.value+1)%7
            (0 until ((offset+month.lengthOfMonth()+6)/7)).forEach{week->Row(Modifier.fillMaxWidth()){(0..6).forEach{col->
                val n=week*7+col-offset+1
                val d=if(n in 1..month.lengthOfMonth())month.atDay(n) else null
                val count=if(d==null)0 else confirmed.count{it.date==d.toString()}
                val chosen=d!=null&&d==day
                Box(Modifier.weight(1f).height(48.dp).padding(2.dp).clip(RoundedCornerShape(10.dp)).background(if(chosen)c.brandSoft else if(d==today)c.surfaceAlt else c.surface).then(if(d!=null)Modifier.clickable{day=if(day==d)null else d} else Modifier),contentAlignment=Alignment.Center){
                    if(d!=null)Column(horizontalAlignment=Alignment.CenterHorizontally){Text("$n",fontWeight=if(chosen||d==today)FontWeight.Bold else FontWeight.Normal,color=if(chosen)c.brand else c.ink);if(count>0)Text("● $count",color=c.brand,style=MaterialTheme.typography.labelSmall)}
                }
            }}}
            if(day!=null)TextButton({day=null}){Text("عرض كل المواعيد")}
        }}}
        item{OutlinedTextField(search,{search=it},Modifier.padding(horizontal=16.dp).fillMaxWidth(),label={Text("بحث بالاسم أو الهاتف أو الموقع")},singleLine=true)}
        item{Row(Modifier.padding(horizontal=16.dp).horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
            listOf("confirmed" to "مؤكدة","delivered" to "مسلّمة","cancelled" to "ملغاة","all" to "الكل").forEach{(key,label)->FilterChip(status==key,{status=key},{Text(label)})}
        }}
        item{Text(if(day==null)"الحجوزات" else "حجوزات $day",Modifier.padding(horizontal=16.dp),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)}
        if(visible.isEmpty())item{EmptyState(Ph.CalendarBlank,"لا توجد حجوزات","اختر يومًا آخر أو أضف حجزًا جديدًا.")}
        items(visible,key={it.id}){b->SurfaceCard(Modifier.padding(horizontal=16.dp).clickable{focused=b.id}){Row(Modifier.padding(15.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
            Column(Modifier.clip(RoundedCornerShape(14.dp)).background(c.brandSoft).padding(10.dp),horizontalAlignment=Alignment.CenterHorizontally){
                Text(b.date.takeLast(2),style=MaterialTheme.typography.titleLarge,color=c.brand,fontWeight=FontWeight.Bold);Text(b.time,color=c.brand,style=MaterialTheme.typography.labelMedium)
            }
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){Text(b.name,fontWeight=FontWeight.Bold,style=MaterialTheme.typography.titleMedium);Text(b.location,maxLines=1,color=c.inkSoft);Text("${b.lines.size} منتجات · ${Display.num(b.total)} د.ع",color=c.inkSoft,style=MaterialTheme.typography.bodySmall);if(b.pending)Text("بانتظار المزامنة",color=c.warn,style=MaterialTheme.typography.labelSmall)}
            Pill(b.statusText,c.brand,c.brandSoft)
        }}}
    }
}

@Composable
private fun BookingEditor(vm:MakhzanViewModel,state:AppState,original:Booking?,suggestedDay:LocalDate?,back:()->Unit,saved:(String)->Unit){
    val c=Mk.c;val context=LocalContext.current
    var existing by remember{mutableStateOf(original?.customerId!=null||state.activeCustomers.isNotEmpty()||!state.access.canCreateCustomers)}
    var customer by remember{mutableStateOf(state.activeCustomers.firstOrNull{it.id==original?.customerId})}
    var name by remember{mutableStateOf(original?.name.orEmpty())}
    var phone by remember{mutableStateOf(Phone.local(original?.phone))}
    var location by remember{mutableStateOf(original?.location.orEmpty())}
    var date by remember{mutableStateOf(original?.date?.let{runCatching{LocalDate.parse(it)}.getOrNull()}?:suggestedDay)}
    var time by remember{mutableStateOf(original?.time.orEmpty())}
    var payment by remember{mutableStateOf(original?.payment.orEmpty())}
    var reminders by remember{mutableStateOf(original?.reminders?.toSet()?:setOf(60,0))}
    var lines by remember{mutableStateOf(original?.lines?.map{l->DraftLine(state.activeProducts.firstOrNull{it.id==l.productId},Numbers.plain(l.qty),Numbers.plain(l.price))}?:listOf(DraftLine()))}
    var customerPicker by remember{mutableStateOf(false)}
    var productPicker by remember{mutableStateOf<Int?>(null)}
    var error by remember{mutableStateOf("")}
    var busy by remember{mutableStateOf(false)}
    fun update(i:Int,line:DraftLine){lines=lines.toMutableList().also{it[i]=line}}
    val free=remember(state.report,state.db.bookings,original?.id) {
        BookingRules.available(state.report.rows.associate { it.id to it.available },state.db.bookings,original?.id)
    }
    val order=lines.map{l->BookingLine(l.product?.id.orEmpty(),l.product?.name.orEmpty(),Numbers.parse(l.qty),Numbers.parse(l.price))}
    val requested=BookingRules.requested(order)
    val shortage=BookingRules.shortage(free,order)
    val total=lines.fold(java.math.BigDecimal.ZERO){a,l->a+Numbers.r2(Numbers.parse(l.qty)*Numbers.parse(l.price))}
    Column(Modifier.fillMaxSize().imePadding()){
        ScreenHeader(if(original==null)"حجز جديد" else "تعديل الحجز","",Modifier.statusBarsPadding(),onBack=back)
        LazyColumn(Modifier.weight(1f),contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
            item{SurfaceCard{Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                Text("الزبون",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    FilterChip(existing,{existing=true;customer=null;name="";phone="";location=""},{Text("زبون مسجل")})
                    if(state.access.canCreateCustomers)FilterChip(!existing,{existing=false;customer=null;name="";phone="";location=""},{Text("زبون جديد")})
                }
                if(existing)OutlinedButton({customerPicker=true},Modifier.fillMaxWidth()){Text(customer?.name?:"اختيار الزبون")}
                OutlinedTextField(name,{name=it},Modifier.fillMaxWidth(),label={Text("اسم الزبون *")},singleLine=true,readOnly=existing)
                OutlinedTextField(phone,{phone=Phone.local(it)},Modifier.fillMaxWidth(),label={Text("رقم الهاتف *")},
                    textStyle=LocalTextStyle.current.copy(textDirection=TextDirection.Ltr),singleLine=true,
                    trailingIcon={if(phone.isNotEmpty())TextButton({phone=""}){Text("حذف",color=c.neg)}},
                    keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Phone))
                ContactPhonePicker{phone=it}
                OutlinedTextField(location,{location=it},Modifier.fillMaxWidth(),label={Text("الموقع / عنوان الحفل *")},minLines=2)
            }}}
            item{SurfaceCard{Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                Text("موعد الوصول",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                OptionalDateField(date,{date=it},"تاريخ الحفل *",Modifier.fillMaxWidth(),placeholder="مطلوب")
                OutlinedButton({
                    val current=runCatching{LocalTime.parse(time)}.getOrDefault(LocalTime.of(17,0))
                    TimePickerDialog(context,{_,h,m->time=String.format(Locale.ROOT,"%02d:%02d",h,m)},current.hour,current.minute,true).show()
                },Modifier.fillMaxWidth()){Ic(Ph.CalendarBlank,size=20.dp);Spacer(Modifier.width(8.dp));Text(if(time.isBlank())"اختيار ساعة الوصول *" else "ساعة الوصول: $time")}
                Text("طريقة الدفع *",fontWeight=FontWeight.SemiBold)
                Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){FilterChip(payment=="cash",{payment="cash"},{Text("نقد")});FilterChip(payment=="debt",{payment="debt"},{Text("دين")})}
            }}}
            item{Text("المنتجات المطلوبة",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)}
            items(lines.size){i->
                val line=lines[i]
                val id=line.product?.id.orEmpty()
                val limit=free[id]?:BigDecimal.ZERO
                val exceeds=id.isNotEmpty() && requested.getValue(id)>limit
                SurfaceCard{Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
                    Row(verticalAlignment=Alignment.CenterVertically){Text("المنتج ${i+1}",Modifier.weight(1f),fontWeight=FontWeight.Bold);if(lines.size>1)TextButton({lines=lines.filterIndexed{j,_->i!=j}}){Text("إزالة")}}
                    OutlinedButton({productPicker=i},Modifier.fillMaxWidth()){
                        line.product?.let { p -> com.bakir.makhzan.ui.components.ProductAvatar(p.name.take(1),p.color,size=32.dp,productName=p.name) }
                        Text(line.product?.name?:"اختر المنتج *", Modifier.padding(horizontal=6.dp))
                    }
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        OutlinedTextField(line.qty,{update(i,line.copy(qty=it))},Modifier.weight(1f),label={Text("العدد *")},isError=exceeds,singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
                        OutlinedTextField(line.price,{update(i,line.copy(price=it))},Modifier.weight(1f),label={Text("السعر *")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
                    }
                    if(id.isNotEmpty()) Text("المتاح للحجز "+Display.num(limit)+"   ·   مجموع المطلوب "+Display.num(requested.getValue(id)),
                        color=if(exceeds)c.neg else c.inkSoft,style=MaterialTheme.typography.bodyMedium)
                    Text("الإجمالي: ${Display.num(Numbers.r2(Numbers.parse(line.qty)*Numbers.parse(line.price)))} د.ع",color=c.brand,fontWeight=FontWeight.SemiBold)
                }}
            }
            item{OutlinedButton({if(lines.size<40)lines=lines+DraftLine()},Modifier.fillMaxWidth(),enabled=lines.size<40){Ic(Ph.Plus,size=18.dp);Spacer(Modifier.width(6.dp));Text("إضافة منتج آخر")}}
            item{SurfaceCard{Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                Text("التذكيرات",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                Text("اختر موعدًا أو أكثر. يصل التنبيه للفريق.",color=c.inkSoft)
                reminderOptions.forEach{(n,label)->Row(Modifier.fillMaxWidth().clickable{reminders=if(n in reminders)reminders-n else reminders+n},verticalAlignment=Alignment.CenterVertically){Checkbox(n in reminders,{on->reminders=if(on)reminders+n else reminders-n});Text(label)}}
            }}}
            if(error.isNotBlank())item{Text(error,color=c.neg,fontWeight=FontWeight.Bold)}
        }
        Surface(tonalElevation=4.dp){Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("إجمالي الحجز",style=MaterialTheme.typography.titleMedium);Text("${Display.num(total)} د.ع",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold,color=c.brand)}
            if(shortage!=null)Text(shortage,color=c.neg,fontWeight=FontWeight.Bold)
            Button({
                if(existing&&customer==null){error="اختر الزبون المسجل";return@Button}
                val b=Booking(id=original?.id.orEmpty(),customerId=customer?.id,name=name.trim(),phone=phone.trim(),location=location.trim(),date=date?.toString().orEmpty(),time=time,payment=payment,status="confirmed",lines=order,reminders=reminders.toList().sortedDescending())
                error=com.bakir.makhzan.core.model.BookingRules.validate(b.copy(customerId=b.customerId?:"new")).orEmpty()
                if(error.isNotEmpty())return@Button
                busy=true
                vm.saveBooking(b,onError={error=it;busy=false},onSaved={id->busy=false;saved(id)})
            },Modifier.fillMaxWidth(),enabled=!busy&&shortage==null){Text(if(busy)"جارٍ الحفظ…" else "حفظ الحجز")}
        }}
    }
    if(customerPicker)ChoiceDialog("اختيار الزبون",state.activeCustomers,{it.name+" · "+it.phone},{selected->customer=selected;name=selected.name;phone=Phone.local(selected.phone);location=selected.address;customerPicker=false},{customerPicker=false})
    productPicker?.let{i->ChoiceDialog("اختيار المنتج",state.activeProducts,{it.name+" · متاح للحجز "+Display.num(free[it.id]?:BigDecimal.ZERO)},{p->update(i,lines[i].copy(product=p,price=if(p.sellPrice.signum()>0)Numbers.plain(p.sellPrice)else ""));productPicker=null},{productPicker=null})}
}
@Composable
private fun <T> ChoiceDialog(title:String,values:List<T>,label:(T)->String,select:(T)->Unit,close:()->Unit){
    var query by remember{mutableStateOf("")}
    AlertDialog(onDismissRequest=close,title={Text(title)},text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
        OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),label={Text("بحث…")},singleLine=true)
        LazyColumn(Modifier.heightIn(max=350.dp)){items(values.filter{label(it).contains(query,ignoreCase=true)}){v->Row(Modifier.fillMaxWidth().clickable{select(v)}.padding(10.dp), verticalAlignment=androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(8.dp)){
                if(v is Product) com.bakir.makhzan.ui.components.ProductAvatar(v.name.take(1),v.color,size=36.dp,productName=v.name)
                Text(label(v),Modifier.weight(1f))
            };HorizontalDivider()}}
    }},confirmButton={TextButton(close){Text("رجوع")}})
}
