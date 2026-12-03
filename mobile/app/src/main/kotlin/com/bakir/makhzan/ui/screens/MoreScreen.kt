package com.bakir.makhzan.ui.screens

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bakir.makhzan.presentation.AppState
import com.bakir.makhzan.presentation.lastChangeText
import com.bakir.makhzan.ui.components.Ic
import com.bakir.makhzan.ui.components.IconTile
import com.bakir.makhzan.ui.components.MkField
import com.bakir.makhzan.ui.components.NumText
import com.bakir.makhzan.ui.components.Pill
import com.bakir.makhzan.ui.components.ScreenHeader
import com.bakir.makhzan.ui.components.SectionHeader
import com.bakir.makhzan.ui.components.SurfaceCard
import com.bakir.makhzan.ui.theme.Mk
import com.bakir.makhzan.ui.theme.Ph

class MoreActions(
    val onSaveSettings: (String, String) -> Unit,
    val onExportInventory: () -> Unit,
    val onExportTransactions: () -> Unit,
    val onBackup: () -> Unit,
    val onShareBackup: () -> Unit,
    val onImport: () -> Unit,
    val onLoadDemo: () -> Unit,
    val onReset: () -> Unit,
)

private val HPad = 18.dp

/** رقم النسخة الحقيقي من الحزمة (versionName في build.gradle.kts) — لا نص مكتوب باليد يتقادم. */
@Composable
private fun rememberAppVersion(): String {
    val context = LocalContext.current
    return remember(context) {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "0.3.0"
    }
}

@Composable
fun MoreScreen(state: AppState, dataPath: String, actions: MoreActions, modifier: Modifier = Modifier, version: String = rememberAppVersion(), listState: LazyListState = rememberLazyListState()) {
    val c = Mk.c
    var shop by rememberSaveable(state.db.settings.shopName) { mutableStateOf(state.db.settings.shopName) }
    var cur by rememberSaveable(state.db.settings.currency) { mutableStateOf(state.db.settings.currency) }
    val isEmpty = state.activeProducts.isEmpty()
    val changed = shop.trim() != state.db.settings.shopName || cur.trim() != state.db.settings.currency

    LazyColumn(modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { ScreenHeader("المزيد", "الإعدادات والنسخ الاحتياطي والمزامنة", Modifier.statusBarsPadding()) }

        item {
            SurfaceCard(Modifier.padding(horizontal = HPad)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        IconTile(Ph.StorefrontFill, c.brand, c.brandSoft, size = 46.dp, radius = 15.dp)
                        Column {
                            Text("بيانات المحل", style = MaterialTheme.typography.titleMedium, color = c.ink)
                            Text("الاسم ورمز العملة يظهران في كل الشاشات", style = MaterialTheme.typography.bodySmall, color = c.inkSoft)
                        }
                    }
                    MkField(shop, { shop = it }, "اسم المحل / المخزن", leading = Ph.Storefront)
                    MkField(cur, { if (it.length <= 8) cur = it }, "رمز العملة", leading = Ph.CurrencyCircleDollar)
                    Button(
                        onClick = { actions.onSaveSettings(shop, cur) }, enabled = changed, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                        contentPadding = PaddingValues(vertical = 14.dp),
                    ) { Text("حفظ التغييرات", fontWeight = FontWeight.Bold) }
                }
            }
        }

        item {
            Group("التصدير والنسخ الاحتياطي") {
                SettingRow(Ph.FileCsv, "جدول المخزن (Excel)", "ملف CSV يفتح في إكسل بالعربية", c.sale, c.saleSoft, actions.onExportInventory)
                Divider()
                SettingRow(Ph.FileCsv, "الحركات (Excel)", "كل عمليات الشراء والبيع", c.sale, c.saleSoft, actions.onExportTransactions)
                Divider()
                SettingRow(Ph.FloppyDisk, "نسخة احتياطية كاملة", "ملف JSON بكل بياناتك في التنزيلات", c.brand, c.brandSoft, actions.onBackup)
                Divider()
                SettingRow(Ph.ShareNetwork, "مشاركة النسخة", "أرسلها عبر واتساب أو البريد", c.purchase, c.purchaseSoft, actions.onShareBackup)
            }
        }

        item {
            SurfaceCard(Modifier.padding(horizontal = HPad)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        IconTile(Ph.Devices, c.purchase, c.purchaseSoft, size = 46.dp, radius = 15.dp)
                        Column {
                            Text("المزامنة بين الأجهزة", style = MaterialTheme.typography.titleMedium, color = c.ink)
                            Text("هاتفك وحاسوبك ببيانات واحدة", style = MaterialTheme.typography.bodySmall, color = c.inkSoft)
                        }
                    }
                    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.brandSoft).padding(14.dp)) {
                        Text(
                            "المزامنة التلقائية عبر الإنترنت ستُضاف قريباً. حالياً: صدّر نسخة احتياطية من أحد الجهازين ثم ادمجها في الآخر — يُدمج الأحدث ولا يضيع شيء.",
                            color = c.onBrandSoft, style = MaterialTheme.typography.bodySmall.copy(lineHeight = 21.sp), fontWeight = FontWeight.Medium,
                        )
                    }
                    Button(onClick = actions.onImport, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), contentPadding = PaddingValues(vertical = 14.dp)) {
                        Ic(Ph.ArrowsClockwise, size = 20.dp, tint = Color.White); Spacer(Modifier.width(8.dp)); Text("دمج نسخة من جهاز آخر", fontWeight = FontWeight.Bold)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill("آخر تعديل: ${com.bakir.makhzan.presentation.Display.ltr(lastChangeText(state.db))}", c.inkSoft, c.surfaceAlt)
                        Pill("الجهاز: ${com.bakir.makhzan.presentation.Display.ltr(state.db.deviceId.take(8))}", c.inkSoft, c.surfaceAlt)
                    }
                }
            }
        }

        item {
            Group("البيانات") {
                if (isEmpty) {
                    SettingRow(Ph.SparkleFill, "تحميل بيانات تجريبية", "من نموذج الإكسل لتجربة التطبيق", c.warn, c.warnSoft, actions.onLoadDemo)
                    Divider()
                }
                SettingRow(Ph.Trash, "مسح كل بيانات هذا الجهاز", "لا يمكن التراجع — خذ نسخة احتياطية أولاً", c.neg, c.negSoft, actions.onReset, danger = true)
            }
        }

        item {
            SurfaceCard(Modifier.padding(horizontal = HPad)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    InfoLine("النسخة", version)
                    InfoLine("المنصة", "تطبيق أندرويد", numeric = false)
                    InfoLine("ملف البيانات", dataPath, small = true)
                }
            }
        }
    }
}

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.padding(horizontal = HPad), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeader(title)
        SurfaceCard(content = content)
    }
}

@Composable
private fun Divider() = HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = Mk.c.outlineSoft)

@Composable
private fun SettingRow(@DrawableRes icon: Int, title: String, subtitle: String, tint: Color, soft: Color, onClick: () -> Unit, danger: Boolean = false) {
    val c = Mk.c
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        IconTile(icon, tint, soft, size = 44.dp)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = if (danger) c.neg else c.ink)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.inkSoft)
        }
        Ic(Ph.CaretLeft, size = 18.dp, tint = c.inkFaint)
    }
}

@Composable
private fun InfoLine(label: String, value: String, small: Boolean = false, numeric: Boolean = true) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(label, color = Mk.c.inkSoft, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.width(12.dp))
        val st = if (small) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodyMedium
        if (numeric) NumText(value, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, color = Mk.c.ink, style = st, textAlign = TextAlign.Right)
        else Text(value, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, color = Mk.c.ink, style = st, textAlign = TextAlign.Left)
    }
}
