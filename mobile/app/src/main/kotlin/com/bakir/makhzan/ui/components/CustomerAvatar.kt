package com.bakir.makhzan.ui.components
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bakir.makhzan.R
import com.bakir.makhzan.ui.theme.Mk

@Composable
fun CustomerAvatar(category: String, name: String, size: Dp = 48.dp) {
    fun iconFor(text: String): Int? = when {
        text.contains("كافتيريا", ignoreCase = true) || text.contains("كافيه", ignoreCase = true) || text.contains("مقهى", ignoreCase = true) || text.contains("شيخانة", ignoreCase = true) || text.contains("شايخانة", ignoreCase = true) || text.contains("چايخانة", ignoreCase = true) || text.contains("قهوة", ignoreCase = true) -> R.drawable.customer_cafe
        text.contains("تدريب", ignoreCase = true) || text.contains("جيم", ignoreCase = true) || text.contains("كمال", ignoreCase = true) || text.contains("لياقة", ignoreCase = true) || text.contains("نادي رياضي", ignoreCase = true) -> R.drawable.customer_gym
        text.contains("ملعب", ignoreCase = true) || text.contains("كرة قدم", ignoreCase = true) -> R.drawable.customer_field
        text.contains("مسبح", ignoreCase = true) || text.contains("سباحة", ignoreCase = true) -> R.drawable.customer_pool
        text.contains("مطعم", ignoreCase = true) || text.contains("مأكولات", ignoreCase = true) || text.contains("معلي", ignoreCase = true) || text.contains("مشويات", ignoreCase = true) || text.contains("معمل اكل", ignoreCase = true) -> R.drawable.customer_restaurant
        text.contains("قاعة", ignoreCase = true) || text.contains("مناسبات", ignoreCase = true) -> R.drawable.customer_hall
        text.contains("سوبر", ignoreCase = true) || text.contains("ماركت", ignoreCase = true) || text.contains("اسواق", ignoreCase = true) || text.contains("أسواق", ignoreCase = true) || text.contains("سوق", ignoreCase = true) || text.contains("جملة", ignoreCase = true) || text.contains("بقالة", ignoreCase = true) || text.contains("محل", ignoreCase = true) -> R.drawable.customer_market
        text.contains("سيارات", ignoreCase = true) || text.contains("سياره", ignoreCase = true) || text.contains("سيارة", ignoreCase = true) || text.contains("صيانة", ignoreCase = true) || text.contains("غسيل", ignoreCase = true) -> R.drawable.customer_car
        text.contains("معمل", ignoreCase = true) || text.contains("مصنع", ignoreCase = true) || text.contains("مخزن", ignoreCase = true) -> R.drawable.customer_factory
        else -> null
    }
    val icon = iconFor(category) ?: iconFor(name) ?: R.drawable.customer_person
    IconTile(icon, Mk.c.brand, Mk.c.brandSoft, size = size, radius = 16.dp, iconSize = size * 0.50f)
}
