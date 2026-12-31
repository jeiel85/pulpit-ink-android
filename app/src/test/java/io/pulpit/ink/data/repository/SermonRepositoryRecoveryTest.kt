package io.pulpit.ink.data.repository

import io.pulpit.ink.data.model.SermonJob
import io.pulpit.ink.data.model.SermonSegment
import io.pulpit.ink.data.storage.RecordingFinisher
import io.pulpit.ink.data.voice.VoiceInk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 앱이 녹음 도중에 꺼져도 그때까지의 설교가 남는지 본다. */
class SermonRepositoryRecoveryTest {
    @get:Rule val folder = TemporaryFolder()
    private val dao = FakeSermonDao()
    private val repository = SermonRepository(dao)

    @Before fun newProcess() = SermonRepository.resetStartupSweepForTest()

    @Test
    fun recordingIsListedBeforeItEnds() = runBlocking {
        repository.beginRecording("a", "주일 설교", "/r/a.aac")
        assertEquals("Recording", dao.jobs["a"]!!.status)
        assertEquals("/r/a.aac", dao.jobs["a"]!!.audioPath)
    }

    @Test
    fun cutRecordingComesBackWithItsRealLength() = runBlocking {
        repository.beginRecording("a", "주일 설교", "/r/a.aac")
        val count = repository.recoverInterruptedRecordings({ false }) { RecordingFinisher.Finished(File("/r/a.m4a"), 1830.5) }
        val job = dao.jobs["a"]!!
        assertEquals(1, count)
        assertEquals("Pending", job.status)
        assertEquals(1830.5, job.durationSec, 0.0)
        assertTrue(job.audioPath.endsWith("a.m4a"))
        assertEquals("주일 설교", job.title)
        assertNotNull(job.errorMessage)
    }

    /** 새 자리를 적는 순간에 앱이 꺼져도 목록이 가리키는 파일은 늘 있어야 한다. */
    @Test
    fun originalIsRemovedOnlyAfterTheListPointsAtTheNewFile() = runBlocking {
        val aac = folder.newFile("a.aac"); val m4a = folder.newFile("a.m4a"); var there = false
        repository.beginRecording("a", "주일 설교", aac.path)
        dao.onUpdate = { there = aac.exists() }
        repository.updateJobAudio("a", RecordingFinisher.Finished(m4a, 12.0, aac))
        assertTrue("목록을 고칠 때까지 원본이 있어야 한다", there)
        assertEquals(m4a.absolutePath, dao.jobs["a"]!!.audioPath)
        assertFalse(aac.exists()); assertTrue(m4a.exists())
    }

    @Test
    fun originalStaysWhenTheListCannotBeUpdated() = runBlocking {
        val aac = folder.newFile("a.aac"); val m4a = folder.newFile("a.m4a")
        repository.beginRecording("a", "주일 설교", aac.path)
        dao.onUpdate = { throw IllegalStateException("disk full") }
        try { repository.updateJobAudio("a", RecordingFinisher.Finished(m4a, 12.0, aac)) } catch (_: IllegalStateException) {}
        assertEquals(aac.path, dao.jobs["a"]!!.audioPath)
        assertTrue(aac.exists())
    }

    @Test
    fun deletingARecordingRemovesBothForms() = runBlocking {
        val aac = folder.newFile("a.aac"); val m4a = folder.newFile("a.m4a"); val other = folder.newFile("b.m4a")
        repository.beginRecording("a", "주일 설교", aac.path)
        repository.deleteJob("a", listOf(folder.root))
        assertFalse(aac.exists()); assertFalse(m4a.exists()); assertTrue(other.exists())
    }

    @Test
    fun runningRecordingIsLeftAlone() = runBlocking {
        repository.beginRecording("a", "주일 설교", "/r/a.aac")
        repository.recoverInterruptedRecordings({ it == "a" }) { error("지금 하는 녹음을 건드렸다") }
        assertEquals("Recording", dao.jobs["a"]!!.status)
    }

    @Test
    fun recordingWithoutSoundIsToldNotDropped() = runBlocking {
        repository.beginRecording("a", "주일 설교", "/r/a.aac")
        assertEquals(0, repository.recoverInterruptedRecordings({ false }) { null })
        assertEquals("Failed", dao.jobs["a"]!!.status)
    }

    @Test
    fun endingKeepsTheTitleTypedWhileRecording() = runBlocking {
        repository.beginRecording("a", "제목 없는 설교", "/r/a.aac")
        repository.endRecording("a", " 광야에 난 길 ", 61.2)
        assertEquals("광야에 난 길", dao.jobs["a"]!!.title)
        repository.endRecording("a", "", 61.2)
        assertEquals("빈 제목은 앞 제목을 지우지 않는다", "광야에 난 길", dao.jobs["a"]!!.title)
    }

    @Test
    fun jobLeftBy185WhileTranscribingLiveGetsItsAudioRepaired() = runBlocking {
        dao.jobs["old"] = SermonJob("old", "옛 녹음", "/r/old.wav", 0.0, "Transcribing")
        repository.resetStuckTranscribingJobs({ false }) { RecordingFinisher.Finished(File("/r/old.wav"), 95.0) }
        assertEquals("Failed", dao.jobs["old"]!!.status)
        assertEquals(95.0, dao.jobs["old"]!!.durationSec, 0.0)
    }

    @Test
    fun unfinishedWavHeaderIsRepairedAndAFinishedOneIsNotTouched() {
        fun wav(size: Int, said: Int) = folder.newFile().apply {
            val head = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).put("RIFF".toByteArray()).putInt(if (said == 0) 0 else said + 36).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(44100).putInt(88200).putShort(2).putShort(16).put("data".toByteArray()).putInt(said)
            writeBytes(head.array() + ByteArray(size))
        }
        fun int(file: File, at: Int) = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN).getInt(at)
        val cut = wav(5000, 0); RecordingFinisher.repairWav(cut)
        assertEquals(5000, int(cut, 40)); assertEquals(5036, int(cut, 4))
        val whole = wav(5000, 4800); RecordingFinisher.repairWav(whole)
        assertEquals(4800, int(whole, 40))
    }

    @Test
    fun deletingTakesTheSoundAndTheStrokeWithIt() = runBlocking {
        val audio = File(folder.root, "recordings/a.m4a").apply { parentFile!!.mkdirs(); writeText("x") }
        val ink = VoiceInk.file(folder.root, "a").apply { parentFile!!.mkdirs(); writeText("xyz") }
        dao.jobs["a"] = SermonJob("a", "t", audio.path, 1.0, "Done")
        repository.deleteJob("a", listOf(folder.root))
        assertNull(dao.jobs["a"]); assertFalse(audio.exists()); assertFalse(ink.exists())
    }

    @Test
    fun searchFindsWordsInTheText() = runBlocking {
        dao.segments += SermonSegment(1, "a", 0.0, 1.0, "아직도 거리가 먼데"); dao.segments += SermonSegment(2, "b", 0.0, 1.0, "다른 이야기")
        assertEquals(mapOf("a" to "아직도 거리가 먼데"), repository.jobsMentioning("거리가"))
    }
}
