package com.bakir.makhzan.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import com.bakir.makhzan.ui.components.cardRows
import com.bakir.makhzan.ui.theme.MakhzanTheme
import com.bakir.makhzan.ui.theme.Mk
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** البطاقات الطويلة (كشف الحساب، يوم بحركات كثيرة): يُركَّب المرئي منها فقط، وتبدو بطاقة واحدة متصلة. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class LazyCardsTest {
    @get:Rule
    val rule = createComposeRule()

    private val shots = File("build/screenshots").apply { mkdirs() }

    @Test
    fun `a card with five hundred rows composes only the visible ones and scrolling reaches the end`() {
        rule.setContent {
            MakhzanTheme {
                Surface(Modifier.fillMaxSize(), color = Mk.c.bg) {
                    LazyColumn(Modifier.fillMaxSize().testTag("list")) {
                        cardRows((1..500).toList(), key = { it }, modifier = Modifier.padding(horizontal = 18.dp)) { n ->
                            Box(Modifier.fillMaxWidth().height(64.dp), contentAlignment = Alignment.CenterStart) { Text("صف رقم $n", Modifier.padding(horizontal = 16.dp), color = Mk.c.ink) }
                        }
                    }
                }
            }
        }
        val composed = rule.onAllNodesWithText("صف رقم", substring = true).fetchSemanticsNodes().size
        assertTrue("رُكّب $composed صفاً من 500", composed in 1..40)

        rule.onNodeWithTag("list").performScrollToIndex(499)
        rule.onAllNodesWithText("صف رقم 500").fetchSemanticsNodes().let { assertTrue("آخر صف ظاهر بعد التمرير", it.isNotEmpty()) }
    }

    @Test
    fun `rows look like one continuous card`() {
        rule.setContent {
            MakhzanTheme {
                Surface(Modifier.fillMaxSize(), color = Mk.c.bg) {
                    LazyColumn(Modifier.fillMaxSize().padding(top = 24.dp), verticalArrangement = Arrangement.Top) {
                        cardRows(listOf(1, 2, 3, 4), key = { it }, bottomGap = 16.dp) { n ->
                            Box(Modifier.fillMaxWidth().height(64.dp), contentAlignment = Alignment.CenterStart) { Text("قيد $n", Modifier.padding(horizontal = 16.dp), color = Mk.c.ink) }
                        }
                        cardRows(listOf(5), key = { it }, bottomGap = 16.dp) { n ->
                            Box(Modifier.fillMaxWidth().height(64.dp), contentAlignment = Alignment.CenterStart) { Text("قيد وحيد $n", Modifier.padding(horizontal = 16.dp), color = Mk.c.ink) }
                        }
                    }
                }
            }
        }
        rule.onRoot().captureRoboImage(File(shots, "lazy-cards.png").path)
    }
}
