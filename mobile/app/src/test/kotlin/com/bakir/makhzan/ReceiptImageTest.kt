package com.bakir.makhzan

import androidx.test.core.app.ApplicationProvider
import com.bakir.makhzan.presentation.ReceiptCard
import com.bakir.makhzan.presentation.ReceiptEntry
import com.bakir.makhzan.presentation.ReceiptLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** وصل الصورة: يُرسم PNG بعرض 1080 وارتفاع يتبع المحتوى، وتُحفظ نماذج في build/screenshots للمراجعة البصرية. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ReceiptImageTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    private val sale = ReceiptCard(
        "مخزن آفا", "وصل بيع", "sale", "1042", "2026-12-10", "مطعم الرافدين", "",
        listOf(
            ReceiptLine("المنتج", "بطل 500ml"), ReceiptLine("الكمية", "194 قطعة"), ReceiptLine("السعر", "875 د.ع"),
            ReceiptLine("الإجمالي", "169,750 د.ع", true), ReceiptLine("المدفوع", "100,000 د.ع"), ReceiptLine("رصيدكم الحالي", "1,269,750 د.ع"),
        ),
        emptyList(), "المتبقي من هذا الوصل", "69,750 د.ع", "neg", "شكراً لتعاملكم",
    )
    private val statement = ReceiptCard(
        "مخزن آفا", "كشف حساب", "statement", "", "2026-12-10", "كوفي النخيل", "A1B2C3", emptyList(),
        listOf(
            ReceiptEntry("2026-11-02", "بيع", "+450,000", false), ReceiptEntry("2026-11-09", "تسديد", "−200,000", true),
            ReceiptEntry("2026-11-20", "بيع", "+310,500", false), ReceiptEntry("2026-12-01", "خصم", "−10,500", true),
        ),
        "الرصيد الحالي", "550,000 د.ع", "neg", "شكراً لتعاملكم",
    )

    @Test
    fun `receipt renders at 1080 wide with content-driven height`() {
        val a = ReceiptImage.render(ctx, sale)
        val b = ReceiptImage.render(ctx, statement)
        assertEquals(1080, a.width)
        assertTrue("الارتفاع معقول", a.height in 900..2400)
        assertTrue("الكشف بجدول أطول من وصل بلا جدول أو مقارب", b.height > 900)
        val out = File(System.getProperty("user.dir"), "build/screenshots").apply { mkdirs() }
        File(out, "receipt-sale.png").outputStream().use { a.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        File(out, "receipt-statement.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `savePng writes a png file in the receipts cache`() {
        val f = ReceiptImage.savePng(ctx, sale, "وصل-1042")
        assertTrue(f.exists() && f.length() > 5_000)
        assertEquals("receipts", f.parentFile?.name)
    }
}
