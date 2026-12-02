package com.bakir.makhzan.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bakir.makhzan.ui.theme.Mk
import com.bakir.makhzan.ui.theme.Motion
import com.bakir.makhzan.ui.theme.Ph

data class NavTab(val label: String, @param:DrawableRes val icon: Int, @param:DrawableRes val iconFill: Int)

/**
 * شريط تنقل عائم بأربع تبويبات وزر «+» مركزي كبير (إضافة سريعة).
 * التبويب المحدد: أيقونة ممتلئة داخل قرص مموّه بلون العلامة. الزر المركزي يدور 45° عند فتح قائمة الإضافة.
 */
@Composable
fun MkBottomBar(tabs: List<NavTab>, selected: Int, onSelect: (Int) -> Unit, onAdd: () -> Unit, addOpen: Boolean, modifier: Modifier = Modifier) {
    val c = Mk.c
    val shape = RoundedCornerShape(30.dp)
    Box(modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp)) {
        Surface(
            shape = shape, color = c.surface, border = BorderStroke(1.dp, c.outlineSoft), shadowElevation = 12.dp,
            modifier = Modifier.fillMaxWidth().height(70.dp),
        ) {
            Row(Modifier.fillMaxSize().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                // الترتيب RTL: الأول يمين الشاشة. [الرئيسية] [المخزن] (+) [الحركات] [المزيد]
                tabs.take(2).forEachIndexed { i, t -> NavSlot(t, selected == i, { onSelect(i) }, Modifier.weight(1f)) }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { AddButton(onAdd, addOpen) }
                tabs.drop(2).forEachIndexed { i, t -> NavSlot(t, selected == i + 2, { onSelect(i + 2) }, Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun NavSlot(tab: NavTab, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val c = Mk.c
    val haptic = LocalHapticFeedback.current
    val pill by animateColorAsState(if (selected) c.brandSoft else Color.Transparent, Motion.normal(), label = "navPill")
    val tint by animateColorAsState(if (selected) c.brand else c.inkFaint, Motion.normal(), label = "navTint")
    Column(
        modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
            if (!selected) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onClick()
        },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.width(54.dp).height(30.dp).clip(RoundedCornerShape(50)).background(pill), contentAlignment = Alignment.Center) {
            Ic(if (selected) tab.iconFill else tab.icon, size = 23.dp, tint = tint)
        }
        Text(tab.label, color = tint, fontSize = 11.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun AddButton(onClick: () -> Unit, open: Boolean) {
    val c = Mk.c
    val rotation by animateFloatAsState(if (open) 45f else 0f, Motion.snappy(), label = "plusRot")
    val haptic = LocalHapticFeedback.current
    Box(
        Modifier.size(56.dp)
            .shadow(10.dp, CircleShape, ambientColor = c.brand, spotColor = c.brand)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(c.heroMid, c.heroEnd)))
            .clickable { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Ic(Ph.Plus, Modifier.rotate(rotation), size = 28.dp, tint = Color.White, description = "إضافة")
    }
}
