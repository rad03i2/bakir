package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.model.Product
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProductCatalogTest {
    @Test
    fun `the icon follows the product name`() {
        assertEquals("water-bottle", ProductCatalog.iconKey("بطل 500ml"))
        assertEquals("water-bottle", ProductCatalog.iconKey("بطل 1.5L سولاف"))
        assertEquals("water-bottle-large", ProductCatalog.iconKey("دبة 15L"))
        assertEquals("glass-cup", ProductCatalog.iconKey("كاسة ضفاف 2"))
        assertEquals("local-drink", ProductCatalog.iconKey("كولا 2"))
        assertNull(ProductCatalog.iconKey("مواد تنظيف"))
    }

    @Test
    fun `suggestions exclude existing products and keep the customers list`() {
        assertEquals(11, ProductCatalog.suggestions.size)
        val left = ProductCatalog.available(listOf(Product(id = "1", name = "بطل 500ml"), Product(id = "2", name = "دبة 15L", deleted = true)))
        assertFalse(left.any { it.name == "بطل 500ml" })
        assertTrue(left.any { it.name == "دبة 15L" }) // المحذوف لا يحجب الاسم
        assertEquals("200", ProductCatalog.suggestions[0].perPalletText)
        assertEquals("", ProductCatalog.suggestions.single { it.name == "كولا" }.perPalletText)
    }
}

class OwnerAccessTest {
    @Test
    fun `only the owner manages users`() {
        val owner = com.bakir.makhzan.core.cloud.MeInfo(role = "manager", isOwner = true)
        val second = com.bakir.makhzan.core.cloud.MeInfo(role = "manager", isOwner = false)
        val legacy = com.bakir.makhzan.core.cloud.MeInfo(role = "manager") // خادم قديم بلا is_owner
        val supervisor = com.bakir.makhzan.core.cloud.MeInfo(role = "supervisor", isOwner = true)
        assertTrue(com.bakir.makhzan.core.cloud.Access(owner).canManageUsers)
        assertFalse(com.bakir.makhzan.core.cloud.Access(second).canManageUsers)
        assertTrue(com.bakir.makhzan.core.cloud.Access(legacy).canManageUsers)
        assertFalse(com.bakir.makhzan.core.cloud.Access(supervisor).canManageUsers)
    }
}
