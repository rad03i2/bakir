package com.bakir.makhzan.presentation

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SoundsTest {
    private var now = 1_000L

    @Test
    fun `identical cue is debounced`() {
        val g = SoundGate(exclusive = false, nowMs = { now })
        assertTrue(g.allow(SoundCue.Tap))
        now += 10
        assertFalse(g.allow(SoundCue.Tap), "ضغطة مكررة خلال 35ms")
        now += 40
        assertTrue(g.allow(SoundCue.Tap))
    }

    @Test
    fun `exclusive player protects a more important sound until it ends`() {
        val g = SoundGate(exclusive = true, nowMs = { now })
        assertTrue(g.allow(SoundCue.Success))
        now += 100
        assertFalse(g.allow(SoundCue.Tap), "النقرة تقطع النجاح في ويندوز لو سُمح بها")
        assertTrue(g.allow(SoundCue.Error), "الأعلى أهمية يمرّ")
        now += SoundCue.Error.durationMs + 1L
        assertTrue(g.allow(SoundCue.Tap), "بعد انتهاء الصوت الأهم تعود النقرات")
    }

    @Test
    fun `mixing player never blocks on priority`() {
        val g = SoundGate(exclusive = false, nowMs = { now })
        assertTrue(g.allow(SoundCue.Notify))
        now += 100
        assertTrue(g.allow(SoundCue.Tap))
    }

    @Test
    fun `notice cue follows error flag`() {
        assertEquals(SoundCue.Error, SoundCue.forNotice(isError = true, cue = SoundCue.Add))
        assertEquals(SoundCue.Warning, SoundCue.forNotice(isError = true, cue = SoundCue.Warning))
        assertEquals(null, SoundCue.Warning.file)
        assertEquals(SoundCue.Add, SoundCue.forNotice(isError = false, cue = SoundCue.Add))
        assertEquals(SoundCue.Success, SoundCue.forNotice(isError = false))
    }

    @Test
    fun `cue ids are unique and every sound file belongs to a cue`() {
        assertEquals(SoundCue.entries.size, SoundCue.entries.map { it.id }.toSet().size)
        val dir = File(System.getProperty("sounds.dir") ?: error("sounds.dir"))
        val files = dir.listFiles { f -> f.extension == "wav" }!!.map { it.nameWithoutExtension }.toSet()
        // كل عيّنة مستعملة بمفتاح، وكل مفتاح يشير إلى عيّنة موجودة
        assertEquals(SoundCue.entries.mapNotNull { it.file }.toSet(), files)
        for (f in files) assertTrue(wavMillis(File(dir, "$f.wav")) > 50, f)
    }

    /** مدة ملف WAV بالمللي ثانية من الترويسة (PCM أحادي/ستيريو). */
    private fun wavMillis(f: File): Int {
        val b = ByteBuffer.wrap(f.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0x46464952, b.getInt(0), "RIFF")
        var pos = 12
        var rate = 0
        var frameBytes = 0
        while (pos + 8 <= b.limit()) {
            val id = b.getInt(pos)
            val size = b.getInt(pos + 4)
            if (id == 0x20746d66) { // "fmt "
                val ch = b.getShort(pos + 10).toInt()
                rate = b.getInt(pos + 12)
                frameBytes = ch * b.getShort(pos + 22).toInt() / 8
            } else if (id == 0x61746164) { // "data"
                return (size.toLong() * 1000 / (rate.toLong() * frameBytes)).toInt()
            }
            pos += 8 + size + (size and 1)
        }
        error("لا data في ${f.name}")
    }
}
