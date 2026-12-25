package io.pulpit.ink.data.repository

import io.pulpit.ink.data.api.TimedText
import io.pulpit.ink.data.model.SermonJob
import io.pulpit.ink.data.model.SermonSegment
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SermonRepositorySegmentTimesTest {

    private fun job(id: String, status: String, title: String = "제목") =
        SermonJob(id = id, title = title, audioPath = "/none", durationSec = 60.0, status = status)

    @Test
    fun autoCorrect_keepsEachSegmentsTimes() = runBlocking {
        val dao = FakeSermonDao().apply {
            jobs["1"] = job("1", "Done")
            segments += SermonSegment(id = 1, jobId = "1", startSec = 0.0, endSec = 4.2, text = "주님,감사합니다.", speaker = "설교자")
            segments += SermonSegment(id = 2, jobId = "1", startSec = 4.2, endSec = 31.7, text = "하나님 아버지 안에서 우리는 하나입니다.", speaker = "설교자")
        }
        assertTrue(SermonRepository(dao).runAutoCorrect("1"))

        val after = dao.getSegmentsByJobId("1")
        assertEquals(2, after.size)
        assertEquals("주님, 감사합니다.", after[0].text)
        assertEquals(0.0, after[0].startSec, 0.0)
        assertEquals(4.2, after[0].endSec, 0.0)
        assertEquals("하나님 아버지 안에서 우리는 하나입니다.", after[1].text)
        assertEquals(4.2, after[1].startSec, 0.0)
        assertEquals(31.7, after[1].endSec, 0.0)
        assertEquals("Done", dao.jobs["1"]!!.status)
    }

    @Test
    fun finalizeLiveTranscription_storesTheTimesWhisperReported() = runBlocking {
        val dao = FakeSermonDao().apply {
            jobs["1"] = job("1", "Transcribing", title = "주일 설교")
            // Per-chunk preview written while recording; replaced on finalize.
            segments += SermonSegment(jobId = "1", startSec = 0.0, endSec = 120.0, text = "미리보기")
        }
        val finalized = SermonRepository(dao).finalizeLiveTranscription(
            "1",
            listOf(
                TimedText(0.0, 3.5, "오늘은 감사에 대해 나누겠습니다."),
                TimedText(3.5, 3.5, "   "),
                TimedText(121.25, 130.0, "하나님이 세상을 이처럼 사랑하셨습니다.")
            )
        )
        assertTrue(finalized)

        val stored = dao.getSegmentsByJobId("1")
        assertEquals(2, stored.size)
        assertEquals("오늘은 감사에 대해 나누겠습니다.", stored[0].text)
        assertEquals(0.0, stored[0].startSec, 0.0)
        assertEquals(3.5, stored[0].endSec, 0.0)
        assertEquals("하나님이 세상을 이처럼 사랑하셨습니다.", stored[1].text)
        assertEquals(121.25, stored[1].startSec, 0.0)
        assertEquals(130.0, stored[1].endSec, 0.0)
        assertEquals("Done", dao.jobs["1"]!!.status)
        assertEquals("주일 설교", dao.jobs["1"]!!.title)
    }
}
