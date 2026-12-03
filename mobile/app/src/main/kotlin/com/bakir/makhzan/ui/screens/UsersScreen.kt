package com.bakir.makhzan.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bakir.makhzan.UsersUi
import com.bakir.makhzan.presentation.UserItem
import com.bakir.makhzan.ui.components.EmptyState
import com.bakir.makhzan.ui.components.Ic
import com.bakir.makhzan.ui.components.Pill
import com.bakir.makhzan.ui.components.ProductAvatar
import com.bakir.makhzan.ui.components.RoundIconButton
import com.bakir.makhzan.ui.components.ScreenHeader
import com.bakir.makhzan.ui.components.SurfaceCard
import com.bakir.makhzan.ui.theme.Mk
import com.bakir.makhzan.ui.theme.Ph

class UsersActions(
    val onBack: () -> Unit,
    val onNew: () -> Unit,
    val onRefresh: () -> Unit,
    val onEdit: (UserItem) -> Unit,
    val onPassword: (UserItem) -> Unit,
    val onToggle: (UserItem) -> Unit,
)

// ================================================================== إدارة المستخدمين (للمدير)
@Composable
fun UsersScreen(ui: UsersUi, actions: UsersActions, modifier: Modifier = Modifier, listState: LazyListState = rememberLazyListState()) {
    val c = Mk.c
    LazyColumn(modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            ScreenHeader("المستخدمون", "مديرون ومشرفون بصلاحيات", Modifier.statusBarsPadding(), onBack = actions.onBack) {
                RoundIconButton(Ph.ArrowsClockwise, "تحديث", actions.onRefresh)
                RoundIconButton(Ph.UserPlus, "مستخدم جديد", actions.onNew, tint = Color.White, bg = c.brand)
            }
        }
        ui.error?.let {
            item {
                Row(Modifier.padding(horizontal = 18.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.negSoft).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Ic(Ph.WarningCircle, size = 20.dp, tint = c.neg)
                    Text(it, Modifier.padding(start = 10.dp), color = c.ink, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (ui.loaded && ui.items.isEmpty()) item { SurfaceCard(Modifier.padding(horizontal = 18.dp)) { EmptyState(Ph.UsersFill, "لا مستخدمين", "أنشئ مشرفاً أو مديراً ثانياً.") } }
        items(ui.items, key = { it.model.id }) { u -> UserCard(u, actions, Modifier.padding(horizontal = 18.dp)) }
    }
}

@Composable
private fun UserCard(u: UserItem, actions: UsersActions, modifier: Modifier) {
    val c = Mk.c
    SurfaceCard(modifier) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ProductAvatar(u.initial, if (u.isManager) "#4f46e5" else "#0f766e", size = 48.dp)
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(u.name, style = MaterialTheme.typography.titleMedium, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        Pill(if (u.isManager) "مدير" else u.presetText, if (u.isManager) c.purchase else c.inkSoft, if (u.isManager) c.purchaseSoft else c.surfaceAlt)
                    }
                    Text(u.login, style = MaterialTheme.typography.bodySmall, color = c.inkSoft, maxLines = 1)
                    Text(listOf(u.lastSeen, u.devicesText).filter { it.isNotEmpty() }.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = c.inkFaint)
                }
                Pill(u.statusText, if (u.active) c.sale else c.neg, if (u.active) c.saleSoft else c.negSoft, dot = true)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                SmallTextButton("الصلاحيات", Ph.UserGear, Modifier.weight(1f)) { actions.onEdit(u) }
                SmallTextButton("كلمة المرور", Ph.Key, Modifier.weight(1f)) { actions.onPassword(u) }
                if (u.canToggle) SmallTextButton(u.toggleText, if (u.active) Ph.XCircle else Ph.CheckCircle, Modifier.weight(1f), danger = u.active) { actions.onToggle(u) }
            }
        }
    }
}

@Composable
private fun SmallTextButton(text: String, icon: Int, modifier: Modifier, danger: Boolean = false, onClick: () -> Unit) {
    val c = Mk.c
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier.clip(shape).background(if (danger) c.negSoft else c.surfaceAlt).clickable(onClick = onClick).padding(vertical = 11.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        Ic(icon, size = 18.dp, tint = if (danger) c.neg else c.ink)
        Text(" $text", color = if (danger) c.neg else c.ink, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}
