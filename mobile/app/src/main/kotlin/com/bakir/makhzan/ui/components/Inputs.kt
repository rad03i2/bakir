package com.bakir.makhzan.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.bakir.makhzan.ui.theme.Mk
import com.bakir.makhzan.ui.theme.Motion

val DecimalKeyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal)

/**
 * حقل إدخال عصري: خلفية ناعمة بزوايا مستديرة، يظهر إطار بلون العلامة عند التركيز وأحمر عند الخطأ،
 * ورسالة الخطأ تحته. الحقول الرقمية تُكتب من اليسار لليمين.
 */
@Composable
fun MkField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    error: String? = null,
    keyboard: KeyboardOptions = KeyboardOptions.Default,
    @DrawableRes leading: Int? = null,
    readOnly: Boolean = false,
    placeholder: String? = null,
    suffix: String? = null,
    numeric: Boolean = false,
    visual: androidx.compose.ui.text.input.VisualTransformation = androidx.compose.ui.text.input.VisualTransformation.None,
    /** عنصر في نهاية الحقل (مثلاً عين إظهار كلمة المرور)؛ يتقدّم على [suffix]. */
    trailing: (@Composable () -> Unit)? = null,
    keyboardActions: androidx.compose.foundation.text.KeyboardActions = androidx.compose.foundation.text.KeyboardActions.Default,
) {
    val c = Mk.c
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(16.dp)
    val borderColor by animateColorAsState(
        when { error != null -> c.neg; focused -> c.brand; else -> Color.Transparent }, Motion.fast(), label = "fieldBorder",
    )
    Column(modifier.fillMaxWidth()) {
        TextField(
            value = value, onValueChange = onChange, readOnly = readOnly, singleLine = true, isError = error != null,
            modifier = Modifier.fillMaxWidth().clip(shape).border(1.5.dp, borderColor, shape),
            label = { Text(label) },
            placeholder = placeholder?.let { { Text(it) } },
            leadingIcon = leading?.let { { Ic(it, size = 20.dp, tint = if (focused) c.brand else c.inkSoft) } },
            trailingIcon = trailing ?: suffix?.let { { Text(it, color = c.inkFaint, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(end = 4.dp)) } },
            keyboardOptions = keyboard, keyboardActions = keyboardActions, interactionSource = source, shape = shape, visualTransformation = visual,
            textStyle = MaterialTheme.typography.bodyLarge.copy(
                textDirection = if (numeric) TextDirection.Ltr else TextDirection.Content,
                textAlign = if (numeric) TextAlign.Right else TextAlign.Unspecified,
            ),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = c.surfaceAlt, unfocusedContainerColor = c.surfaceAlt, errorContainerColor = c.negSoft, disabledContainerColor = c.surfaceAlt,
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, errorIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent,
                focusedTextColor = c.ink, unfocusedTextColor = c.ink, errorTextColor = c.ink, cursorColor = c.brand, errorCursorColor = c.neg,
                focusedLabelColor = c.brand, unfocusedLabelColor = c.inkSoft, errorLabelColor = c.neg,
                focusedPlaceholderColor = c.inkFaint, unfocusedPlaceholderColor = c.inkFaint,
            ),
        )
        if (error != null) {
            Text(error, color = c.neg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 6.dp, top = 5.dp))
        }
    }
}
