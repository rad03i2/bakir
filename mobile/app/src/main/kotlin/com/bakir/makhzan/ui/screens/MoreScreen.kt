package com.bakir.makhzan.ui.screens

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bakir.makhzan.presentation.AppState
import com.bakir.makhzan.presentation.SoundCue
import com.bakir.makhzan.presentation.SyncStatus
import com.bakir.makhzan.presentation.SyncUi
import com.bakir.makhzan.presentation.UpdateState
import com.bakir.makhzan.presentation.UpdateUi
import com.bakir.makhzan.ui.components.Ic
import com.bakir.makhzan.ui.components.IconTile
import com.bakir.makhzan.ui.components.NumText
import com.bakir.makhzan.ui.components.Pill
import com.bakir.makhzan.ui.components.LocalTapCue
import com.bakir.makhzan.ui.components.ScreenHeader
import com.bakir.makhzan.ui.components.SectionHeader
import com.bakir.makhzan.ui.components.SurfaceCard
import com.bakir.makhzan.ui.components.pressable
import com.bakir.makhzan.ui.sheets.OutlinedSheetButton
import com.bakir.makhzan.ui.sheets.PrimaryButton
import com.bakir.makhzan.ui.theme.Mk
import com.bakir.makhzan.ui.theme.Ph

class MoreActions(
    val onToggleSounds: (Boolean) -> Unit,
    val onSyncNow: () -> Unit,
    val onFullResync: () -> Unit,
    val onCheckUpdate: () -> Unit,
    val onInstallUpdate: () -> Unit,
    val onLogout: () -> Unit,
    val onOpenTransactions: () -> Unit,
    val onOpenTrucks: () -> Unit,
    val onOpenUsers: () -> Unit,
    val onOpenReminders: () -> Unit,
    val onBackgroundSettings: () -> Unit,
)

private val HPad = 18.dp

/**
 * «المزيد»: الحساب وحالة المزامنة، روابط الصفحات الثانوية (الحركات، التريلات، المستخدمون، التذكيرات)،
 * تحديث التطبيق، وتسجيل الخروج. لا تصدير ولا نسخ يدوي ولا بيانات محل: كل شيء سحابي ومزامَن تلقائياً.
 */
@Composable
fun MoreScreen(
    state: AppState,
    sync: SyncUi,
    update: UpdateUi,
    version: String,
    deviceCode: String,
    actions: MoreActions,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    soundsOn: Boolean = true,
) {
    val c = Mk.c
    val tapCue = LocalTapCue.current
    val me = state.me
    val acc = state.access
    LazyColumn(modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { ScreenHeader("المزيد", state.shopName, Modifier.statusBarsPadding()) }

        // الحساب
        item {
            SurfaceCard(Modifier.padding(horizontal = HPad)) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    IconTile(Ph.UserCircle, c.brand, c.brandSoft, size = 52.dp, radius = 17.dp, iconSize = 28.dp)
                    Column(Modifier.weight(1f)) {
                        Text(me?.fullName?.ifEmpty { null } ?: "حسابي", style = MaterialTheme.typography.titleMedium, color = c.ink)
                        Text(me?.email?.let { com.bakir.makhzan.presentation.Display.login(it) } ?: "", style = MaterialTheme.typography.bodySmall, color = c.inkSoft)
                    }
                    Pill(if (acc.isManager) "مدير" else "مشرف", if (acc.isManager) c.purchase else c.inkSoft, if (acc.isManager) c.purchaseSoft else c.surfaceAlt)
                }
            }
        }

        // المزامنة
        item {
            SurfaceCard(Modifier.padding(horizontal = HPad)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val (tint, soft) = when (sync.status) {
                            SyncStatus.Error -> c.neg to c.negSoft
                            SyncStatus.Offline -> c.warn to c.warnSoft
                            else -> if (sync.pending > 0) c.warn to c.warnSoft else c.sale to c.saleSoft
                        }
                        IconTile(
                            when (sync.status) { SyncStatus.Syncing -> Ph.ArrowsClockwise; SyncStatus.Offline -> Ph.CloudSlash; SyncStatus.Error -> Ph.WarningCircle; else -> if (sync.pending > 0) Ph.CloudArrowUp else Ph.CloudCheck },
                            tint, soft, size = 46.dp,
                        )
                        Column(Modifier.weight(1f)) {
                            Text("المزامنة السحابية", style = MaterialTheme.typography.titleSmall, color = c.ink)
                            Text(sync.statusText, style = MaterialTheme.typography.bodySmall, color = c.inkSoft)
                        }
                    }
                    Text("بياناتك محفوظة في السحابة وتتزامن تلقائياً بين كل الأجهزة. تعمل أيضاً دون إنترنت وتُرفع التعديلات عند عودته.", style = MaterialTheme.typography.bodySmall, color = c.inkSoft)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("آخر مزامنة", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = c.inkSoft)
                        NumText(sync.lastSyncText(), color = c.ink, style = MaterialTheme.typography.labelMedium)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(Modifier.weight(1f)) { PrimaryButton("مزامنة الآن", Ph.ArrowsClockwise, actions.onSyncNow) }
                        Column(Modifier.weight(1f)) { OutlinedSheetButton("مطابقة كاملة", Ph.CloudCheck, actions.onFullResync) }
                    }
                }
            }
        }

        // الصفحات الثانوية
        item {
            SurfaceCard(Modifier.padding(horizontal = HPad)) {
                val rows = buildList<Triple<String, Int, () -> Unit>> {
                    if (acc.canViewTransactions) add(Triple("الحركات", Ph.ArrowsLeftRight, actions.onOpenTransactions))
                    if (acc.canViewTrucks) add(Triple("التريلات", Ph.TruckTrailer, actions.onOpenTrucks))
                    if (acc.canSendReminders) add(Triple("تذكيرات الديون", Ph.Bell, actions.onOpenReminders))
                    if (acc.canManageUsers) add(Triple("المستخدمون والصلاحيات", Ph.UserGear, actions.onOpenUsers))
                }
                rows.forEachIndexed { i, (label, icon, click) ->
                    if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = c.outlineSoft)
                    NavRow(label, icon, click)
                }
                if (rows.isEmpty()) Text("لا صفحات إضافية لحسابك.", Modifier.padding(18.dp), color = c.inkSoft)
            }
        }

        // الإشعارات والعمل في الخلفية
        item {
            SurfaceCard(Modifier.padding(horizontal = HPad)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        IconTile(Ph.Bell, c.warn, c.warnSoft, size = 46.dp)
                        Column(Modifier.weight(1f)) {
                            Text("الإشعارات والعمل في الخلفية", style = MaterialTheme.typography.titleSmall, color = c.ink)
                            Text("تصلك إشعارات فورية بكل إضافة أو تعديل من المدراء والمشرفين والأجهزة الأخرى.", style = MaterialTheme.typography.bodySmall, color = c.inkSoft)
                        }
                    }
                    Text("لتصل الإشعارات والشاشة مغلقة: اسمح بالإشعارات، وأوقف توفير البطارية لهذا التطبيق.", style = MaterialTheme.typography.bodySmall, color = c.inkSoft)
                    OutlinedSheetButton("ضبط الإشعارات والبطارية", Ph.GearSix, actions.onBackgroundSettings)
                }
            }
        }

        // الأصوات
        item {
            SurfaceCard(Modifier.padding(horizontal = HPad)) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconTile(if (soundsOn) Ph.SpeakerHigh else Ph.SpeakerSlash, if (soundsOn) c.brand else c.inkSoft, if (soundsOn) c.brandSoft else c.surfaceAlt, size = 46.dp)
                    Column(Modifier.weight(1f)) {
                        Text("أصوات التطبيق", style = MaterialTheme.typography.titleSmall, color = c.ink)
                        Text("نقرات ونجاح العمليات والإضافة والإشعارات. تتبع مستوى صوت الهاتف وتصمت في الوضع الصامت.", style = MaterialTheme.typography.bodySmall, color = c.inkSoft)
                    }
                    Switch(
                        soundsOn,
                        { on ->
                            tapCue.next(if (on) SoundCue.On else SoundCue.Off)
                            actions.onToggleSounds(on)
                        },
                        colors = SwitchDefaults.colors(checkedTrackColor = c.brand),
                    )
                }
            }
        }

        // التحديث
        item { UpdateCard(update, version, actions, Modifier.padding(horizontal = HPad)) }

        // حول
        item {
            SurfaceCard(Modifier.padding(horizontal = HPad)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        IconTile(Ph.Info, c.inkSoft, c.surfaceAlt, size = 40.dp, radius = 13.dp, iconSize = 21.dp)
                        Text("عن التطبيق", style = MaterialTheme.typography.titleSmall, color = c.ink)
                    }
                    InfoRow("الإصدار", version)
                    InfoRow("رمز هذا الجهاز", deviceCode)
                    InfoRow("العملة", "${com.bakir.makhzan.core.model.Money.SYMBOL} (دينار عراقي)")
                }
            }
        }

        item {
            Column(Modifier.padding(horizontal = HPad)) {
                OutlinedSheetButton("تسجيل الخروج", Ph.SignOut, actions.onLogout)
                Text("تُمسح بيانات المحل من هذا الجهاز عند الخروج (تبقى محفوظة في السحابة).", Modifier.padding(top = 8.dp, start = 6.dp), style = MaterialTheme.typography.bodySmall, color = c.inkSoft)
            }
        }
    }
}

@Composable
private fun NavRow(label: String, @DrawableRes icon: Int, onClick: () -> Unit) {
    val c = Mk.c
    val shape = RoundedCornerShape(22.dp)
    Row(
        Modifier.fillMaxWidth().pressable(shape = shape, onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        IconTile(icon, c.brand, c.brandSoft, size = 42.dp, radius = 14.dp, iconSize = 22.dp)
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = c.ink)
        Ic(Ph.CaretLeft, size = 18.dp, tint = c.inkFaint)
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    val c = Mk.c
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = c.inkSoft)
        NumText(value, color = c.ink, style = MaterialTheme.typography.labelMedium)
    }
}

// ================================================================== تحديث التطبيق
@Composable
private fun UpdateCard(update: UpdateUi, version: String, actions: MoreActions, modifier: Modifier) {
    val c = Mk.c
    SurfaceCard(modifier) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IconTile(Ph.DownloadSimple, if (update.isAvailable) c.sale else c.brand, if (update.isAvailable) c.saleSoft else c.brandSoft, size = 46.dp)
                Column(Modifier.weight(1f)) {
                    Text("تحديث التطبيق", style = MaterialTheme.typography.titleSmall, color = c.ink)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("النسخة الحالية", style = MaterialTheme.typography.bodySmall, color = c.inkSoft)
                        NumText(version, color = c.inkSoft, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (update.message.isNotEmpty()) {
                Text(
                    update.message, style = MaterialTheme.typography.bodyMedium,
                    color = when (update.state) { UpdateState.Error -> c.neg; UpdateState.Available -> c.sale; else -> c.inkSoft }, fontWeight = FontWeight.Medium,
                )
            }
            if (update.isAvailable && update.notes.isNotBlank()) {
                Text(update.notes.lines().take(8).joinToString("\n"), style = MaterialTheme.typography.bodySmall, color = c.inkSoft)
            }
            if (update.isDownloading) {
                LinearProgressIndicator(progress = { update.progress.toFloat() }, Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)), color = c.brand, trackColor = c.surfaceAlt)
            }
            if (update.isAvailable) PrimaryButton("تنزيل وتثبيت ${update.latestVersion}", Ph.DownloadSimple, actions.onInstallUpdate, color = c.sale)
            if (!update.isBusy) OutlinedSheetButton(if (update.isAvailable) "إعادة البحث" else "البحث عن تحديث", Ph.ArrowsClockwise, actions.onCheckUpdate)
        }
    }
}
