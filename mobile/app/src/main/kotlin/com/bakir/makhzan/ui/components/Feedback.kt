package com.bakir.makhzan.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bakir.makhzan.ui.theme.Mk
import com.bakir.makhzan.ui.theme.Ph

/** محتوى الـ Snackbar: رسالة + نوع (نجاح/خطأ). */
class ToastVisuals(override val message: String, val isError: Boolean) : SnackbarVisuals {
    override val actionLabel: String? = null
    override val withDismissAction: Boolean = false
    override val duration: SnackbarDuration = SnackbarDuration.Short
}

/** إشعار عائم بأيقونة: أخضر للنجاح، أحمر للخطأ. */
@Composable
fun MkToast(data: SnackbarData) {
    val c = Mk.c
    val err = (data.visuals as? ToastVisuals)?.isError == true
    val shape = RoundedCornerShape(18.dp)
    val bg = if (err) c.neg else if (c.dark) c.surfaceAlt else c.ink
    Row(
        Modifier.padding(horizontal = 18.dp, vertical = 6.dp).shadow(10.dp, shape).clip(shape).background(bg).padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Ic(if (err) Ph.WarningCircleFill else Ph.CheckCircleFill, size = 22.dp, tint = if (err) Color.White else c.sale)
        Text(data.visuals.message, color = if (c.dark && !err) c.ink else Color.White, fontWeight = FontWeight.SemiBold, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium)
    }
}
