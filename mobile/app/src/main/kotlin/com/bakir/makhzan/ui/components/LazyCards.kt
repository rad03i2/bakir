package com.bakir.makhzan.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bakir.makhzan.ui.theme.Mk

/**
 * «بطاقة» بصفوف كثيرة بلا تجميد: كل صف عنصر Lazy مستقل يُركَّب عند ظهوره فقط. كانت البطاقة كلها عنصراً واحداً (Column)
 * فيُركَّب كل ما فيها دفعة واحدة؛ كشف حساب زبون بمئات القيود أو يوم بعشرات الحركات كان يجمّد الشاشة لحظة فتحها.
 * الصف الأول يرسم الزاويتين العلويتين والأخير السفليتين وحدّ الجانبين لكل صف، فيبدو المجموع بطاقة واحدة مطابقة لـ [SurfaceCard].
 * مهم: القائمة التي تستعملها يجب ألا يكون لها تباعد بين العناصر (Arrangement.Top) وإلا ظهرت فجوات بين الصفوف؛ أعطِ التباعد
 * للعناصر الأخرى بـ padding، و[bottomGap] بعد الصف الأخير.
 */
fun <T> LazyListScope.cardRows(
    rows: List<T>,
    key: (T) -> Any,
    modifier: Modifier = Modifier.padding(horizontal = 18.dp),
    bottomGap: Dp = 0.dp,
    content: @Composable (T) -> Unit,
) {
    itemsIndexed(rows, key = { _, r -> key(r) }) { i, r ->
        val last = i == rows.lastIndex
        CardSlice(first = i == 0, last = last, modifier = modifier.padding(bottom = if (last) bottomGap else 0.dp)) {
            if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = Mk.c.outlineSoft)
            content(r)
        }
    }
}

@Composable
private fun CardSlice(first: Boolean, last: Boolean, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    val c = Mk.c
    val radius = 24.dp
    val shape = RoundedCornerShape(
        topStart = if (first) radius else 0.dp, topEnd = if (first) radius else 0.dp,
        bottomStart = if (last) radius else 0.dp, bottomEnd = if (last) radius else 0.dp,
    )
    val line = c.outlineSoft
    Column(
        modifier.fillMaxWidth().clip(shape).background(c.surface).drawBehind {
            val sw = 1.dp.toPx()
            val half = sw / 2f
            val r = radius.toPx()
            val w = size.width
            val h = size.height
            val top = if (first) r else 0f
            val bottom = if (last) r else 0f
            // الجانبان لكل صف
            drawLine(line, Offset(half, top), Offset(half, h - bottom), sw)
            drawLine(line, Offset(w - half, top), Offset(w - half, h - bottom), sw)
            if (first) {
                val p = Path().apply {
                    moveTo(half, r)
                    arcTo(Rect(half, half, 2 * r - half, 2 * r - half), 180f, 90f, false)
                    lineTo(w - r, half)
                    arcTo(Rect(w - 2 * r + half, half, w - half, 2 * r - half), 270f, 90f, false)
                }
                drawPath(p, line, style = Stroke(sw))
            }
            if (last) {
                val p = Path().apply {
                    moveTo(w - half, h - r)
                    arcTo(Rect(w - 2 * r + half, h - 2 * r + half, w - half, h - half), 0f, 90f, false)
                    lineTo(r, h - half)
                    arcTo(Rect(half, h - 2 * r + half, 2 * r - half, h - half), 90f, 90f, false)
                }
                drawPath(p, line, style = Stroke(sw))
            }
        },
        content = content,
    )
}
