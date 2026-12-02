package com.bakir.makhzan.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isRoot
import com.github.takahirom.roborazzi.captureRoboImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.unit.LayoutDirection
import com.bakir.makhzan.core.logic.DemoData
import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.TransactionType
import com.bakir.makhzan.presentation.AppState
import com.bakir.makhzan.presentation.ProductForm
import com.bakir.makhzan.presentation.ProductFormLogic
import com.bakir.makhzan.presentation.TransactionFormLogic
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

/**
 * اختبار واجهة Compose الحقيقية على JVM (Robolectric): كل شاشة تُعرض ببيانات الإكسل،
 * ونتحقق من الأرقام الظاهرة، ونجرّب النماذج، ونلتقط صوراً إلى build/screenshots.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class ScreensTest {
    @get:Rule
    val rule = createComposeRule()

    private val demo: AppState by lazy { AppState.of(DemoData.addTo(Database.empty("test"), 1_800_000_000_000)) }
    private val shots = File("build/screenshots").apply { mkdirs() }

    @Composable
    private fun Host(content: @Composable () -> Unit) {
        MakhzanTheme(dark = false) { CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) { content() } }
    }

    /** لقطة للشاشة؛ مع النوافذ المنبثقة (Dialog) يكون هناك جذران فنلتقط الأخير. */
    private fun shot(name: String) {
        val roots = rule.onAllNodes(isRoot())
        val last = roots.fetchSemanticsNodes().size - 1
        roots[last].captureRoboImage(File(shots, "$name.png").path)
    }

    @Test
    fun home_shows_the_excel_totals() {
        rule.setContent { Host { HomeScreen(demo, {}, {}, {}) } }
        rule.onNodeWithText("5,160,720").assertIsDisplayed()
        rule.onNodeWithText("2,229,925").assertIsDisplayed()
        rule.onNodeWithText("-2,930,795").assertIsDisplayed()
        rule.onNodeWithText("305,305").assertIsDisplayed()
        rule.onNodeWithText("3,236,100").assertIsDisplayed()
        shot("home")
    }

    @Test
    fun home_when_empty_offers_onboarding() {
        var demoLoaded = false
        rule.setContent { Host { HomeScreen(AppState.of(Database.empty("t")), {}, { demoLoaded = true }, {}) } }
        rule.onNodeWithText("ابدأ بإضافة أصنافك").assertIsDisplayed()
        rule.onNodeWithText("تحميل بيانات تجريبية").performClick()
        assert(demoLoaded)
        shot("home-empty")
    }

    @Test
    fun inventory_shows_the_corrected_420ml_row() {
        rule.setContent { Host { InventoryScreen(demo, {}, {}, {}, {}) } }
        rule.onNodeWithText("بطل 420ml").assertIsDisplayed()
        rule.onNodeWithText("2,845").assertIsDisplayed()       // الإكسل يعرض 3,605 (خطأ)
        rule.onNodeWithText("12.93").assertIsDisplayed()
        rule.onNodeWithText("-2,182,505").assertIsDisplayed()  // الإكسل يعرض -2,871,305 (خطأ)
        shot("inventory")
    }

    @Test
    fun inventory_search_filters_and_buy_button_reports_the_product() {
        var bought: String? = null
        rule.setContent { Host { InventoryScreen(demo, { bought = it }, {}, {}, {}) } }
        rule.onNodeWithText("ابحث عن صنف…").performTextInput("كولا")
        rule.onAllNodesWithText("كولا").assertCountEquals(2) // حقل البحث + بطاقة الصنف
        rule.onAllNodesWithText("بطل 420ml").assertCountEquals(0)
        rule.onNodeWithText("+ شراء").performClick()
        assert(bought == demo.db.products.single { it.name == "كولا" }.id)
    }

    @Test
    fun transactions_and_products_and_more_render() {
        rule.setContent { Host { TransactionsScreen(demo, {}, {}, {}, {}) } }
        rule.onNodeWithText("الحركات").assertIsDisplayed()
        shot("transactions")
    }

    @Test
    fun products_screen_lists_products() {
        rule.setContent { Host { ProductsScreen(demo, {}, {}, {}) } }
        rule.onNodeWithText("بطل 500ml").assertIsDisplayed()
        shot("products")
    }

    @Test
    fun more_screen_renders() {
        rule.setContent { Host { MoreScreen(demo, "/data/data/x/files/data.json", { _, _ -> }, {}, {}, {}, {}, {}, {}, {}) } }
        rule.onNodeWithText("بيانات المحل").assertIsDisplayed()
        shot("more")
    }

    @Test
    fun product_sheet_validates_the_name() {
        var saved = 0
        rule.setContent {
            Host {
                ProductSheet("صنف جديد", ProductForm.empty(demo.db), onSave = {
                    val r = ProductFormLogic.validate(it, demo.db, null, 1, { "id" })
                    if (r.ok) saved++
                    r
                }, onDismiss = {})
            }
        }
        rule.onNodeWithText("حفظ").performClick()
        rule.onNodeWithText("اكتب اسم الصنف").assertIsDisplayed()
        assert(saved == 0)
        shot("product-sheet-error")
    }

    @Test
    fun transaction_sheet_rejects_overselling() {
        val cola = demo.db.products.single { it.name == "كولا" }
        var saved = 0
        rule.setContent {
            Host {
                TransactionSheet(
                    "حركة جديدة", demo, null,
                    TransactionFormLogic.newForm(demo, TransactionType.Sell, cola.id, LocalDate.of(2026, 12, 2)).copy(qty = "5"),
                    onSave = {
                        val r = TransactionFormLogic.validate(demo, it, null, 1, { "id" })
                        if (r.ok) saved++
                        r
                    },
                    onDismiss = {},
                )
            }
        }
        rule.onNodeWithText("حفظ").performClick()
        rule.onNodeWithText("الكمية المتوفرة من «كولا» هي 0 فقط").assertIsDisplayed()
        assert(saved == 0)
        shot("transaction-sheet-error")
    }
}
