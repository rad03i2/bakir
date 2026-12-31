package com.bakir.makhzan.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.nativeCanvas
import com.bakir.makhzan.R
import com.bakir.makhzan.presentation.ProductCatalog
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.LocalIndication
import com.bakir.makhzan.presentation.Display
import com.bakir.makhzan.presentation.SoundCue
import com.bakir.makhzan.ui.theme.Mk
import com.bakir.makhzan.ui.theme.Motion
import com.bakir.makhzan.ui.theme.Ph
import java.math.BigDecimal

// ---------------------------------------------------------------- أيقونات
/** أيقونة Phosphor بحجم موحّد ولون من المحيط. */
@Composable
fun Ic(@DrawableRes id: Int, modifier: Modifier = Modifier, size: Dp = 22.dp, tint: Color = LocalContentColor.current, description: String? = null) {
    Icon(painterResource(id), description, modifier.size(size), tint)
}

/** مربع أيقونة ملوّن (يُستعمل للعناوين والإجراءات والحركات). */
@Composable
fun IconTile(@DrawableRes icon: Int, tint: Color, bg: Color, modifier: Modifier = Modifier, size: Dp = 44.dp, radius: Dp = 14.dp, iconSize: Dp = 22.dp) {
    Box(modifier.size(size).clip(RoundedCornerShape(radius)).background(bg), contentAlignment = Alignment.Center) {
        Ic(icon, size = iconSize, tint = tint)
    }
}

// ---------------------------------------------------------------- تفاعل
/** ضغط بتصغير نابض خفيف + تموّج، وملء الشكل المقصوص. */
fun Modifier.pressable(shape: Shape? = null, enabled: Boolean = true, haptic: Boolean = false, onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, Motion.snappy(), label = "press")
    val feedback = LocalHapticFeedback.current
    this.graphicsLayer { scaleX = scale; scaleY = scale }
        .then(if (shape != null) Modifier.clip(shape) else Modifier)
        .clickable(interactionSource = source, indication = LocalIndication.current, enabled = enabled) {
            if (haptic) feedback.performHapticFeedback(HapticFeedbackType.LongPress)
            onClick()
        }
}

// ---------------------------------------------------------------- بطاقات
@Composable
fun SurfaceCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    onClick: (() -> Unit)? = null,
    containerColor: Color = Mk.c.surface,
    content: @Composable ColumnScope.() -> Unit,
) {
    val base = modifier.fillMaxWidth().clip(shape).background(containerColor).border(1.dp, Mk.c.outlineSoft, shape)
    Column(if (onClick != null) base.pressable(shape = shape, onClick = onClick) else base, content = content)
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, count: Int? = null, action: String? = null, onAction: () -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = Mk.c.ink)
        if (count != null) {
            Spacer(Modifier.width(8.dp))
            Pill(Display.num(BigDecimal(count)), Mk.c.inkSoft, Mk.c.surfaceAlt)
        }
        Spacer(Modifier.weight(1f))
        if (action != null) {
            Text(
                action, Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onAction).padding(horizontal = 10.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelLarge, color = Mk.c.brand,
            )
        }
    }
}

// ---------------------------------------------------------------- شارات
@Composable
fun Pill(text: String, fg: Color, bg: Color, modifier: Modifier = Modifier, dot: Boolean = false) {
    Row(
        modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 10.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (dot) Box(Modifier.size(6.dp).clip(CircleShape).background(fg))
        Text(text, color = fg, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
fun Dot(color: Color, size: Dp = 10.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(color))
}

// ---------------------------------------------------------------- نصوص وأرقام
/** الأرقام دائماً من اليسار لليمين كي لا تنقلب إشارة السالب في سياق RTL. */
@Composable
fun NumText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null,
    fontSize: TextUnit = TextUnit.Unspecified,
    textAlign: TextAlign = TextAlign.Left,
) {
    Text(
        text, modifier, color = color, fontSize = fontSize, fontWeight = fontWeight, textAlign = textAlign,
        style = style.copy(textDirection = TextDirection.Ltr), maxLines = 1, overflow = TextOverflow.Clip,
    )
}

// ---------------------------------------------------------------- صورة رمزية للمنتج
@Composable
fun ProductAvatar(initial: String, colorHex: String, modifier: Modifier = Modifier, size: Dp = 48.dp, productName: String? = null) {
    val base = hexColor(colorHex)
    val c = Mk.c
    val fg = if (c.dark) lerp(base, Color.White, 0.25f) else lerp(base, Color.Black, 0.32f)
    Box(
        modifier.size(size).clip(RoundedCornerShape(size * 0.3f)).background(base.copy(alpha = if (c.dark) 0.22f else 0.20f)),
        contentAlignment = Alignment.Center,
    ) {
        val photo = remember(productName) { productName?.let(ProductCatalog::photo) }
        if (photo == null) {
            Text(initial, color = fg, fontSize = (size.value * 0.42f).sp, fontWeight = FontWeight.Bold)
        } else {
            val painter = painterResource(productImage(photo.key))
            Image(painter, contentDescription = null, modifier = Modifier.size(size * 0.92f))
            if (photo.number.isNotEmpty()) {
                val paint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xff073752.toInt()
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    textAlign = android.graphics.Paint.Align.CENTER
                } }
                Canvas(Modifier.fillMaxSize()) {
                    val h = this.size.height * 0.92f
                    val width = h * painter.intrinsicSize.width / painter.intrinsicSize.height
                    val y = center.y + h * when (photo.key) {
                        "mini" -> 0.15f
                        "short", "glasswater", "handle" -> 0.09f
                        "spiral" -> -0.03f
                        "family" -> -0.07f
                        else -> 0f
                    }
                    val canvas = drawContext.canvas.nativeCanvas
                    paint.textSize = h * 0.23f
                    paint.textSize *= minOf(1f, width * 0.86f / paint.measureText(photo.number))
                    paint.setShadowLayer(h * 0.04f, 0f, 0f, android.graphics.Color.WHITE)
                    canvas.drawText(photo.number, center.x, y + h * 0.01f, paint)
                    paint.textSize = h * 0.16f
                    canvas.drawText(photo.unit, center.x, y + h * 0.16f, paint)
                }
            }
        }
    }
}

@DrawableRes
private fun productImage(key: String): Int = when (key) {
    "mini" -> R.drawable.drink_mini
    "short" -> R.drawable.drink_short
    "spiral" -> R.drawable.drink_spiral
    "classic" -> R.drawable.drink_classic
    "family" -> R.drawable.drink_family
    "handle" -> R.drawable.drink_handle
    "cooler" -> R.drawable.drink_cooler
    "cup" -> R.drawable.drink_cup
    "cola" -> R.drawable.drink_cola
    "pepsi" -> R.drawable.drink_pepsi
    "orange" -> R.drawable.drink_orange
    "lime" -> R.drawable.drink_lime
    "redcan" -> R.drawable.drink_redcan
    "bluecan" -> R.drawable.drink_bluecan
    "orangecan" -> R.drawable.drink_orangecan
    "greencan" -> R.drawable.drink_greencan
    "glasscola" -> R.drawable.drink_glasscola
    "glasswater" -> R.drawable.drink_glasswater
    "juice" -> R.drawable.drink_juice
    "glasslime" -> R.drawable.drink_glasslime
    else -> R.drawable.drink_classic
}

/** "#rrggbb" ← Color (رمادي عند الخطأ). */
fun hexColor(hex: String): Color = try {
    Color(android.graphics.Color.parseColor(hex))
} catch (_: IllegalArgumentException) {
    Color.Gray
}

// ---------------------------------------------------------------- شريط مستوى
@Composable
fun LevelBar(fraction: Float, color: Color, modifier: Modifier = Modifier, height: Dp = 8.dp, track: Color = Mk.c.surfaceAlt) {
    // بلا أنيميشن: كل صف في قائمة المخزن يحوي شريطاً، وتحريكها كان يعيد التركيب كل إطار أثناء التمرير
    Box(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(50)).background(track)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().clip(RoundedCornerShape(50)).background(color))
    }
}

// ---------------------------------------------------------------- مفتاح مقسّم بمؤشر منزلق
@Composable
fun <T> SegmentedControl(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    thumbColor: ((T) -> Color)? = null,
    thumbContent: ((T) -> Color)? = null,
) {
    val c = Mk.c
    val tapCue = LocalTapCue.current
    val index = options.indexOfFirst { it.first == selected }.coerceAtLeast(0)
    BoxWithConstraints(modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(16.dp)).background(c.surfaceAlt).padding(4.dp)) {
        val segment = maxWidth / options.size
        val x by animateDpAsState(segment * index, Motion.snappy(), label = "thumb")
        val thumb by animateColorAsState(thumbColor?.invoke(selected) ?: c.brand, Motion.normal(), label = "thumbColor")
        Box(Modifier.offset(x = x).width(segment).fillMaxHeight().clip(RoundedCornerShape(12.dp)).background(thumb))
        Row(Modifier.fillMaxSize()) {
            options.forEachIndexed { i, (value, label) ->
                val on = i == index
                val fg by animateColorAsState(if (on) (thumbContent?.invoke(selected) ?: Color.White) else c.inkSoft, Motion.fast(), label = "segText")
                Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(12.dp)).clickable { tapCue.next(SoundCue.Select); onSelect(value) }, contentAlignment = Alignment.Center) {
                    Text(label, color = fg, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- أقراص الفلترة
@Composable
fun FilterPill(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, count: Int? = null) {
    val c = Mk.c
    val tapCue = LocalTapCue.current
    val bg by animateColorAsState(if (selected) c.brand else c.surface, Motion.fast(), label = "pillBg")
    val fg by animateColorAsState(if (selected) (if (c.dark) Color(0xFF04201C) else Color.White) else c.inkSoft, Motion.fast(), label = "pillFg")
    val shape = RoundedCornerShape(50)
    Row(
        modifier.clip(shape).background(bg).border(1.dp, if (selected) Color.Transparent else c.outline, shape)
            .clickable { tapCue.next(SoundCue.Select); onClick() }.padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(label, color = fg, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
        if (count != null) {
            Text(
                Display.num(BigDecimal(count)), color = fg.copy(alpha = 0.75f), style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

// ---------------------------------------------------------------- حقل بحث
@Composable
fun SearchField(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier) {
    val c = Mk.c
    val shape = RoundedCornerShape(16.dp)
    BasicTextField(
        value = value, onValueChange = onChange, singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = c.ink),
        cursorBrush = SolidColor(c.brand),
        modifier = modifier.fillMaxWidth(),
        decorationBox = { inner ->
            Row(
                Modifier.fillMaxWidth().height(50.dp).clip(shape).background(c.surface).border(1.dp, c.outlineSoft, shape).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Ic(Ph.MagnifyingGlass, size = 20.dp, tint = c.inkFaint)
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text(hint, color = c.inkFaint, style = MaterialTheme.typography.bodyMedium)
                    inner()
                }
                if (value.isNotEmpty()) {
                    Box(Modifier.size(24.dp).clip(CircleShape).background(c.surfaceAlt).clickable { onChange("") }, contentAlignment = Alignment.Center) {
                        Ic(Ph.X, size = 14.dp, tint = c.inkSoft)
                    }
                }
            }
        },
    )
}

// ---------------------------------------------------------------- حالة فارغة
@Composable
fun EmptyState(@DrawableRes icon: Int, title: String, text: String, modifier: Modifier = Modifier, actions: @Composable () -> Unit = {}) {
    val c = Mk.c
    Column(
        modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(84.dp).clip(CircleShape).background(c.brandSoft), contentAlignment = Alignment.Center) {
            Ic(icon, size = 40.dp, tint = c.brand)
        }
        Spacer(Modifier.height(6.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, color = c.ink, textAlign = TextAlign.Center)
        Text(text, color = c.inkSoft, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        actions()
    }
}

/** رأس شاشة موحّد: عنوان + عنوان فرعي + إجراءات. */
@Composable
fun ScreenHeader(title: String, subtitle: String?, modifier: Modifier = Modifier, onBack: (() -> Unit)? = null, actions: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            RoundIconButton(Ph.ArrowRight, "رجوع", onBack)
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineMedium, color = Mk.c.ink)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Mk.c.inkSoft)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { actions() }
    }
}

/** زر أيقونة دائري بإطار خفيف. */
@Composable
fun RoundIconButton(@DrawableRes icon: Int, description: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = Mk.c.ink, bg: Color = Mk.c.surface) {
    Box(
        modifier.size(44.dp).clip(CircleShape).background(bg).border(1.dp, Mk.c.outlineSoft, CircleShape).pressable(shape = CircleShape, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Ic(icon, size = 21.dp, tint = tint, description = description) }
}

/** كل ما سبق يستعمل نفس الحدود؛ هذا الثابت للأقسام التي تحتاج حدّاً مخصصاً. */
val CardBorder: BorderStroke @Composable get() = BorderStroke(1.dp, Mk.c.outlineSoft)

