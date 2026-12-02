package com.bakir.makhzan.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bakir.makhzan.presentation.StockSlice
import com.bakir.makhzan.presentation.WeekActivity
import com.bakir.makhzan.ui.theme.Mk
import com.bakir.makhzan.ui.theme.Motion

/** أعمدة نشاط آخر 7 أيام: شراء (نيلي) وبيع (أخضر) لكل يوم، وتنمو من الصفر عند الظهور. */
@Composable
fun WeekBars(week: WeekActivity, modifier: Modifier = Modifier, chartHeight: Dp = 132.dp) {
    val c = Mk.c
    var go by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { go = true }
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        week.days.forEachIndexed { i, d ->
            val today = i == week.days.lastIndex
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().height(chartHeight), contentAlignment = Alignment.BottomCenter) {
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.fillMaxHeight()) {
                        Bar(week.ratio(d.purchases), c.purchase, go)
                        Bar(week.ratio(d.sales), c.sale, go)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    d.label, fontSize = 10.5.sp, maxLines = 1,
                    color = if (today) c.ink else c.inkFaint, fontWeight = if (today) FontWeight.Bold else FontWeight.Normal,
                )
            }
        }
    }
}

@Composable
private fun Bar(ratio: Float, color: androidx.compose.ui.graphics.Color, go: Boolean) {
    val h by animateFloatAsState(if (go) ratio else 0f, Motion.slow(), label = "bar")
    val c = Mk.c
    if (ratio <= 0f) {
        // يوم بلا حركة: نقطة خافتة بدل فراغ
        Box(Modifier.width(11.dp).fillMaxHeight(), contentAlignment = Alignment.BottomCenter) {
            Box(Modifier.width(11.dp).height(4.dp).clip(RoundedCornerShape(50)).background(c.outlineSoft))
        }
    } else {
        Box(Modifier.width(11.dp).fillMaxHeight(h.coerceAtLeast(0.03f)).clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 2.dp, bottomEnd = 2.dp)).background(color))
    }
}

/** دونات توزيع قيمة المخزون: تُرسم بتقدّم متدرّج عند الظهور، ويمكن وضع محتوى في وسطها. */
@Composable
fun DonutChart(slices: List<StockSlice>, modifier: Modifier = Modifier, size: Dp = 132.dp, stroke: Dp = 18.dp, center: @Composable () -> Unit = {}) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(slices) {
        progress.snapTo(0f)
        progress.animateTo(1f, Motion.slow())
    }
    val track = Mk.c.surfaceAlt
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val sw = stroke.toPx()
            val arc = Size(this.size.width - sw, this.size.height - sw)
            val topLeft = Offset(sw / 2, sw / 2)
            drawArc(color = track, startAngle = 0f, sweepAngle = 360f, useCenter = false, topLeft = topLeft, size = arc, style = Stroke(sw))
            var start = -90f
            val gap = if (slices.size > 1) 2.2f else 0f
            for (s in slices) {
                val sweep = 360f * s.fraction * progress.value
                if (sweep > 0f) {
                    drawArc(
                        color = hexColor(s.color), startAngle = start + gap / 2, sweepAngle = (sweep - gap).coerceAtLeast(0.5f),
                        useCenter = false, topLeft = topLeft, size = arc, style = Stroke(sw),
                    )
                }
                start += sweep
            }
        }
        center()
    }
}
