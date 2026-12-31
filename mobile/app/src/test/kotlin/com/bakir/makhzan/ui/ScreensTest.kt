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
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import com.bakir.makhzan.core.cloud.Access
import com.bakir.makhzan.core.cloud.CloudUser
import com.bakir.makhzan.core.cloud.MeInfo
import com.bakir.makhzan.core.cloud.PermissionCatalog
import com.bakir.makhzan.core.cloud.PermissionGroup
import com.bakir.makhzan.core.cloud.PermissionItem
import com.bakir.makhzan.core.cloud.PermissionPreset
import com.bakir.makhzan.core.model.OutboundMessage
import com.bakir.makhzan.core.model.PaymentKind
import com.bakir.makhzan.core.testing.SampleData
import com.bakir.makhzan.presentation.CustomerForm
import com.bakir.makhzan.presentation.CustomerFormLogic
import com.bakir.makhzan.presentation.PaymentForm
import com.bakir.makhzan.presentation.PaymentFormLogic
import com.bakir.makhzan.presentation.SyncStatus
import com.bakir.makhzan.presentation.SyncUi
import com.bakir.makhzan.presentation.TruckForm
import com.bakir.makhzan.presentation.TruckFormLogic
import com.bakir.makhzan.presentation.UpdateState
import com.bakir.makhzan.presentation.UpdateUi
import com.bakir.makhzan.presentation.UserItem
import com.bakir.makhzan.presentation.ComposedMessage
import com.bakir.makhzan.UsersUi
import com.bakir.makhzan.ui.screens.CustomerActions
import com.bakir.makhzan.ui.screens.CustomerDetailActions
import com.bakir.makhzan.ui.screens.CustomerDetailScreen
import com.bakir.makhzan.ui.screens.CustomersScreen
import com.bakir.makhzan.ui.screens.LoginScreen
import com.bakir.makhzan.ui.screens.RemindersActions
import com.bakir.makhzan.ui.screens.RemindersScreen
import com.bakir.makhzan.ui.screens.TruckActions
import com.bakir.makhzan.ui.screens.TruckDetailActions
import com.bakir.makhzan.ui.screens.TruckDetailScreen
import com.bakir.makhzan.ui.screens.TrucksScreen
import com.bakir.makhzan.ui.screens.UsersActions
import com.bakir.makhzan.ui.screens.UsersScreen
import com.bakir.makhzan.ui.sheets.CustomerSheet
import com.bakir.makhzan.ui.sheets.MessageSheet
import com.bakir.makhzan.ui.sheets.PaymentSheet
import com.bakir.makhzan.ui.sheets.TruckSheet
import com.bakir.makhzan.ui.sheets.UserSheet
import androidx.compose.ui.test.onNodeWithText as nodeText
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
    private val allPerms = listOf(
        "products.view", "products.create", "products.edit", "products.delete", "sales.view", "sales.create", "sales.edit", "sales.delete",
        "purchases.view", "purchases.create", "purchases.edit", "purchases.delete", "trucks.view", "trucks.create", "trucks.edit", "trucks.delete",
        "customers.view", "customers.create", "customers.edit", "customers.delete", "payments.view", "payments.create", "payments.edit", "payments.delete",
        "reminders.send", "reminders.manage", "finance.view", "reports.view", "settings.edit", "users.manage",
    )
    private val manager = MeInfo(userId = "u1", email = "m@x", fullName = "مدير المحل", role = "manager", shopId = "s", shopName = "مياه الينابيع", effectivePermissions = allPerms)
    private val supervisor = MeInfo(
        userId = "u2", email = "ali@users.makhzan.invalid", fullName = "علي", role = "supervisor", shopId = "s", shopName = "مياه الينابيع",
        effectivePermissions = listOf("products.view", "sales.view", "sales.create", "customers.view", "customers.create", "payments.view", "payments.create", "trucks.view", "trucks.create"),
    )
    private val db by lazy {
        SampleData.addCustomersAndTrucks(
            SampleData.addTo(Database.empty("test").copy(settings = com.bakir.makhzan.core.model.Settings(shopName = "مياه الينابيع")), 1_800_000_000_000, today),
            1_800_000_000_000, today,
        )
    }
    private val demo: AppState by lazy { AppState.of(db, Access(manager), today) }
    private val limited: AppState by lazy { AppState.of(db, Access(supervisor), today) }
    private val shots = File("build/screenshots").apply { mkdirs() }

    private val noHome = HomeActions({}, {}, {}, {}, {}, {}, {}, {}, {})
    private val noInventory = InventoryActions({}, {}, {}, {})
    private val noTransactions = TransactionsActions({}, {})
    private val noCustomers = CustomerActions({}, {}, {}, {}, {})
    private val noDetail = CustomerDetailActions({}, {}, {}, {}, {}, {}, {}, {}, {})
    private val noMore = MoreActions({}, {}, {}, {}, {}, {}, {}, {})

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
    fun cashReceiptsHistoryAndPermissions() {
        check(!com.bakir.makhzan.presentation.CashReceipts.allowed(limited.access))
        rule.setContent { Host { com.bakir.makhzan.ui.screens.CashScreen(demo,{},{},{},today) } }
        rule.onNodeWithText("إجمالي المقبوضات").assertIsDisplayed()
        rule.onNodeWithText("هذا الشهر",substring=true).performClick()
        rule.onNodeWithText("كل الفترات").performClick()
        rule.onNodeWithText(Display.num(220000.toBigDecimal())+" د.ع").assertExists()
        shot("cash-receipts")
    }

    @Test
    fun moneyShowsSalesAndSwitchesToMonthlyPayments() {
        rule.setContent { Host { com.bakir.makhzan.ui.screens.MoneyScreen(demo,today,true,{},{},{}) } }
        rule.onNodeWithText(Display.num(demo.report.totals.soldTotal)+" د.ع").assertIsDisplayed()
        shot("money-sales")
        rule.onNodeWithText("المقبوض هذا الشهر").performClick()
        rule.onNodeWithText("تسديدات 12 / 2026").assertIsDisplayed()
    }

    @Test
    fun home_shows_totals_quick_actions_and_debts() {
        var truck = 0
        rule.setContent { Host { HomeScreen(demo, today, HomeActions({}, {}, {}, {}, {}, {}, {}, {}, { truck++ }), sync = SyncUi(SyncStatus.Idle, 0, 1_800_000_000_000)) } }
        rule.onNodeWithText(Display.num(demo.report.totals.stockValue)).assertIsDisplayed()
        rule.onNodeWithText("التريلات").assertIsDisplayed()
        rule.onNodeWithText("التريلات").performClick()
        assert(truck == 1)
        shot("home-1")
        scrollTo(3)
        rule.onNodeWithText("ديون الزبائن").assertIsDisplayed()
        shot("home-2")
        scrollTo(5)
        shot("home-3")
        scrollTo(7)
        shot("home-4")
    }

    @Test
    fun home_in_dark_mode() {
        rule.setContent { Host(dark = true) { HomeScreen(demo, today, noHome, sync = SyncUi(SyncStatus.Offline, 3)) } }
        rule.onNodeWithText(Display.num(demo.report.totals.stockValue)).assertIsDisplayed()
        shot("home-dark-1")
        scrollTo(3)
        shot("home-dark-2")
    }

    @Test
    fun home_for_a_supervisor_hides_finance() {
        rule.setContent { Host { HomeScreen(limited, today, noHome) } }
        rule.onAllNodesWithText("قيمة المخزون الحالية").assertCountEquals(0)
        rule.onNodeWithText("التريلات").assertIsDisplayed()
        shot("home-supervisor")
    }

    @Test
    fun home_when_empty_offers_onboarding() {
        rule.setContent { Host { HomeScreen(AppState.of(Database.empty("t"), Access(manager)), today, noHome) } }
        rule.onNodeWithText("ابدأ بتسجيل تريلة").assertIsDisplayed()
        rule.onAllNodesWithText("تحميل بيانات تجريبية").assertCountEquals(0) // لا عرض تجريبي في الإصدار الجديد
        shot("home-empty")
    }

    @Test
    fun customer_icons_handle_local_spellings_and_market_sizes() {
        val icon = { category: String, name: String -> com.bakir.makhzan.ui.components.customerIcon(category, name) }
        org.junit.Assert.assertEquals(com.bakir.makhzan.R.drawable.customer_cafe, icon("", "كافتريا النور"))
        org.junit.Assert.assertEquals(com.bakir.makhzan.R.drawable.customer_supermarket, icon("محل", "سوبرماركت بغداد"))
        org.junit.Assert.assertEquals(com.bakir.makhzan.R.drawable.customer_wholesale, icon("جملة", "مخزن النور"))
        org.junit.Assert.assertEquals(com.bakir.makhzan.R.drawable.customer_basket, icon("أسواق", "النور"))
    }

    @Test
    fun follow_up_has_summary_and_pending_accounts() {
        rule.setContent { Host { com.bakir.makhzan.ui.screens.FollowUpScreen(demo, {}, {}, { _, _, _ -> }) } }
        rule.onNodeWithText("المبلغ المتأخر ·", substring = true).assertIsDisplayed()
        rule.onNodeWithText("المرسل إليهم", substring = true).assertIsDisplayed()
        shot("android-follow-up")
    }

    @Test
    fun inventory_table_zoom_changes_scale() {
        rule.setContent { Host { com.bakir.makhzan.ui.screens.InventoryTableScreen(demo) {} } }
        rule.onNodeWithText("جدول المنتجات").assertIsDisplayed()
        rule.onNodeWithText("+").performClick()
        rule.onNodeWithText("115%").assertIsDisplayed()
        shot("android-inventory-table")
    }

    // ------------------------------------------------------------ المخزن
    @Test
    fun inventory_shows_stock_rows() {
        rule.setContent { Host { InventoryScreen(demo, noInventory) } }
        rule.onNodeWithText("بطل 500ml").assertIsDisplayed()
        shot("inventory-1")
        scrollTo(4)
        rule.onNodeWithText("بطل 420ml").assertIsDisplayed()
        shot("inventory-2")
    }

    @Test
    fun inventory_for_a_supervisor_has_no_buy_prices() {
        rule.setContent { Host { InventoryScreen(limited, noInventory) } }
        rule.onAllNodesWithText("الربح الفعلي").assertCountEquals(0)
        rule.onAllNodesWithText("شراء", substring = false).assertCountEquals(0) // لا زر شراء بلا صلاحية purchases.create
        shot("inventory-supervisor")
    }

    @Test
    fun inventory_search_and_quick_buttons() {
        var sold: String? = null
        rule.setContent { Host { InventoryScreen(demo, InventoryActions({}, { sold = it }, {}, {})) } }
        rule.onNodeWithText("ابحث عن منتج…").performTextInput("كولا")
        rule.onAllNodesWithText("كولا").assertCountEquals(2) // حقل البحث + بطاقة المنتج
        rule.onAllNodesWithText("بطل 420ml").assertCountEquals(0)
        rule.onAllNodesWithText("شراء", substring = false).assertCountEquals(0)
        rule.onNodeWithText("بيع").performClick()
        assert(sold == demo.db.products.single { it.name == "كولا" }.id)
    }

    @Test
    fun inventory_out_filter_lists_only_out_of_stock() {
        rule.setContent { Host { InventoryScreen(demo, noInventory) } }
        rule.onNodeWithText("نفد").performClick()
        rule.onAllNodesWithText("كولا").assertCountEquals(1)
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

    // ------------------------------------------------------------ الزبائن
    @Test
    fun customers_list_search_and_actions() {
        var opened: String? = null
        var paid: String? = null
        rule.setContent { Host { CustomersScreen(demo, today, CustomerActions({ opened = it }, {}, {}, { paid = it }, {})) } }
        rule.onNodeWithText("مطعم الرافدين").assertIsDisplayed()
        rule.onNodeWithText("إجمالي الديون").assertIsDisplayed()
        shot("customers-1")
        rule.onNodeWithText("اسم، هاتف، منطقة، ملاحظة…").performTextInput("بغداد")
        rule.onAllNodesWithText("مطعم الرافدين").assertCountEquals(0)
        rule.onNodeWithText("سوبرماركت بغداد").performClick()
        assert(opened == "c-baghdad")
        shot("customers-search")
    }

    @Test
    fun customers_filter_clear_hides_debtors() {
        rule.setContent { Host(dark = true) { CustomersScreen(demo, today, noCustomers) } }
        rule.onNodeWithText("مسدَّدون").performClick()
        rule.onAllNodesWithText("مطعم الرافدين").assertCountEquals(0)
        rule.onNodeWithText("كافتريا النور").assertIsDisplayed()
        shot("customers-dark-clear")
    }

    @Test
    fun customer_detail_shows_balance_and_statement() {
        var paid = 0
        rule.setContent { Host { CustomerDetailScreen(demo, "c-rafidain", CustomerDetailActions({}, {}, { paid++ }, {}, {}, {}, {}, {}, {})) } }
        rule.onNodeWithText("دين على الزبون").assertIsDisplayed()
        rule.onNodeWithText("تسجيل تسديد").performClick()
        assert(paid == 1)
        shot("customer-detail-1")
        scrollTo(4)
        rule.onAllNodesWithText("كشف الحساب").assertCountEquals(2) // زر الإرسال + عنوان القسم
        shot("customer-detail-2")
    }

    @Test
    fun customer_detail_dark() {
        rule.setContent { Host(dark = true) { CustomerDetailScreen(demo, "c-ahmed", noDetail) } }
        rule.onNodeWithText("دين على الزبون").assertIsDisplayed()
        shot("customer-detail-dark")
    }

    @Test
    fun reminders_queue_and_settings() {
        val msgs = listOf(
            OutboundMessage(id = "m1", status = "queued", customerId = "c-rafidain", phoneWa = "9647701234567", body = "السلام عليكم مطعم الرافدين، رصيدكم المستحق 268,050 د.ع", balanceSnapshot = java.math.BigDecimal(268050)),
            OutboundMessage(id = "m2", status = "queued", customerId = "c-ahmed", phoneWa = "", body = "تذكير", balanceSnapshot = java.math.BigDecimal(100000)),
            OutboundMessage(id = "m3", status = "sent", mode = "auto", customerId = "c-baghdad", phoneWa = "9647815550102", body = "تم إرسال التذكير", updatedAt = 5),
        )
        val st = AppState.of(db.copy(messages = msgs), Access(manager), today)
        var sent: String? = null
        rule.setContent { Host { RemindersScreen(st, RemindersActions({}, { sent = it.message.id }, {}, {}, {})) } }
        rule.onNodeWithText("2 تذكير بانتظار الإرسال").assertIsDisplayed()
        rule.onNodeWithText("إرسال").performClick()
        assert(sent == "m1")
        shot("reminders-1")
        scrollTo(4)
        shot("reminders-2")
    }

    // ------------------------------------------------------------ التريلات
    @Test
    fun trucks_list_and_detail() {
        var opened: String? = null
        rule.setContent { Host { TrucksScreen(demo, TruckActions({ opened = it }, {}, {})) } }
        rule.onNodeWithText("تريلة ${Display.ltr("12")}").assertIsDisplayed()
        rule.onNodeWithText("إجمالي الأرباح").assertIsDisplayed()
        rule.onAllNodesWithText("جارية").assertCountEquals(2) // 12 و13
        rule.onNodeWithText("منتهية").assertIsDisplayed() // 11: بِيعت كلها
        shot("trucks-1")
        rule.onNodeWithText("تريلة ${Display.ltr("12")}").performClick()
        assert(opened == "t-1")
    }

    @Test
    fun truck_detail_shows_dates_costs_and_profit() {
        var closed = false
        rule.setContent { Host { TruckDetailScreen(demo, "t-1", TruckDetailActions({}, {}, {}, {}, onClose = { closed = true })) } }
        rule.onNodeWithText("تاريخ الدخول").assertIsDisplayed()
        rule.onNodeWithText("تاريخ الشراء").assertIsDisplayed()
        rule.onNodeWithText("انتهاء الكمية").assertIsDisplayed()
        rule.onNodeWithText("الإيجار").assertIsDisplayed()
        rule.onNodeWithText("المصروفات").assertIsDisplayed()
        rule.onNodeWithText("الربح").assertIsDisplayed()
        rule.onNodeWithText("إنهاء التريلة اليوم").performClick() // جارية فيمكن إنهاؤها
        assert(closed)
        shot("truck-detail")
        scrollTo(3)
        rule.onNodeWithText("منتجات التريلة").assertExists()
        shot("truck-detail-lines")
    }

    @Test
    fun expense_sheet_accepts_description_and_amount() {
        var saved = ""
        rule.setContent { Host(dark = true) {
            com.bakir.makhzan.ui.sheets.TruckExpensesSheet(demo, demo.truck("t-2")!!, true, {
                saved = it.single().description + it.single().amount
                null
            }, {})
        } }
        rule.onNodeWithText("وصف المصروف").performTextInput("تفويل سيارة")
        rule.onNodeWithText("المبلغ").performTextInput("25000")
        rule.onNodeWithText("حفظ المصروفات").performClick()
        rule.waitForIdle()
        org.junit.Assert.assertEquals("تفويل سيارة25000", saved)
        shot("truck-expenses")
    }

    @Test
    fun finished_truck_detail_shows_its_own_end_dates_and_profit() {
        rule.setContent { Host { TruckDetailScreen(demo, "t-0", TruckDetailActions({}, {}, {}, {})) } }
        rule.onNodeWithText("منتهية").assertIsDisplayed()
        rule.onAllNodesWithText("إنهاء التريلة اليوم").assertCountEquals(0) // انتهت تلقائياً
        shot("truck-detail-finished")
    }

    @Test
    fun truck_detail_hides_prices_for_a_supervisor() {
        rule.setContent { Host(dark = true) { TruckDetailScreen(limited, "t-1", TruckDetailActions({}, {}, {}, {})) } }
        rule.onAllNodesWithText("الربح").assertCountEquals(0)
        rule.onAllNodesWithText("الإيجار").assertCountEquals(0)
        rule.onNodeWithText("تاريخ الدخول").assertIsDisplayed()
        rule.onNodeWithText("منتجات الشراء", substring = true).assertExists()
        shot("truck-detail-supervisor-dark")
    }

    // ------------------------------------------------------------ المستخدمون والدخول والمزيد
    @Test
    fun users_screen_lists_managers_and_supervisors() {
        val users = listOf(
            CloudUser(id = "u1", email = "m@x", fullName = "مدير المحل", role = "manager", active = true, devices = 2, lastSignInAt = "2026-12-01T10:00:00Z"),
            CloudUser(id = "u2", email = "ali@users.makhzan.invalid", fullName = "علي كاشير", role = "supervisor", preset = "cashier", permissions = listOf("sales.view", "sales.create")),
            CloudUser(id = "u3", email = "hasan@users.makhzan.invalid", fullName = "حسن (معطّل)", role = "supervisor", preset = "custom", permissions = listOf("sales.view"), active = false),
        )
        rule.setContent { Host { UsersScreen(UsersUi(UserItem.sorted(users, "u1"), loaded = true), UsersActions({}, {}, {}, {}, {}, {})) } }
        rule.onNodeWithText("علي كاشير").assertIsDisplayed()
        rule.onAllNodesWithText("كاشير").assertCountEquals(1)
        shot("users-1")
    }

    @Test
    fun login_screen_shows_the_error_and_has_a_password_eye() {
        var attempted: Pair<String, String>? = null
        rule.setContent { Host { LoginScreen("اسم المستخدم أو كلمة المرور غير صحيحة", false, { a, b -> attempted = a to b }) } }
        rule.onNodeWithText("اسم المستخدم أو كلمة المرور غير صحيحة").assertIsDisplayed()
        rule.onNodeWithText("مخزن ئاڤا").assertIsDisplayed()
        rule.onNodeWithText("اسم المستخدم").performTextInput("ahmed")
        rule.onNodeWithText("كلمة المرور").performTextInput("secret123")
        // مخفية بنقاط حتى تُضغط العين
        rule.onNodeWithText("•••••••••").assertExists()
        rule.onNodeWithTag("toggle-password").performClick()
        rule.onAllNodesWithText("•••••••••").assertCountEquals(0)
        shot("login")
        rule.onNodeWithText("دخول").performClick()
        assert(attempted == "ahmed" to "secret123")
    }

    @Test
    fun notifications_are_immediately_visible_and_deleted_rows_open_history() {
        val data = listOf(
            com.bakir.makhzan.core.cloud.ActivityEntry("13","باكر","2026-12-23 19:52:04","payments","insert","تسديد","p",headline="سجّل باكر تسديداً من أحمد علي",detail="75,000 د.ع  ·  نقداً  ·  وصل 104"),
            com.bakir.makhzan.core.cloud.ActivityEntry("12","باكر","2026-12-23 18:25:04","transactions","delete","بيع","s",headline="حذف باكر عملية بيع لأحمد علي",detail="20 كرتون من ماء 500 مل  ·  100,000 د.ع"),
            com.bakir.makhzan.core.cloud.ActivityEntry("11","باكر","2026-12-23 17:10:02","trucks","update","12","t",headline="عدّل باكر مصروفات التريلة 12",detail="تفويل سيارة  ·  25,000 د.ع")
        )
        var opened = ""
        rule.setContent { Host {
            com.bakir.makhzan.ui.screens.ActivityList(com.bakir.makhzan.presentation.ActivityPage(rows=data,ready=true), {}, {}) {
                opened=it.rowId
                it.op!="delete"
            }
        } }
        rule.onNodeWithText(data.first().title).performClick()
        rule.runOnIdle { check(opened=="p") }
        shot("activity")
        rule.onNodeWithText(data[1].title).performClick()
        rule.onNodeWithText("تفاصيل العملية المحذوفة").assertExists()
    }

    @Test
    fun stockAlertSettingsOfferShopWideChoices() {
        var selected = 0
        val actions = MoreActions({}, {}, {}, {}, {}, {}, {}, {}, onStockLimit = { selected = it })
        rule.setContent { Host {
            MoreScreen(demo, SyncUi(SyncStatus.Idle, 0, 1_800_000_000_000), UpdateUi(UpdateState.Available, "تحديث"), "0.9.8", "A", actions)
        } }
        scrollTo(3)
        rule.onNodeWithText("إعدادات إضافية").performClick()
        rule.onNodeWithText("الحد الحالي 10",substring=true).assertExists()
        rule.onNodeWithText("20").performClick()
        rule.onNodeWithText("حفظ حد التنبيه للمخزن").performClick()
        rule.runOnIdle { check(selected==20) }
        shot("stock-limit")
    }

    @Test
    fun more_screen_has_update_and_no_sync_card_export_or_shop_settings() {
        rule.setContent {
            Host {
                MoreScreen(demo, SyncUi(SyncStatus.Idle, 0, 1_800_000_000_000), UpdateUi(UpdateState.Available, "يتوفر إصدار جديد: 0.5.0", latestVersion = "0.5.0", notes = "- تحسينات"), "0.4.0", "A", noMore)
            }
        }
        rule.onAllNodesWithText("المزامنة السحابية").assertCountEquals(0) // بطاقة المزامنة أُزيلت من «المزيد»
        rule.onAllNodesWithText("بيانات المحل").assertCountEquals(0)
        rule.onAllNodesWithText("تصدير", substring = true).assertCountEquals(0)
        shot("more-1")
        scrollTo(4)
        rule.onNodeWithText("الإشعارات والعمل في الخلفية").assertExists()
        shot("more-2")
        scrollTo(5)
        rule.onNodeWithText("تحديث التطبيق").assertIsDisplayed()
        shot("more-3")
    }

    // ------------------------------------------------------------ النماذج
    @Test
    fun product_sheet_validates_the_name() {
        var saved = 0
        rule.setContent {
            Host {
                ProductSheet("منتج جديد", ProductForm.empty(demo.db), "د.ع", onSave = {
                    val r = ProductFormLogic.validate(it, demo.db, null, 1, { "id" })
                    if (r.ok) saved++
                    r
                }, onDismiss = {}, suggestions = com.bakir.makhzan.presentation.ProductCatalog.available(demo.db.products))
            }
        }
        rule.onNodeWithText("حفظ المنتج").performClick()
        rule.onNodeWithText("اكتب اسم المنتج").assertIsDisplayed()
        assert(saved == 0)
        shot("product-sheet-error")
        // اقتراح جاهز يملأ الاسم والوحدة والعدد بالباليتة
        rule.onNodeWithText(com.bakir.makhzan.presentation.ProductCatalog.available(demo.db.products).first().name).performClick()
        rule.onNodeWithText("حفظ المنتج").performClick()
        assert(saved == 1)
        shot("product-sheet-suggestion")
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
                    onSave = { f, _ ->
                        val r = TransactionFormLogic.validate(demo, f, null, 1, { "id" })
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
    fun walk_in_switches_credit_to_full_cash() {
        val cup = demo.db.products.single { it.name == "كاسة سولاف" }
        val customer = checkNotNull(demo.customer("c-noor"))
        var saved = false
        rule.setContent {
            Host {
                TransactionSheet("بيع", demo, null,
                    TransactionFormLogic.newForm(demo, TransactionType.Sell, cup.id, today)
                        .copy(qty = "2", price = "1000"),
                    strictSale = true, initialDebt = true,
                    onSave = { f, _ ->
                        check(f.walkIn && f.customerId == null && f.paid.isBlank())
                        check(TransactionFormLogic.validSaleCustomer(demo, f))
                        check(!TransactionFormLogic.validSaleCustomer(demo, f.copy(paid = "0")))
                        val result = TransactionFormLogic.validate(demo, f, null, 1, { "id" })
                        check(checkNotNull(result.transaction).paid.toInt() == 2000)
                        saved = true
                        result
                    }, onDismiss = {})
            }
        }
        rule.onNodeWithText("اختر الزبون").performClick()
        rule.onNodeWithText("بحث بالاسم أو رقم الهاتف").performTextInput(customer.name.drop(1))
        rule.onNodeWithText(customer.name).performClick()
        rule.onNodeWithText(customer.name).performClick()
        rule.onNodeWithText("بدون زبون").performClick()
        rule.onAllNodesWithText("حفظ وإرسال الوصل").assertCountEquals(0)
        rule.onNodeWithText("حفظ البيع").performClick()
        rule.runOnIdle { check(saved) }
    }

    @Test
    fun transaction_sheet_credit_sale_to_a_customer() {
        val cup = demo.db.products.single { it.name == "كاسة سولاف" }
        var receipts = 0
        rule.setContent {
            Host {
                TransactionSheet(
                    "حركة جديدة", demo, null,
                    TransactionFormLogic.newForm(demo, TransactionType.Sell, cup.id, today, customerId = "c-noor").copy(qty = "5", price = "2000", paid = "4000"),
                    onSave = { f, r ->
                        if (r) receipts++
                        TransactionFormLogic.validate(demo, f, null, 1, { "id" }) { "A-9" }
                    },
                    onDismiss = {},
                )
            }
        }
        rule.onNodeWithText("المدفوع الآن").assertIsDisplayed()
        rule.onNodeWithText("حفظ وإرسال الوصل").assertIsDisplayed()
        shot("transaction-sheet-credit")
        rule.onNodeWithText("حفظ وإرسال الوصل").performClick()
        assert(receipts == 1)
    }

    @Test
    fun transaction_sheet_buy_mode_for_a_truck_item_hides_prices_without_finance() {
        val truck = limited.truck("t-2")!!
        val p = limited.activeProducts.first()
        rule.setContent {
            Host {
                TransactionSheet(
                    "إضافة منتج للتريلة", limited, null,
                    TransactionFormLogic.newForm(limited, TransactionType.Buy, p.id, today, truck = truck).copy(qty = "120"),
                    onSave = { f, _ -> TransactionFormLogic.validate(limited, f, null, 1, { "id" }) }, onDismiss = {},
                )
            }
        }
        rule.onNodeWithText("حفظ الشراء").assertIsDisplayed()
        rule.onAllNodesWithText("السعر للوحدة").assertCountEquals(0)
        shot("transaction-sheet-truck-item")
    }

    @Test
    fun customer_sheet_validates_and_saves() {
        var saved = 0
        rule.setContent {
            Host {
                CustomerSheet("زبون جديد", CustomerForm.empty(today), "د.ع", onSave = {
                    val r = CustomerFormLogic.validate(it, demo.db, null, 1, { "id" })
                    if (r.ok) saved++
                    r
                }, onDismiss = {})
            }
        }
        rule.onNodeWithText("حفظ الزبون").performClick()
        rule.onNodeWithText("اكتب اسم الزبون").assertIsDisplayed()
        shot("customer-sheet-error")
    }

    @Test
    fun payment_sheet_shows_the_balance_after() {
        val c = demo.customer("c-ahmed")!!
        rule.setContent {
            Host { PaymentSheet(demo, c, null, PaymentForm.new(demo, c.id, PaymentKind.Payment, today), { PaymentFormLogic.validate(it, c.id, null, 1, { "p" }) { "A-1" } }, {}) }
        }
        rule.onNodeWithText("تسديد من الزبون").assertIsDisplayed()
        rule.onNodeWithText("الرصيد بعد العملية: 0 د.ع").assertIsDisplayed()
        shot("payment-sheet")
    }

    @Test
    fun truck_sheet_and_message_sheet() {
        rule.setContent { Host { TruckSheet("تريلة جديدة", TruckForm.empty(today), "د.ع", true, { TruckFormLogic.validate(it, null, true, 1, { "t" }) }, {}) } }
        rule.onNodeWithText("حفظ التريلة").assertIsDisplayed()
        rule.onNodeWithText("تاريخ الشراء").assertExists()
        shot("truck-sheet")
    }

    @Test
    fun truck_sheet_edits_the_dates_of_an_existing_truck() {
        val t = db.trucks.first { it.id == "t-0" } // تاريخ شرائها يسبق دخولها بيومين
        rule.setContent { Host { TruckSheet("تعديل تريلة", TruckForm.from(t), "د.ع", true, { TruckFormLogic.validate(it, t, true, 1, { "t" }) }, {}) } }
        rule.onNodeWithText("تاريخ الدخول").assertExists()
        rule.onNodeWithText(t.purchaseDate.toString()).assertExists()
        shot("truck-sheet-edit")
    }

    @Test
    fun message_sheet_previews_the_text() {
        val m = ComposedMessage(OutboundMessage.RECEIPT, "وصل قبض", "*مياه الينابيع*\nوصل قبض رقم A-0003", "0770 123 4567", "c-rafidain", "payment", "p-1", java.math.BigDecimal(1000),
            com.bakir.makhzan.presentation.ReceiptCard(
                "مخزن آفا", "وصل قبض", "payment", "A-0003", "2026-12-10", "مطعم الرافدين", "",
                listOf(com.bakir.makhzan.presentation.ReceiptLine("المبلغ المقبوض", "1,000 د.ع", true), com.bakir.makhzan.presentation.ReceiptLine("طريقة الدفع", "نقداً")),
                emptyList(), "رصيدكم المتبقي", "4,500 د.ع", "neg", "شكراً لتعاملكم",
            ))
        var copied: String? = null
        val preview = com.bakir.makhzan.ReceiptImage.render(androidx.test.core.app.ApplicationProvider.getApplicationContext(), m.card!!)
        rule.setContent { Host { MessageSheet(m, preview, { true }, { copied = it }, {}) } }
        rule.onNodeWithText("إرسال عبر واتساب").assertIsDisplayed()
        rule.onNodeWithText("نسخ النص").performClick()
        assert(copied?.contains("وصل قبض رقم A-0003") == true)
        shot("message-sheet")
    }

    @Test
    fun user_sheet_lists_permission_groups() {
        val catalog = PermissionCatalog(
            listOf(PermissionGroup("p", "المنتجات", listOf(PermissionItem("products.view", "عرض المنتجات"), PermissionItem("products.create", "إضافة المنتجات")))),
            listOf(PermissionPreset("cashier", "كاشير", listOf("products.view"))),
        )
        rule.setContent { Host { UserSheet(null, catalog, { null to null }, {}) } }
        rule.onNodeWithText("مستخدم جديد").assertIsDisplayed()
        rule.onNodeWithText("عرض المنتجات").assertIsDisplayed()
        shot("user-sheet")
    }

    @Test
    fun quick_add_sheet_lists_the_allowed_actions() {
        rule.setContent { Host { QuickAddSheet(demo, {}, {}, {}, {}, {}, {}, {}) } }
        rule.onNodeWithText("تريلة جديدة").assertIsDisplayed()
        rule.onNodeWithText("تسجيل بيع").assertIsDisplayed()
        rule.onAllNodesWithText("تسجيل شراء").assertCountEquals(0)
        rule.onNodeWithText("تسديد من زبون").assertIsDisplayed()
        shot("quick-add")
    }

    @Test
    fun quick_add_for_a_supervisor_has_no_purchase() {
        rule.setContent { Host { QuickAddSheet(limited, {}, {}, {}, {}, {}, {}, {}) } }
        rule.onAllNodesWithText("تسجيل شراء").assertCountEquals(0)
        rule.onNodeWithText("تريلة جديدة").assertIsDisplayed()
        shot("quick-add-supervisor")
    }

    // ------------------------------------------------------------ شريط التنقل
    private val tabs = listOf(
        NavTab("الرئيسية", Ph.House, Ph.HouseFill), NavTab("المخزن", Ph.Package, Ph.PackageFill),
        NavTab("الزبائن", Ph.Users, Ph.UsersFill), NavTab("المزيد", Ph.GearSix, Ph.GearSixFill),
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
        rule.onNodeWithText("الزبائن").performClick()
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
