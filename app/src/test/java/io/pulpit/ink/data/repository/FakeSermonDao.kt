package io.pulpit.ink.data.repository

import io.pulpit.ink.data.db.SermonDao
import io.pulpit.ink.data.model.SermonJob
import io.pulpit.ink.data.model.SermonSegment
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/** In-memory [SermonDao] for repository tests that need jobs and their segments. */
internal class FakeSermonDao : SermonDao {
    val jobs = mutableMapOf<String, SermonJob>()
    val segments = mutableListOf<SermonSegment>()
    override fun getAllJobsFlow(): Flow<List<SermonJob>> = flowOf(jobs.values.toList())
    override fun getJobByIdFlow(jobId: String): Flow<SermonJob?> = flowOf(jobs[jobId])
    override suspend fun getJobById(jobId: String): SermonJob? = jobs[jobId]
    override suspend fun getJobsByStatus(status: String): List<SermonJob> = jobs.values.filter { it.status == status }
    override fun getSegmentsByJobIdFlow(jobId: String): Flow<List<SermonSegment>> = flowOf(segments.filter { it.jobId == jobId })
    override suspend fun getSegmentsByJobId(jobId: String): List<SermonSegment> =
        segments.filter { it.jobId == jobId }.sortedBy { it.startSec }
    override suspend fun insertJob(job: SermonJob) { jobs[job.id] = job }
    var onUpdate: () -> Unit = {}
    override suspend fun updateJob(job: SermonJob) { onUpdate(); jobs[job.id] = job }
    override suspend fun deleteJobById(jobId: String) { jobs.remove(jobId) }
    override suspend fun insertSegments(segments: List<SermonSegment>) { this.segments.addAll(segments) }
    override suspend fun findSegments(pattern: String): List<SermonSegment> =
        segments.filter { pattern.trim('%').replace("\\", "") in it.text }.sortedBy { it.startSec }
    override suspend fun updateSegmentText(segmentId: Int, text: String) {}
    override suspend fun deleteSegmentsByJobId(jobId: String) { segments.removeAll { it.jobId == jobId } }
}
