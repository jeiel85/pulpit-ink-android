package io.pulpit.ink.data.repository

import android.content.Context
import android.util.Log
import io.pulpit.ink.data.db.AppDatabase
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Process-wide scope that owns long-running transcription work so it survives the
 * AudioRecordingService stopping and the hosting Activity/ViewModel being destroyed.
 * Supports thread-safe dynamic cancellation of active running transcription jobs.
 */
object TranscriptionRunner {
    private const val TAG = "TranscriptionRunner"

    private val handler = CoroutineExceptionHandler { _, t ->
        Log.e(TAG, "Uncaught exception in transcription runner", t)
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + handler)

    // Serialize transcriptions: Whisper inference is heavy and concurrent jobs would
    // thrash CPU/memory on mid-range Android devices.
    private val runMutex = Mutex()

    // Every submitted job until it ends, running or still waiting for its turn, so both
    // can be cancelled. Guarded by this object's monitor.
    private val submitted = HashMap<String, kotlinx.coroutines.Job>()
    private var activeJobId: String? = null

    private val _waiting = kotlinx.coroutines.flow.MutableStateFlow<Set<String>>(emptySet())
    /** Jobs submitted and not finished, the running one included. */
    val pending: kotlinx.coroutines.flow.StateFlow<Set<String>> = _waiting

    /**
     * Enqueue a transcription job. Returns immediately; the caller must not assume
     * completion timing. Uses the application context so callers (services, activities)
     * cannot accidentally pin themselves alive.
     *
     * @return the coroutine job, which completes when the transcription has finished,
     *   failed or been cancelled. [io.pulpit.ink.ui.audio.TranscriptionService] joins
     *   it to know how long to keep the process in the foreground.
     */
    fun submit(
        context: Context,
        jobId: String,
        topicHint: String? = null,
        modelKey: String
    ): kotlinx.coroutines.Job {
        val appContext = context.applicationContext
        synchronized(this) {
            // Cancel any existing run if it is for the same job (safeguard)
            submitted.remove(jobId)?.cancel()
        }

        val coroutineJob = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            runMutex.withLock {
                synchronized(this@TranscriptionRunner) { activeJobId = jobId }

                val repository = SermonRepository(AppDatabase.getDatabase(appContext).sermonDao())
                try {
                    repository.transcribeJob(appContext, jobId, topicHint, modelKey)
                } catch (t: Throwable) {
                    // transcribeJob has already settled the job when the user stopped it.
                    if (t !is kotlinx.coroutines.CancellationException) {
                        Log.e(TAG, "Transcription crashed for job $jobId", t)
                        withContext(NonCancellable) { repository.markJobFailed(jobId, t.localizedMessage ?: "Transcription crashed") }
                    }
                    withContext(NonCancellable) {
                        // Backstop: if a Throwable escaped transcribeJob's own handler
                        // (e.g. failure during pre-flight, or an OOM inside that handler),
                        // make sure no stuck progress notification is left behind.
                        io.pulpit.ink.data.text.TranscriptionNotificationHelper
                            .dismissNotification(appContext, jobId)
                    }
                } finally {
                    synchronized(this@TranscriptionRunner) {
                        if (activeJobId == jobId) activeJobId = null
                    }
                }
            }
        }
        synchronized(this) {
            submitted[jobId] = coroutineJob
            _waiting.value = submitted.keys.toSet()
        }
        coroutineJob.invokeOnCompletion {
            synchronized(this) {
                if (submitted[jobId] === coroutineJob) submitted.remove(jobId)
                _waiting.value = submitted.keys.toSet()
            }
        }
        coroutineJob.start()
        return coroutineJob
    }

    /** Stop a transcription, whether it is running or still waiting for its turn. */
    fun cancel(jobId: String) {
        val job = synchronized(this) { submitted[jobId] }
        if (job != null) Log.i(TAG, "Cancellation requested: $jobId")
        job?.cancel()
    }

    /**
     * Check if a specific job is currently actively transcribing.
     */
    fun isTranscribing(jobId: String): Boolean {
        synchronized(this) {
            return activeJobId == jobId
        }
    }
}
