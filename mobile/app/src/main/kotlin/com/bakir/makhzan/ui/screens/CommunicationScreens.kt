package com.bakir.makhzan.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bakir.makhzan.MakhzanViewModel
import com.bakir.makhzan.core.cloud.*
import com.bakir.makhzan.presentation.AppState
import com.bakir.makhzan.ui.components.*
import com.bakir.makhzan.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.painterResource
import com.bakir.makhzan.presentation.ActivityPage
import com.bakir.makhzan.presentation.activityScope
import com.bakir.makhzan.presentation.destination
import com.bakir.makhzan.presentation.NoticeTarget

@Composable
fun ActivityScreen(vm: MakhzanViewModel, state: AppState, open: (NoticeTarget) -> Unit, back: () -> Unit) {
    val feed by vm.activityPage.collectAsStateWithLifecycle()
    val owner = activityScope(state.me)
    val scope = rememberCoroutineScope()
    LaunchedEffect(owner) {
        while (true) {
            vm.refreshActivity()
            delay(6000)
        }
    }
    key(owner) {
        ActivityList(if (feed.owner == owner) feed else ActivityPage(), back,
            older = { scope.launch { vm.refreshActivity(true) } },
            open = { row -> row.destination(state)?.let { open(it); true } ?: false })
    }
}

@Composable
internal fun ActivityList(page: ActivityPage, back: () -> Unit, older: () -> Unit, open: (ActivityEntry) -> Boolean) {
    val c = Mk.c
    var showLog by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<ActivityEntry?>(null) }
    val rows = if (showLog) page.rows else page.rows.take(100)
    val list = rememberLazyListState()
    // Follow new operations while the reader is at the top. Keep their position in older history.
    LaunchedEffect(rows.firstOrNull()?.id,showLog) {
        if (!showLog && list.firstVisibleItemIndex < 3) list.scrollToItem(0)
    }
    LazyColumn(Modifier.fillMaxSize(),state=list, contentPadding = PaddingValues(bottom=24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { ScreenHeader(if (showLog) "سجل الحركات" else "الإشعارات", "عمليات الفريق", Modifier.statusBarsPadding(), onBack=back) }
        item { Row(Modifier.padding(horizontal=16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterPill("الإشعارات", !showLog, { showLog=false })
            FilterPill("سجل الحركات", showLog, { showLog=true })
        } }
        if (page.status.isNotBlank()) item { Text(page.status, Modifier.padding(16.dp), color=c.warn) }
        if (page.ready && rows.isEmpty()) item { EmptyState(Ph.Bell,"لا توجد عمليات مسجّلة","ستظهر هنا عمليات الفريق بعد المزامنة") }
        items(rows, key={it.id}) { r ->
            val icon = when {
                r.op == "delete" -> Ph.Trash
                r.table == "payments" -> Ph.HandCoins
                r.table == "transactions" -> Ph.Receipt
                r.table == "trucks" -> Ph.TruckTrailer
                r.table == "products" -> Ph.Package
                r.table == "customers" -> Ph.UserCircle
                r.table == "bookings" -> Ph.CalendarCheck
                else -> Ph.PaperPlaneTiltFill
            }
            SurfaceCard(Modifier.padding(horizontal=16.dp),onClick = { if (!open(r)) selected=r }) {
                Row(Modifier.padding(15.dp), verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    IconTile(icon, if(r.op=="delete") c.neg else c.brand,if(r.op=="delete") c.neg.copy(alpha=.10f) else c.brandSoft)
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                        Text(r.title,color=c.ink,fontWeight=FontWeight.Bold)
                        if (r.detail.isNotBlank()) Text(r.detail,color=c.inkSoft,style=MaterialTheme.typography.bodyMedium)
                        Text(r.at,color=c.inkFaint,style=MaterialTheme.typography.labelSmall)
                    }
                    Icon(painterResource(Ph.CaretLeft), "عرض العملية", Modifier.size(17.dp), tint=c.inkSoft)
                }
            }
        }
        if (page.more || !showLog && page.rows.size>100) item {
            TextButton({ if (showLog || page.rows.size<=100) older(); showLog=true }, Modifier.fillMaxWidth()) { Text("عرض الأقدم") }
        }
    }
    selected?.let { row ->
        AlertDialog(onDismissRequest={selected=null},
            title={ Text(if(row.op=="delete") "تفاصيل العملية المحذوفة" else "تفاصيل العملية") },
            text={Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
                Text(row.title,fontWeight=FontWeight.Bold)
                if (row.detail.isNotBlank()) Text(row.detail)
                Text(row.at)
                Text("من سجل الحركات  #" + row.id,style=MaterialTheme.typography.labelMedium)
            }},
            confirmButton={ TextButton({selected=null}){Text("إغلاق")} })
    }
}

@Composable
fun ChatScreen(vm: MakhzanViewModel, state: AppState, initialPeer: String? = null, onBooking:(String)->Unit={}, back: () -> Unit) {
    val c = Mk.c
    var peer by remember(initialPeer) { mutableStateOf(initialPeer) }
    var members by remember { mutableStateOf<List<TeamMember>>(emptyList()) }
    var rows by remember { mutableStateOf<List<TeamMessage>>(emptyList()) }
    var draft by remember(peer) { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var retryId by remember(peer) { mutableStateOf<String?>(null) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(peer, state.me?.userId) {
        rows = emptyList()
        while (true) {
            try {
                members = vm.teamMembers()
                val next = vm.teamMessages(peer)
                rows = (next + rows.filterNot { it.pending }).distinctBy { it.id }.sortedBy { it.cursor }
                error = ""
            } catch (e: CancellationException) { throw e } catch (_: Exception) { rows = (vm.teamPending(peer) + rows.filterNot { it.pending }).distinctBy { it.id }.sortedBy { it.cursor }; error = "غير متصل — ستُرسل الرسائل المعلّقة تلقائياً." }
            delay(4000)
        }
    }
    LaunchedEffect(rows.lastOrNull()?.id) { if (rows.isNotEmpty()) list.scrollToItem(rows.lastIndex) }
    val me = state.me?.userId
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("الرسائل", members.firstOrNull { it.id==peer }?.name ?: "محادثة الفريق", Modifier.statusBarsPadding(), onBack=back)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal=14.dp,vertical=8.dp), horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            FilterPill("الفريق", peer==null, { if(!sending) peer=null })
            members.forEach { member -> FilterPill(member.name, peer==member.id, { if(!sending) peer=member.id }) }
        }
        if (error.isNotBlank()) Text(error, Modifier.padding(horizontal=16.dp),color=c.warn,style=MaterialTheme.typography.bodySmall)
        TextButton({
            val target=peer; val before=rows.firstOrNull()?.cursor
            if (before!=null) scope.launch {
                try { val older=vm.teamMessages(target,before); if(peer==target) rows=(older+rows).distinctBy { it.id }.sortedBy { it.cursor } }
                catch(e: CancellationException){throw e} catch(_:Exception){error="تعذّر تحميل الرسائل الأقدم"}
            }
        },Modifier.align(Alignment.CenterHorizontally),enabled=rows.size>=100) { Text("الرسائل الأقدم") }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(),state=list,contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            if (rows.isEmpty()) item { EmptyState(Ph.PaperPlaneTiltFill,"ابدأ المحادثة","أرسل رسالة إلى الفريق أو اختر أحد الزملاء.") }
            items(rows,key={it.id}) { r ->
                val mine=r.sender==me
                Row(Modifier.fillMaxWidth(),horizontalArrangement=if(mine) Arrangement.Start else Arrangement.End) {
                    Column(Modifier.fillMaxWidth(.83f).clip(RoundedCornerShape(20.dp)).background(if(mine)c.brandSoft else c.surface).padding(13.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        Text(if(mine)"أنت" else r.name,color=c.brand,fontWeight=FontWeight.Bold,style=MaterialTheme.typography.labelMedium)
                        Text(r.body,color=c.ink)
                        if(r.bookingId.isNotBlank())OutlinedButton({onBooking(r.bookingId)}){Text("عرض الحجز")}
                        Text(r.at + if (r.pending) " · قيد الإرسال" else "",color=c.inkSoft,style=MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        SurfaceCard(Modifier.padding(10.dp).imePadding()) {
            Row(Modifier.padding(10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(draft,{ if(!sending){draft=it.take(2000);retryId=null} },Modifier.weight(1f),placeholder={Text("اكتب رسالة…")},maxLines=4,enabled=!sending)
                FilledIconButton({
                    if(draft.isBlank()||sending)return@FilledIconButton
                    val text=draft.trim();val recipient=peer; val id=retryId?:java.util.UUID.randomUUID().toString();retryId=id;sending=true
                    scope.launch {
                        try {
                            vm.sendTeamMessage(id,recipient,text); draft="";retryId=null
                            rows = try { vm.teamMessages(recipient) } catch(e:CancellationException){throw e} catch(_:Exception){ (vm.teamPending(recipient) + rows.filterNot { it.pending }).distinctBy { it.id }.sortedBy { it.cursor } }
                            error=if(rows.any { it.pending }) "غير متصل — ستُرسل الرسائل المعلّقة تلقائياً." else ""
                        }
                        catch(e:CancellationException){throw e}catch(_:Exception){error="تعذّر الإرسال. النص محفوظ في الحقل، أعد المحاولة."}
                        finally {sending=false}
                    }
                },enabled=draft.isNotBlank()&&!sending) { Ic(Ph.PaperPlaneTiltFill,description="إرسال") }
            }
        }
    }
}
