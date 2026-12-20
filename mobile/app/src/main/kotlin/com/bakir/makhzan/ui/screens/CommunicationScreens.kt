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

@Composable
fun ActivityScreen(vm: MakhzanViewModel, state: AppState, back: () -> Unit) {
    val c = Mk.c
    var rows by remember { mutableStateOf<List<ActivityEntry>>(emptyList()) }
    var error by remember { mutableStateOf("") }
    var showLog by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    suspend fun load(older: Boolean) {
        try {
            val next = vm.activityFeed(if (older) rows.lastOrNull()?.id?.toLongOrNull() else null)
            rows = (if (older) rows + next else next + rows).distinctBy { it.id }.sortedByDescending { it.id.toLongOrNull() }
            error = ""
        } catch (e: CancellationException) { throw e } catch (_: Exception) { error = "تعذّر تحديث السجل. تحقق من الاتصال وتحديث الخادم." }
        loading = false
    }
    LaunchedEffect(state.me?.userId) { while (true) { load(false); delay(6000) } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom=24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { ScreenHeader(if (showLog) "سجل الحركات" else "الإشعارات", "عمليات الفريق", Modifier.statusBarsPadding(), onBack=back) }
        item { Row(Modifier.padding(horizontal=16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterPill("الإشعارات", !showLog, { showLog=false })
            FilterPill("سجل الحركات", showLog, { showLog=true })
        } }
        if (error.isNotBlank()) item { Text(error, Modifier.padding(16.dp), color=c.neg) }
        if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        if (!loading && rows.isEmpty()) item { EmptyState(Ph.Bell,"لا توجد عمليات مسجّلة","ستظهر هنا عمليات الفريق بعد المزامنة.") }
        items(rows, key={it.id}) { r ->
            SurfaceCard(Modifier.padding(horizontal=16.dp)) {
                Row(Modifier.padding(15.dp), verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    IconTile(if (r.op=="delete") Ph.Trash else Ph.Bell, c.brand,c.brandSoft)
                    Column(Modifier.weight(1f)) {
                        Text(r.title,color=c.ink,fontWeight=FontWeight.Bold)
                        Text(r.actor,color=c.inkSoft)
                        Text(r.at,color=c.inkFaint,style=MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        if (rows.size>=100) item { TextButton({ scope.launch { load(true) } }, Modifier.fillMaxWidth()) { Text("عرض الأقدم") } }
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
