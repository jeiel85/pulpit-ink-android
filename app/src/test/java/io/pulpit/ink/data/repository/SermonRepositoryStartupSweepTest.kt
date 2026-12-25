package io.pulpit.ink.data.repository

import io.pulpit.ink.data.model.SermonJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class SermonRepositoryStartupSweepTest {

    private fun job(id: String, status: String) =
        SermonJob(id = id, title = "제목", audioPath = "/none", durationSec = 60.0, status = status)

    @Before
    fun newProcess() {
        SermonRepository.resetStartupSweepForTest()
    }

    @Test
    fun stuckSweep_marksInterruptedJobsFailed() = runBlocking {
        val dao = FakeSermonDao().apply {
            jobs["1"] = job("1", "Transcribing")
            jobs["2"] = job("2", "Done")
        }
        SermonRepository(dao).resetStuckTranscribingJobs(isActive = { false })

        assertEquals("Failed", dao.jobs["1"]!!.status)
        assertEquals("Done", dao.jobs["2"]!!.status)
    }

    @Test
    fun stuckSweep_runsOnlyOncePerProcess() = runBlocking {
        val dao = FakeSermonDao().apply { jobs["1"] = job("1", "Transcribing") }
        val repository = SermonRepository(dao)
        repository.resetStuckTranscribingJobs(isActive = { false })

        // The user retries; the job is transcribing again. The activity is then recreated,
        // which builds a new ViewModel in the same process and asks for the sweep again.
        dao.jobs["1"] = dao.jobs["1"]!!.copy(status = "Transcribing", errorMessage = null)
        SermonRepository(dao).resetStuckTranscribingJobs(isActive = { false })

        assertEquals("Transcribing", dao.jobs["1"]!!.status)
    }

    @Test
    fun stuckSweep_skipsJobsThisProcessIsWorkingOn() = runBlocking {
        val dao = FakeSermonDao().apply {
            jobs["running"] = job("running", "Transcribing")
            jobs["orphan"] = job("orphan", "Transcribing")
        }
        SermonRepository(dao).resetStuckTranscribingJobs(isActive = { it == "running" })

        assertEquals("Transcribing", dao.jobs["running"]!!.status)
        assertEquals("Failed", dao.jobs["orphan"]!!.status)
    }
}
