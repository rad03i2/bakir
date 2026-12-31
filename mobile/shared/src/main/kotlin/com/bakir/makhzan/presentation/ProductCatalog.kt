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
        ProductSuggestion("كاسة 110 مل"),
        ProductSuggestion("كاسة 180 مل"),
        ProductSuggestion("كاسة 200 مل"),
        ProductSuggestion("بطل 220 مل"),
        ProductSuggestion("بطل 250 مل"),
        ProductSuggestion("بطل زجاج 750 مل"),
        ProductSuggestion("بطل 1 لتر"),
        ProductSuggestion("دبة 5 لتر"),
        ProductSuggestion("دبة 16.5 لتر"),
        ProductSuggestion("دبة 17 لتر"),
        ProductSuggestion("بيبسي 1.75 لتر"),
        ProductSuggestion("سفن أب 1.25 لتر"),
        ProductSuggestion("ميرندا برتقال"),
        ProductSuggestion("كولا علبة"),
        ProductSuggestion("بيبسي علبة"),
        ProductSuggestion("ميرندا علبة"),
        ProductSuggestion("سفن أب علبة"),
        ProductSuggestion("كولا زجاج"),
        ProductSuggestion("سفن أب زجاج"),
        ProductSuggestion("عصير برتقال"),
    )

    /** المقترحات التي لا يوجد منتج (غير محذوف) بالاسم نفسه. */
    fun available(products: Collection<Product>): List<ProductSuggestion> {
        val taken = products.filter { !it.deleted }.map { it.name.trim() }.toSet()
        return suggestions.filter { it.name !in taken }
    }

    data class Photo(val key: String, val number: String = "", val unit: String = "")
    private val capacity = Regex("""(?<![0-9.])([0-9]{1,5}(?:\.[0-9]{1,3})?)\s*(مليلتر|ملي\s*لتر|مللتر|مللي|ملي|مل|ml|لتر|ل|l)(?![a-z])""")
    fun iconKey(name: String) = photo(name)?.key

    fun photo(name: String): Photo? {
        val n = name.lowercase().map { it.digitToIntOrNull()?.digitToChar() ?: it }.joinToString("")
            .replace('٫', '.').replace(',', '.').replace('،', '.').replace("ـ", "").replace("ّ", "").trim() + " "
        fun has(vararg words: String) = words.any { n.contains(it) }
        val cup = has("كاسه", "كاسة", "كأس", "كاس", "كوب", "قدح", "أقداح", "اقداح", "cup")
        val can = has("علبة", "علبه", "تنكه", "تنكة", "كانز", "كنز", "can")
        val glass = has("قزاز", "زجاجي", "زجاج ", "glass")
        val orange = has("ميرندا", "ميراند", "ميراندا", "مرندا", "فانتا", "mirinda", "fanta")
        val lime = has("سفن", "سڤن", "سيفن", "سبرايت", "7up", "7 up", "sprite", "seven up")
        val blue = has("بيبسي", "ببسي", "پپسي", "پيبسي", "pepsi")
        val cola = has("كولا", "كوكا", "كوكه", "مشروب", "غازي", "cola", "coke")
        val juice = has("عصير", "juice")
        val jug = has("دبة", "دبه", "جالون", "غالون", "گالون", "كالون", "دبات", "جلكان", "عبوة كبيرة", "gallon")
        val water = has("بطل", "قنينة", "قنينه", "زجاجة", "ماء", "مياه", "مي ", "عبوة", "عبوه", "water", "سولاف", "سلسل", "ئاڤا", "آفا")
        if (cup) return Photo("cup")
        if (juice) return Photo("juice")
        if (can && orange) return Photo("orangecan")
        if (can && lime) return Photo("greencan")
        if (can && blue) return Photo("bluecan")
        if (can && cola) return Photo("redcan")
        if (glass && lime) return Photo("glasslime")
        if (glass && orange) return Photo("juice")
        if (glass && (blue || cola)) return Photo("glasscola")
        if (orange) return Photo("orange")
        if (lime) return Photo("lime")
        if (blue) return Photo("pepsi")
        if (cola) return Photo("cola")
        val match = capacity.find(n)
        val number = match?.groupValues?.get(1).orEmpty()
        val litres = match?.groupValues?.get(2)?.firstOrNull()?.let { it == 'l' || it == 'ل' } == true
        val ml = (number.toDoubleOrNull() ?: 0.0) * (if (litres) 1000 else 1)
        if (!jug && !water && !(ml > 0 && n.first().isDigit())) return null
        val key = when {
            glass -> "glasswater"
            ml >= 15000 || (jug && ml == 0.0) -> "cooler"
            ml >= 3000 || jug -> "handle"
            ml >= 1000 -> "family"
            ml == 0.0 -> "classic"
            ml <= 250 -> "mini"
            ml <= 350 -> "short"
            ml <= 450 -> "spiral"
            else -> "classic"
        }
        return if (ml > 0) Photo(key, number, if (litres) "لتر" else "مل") else Photo(key)
    }
}
