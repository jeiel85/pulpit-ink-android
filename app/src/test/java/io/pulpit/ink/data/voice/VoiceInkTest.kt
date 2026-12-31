package io.pulpit.ink.data.voice

import io.pulpit.ink.ui.audio.SermonRecorder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.math.PI
import kotlin.math.sin

class VoiceInkTest {
    @get:Rule val folder = TemporaryFolder()

    private fun tone(maker: VoiceInkMaker, rate: Int, hz: Double, seconds: Double, amp: Double) =
        maker.feed(FloatArray((rate * seconds).toInt()) { (amp * sin(2 * PI * hz * it / rate)).toFloat() })

    @Test
    fun oneStepEveryTwentiethOfASecondWhateverTheRate() {
        for (rate in listOf(8000, 16000, 44100)) {
            val maker = VoiceInkMaker(rate); tone(maker, rate, 150.0, 10.0, 0.2)
            assertEquals("rate $rate", 200.0, maker.size.toDouble(), 3.0)
        }
    }

    @Test
    fun silenceIsThinAndVoiceIsThick() {
        val maker = VoiceInkMaker(16000)
        maker.feed(FloatArray(16000 * 3)); tone(maker, 16000, 150.0, 2.0, 0.3); maker.feed(FloatArray(16000 * 2))
        val ink = maker.copy()
        assertTrue((10 until 55).all { ink.loud(it) < 0.05f })
        assertTrue((64 until 98).all { ink.loud(it) > 0.6f })
        assertTrue("다시 조용해지면 붓이 떨어진다", (106 until 138).all { ink.loud(it) < 0.05f })
    }

    @Test
    fun higherVoiceSitsHigher() {
        fun at(hz: Double): Float { val m = VoiceInkMaker(16000); m.feed(FloatArray(8000)); tone(m, 16000, hz, 2.0, 0.3); return m.pitchNow }
        assertTrue(at(100.0) < at(160.0)); assertTrue(at(160.0) < at(260.0))
    }

    @Test
    fun quietRoomStillShowsTheVoice() {
        val maker = VoiceInkMaker(16000)
        maker.feed(FloatArray(16000 * 2) { ((it * 7919 % 100) - 50) / 50f * 0.0006f }); tone(maker, 16000, 140.0, 3.0, 0.012)
        assertTrue("먼 마이크의 작은 목소리: ${maker.loudNow}", maker.loudNow > 0.35f)
    }

    @Test
    fun shrinkingKeepsTheShape() {
        val maker = VoiceInkMaker(16000)
        repeat(10) { tone(maker, 16000, 150.0, 2.0, 0.3); maker.feed(FloatArray(16000 * 2)) }
        val small = maker.copy().shrink(40)
        assertEquals(40, small.size)
        assertTrue(small.loud(1) > small.loud(3))
    }

    @Test
    fun cutFileLosesOnlyTheBrokenStep() {
        val file = folder.newFile("a.ink"); file.writeBytes(ByteArray(3 * 50 + 2) { 9 })
        assertEquals(50, VoiceInk.read(file)!!.size)
        assertNull(VoiceInk.read(java.io.File(folder.root, "none.ink")))
    }

    @Test
    fun adtsHeaderTellsLengthRateAndChannel() {
        val packet = ByteArray(7 + 371); SermonRecorder.adts(packet, 371)
        fun u(i: Int) = packet[i].toInt() and 255
        assertEquals("sync", 0xFFF, u(0) shl 4 or (u(1) shr 4))
        assertEquals("AAC-LC", 1, u(2) shr 6)
        assertEquals("44.1kHz", 4, u(2) shr 2 and 15)
        assertEquals("mono", 1, (u(2) and 1 shl 2) or (u(3) shr 6))
        assertEquals("frame length", 378, (u(3) and 3 shl 11) or (u(4) shl 3) or (u(5) shr 5))
    }
}
