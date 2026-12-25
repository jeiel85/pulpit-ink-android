package io.pulpit.ink.data.repository

import io.pulpit.ink.data.model.SermonJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SermonRepositoryRenameTest {

    private fun job(id: String, title: String) =
        SermonJob(id = id, title = title, audioPath = "/none", durationSec = 60.0, status = "Done")

    @Test
    fun renameJob_updatesTitleAndTheQuotesOfIt() = runBlocking {
        val dao = FakeSermonDao().apply {
            jobs["1"] = job("1", "옛 제목").copy(
                outline = "# 옛 제목\n\n## 1. 설교 도입 (Introduction)\n",
                summary = "오늘 선포된 설교 「옛 제목」에서는 감사합니다."
            )
        }
        assertTrue(SermonRepository(dao).renameJob("1", "  새 제목 "))

        val renamed = dao.jobs["1"]!!
        assertEquals("새 제목", renamed.title)
        assertEquals("# 새 제목\n\n## 1. 설교 도입 (Introduction)\n", renamed.outline)
        assertEquals("오늘 선포된 설교 「새 제목」에서는 감사합니다.", renamed.summary)
    }

    @Test
    fun renameJob_rejectsBlankTitleAndUnknownJob() = runBlocking {
        val dao = FakeSermonDao().apply { jobs["1"] = job("1", "제목") }
        val repository = SermonRepository(dao)

        assertFalse(repository.renameJob("1", "   "))
        assertFalse(repository.renameJob("missing", "새 제목"))
        assertEquals("제목", dao.jobs["1"]!!.title)
    }
}
