package com.bakir.makhzan.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bakir.makhzan.core.model.Customer
import com.bakir.makhzan.presentation.*
import com.bakir.makhzan.ui.components.*
import com.bakir.makhzan.ui.theme.*

@Composable
fun FollowUpScreen(state: AppState, onBack: () -> Unit, onCustomer: (String) -> Unit,
    onSend: (Customer, Boolean, Boolean) -> Unit, onSettings: () -> Unit = {}) {
    val c = Mk.c
    val all = state.followUp
    var archived by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf(0) }
    var query by remember { mutableStateOf("") }
    val rows = all.filter {
        (it.sent != null) == archived &&
            (when (filter) { 0 -> true; 1 -> it.lateDays > 0; 2 -> it.bucket == 2; 3 -> it.bucket == 3; 4 -> it.bucket == 4; else -> it.age >= 30 }) &&
            CustomerList.matches(it.customer, query)
    }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 26.dp)) {
        item { ScreenHeader("المتابعة", "حسابات الزبائن ومواعيد التسديد", Modifier.statusBarsPadding(), onBack = onBack) {
            if (state.access.can(com.bakir.makhzan.core.cloud.Perm.REMINDERS_MANAGE)) RoundIconButton(Ph.GearSix, "نصوص التذكير", onSettings)
        } }
        item {
            Column(Modifier.padding(horizontal = 18.dp).fillMaxWidth().clip(RoundedCornerShape(26.dp))
                .background(Brush.linearGradient(listOf(c.heroStart, c.heroEnd))).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("المبلغ المتأخر · ${all.count { it.lateDays > 0 }} حساب", color = Color.White.copy(alpha=.8f), style = MaterialTheme.typography.labelLarge)
                NumText(Display.num(all.fold(java.math.BigDecimal.ZERO) { sum, r -> sum + r.overdue }) + " د.ع",
                    color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("تجاوز المهلة" to all.count { it.lateDays > 0 },
                        "شهر" to all.count { it.bucket == 2 },
                        "شهران" to all.count { it.bucket == 3 }, "أكثر من شهرين" to all.count { it.bucket == 4 }).forEach { (label, count) ->
                        Column(Modifier.weight(1f).height(80.dp).clip(RoundedCornerShape(13.dp)).background(Color.White.copy(alpha=.12f)).padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Text(count.toString(), color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text(label, color = Color.White.copy(alpha=.85f), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
        item {
            Row(Modifier.padding(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterPill("المتابعة", !archived, { archived = false }, count = all.count { it.sent == null })
                FilterPill("المرسل إليهم", archived, { archived = true }, count = all.count { it.sent != null })
            }
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("الكل", "المهلة المتفق عليها", "شهر", "شهران", "أكثر من شهرين", "30 يوماً فأكثر").forEachIndexed { i, label -> FilterPill(label, filter == i, { filter = i }) }
            }
        }
        item { SearchField(query, { query = it }, "بحث عن زبون", Modifier.padding(horizontal = 18.dp)) }
        if (rows.isEmpty()) item { SurfaceCard(Modifier.padding(horizontal = 18.dp)) { EmptyState(Ph.CheckCircleFill, "لا توجد حسابات في هذه القائمة", "تتحدّث المتابعة عند تغيير الديون أو تسجيل الإرسال.") } }
        items(rows, key = { it.customer.id }) { r ->
            SurfaceCard(Modifier.padding(horizontal = 18.dp)) {
                Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CustomerAvatar(r.customer.category, r.customer.name, 48.dp)
                        Column(Modifier.weight(1f).pressable(onClick = { onCustomer(r.customer.id) })) {
                            Text(r.customer.name, color = c.ink, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(r.customer.phone.ifBlank { r.customer.phone2 }.ifBlank { "بدون هاتف" }, color = c.inkSoft, style = MaterialTheme.typography.bodySmall)
                            if (r.customer.category.isNotBlank()) Text(r.customer.category, color = c.inkFaint, style = MaterialTheme.typography.labelSmall)
                        }
                        Column(Modifier.size(60.dp).clip(CircleShape).background(if (r.lateDays > 0) c.negSoft else c.warnSoft), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Text(r.age.toString(), fontWeight = FontWeight.Bold, fontSize = 21.sp, color = if (r.lateDays > 0) c.neg else c.warn)
                            Text("يوم", fontSize = 11.sp, color = c.inkSoft)
                        }
                    }
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.surfaceAlt).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("الرصيد الحالي", color = c.inkSoft, style = MaterialTheme.typography.labelSmall)
                            Text(Display.num(r.balance) + " د.ع", color = c.ink, fontWeight = FontWeight.Bold)
                        }
                        Column(Modifier.weight(1f)) {
                            Text("المبلغ المتأخر", color = c.inkSoft, style = MaterialTheme.typography.labelSmall)
                            Text(Display.num(r.overdue) + " د.ع", color = c.neg, fontWeight = FontWeight.Bold)
                        }
                    }
                    Text(if (r.lateDays > 0) "تجاوز المهلة بـ ${r.lateDays} يوم" else "ضمن المهلة المتفق عليها", color = c.inkSoft, style = MaterialTheme.typography.bodySmall)
                    if (r.sent != null) Text("تم تأكيد الإرسال", color = c.sale, style = MaterialTheme.typography.labelMedium)
                    if (state.access.canSendReminders) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button({ onSend(r.customer, false, false) }, Modifier.weight(1f), contentPadding = PaddingValues(horizontal=5.dp)) { Text("تذكير") }
                            OutlinedButton({ onSend(r.customer, true, false) }, Modifier.weight(1f), contentPadding = PaddingValues(horizontal=5.dp)) { Text("الكشف") }
                            OutlinedButton({ onSend(r.customer, false, true) }, Modifier.weight(1f), contentPadding = PaddingValues(horizontal=5.dp)) { Text("SMS") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FollowUpTemplatesScreen(state: AppState, onBack: () -> Unit, onSave: (com.bakir.makhzan.core.cloud.ReminderSettings) -> Unit) {
    val cfg = state.me?.reminders ?: com.bakir.makhzan.core.cloud.ReminderSettings()
    val c = Mk.c
    val defaults = listOf(Messaging.DEFAULT_TEMPLATE,
        "السلام عليكم {name}، نرفق لكم كشف حسابكم لدى {shop}. الرصيد الحالي {amount} {currency}.",
        "السلام عليكم {name}، نذكّركم بأن مهلة التسديد تجاوزت {days} يوم. رصيدكم المستحق {amount} {currency} لدى {shop}. شكراً لكم.")
    val values = remember(cfg) { mutableStateListOf(cfg.template.ifBlank { defaults[0] }, cfg.statementTemplate.ifBlank { defaults[1] }, cfg.daysTemplate) }
    var selected by remember { mutableStateOf(0) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { ScreenHeader("نصوص التذكير", "تخصيص الرسالة قبل الإرسال", Modifier.statusBarsPadding(), onBack = onBack) }
        item { SurfaceCard(Modifier.padding(horizontal = 18.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("نماذج جاهزة", style = MaterialTheme.typography.titleMedium, color = c.ink)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("التذكير", "كشف الحساب", "تجاوز المهلة").forEachIndexed { index, label -> FilterPill(label,selected==index,{selected=index}) }
                }
                OutlinedButton({ values[selected] = defaults[selected] }, Modifier.fillMaxWidth()) { Text("استعادة النموذج الجاهز") }
                OutlinedTextField(values[selected], { values[selected] = it.take(970) }, Modifier.fillMaxWidth(), label = { Text("نص الرسالة") }, minLines = 5)
                Text("{name} الاسم، {amount} المبلغ، {currency} العملة، {shop} المخزن، {days} أيام التأخير — اترك نص المهلة فارغاً لاستخدام التذكير المعتاد.", style = MaterialTheme.typography.bodySmall, color = c.inkSoft)
                Button({
                    fun named(v:String) = if (v.isBlank() || "{name}" in v) v.trim() else "{name}،\n" + v.trim()
                    onSave(cfg.copy(template=named(values[0]),statementTemplate=named(values[1]),daysTemplate=named(values[2])))
                    onBack()
                }, Modifier.fillMaxWidth(), enabled = values[0].isNotBlank()) { Text("حفظ النصوص") }
            }
        } }
    }
}
