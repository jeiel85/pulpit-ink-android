package io.pulpit.ink.data.repository

import io.pulpit.ink.data.db.SermonDao
import io.pulpit.ink.data.model.SermonJob
import io.pulpit.ink.data.model.SermonSegment
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SermonRepositoryDeleteTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private class FakeDao : SermonDao {
        val jobs = mutableMapOf<String, SermonJob>()
        override fun getAllJobsFlow(): Flow<List<SermonJob>> = flowOf(jobs.values.toList())
        override fun getJobByIdFlow(jobId: String): Flow<SermonJob?> = flowOf(jobs[jobId])
        override suspend fun getJobById(jobId: String): SermonJob? = jobs[jobId]
        override suspend fun getJobsByStatus(status: String): List<SermonJob> = jobs.values.filter { it.status == status }
        override fun getSegmentsByJobIdFlow(jobId: String): Flow<List<SermonSegment>> = flowOf(emptyList())
        override suspend fun getSegmentsByJobId(jobId: String): List<SermonSegment> = emptyList()
        override suspend fun insertJob(job: SermonJob) { jobs[job.id] = job }
        override suspend fun updateJob(job: SermonJob) { jobs[job.id] = job }
        override suspend fun deleteJobById(jobId: String) { jobs.remove(jobId) }
        override suspend fun insertSegments(segments: List<SermonSegment>) {}
        override suspend fun updateSegmentText(segmentId: Int, text: String) {}
        override suspend fun findSegments(pattern: String): List<SermonSegment> = emptyList()
        override suspend fun deleteSegmentsByJobId(jobId: String) {}
    }

    private fun job(id: String, audio: File) =
        SermonJob(id = id, title = "t", audioPath = audio.absolutePath, durationSec = 1.0, status = "Done")

    @Test
    fun deleteJob_removesOwnedAudioFile() = runBlocking {
        val filesDir = tmp.newFolder("files")
        val audio = File(filesDir, "recordings/a.m4a").apply { parentFile!!.mkdirs(); writeText("x") }
        val dao = FakeDao().apply { jobs["1"] = job("1", audio) }

        SermonRepository(dao).deleteJob("1", ownedAudioRoots = listOf(filesDir))

        assertNull(dao.jobs["1"])
        assertFalse(audio.exists())
    }

    @Test
    fun deleteJob_keepsAudioOutsideOwnedRoots() = runBlocking {
        val filesDir = tmp.newFolder("files")
        val foreign = tmp.newFile("foreign.m4a")
        val dao = FakeDao().apply { jobs["1"] = job("1", foreign) }

        SermonRepository(dao).deleteJob("1", ownedAudioRoots = listOf(filesDir))

        assertNull(dao.jobs["1"])
        assertTrue(foreign.exists())
    }

    @Test
    fun deleteJob_withoutRoots_onlyDeletesRow() = runBlocking {
        val filesDir = tmp.newFolder("files")
        val audio = File(filesDir, "a.m4a").apply { writeText("x") }
        val dao = FakeDao().apply { jobs["1"] = job("1", audio) }

        SermonRepository(dao).deleteJob("1")

        assertNull(dao.jobs["1"])
        assertTrue(audio.exists())
    }
}
