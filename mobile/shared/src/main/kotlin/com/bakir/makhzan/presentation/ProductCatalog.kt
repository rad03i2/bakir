package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.model.Product

/** منتج مقترح جاهز داخل التطبيق (ليس سجلاً في القاعدة): يملأ نموذج «منتج جديد» بضغطة. */
data class ProductSuggestion(val name: String, val unit: String = "قطعة", val perPallet: Int = 0) {
    val perPalletText: String get() = if (perPallet > 0) perPallet.toString() else ""
}

/** منتجات الماء والمشروبات المعتادة (من كتل التريلات الفعلية للعميل) + أيقونة المنتج بحسب اسمه. ≡ ProductCatalog.cs */
object ProductCatalog {
    val suggestions: List<ProductSuggestion> = listOf(
        ProductSuggestion("بطل 500ml", perPallet = 200),
        ProductSuggestion("بطل 420ml", perPallet = 220),
        ProductSuggestion("بطل 330ml", perPallet = 143),
        ProductSuggestion("بطل 1.5L سولاف", perPallet = 140),
        ProductSuggestion("كاسة سولاف", perPallet = 90),
        ProductSuggestion("دبة 15L"),
        ProductSuggestion("كولا 2", perPallet = 50),
        ProductSuggestion("كولا"),
        ProductSuggestion("كاسة ضفاف 2"),
        ProductSuggestion("كاسة الضيف", perPallet = 75),
        ProductSuggestion("كاسة الابن"),
    )

    /** المقترحات التي لا يوجد منتج (غير محذوف) بالاسم نفسه. */
    fun available(products: Collection<Product>): List<ProductSuggestion> {
        val taken = products.filter { !it.deleted }.map { it.name.trim() }.toSet()
        return suggestions.filter { it.name !in taken }
    }

    private val rules: List<Pair<List<String>, String>> = listOf(
        listOf("دبة", "دبه", "جالون", "غالون", "15L") to "water-bottle-large",
        listOf("كاسة", "كاسه", "كأس", "كاس") to "glass-cup",
        listOf("كولا", "بيبسي", "ببسي", "سفن", "عصير", "مشروب", "غازي") to "local-drink",
        listOf("بطل", "بطلة", "قنينة", "زجاجة", "ماء", "مياه") to "water-bottle",
    )

    /** مفتاح أيقونة المنتج (water-bottle، water-bottle-large، glass-cup، local-drink) أو null ← يُعرض الحرف الأول. */
    fun iconKey(name: String): String? {
        val n = name.lowercase()
        return rules.firstOrNull { (words, _) -> words.any { n.contains(it.lowercase()) } }?.second
    }
}
