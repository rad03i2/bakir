package com.bakir.makhzan.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.bakir.makhzan.presentation.SoundCue
import com.bakir.makhzan.presentation.SoundPlayer
import com.bakir.makhzan.ui.components.LocalSounds
import com.bakir.makhzan.ui.components.LocalTapCue
import com.bakir.makhzan.ui.components.tapSounds
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.junit.Assert.assertEquals

/** خطّاف صوت النقر: يُصدر صوتاً للنقرة الحقيقية على أي عنصر قابل للنقر، وصمتاً للفراغ والتمرير. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class TapSoundsTest {
    @get:Rule
    val rule = createComposeRule()

    private class Recorder : SoundPlayer {
        val played = ArrayList<SoundCue>()
        override fun play(cue: SoundCue) {
            played += cue
        }
    }

    @Test
    fun `clicking a clickable plays tap but empty space is silent`() {
        val rec = Recorder()
        var clicks = 0
        rule.setContent {
            CompositionLocalProvider(LocalSounds provides rec) {
                Column(Modifier.fillMaxSize().tapSounds()) {
                    Box(Modifier.size(100.dp).testTag("btn").clickable { clicks++ })
                    Box(Modifier.size(100.dp).testTag("empty"))
                }
            }
        }
        rule.onNodeWithTag("btn").performClick()
        assertEquals(1, clicks)
        assertEquals(listOf(SoundCue.Tap), rec.played)

        rule.onNodeWithTag("empty").performClick()
        assertEquals("اللمس على فراغ لا يُصدر صوتاً", listOf(SoundCue.Tap), rec.played)
    }

    @Test
    fun `material buttons are covered without touching each call site`() {
        val rec = Recorder()
        var clicked = false
        rule.setContent {
            CompositionLocalProvider(LocalSounds provides rec) {
                Box(Modifier.fillMaxSize().tapSounds()) {
                    Button(onClick = { clicked = true }, modifier = Modifier.testTag("b")) { Text("حفظ") }
                }
            }
        }
        rule.onNodeWithTag("b").performClick()
        assertEquals(true, clicked)
        assertEquals(listOf(SoundCue.Tap), rec.played)
    }

    @Test
    fun `a component can swap the generic tap for its own cue`() {
        val rec = Recorder()
        rule.setContent {
            CompositionLocalProvider(LocalSounds provides rec) {
                val cue = LocalTapCue.current
                var on by remember { mutableStateOf(false) }
                Box(Modifier.fillMaxSize().tapSounds()) {
                    Switch(on, { cue.next(if (it) SoundCue.On else SoundCue.Off); on = it }, Modifier.testTag("sw"))
                    Box(Modifier.size(1.dp)) // ثبات التخطيط
                }
            }
        }
        rule.onNodeWithTag("sw").performClick()
        rule.onNodeWithTag("sw").performClick()
        assertEquals("المفتاح يُصدر تشغيل/إيقاف لا نقرة عامة", listOf(SoundCue.On, SoundCue.Off), rec.played)
    }

    @Test
    fun `a stale custom cue does not leak into the next unrelated tap`() {
        val rec = Recorder()
        rule.setContent {
            CompositionLocalProvider(LocalSounds provides rec) {
                val cue = LocalTapCue.current
                Column(Modifier.fillMaxSize().tapSounds()) {
                    Box(Modifier.size(100.dp).testTag("a").clickable { cue.next(SoundCue.Tab) })
                    Box(Modifier.size(100.dp).testTag("b").clickable { })
                }
            }
        }
        rule.onNodeWithTag("a").performClick()
        rule.onNodeWithTag("b").performClick()
        assertEquals(listOf(SoundCue.Tab, SoundCue.Tap), rec.played)
    }

    @Test
    fun `scrolling a list of clickable rows plays nothing`() {
        val rec = Recorder()
        rule.setContent {
            CompositionLocalProvider(LocalSounds provides rec) {
                LazyColumn(Modifier.fillMaxSize().tapSounds().testTag("list")) {
                    items((1..60).toList()) { i -> Text("صف $i", Modifier.size(120.dp).clickable { }) }
                }
            }
        }
        rule.onNodeWithTag("list").performTouchInput { swipeUp() }
        assertEquals("التمرير ليس نقرة", emptyList<SoundCue>(), rec.played)
    }

    @Test
    fun `a touch cancelled by a system gesture plays nothing`() {
        val rec = Recorder()
        rule.setContent {
            CompositionLocalProvider(LocalSounds provides rec) {
                Box(Modifier.fillMaxSize().tapSounds()) { Box(Modifier.size(100.dp).testTag("btn").clickable { }) }
            }
        }
        rule.onNodeWithTag("btn").performTouchInput { down(center); cancel() }
        assertEquals("إلغاء اللمس بإيماءة النظام ليس نقرة", emptyList<SoundCue>(), rec.played)
    }
}
