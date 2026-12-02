package com.bakir.makhzan.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import com.bakir.makhzan.core.logic.DemoData
import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.TransactionType
import com.bakir.makhzan.presentation.AppState
import com.bakir.makhzan.presentation.Display
import com.bakir.makhzan.presentation.ProductForm
import com.bakir.makhzan.presentation.ProductFormLogic
import com.bakir.makhzan.presentation.TransactionFormLogic
import com.bakir.makhzan.ui.screens.HomeActions
import com.bakir.makhzan.ui.screens.HomeScreen
import com.bakir.makhzan.ui.screens.InventoryActions
import com.bakir.makhzan.ui.screens.InventoryScreen
import com.bakir.makhzan.ui.screens.MoreActions
import com.bakir.makhzan.ui.screens.MoreScreen
import com.bakir.makhzan.ui.screens.TransactionsActions
import com.bakir.makhzan.ui.screens.TransactionsScreen
import com.bakir.makhzan.ui.sheets.ProductSheet
import com.bakir.makhzan.ui.sheets.QuickAddSheet
import com.bakir.makhzan.ui.sheets.TransactionSheet
import com.bakir.makhzan.ui.components.MkBottomBar
import com.bakir.makhzan.ui.components.NavTab
import com.bakir.makhzan.ui.theme.MakhzanTheme
import com.bakir.makhzan.ui.theme.Mk
import com.bakir.makhzan.ui.theme.Ph
import com.github.takahirom.roborazzi.captureRoboImage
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

    private val today = LocalDate.of(2026, 12, 2)
    private val demo: AppState by lazy { AppState.of(DemoData.addTo(Database.empty("test"), 1_800_000_000_000, today)) }
    private val shots = File("build/screenshots").apply { mkdirs() }

    private val noHome = HomeActions({}, {}, {}, {}, {}, {}, {})
    private val noInventory = InventoryActions({}, {}, {}, {}, {})
    private val noTransactions = TransactionsActions({}, {})
    private val noMore = MoreActions({ _, _ -> }, {}, {}, {}, {}, {}, {}, {})

    @Composable
    private fun Host(dark: Boolean = false, content: @Composable () -> Unit) = MakhzanTheme(dark = dark) {
        // كما في التطبيق: سطح بخلفية السمة (وإلا يظهر النص الفاتح على أبيض في الوضع الداكن)
        Surface(Modifier.fillMaxSize(), color = Mk.c.bg) { content() }
    }

    /** لقطة للشاشة؛ مع النوافذ المنبثقة (Dialog) يكون هناك جذران فنلتقط الأخير. */
    private fun shot(name: String) {
        val roots = rule.onAllNodes(isRoot())
        val last = roots.fetchSemanticsNodes().size - 1
        roots[last].captureRoboImage(File(shots, "$name.png").path)
    }

    private fun scrollTo(index: Int) {
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(index)
        rule.waitForIdle()
    }

    // ------------------------------------------------------------ الرئيسية
    @Test
    fun home_shows_the_excel_totals() {
        rule.setContent { Host { HomeScreen(demo, today, noHome) } }
        rule.onNodeWithText("5,160,720").assertIsDisplayed()   // إجمالي الشراء
        rule.onNodeWithText("2,229,925").assertIsDisplayed()   // إجمالي المبيعات
        rule.onNodeWithText("3,236,100").assertIsDisplayed()   // قيمة المخزون (البطل)
        rule.onNodeWithText("استرجعتَ ${Display.ltr("43%")} من رأس المال").assertIsDisplayed()
        shot("home-1")
        scrollTo(3)
        rule.onNodeWithText("-2,930,795").assertIsDisplayed()  // الرصيد
        rule.onNodeWithText("305,305").assertIsDisplayed()     // الربح الفعلي
        shot("home-2")
        scrollTo(4)
        shot("home-3")
        scrollTo(5)
        shot("home-4")
        scrollTo(7)
        shot("home-5")
    }

    @Test
    fun home_in_dark_mode() {
        rule.setContent { Host(dark = true) { HomeScreen(demo, today, noHome) } }
        rule.onNodeWithText("3,236,100").assertIsDisplayed()
        shot("home-dark-1")
        scrollTo(5)
        shot("home-dark-2")
    }

    @Test
    fun home_when_empty_offers_onboarding() {
        var demoLoaded = false
        rule.setContent { Host { HomeScreen(AppState.of(Database.empty("t")), today, HomeActions({}, {}, {}, {}, {}, {}, { demoLoaded = true })) } }
        rule.onNodeWithText("ابدأ بإضافة أصنافك").assertIsDisplayed()
        rule.onNodeWithText("تحميل بيانات تجريبية").performClick()
        assert(demoLoaded)
        shot("home-empty")
    }

    // ------------------------------------------------------------ المخزن
    @Test
    fun inventory_shows_the_corrected_420ml_row() {
        rule.setContent { Host { InventoryScreen(demo, noInventory) } }
        shot("inventory-1")
        scrollTo(4)
        rule.onNodeWithText("بطل 420ml").assertIsDisplayed()
        rule.onNodeWithText("2,845", substring = true).assertIsDisplayed() // الإكسل يعرض 3,605 (خطأ)
        rule.onNodeWithText("12.93").assertIsDisplayed()
        rule.onNodeWithText("-2,182,505").assertIsDisplayed()  // الإكسل يعرض -2,871,305 (خطأ)
        shot("inventory-2")
    }

    @Test
    fun inventory_search_and_filter_and_quick_buttons() {
        var bought: String? = null
        rule.setContent { Host { InventoryScreen(demo, InventoryActions({ bought = it }, {}, {}, {}, {})) } }
        rule.onNodeWithText("ابحث عن صنف…").performTextInput("كولا")
        rule.onAllNodesWithText("كولا").assertCountEquals(2) // حقل البحث + بطاقة الصنف
        rule.onAllNodesWithText("بطل 420ml").assertCountEquals(0)
        rule.onNodeWithText("شراء").performClick()
        assert(bought == demo.db.products.single { it.name == "كولا" }.id)
    }

    @Test
    fun inventory_out_filter_lists_only_out_of_stock() {
        rule.setContent { Host { InventoryScreen(demo, noInventory) } }
        rule.onNodeWithText("نفد").performClick()
        rule.onAllNodesWithText("كولا").assertCountEquals(1)
        rule.onAllNodesWithText("كاسة الضيف").assertCountEquals(1)
        rule.onAllNodesWithText("بطل 420ml").assertCountEquals(0)
        shot("inventory-filter-out")
    }

    // ------------------------------------------------------------ الحركات
    @Test
    fun transactions_are_grouped_by_day() {
        rule.setContent { Host { TransactionsScreen(demo, today, noTransactions) } }
        rule.onNodeWithText("اليوم").assertIsDisplayed()
        shot("transactions-1")
        scrollTo(6)
        shot("transactions-2")
    }

    // ------------------------------------------------------------ المزيد
    @Test
    fun more_screen_renders() {
        rule.setContent { Host { MoreScreen(demo, "/data/data/x/files/data.json", noMore) } }
        rule.onNodeWithText("بيانات المحل").assertIsDisplayed()
        shot("more-1")
        scrollTo(3)
        shot("more-2")
    }

    // ------------------------------------------------------------ النماذج
    @Test
    fun product_sheet_validates_the_name() {
        var saved = 0
        rule.setContent {
            Host {
                ProductSheet("صنف جديد", ProductForm.empty(demo.db), "IQD", onSave = {
                    val r = ProductFormLogic.validate(it, demo.db, null, 1, { "id" })
                    if (r.ok) saved++
                    r
                }, onDismiss = {})
            }
        }
        rule.onNodeWithText("حفظ الصنف").performClick()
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
                    TransactionFormLogic.newForm(demo, TransactionType.Sell, cola.id, today).copy(qty = "5"),
                    onSave = {
                        val r = TransactionFormLogic.validate(demo, it, null, 1, { "id" })
                        if (r.ok) saved++
                        r
                    },
                    onDismiss = {},
                )
            }
        }
        rule.onNodeWithText("حفظ البيع").performClick()
        rule.onNodeWithText("الكمية المتوفرة من «كولا» هي 0 فقط").assertIsDisplayed()
        assert(saved == 0)
        shot("transaction-sheet-error")
    }

    @Test
    fun transaction_sheet_buy_mode_and_quick_add() {
        val p = demo.db.products.single { it.name == "بطل 500ml" }
        rule.setContent {
            Host {
                TransactionSheet(
                    "حركة جديدة", demo, null,
                    TransactionFormLogic.newForm(demo, TransactionType.Buy, p.id, today).copy(qty = "120", party = "مورد المياه"),
                    onSave = { TransactionFormLogic.validate(demo, it, null, 1, { "id" }) }, onDismiss = {},
                )
            }
        }
        rule.onNodeWithText("حفظ الشراء").assertIsDisplayed()
        rule.onNodeWithText("99,960").assertIsDisplayed() // 120 × 833
        shot("transaction-sheet-buy")
    }

    @Test
    fun quick_add_sheet_lists_three_actions() {
        rule.setContent { Host { QuickAddSheet({}, {}, {}, {}) } }
        rule.onNodeWithText("تسجيل شراء").assertIsDisplayed()
        rule.onNodeWithText("تسجيل بيع").assertIsDisplayed()
        rule.onNodeWithText("صنف جديد").assertIsDisplayed()
        shot("quick-add")
    }

    // ------------------------------------------------------------ شريط التنقل
    private val tabs = listOf(
        NavTab("الرئيسية", Ph.House, Ph.HouseFill), NavTab("المخزن", Ph.Package, Ph.PackageFill),
        NavTab("الحركات", Ph.ArrowsLeftRight, Ph.ArrowsLeftRightFill), NavTab("المزيد", Ph.GearSix, Ph.GearSixFill),
    )

    @Test
    fun bottom_bar_selection_and_add_button() {
        var selected = 1
        var added = 0
        rule.setContent {
            Host {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    MkBottomBar(tabs, selected, { selected = it }, onAdd = { added++ }, addOpen = false)
                }
            }
        }
        rule.onNodeWithText("المخزن").assertIsDisplayed()
        rule.onNodeWithText("الحركات").performClick()
        assert(selected == 2)
        rule.onNodeWithContentDescription("إضافة").performClick()
        assert(added == 1)
        shot("bottom-bar")
    }

    @Test
    fun bottom_bar_dark() {
        rule.setContent { Host(dark = true) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) { MkBottomBar(tabs, 0, {}, {}, addOpen = true) } } }
        shot("bottom-bar-dark")
    }
}
