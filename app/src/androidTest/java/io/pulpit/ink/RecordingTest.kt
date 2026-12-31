package io.pulpit.ink

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.pulpit.ink.data.storage.RecordingFinisher
import io.pulpit.ink.ui.audio.AudioDecoder
import io.pulpit.ink.ui.audio.SermonRecorder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.RandomAccessFile

/**
 * 실제 기기의 AAC 인코더로 이어 쓴 녹음이 끊겨도 들을 수 있는지 본다.
 * 마이크 대신 만든 음을 [SermonRecorder]와 같은 길로 눌러 넣으므로 방 안의 소리는 남지 않는다.
 */
@RunWith(AndroidJUnit4::class)
class RecordingTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun record(name: String, seconds: Int): File {
        val file = File(context.filesDir, name)
        SermonRecorder.encodeForTest(file, seconds) { i -> (kotlin.math.sin(2 * Math.PI * 220 * i / SermonRecorder.RATE) * 9000).toInt().toShort() }
        return file
    }

    private fun decodedSeconds(file: File): Double {
        var samples = 0L
        AudioDecoder.decodeToPcmStreaming(file, context, chunkSeconds = 60) { chunk, _, _ -> samples += chunk.size }
        return samples / 16000.0
    }

    @Test
    fun finishedRecordingBecomesSeekableM4a() {
        val source = record("finish_test.aac", 12)
        val done = RecordingFinisher.finish(source, 12.0)
        assertNotNull(done)
        assertEquals("m4a", done!!.file.extension)
        assertEquals(12.0, done.seconds, 0.3)
        assertEquals(12.0, decodedSeconds(done.file), 0.5)
        assertTrue("목록에 새 자리를 적기 전에는 원본이 남아 있어야 한다", source.exists())
        done.dropSource()
        assertFalse(source.exists())
        done.file.delete()
    }

    /** 실제 마이크를 열되, 저장하는 소리는 [wave]로 덮어쓴다. */
    private fun live(name: String, millis: Long, troubles: MutableList<SermonRecorder.Trouble>, wave: (ShortArray, Int) -> Unit): Pair<File, Double> {
        val file = File(context.filesDir, name); val before = SermonRecorder.synthetic
        SermonRecorder.synthetic = wave
        try {
            val recorder = SermonRecorder({ _, _ -> }) { synchronized(troubles) { troubles += it } }
            assertTrue("마이크 권한이 필요하다", recorder.start(file))
            Thread.sleep(millis)
            return file to recorder.stop()
        } finally { SermonRecorder.synthetic = before }
    }

    @Test
    fun brokenEncoderIsReopenedAndTheRecordingGoesOn() {
        var chunks = 0; val troubles = mutableListOf<SermonRecorder.Trouble>()
        val (file, seconds) = live("reopen_test.aac", 3000, troubles) { chunk, count ->
            if (++chunks == 12 || chunks == 30) throw IllegalStateException("encoder died")
            chunk.fill(0, 0, count)
        }
        assertTrue("$troubles", troubles.isEmpty())
        assertTrue("recorded ${seconds}s", seconds > 2.0)
        val done = RecordingFinisher.finish(file, seconds)!!
        assertEquals("다시 연 뒤의 소리도 같은 파일에 있어야 한다", seconds, decodedSeconds(done.file), 0.5)
        done.dropSource(); done.file.delete()
    }

    @Test
    fun recorderThatCannotGoOnSaysSo() {
        val troubles = mutableListOf<SermonRecorder.Trouble>()
        val (file, _) = live("broken_test.aac", 2500, troubles) { _, _ -> throw IllegalStateException("encoder died") }
        assertEquals(listOf(SermonRecorder.Trouble.BROKEN), troubles)
        file.delete()
    }

    @Test
    fun movedFileOpensAndHoldsEveryFrame() {
        val source = record("move_test.aac", 6); val target = File(context.filesDir, "move_test.m4a")
        val seconds = RecordingFinisher.remux(source, target)
        assertEquals(6.0, seconds!!, 0.3)
        assertEquals(seconds, RecordingFinisher.length(target) ?: -1.0, 0.1)
        source.delete(); target.delete()
    }

    @Test
    fun recordingCutInTheMiddleOfAFrameKeepsEverythingBefore() {
        val source = record("cut_test.aac", 20)
        RandomAccessFile(source, "rw").use { it.setLength(source.length() / 2 + 3) }
        val done = RecordingFinisher.finish(source, 0.0)
        assertNotNull(done)
        assertTrue("kept ${done!!.seconds}s", done.seconds in 8.5..11.5)
        assertEquals(done.seconds, decodedSeconds(done.file), 0.6)
        done.dropSource(); done.file.delete()
    }
}
