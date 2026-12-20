package com.bakir.makhzan.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bakir.makhzan.R
import com.bakir.makhzan.ui.theme.Mk

internal fun customerIcon(category: String, name: String): Int {
    fun iconFor(text: String): Int? {
        fun has(vararg words: String) = words.any { text.contains(it, ignoreCase = true) }
        return when {
            has("شيخانة", "شيخانه", "شايخانة", "شايخانه", "چايخانة", "چايخانه") -> R.drawable.customer_tea
            has("كافتيريا", "كافتريا", "كافيتيريا", "كافيه", "كافي", "مقهى", "قهوة") -> R.drawable.customer_cafe
            has("تدريب", "جيم", "كمال", "لياقة", "نادي رياضي") -> R.drawable.customer_gym
            has("ملعب", "كرة قدم") -> R.drawable.customer_field
            has("مسبح", "سباحة") -> R.drawable.customer_pool
            has("مطعم", "مأكولات", "معلي", "مشويات", "معمل اكل") -> R.drawable.customer_restaurant
            has("قاعة", "مناسبات") -> R.drawable.customer_hall
            has("سوبر", "هايبر", "ماركت") -> R.drawable.customer_supermarket
            has("جملة") -> R.drawable.customer_wholesale
            has("اسواق", "أسواق", "سوق") -> R.drawable.customer_basket
            has("سيارات", "سياره", "سيارة", "صيانة", "غسيل") -> R.drawable.customer_car
            has("معمل", "مصنع", "مخزن") -> R.drawable.customer_factory
            has("بقالة", "محل") -> R.drawable.customer_market
            else -> null
        }
    }
    val selected = iconFor(category)
    return if (selected == null || selected == R.drawable.customer_market) iconFor(name) ?: selected ?: R.drawable.customer_person else selected
}

@Composable
fun CustomerAvatar(category: String, name: String, size: Dp = 48.dp) {
    IconTile(customerIcon(category, name), Mk.c.brand, Mk.c.brandSoft, size = size, radius = 16.dp, iconSize = size * 0.50f)
}
