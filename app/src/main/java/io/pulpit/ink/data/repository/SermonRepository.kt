package io.pulpit.ink.data.repository

import android.content.Context
import io.pulpit.ink.data.api.SpeechToTextEngineFactory
import io.pulpit.ink.data.api.TimedText
import io.pulpit.ink.data.api.WhisperLib
import io.pulpit.ink.data.api.WhisperModelConfig
import io.pulpit.ink.data.api.WhisperModelManager
import io.pulpit.ink.data.api.WhisperOptions
import io.pulpit.ink.data.text.OfflineTextProcessor
import io.pulpit.ink.data.text.Paragraphs
import io.pulpit.ink.data.text.TranscriptionNotificationHelper
import io.pulpit.ink.data.text.TranscriptCleaner
import io.pulpit.ink.data.db.SermonDao
import io.pulpit.ink.data.model.SermonJob
import io.pulpit.ink.data.model.SermonSegment
import io.pulpit.ink.data.storage.RecordingFiles
import io.pulpit.ink.data.storage.RecordingFinisher
import io.pulpit.ink.data.voice.VoiceInk
import io.pulpit.ink.data.voice.VoiceInkMaker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID

class SermonRepository(private val sermonDao: SermonDao) {

    val allJobs: Flow<List<SermonJob>> = sermonDao.getAllJobsFlow()

    fun getJobByIdFlow(jobId: String): Flow<SermonJob?> = sermonDao.getJobByIdFlow(jobId)

    fun getSegmentsFlow(jobId: String): Flow<List<SermonSegment>> = sermonDao.getSegmentsByJobIdFlow(jobId)

    /**
     * Delete a job. When [ownedAudioRoots] is given, the job's audio file is deleted too,
     * but only if it lies inside one of those app-private directories (imported or
     * recorded copies) — never an arbitrary path.
     */
    suspend fun deleteJob(jobId: String, ownedAudioRoots: List<File> = emptyList()) {
        // Stop first: a transcription still running would write to the row it is losing.
        TranscriptionRunner.cancel(jobId)
        val audioPath = if (ownedAudioRoots.isEmpty()) null else sermonDao.getJobById(jobId)?.audioPath
        sermonDao.deleteJobById(jobId)
        if (!audioPath.isNullOrBlank()) {
            val audio = File(audioPath)
            if (RecordingFiles.isInsideAny(audio, ownedAudioRoots)) {
                withContext(Dispatchers.IO) {
                    if (audio.exists() && !audio.delete()) {
                        android.util.Log.w("SermonRepository", "Could not delete audio for job $jobId")
                    }
                    // A recording being moved from .aac to .m4a exists twice for a moment.
                    if (audio.extension == "aac" || audio.extension == "m4a") listOf("aac", "m4a").forEach { File(audio.parentFile, "${audio.nameWithoutExtension}.$it").delete() }
                    ownedAudioRoots.forEach { VoiceInk.file(it, jobId).delete() }
                }
            }
        }
    }

    suspend fun updateSegmentText(segmentId: Int, text: String) {
        sermonDao.updateSegmentText(segmentId, text)
    }

    /**
     * Force a job into the Failed state. Safe to call from cleanup paths — runs in
     * NonCancellable so the DB write completes even if the caller's scope was cancelled.
     */
    suspend fun markJobFailed(jobId: String, message: String) {
        withContext(NonCancellable) {
            val job = sermonDao.getJobById(jobId) ?: return@withContext
            sermonDao.updateJob(job.copy(status = "Failed", errorMessage = message))
        }
    }

    /**
     * Sweep orphaned `Transcribing` jobs left behind by a previous process. Transcription
     * cannot survive process death, so a job still marked Transcribing when a new process
     * starts was interrupted.
     *
     * Runs at most once per process: the ViewModel that calls this is recreated whenever
     * the activity is, while the process (and the transcription it is running) lives on.
     * A job this process is transcribing right now is skipped as well.
     *
     * @param isActive whether a job is being transcribed in this process.
     * @param repair makes a leftover audio file playable; null leaves the job as it is.
     */
    suspend fun resetStuckTranscribingJobs(
        isActive: (String) -> Boolean = { TranscriptionRunner.isTranscribing(it) },
        repair: suspend (SermonJob) -> RecordingFinisher.Finished? = { null }
    ) {
        if (!startupSweepDone.compareAndSet(false, true)) return
        val stuck = sermonDao.getJobsByStatus("Transcribing").filterNot { isActive(it.id) }
        if (stuck.isEmpty()) return
        val msg = if (Locale.getDefault().language == "ko")
            "앱이 꺼져서 옮기던 일이 멈췄어요. 녹음은 그대로 있어요."
        else
            "Transcription stopped because the app was closed. The recording is safe."
        stuck.forEach { job ->
            // Up to 1.8.5, a recording transcribed while it ran had no length until it was
            // stopped, so a job cut off there needs its audio made playable first.
            val kept = if (job.durationSec <= 0.0) repair(job) else null
            sermonDao.updateJob(job.copy(
                status = "Failed", errorMessage = msg,
                audioPath = kept?.file?.absolutePath ?: job.audioPath, durationSec = kept?.seconds ?: job.durationSec
            ))
            kept?.dropSource()
        }
    }

    /**
     * Bring back recordings that were cut off: the app was killed, or the phone switched
     * off, while the microphone was running. The audio on disk is good up to that moment,
     * so the job is given its real length and waits to be transcribed.
     *
     * @param isActive whether a job is being recorded in this process right now.
     * @param finish makes the leftover file playable; null when nothing usable was kept.
     */
    suspend fun recoverInterruptedRecordings(
        isActive: (String) -> Boolean,
        finish: suspend (SermonJob) -> RecordingFinisher.Finished?
    ): Int {
        var recovered = 0
        sermonDao.getJobsByStatus("Recording").filterNot { isActive(it.id) }.forEach { job ->
            val kept = finish(job)
            val latest = sermonDao.getJobById(job.id) ?: return@forEach
            val isKo = Locale.getDefault().language == "ko"
            if (kept == null) {
                sermonDao.updateJob(latest.copy(status = "Failed", errorMessage = if (isKo) "녹음이 시작되자마자 끊겨 소리가 남지 않았어요." else "The recording was cut off before any sound was saved."))
            } else {
                recovered++
                sermonDao.updateJob(latest.copy(
                    status = "Pending", audioPath = kept.file.absolutePath, durationSec = kept.seconds,
                    errorMessage = if (isKo) "녹음이 도중에 끊겼어요. 끊기기 전까지는 모두 저장했어요." else "The recording was cut off. Everything up to that moment was saved."
                ))
                kept.dropSource()
            }
        }
        return recovered
    }

    /** Create the row for a recording that is starting, so it can be found again if it is cut off. */
    suspend fun beginRecording(jobId: String, title: String, audioPath: String) {
        sermonDao.insertJob(SermonJob(id = jobId, title = title, audioPath = audioPath, durationSec = 0.0, status = "Recording"))
    }

    /** The microphone has stopped: keep the sound first, whatever happens to the text later. */
    suspend fun endRecording(jobId: String, title: String?, durationSec: Double, status: String = "Pending", note: String? = null) {
        withContext(NonCancellable) {
            val job = sermonDao.getJobById(jobId) ?: return@withContext
            sermonDao.updateJob(job.copy(title = title?.trim()?.ifBlank { null } ?: job.title, durationSec = durationSec, status = status, errorMessage = note))
        }
    }

    /** Ids of sermons whose text contains [query]; used by the library search. */
    suspend fun jobsMentioning(query: String): Map<String, String> {
        val like = "%" + query.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
        val found = LinkedHashMap<String, String>()
        sermonDao.findSegments(like).forEach { if (it.jobId !in found) found[it.jobId] = it.text }
        return found
    }

    /**
     * Change a sermon's title. The generated outline and summary quote the title, so
     * those quotes are kept in step. Returns false for a blank title or unknown job.
     */
    suspend fun renameJob(jobId: String, newTitle: String): Boolean {
        val title = newTitle.trim()
        if (title.isEmpty()) return false
        val job = sermonDao.getJobById(jobId) ?: return false
        if (job.title == title) return true
        val oldHeading = "# ${job.title}\n"
        val outline = job.outline?.let {
            if (it.startsWith(oldHeading)) "# $title\n" + it.removePrefix(oldHeading) else it
        }
        val summary = job.summary
            ?.replace("「${job.title}」", "「$title」")
            ?.replace("\"${job.title}\"", "\"$title\"")
        sermonDao.updateJob(job.copy(title = title, outline = outline, summary = summary))
        return true
    }

    suspend fun createNewJob(title: String, audioPath: String, durationSec: Double): String {
        val jobId = UUID.randomUUID().toString()
        val job = SermonJob(
            id = jobId,
            title = title,
            audioPath = audioPath,
            durationSec = durationSec,
            status = "Pending"
        )
        sermonDao.insertJob(job)
        return jobId
    }

    /**
     * Transcribe audio with Whisper, then post-process entirely offline
     * (summary / outline / scripture / proper nouns / keywords / title).
     * No API key or internet required.
     */
    suspend fun transcribeJob(
        context: Context,
        jobId: String,
        topicHint: String? = null,
        selectedModelKey: String = "base"
    ): Boolean = withContext(Dispatchers.IO) {
        val job = sermonDao.getJobById(jobId) ?: return@withContext false
        val isKo = java.util.Locale.getDefault().language == "ko"
        val title = job.title

        // --- Pre-flight: fail fast and DO NOT mark Transcribing if we can't actually run.
        val audioFile = File(job.audioPath)
        if (!audioFile.exists() || audioFile.length() == 0L) {
            settleUnfinished(jobId, if (isKo) "녹음 파일을 찾을 수 없어요." else "The audio file is missing.")
            return@withContext false
        }
        if (!WhisperLib.isLibraryLoaded) {
            settleUnfinished(
                jobId,
                if (isKo) "받아 적는 엔진을 열지 못했어요. 앱을 다시 설치해 보세요."
                else "The speech engine could not be opened. Try reinstalling the app."
            )
            return@withContext false
        }
        val modelManager = WhisperModelManager(context)
        var modelConfig = WhisperModelConfig.fromKey(selectedModelKey)
        var effectiveModelKey = selectedModelKey
        if (!modelManager.isModelDownloaded(modelConfig)) {
            // Fallback dynamically to any model that is downloaded (e.g. tiny)
            val downloadedFallback = WhisperModelConfig.values().firstOrNull { modelManager.isModelDownloaded(it) }
            if (downloadedFallback != null) {
                modelConfig = downloadedFallback
                effectiveModelKey = downloadedFallback.modelKey
                android.util.Log.i("SermonRepository", "Selected model '$selectedModelKey' is not downloaded. Seamlessly falling back to downloaded model: '$effectiveModelKey'")
            } else {
                settleUnfinished(
                    jobId,
                    if (isKo) "받아 적는 모델이 아직 없어요. 모델을 받으면 바로 옮길 수 있어요."
                    else "No speech model is installed yet. Download one to transcribe this recording."
                )
                return@withContext false
            }
        }

        // All pre-flight checks passed — claim the job.
        sermonDao.updateJob(job.copy(status = "Transcribing", errorMessage = null))

        try {
            fun tell(state: Writing) {
                setWriting(jobId, state)
                TranscriptionNotificationHelper.showProgress(context, jobId, title, state)
            }
            var state = Writing(Writing.Stage.OPENING)
            tell(state)

            val engine = SpeechToTextEngineFactory.getEngine(context, effectiveModelKey)

            // Voice strokes are drawn from this same decode when the recording has none yet
            // (imported audio, or a recording made before 2.0).
            val inkFile = VoiceInk.file(context.filesDir, jobId)
            val inkPart = File(inkFile.path + ".part")
            val maker = if (inkFile.exists()) null else VoiceInkMaker(16_000)

            val rawSegments = engine.transcribe(
                audioFile,
                effectiveModelKey,
                WhisperOptions.whisperLanguage(context),
                WhisperOptions.initialPrompt(topicHint),
                onChunk = { pcm, startSec ->
                    if (maker != null) try {
                        maker.feed(pcm)
                        inkFile.parentFile?.mkdirs()
                        val ink = maker.copy()
                        inkPart.outputStream().use { ink.writeTo(it) }
                        state = state.copy(ink = ink)
                    } catch (e: java.io.IOException) {
                        android.util.Log.w("SermonRepository", "Voice strokes not saved", e)
                    }
                    if (state.stage != Writing.Stage.WRITING) state = state.copy(stage = Writing.Stage.WRITING, second = startSec)
                    tell(state)
                },
                onSegments = { fresh ->
                    val clean = correctSegments(fresh)
                    state = state.copy(
                        second = maxOf(state.second, fresh.lastOrNull()?.endSec ?: 0.0),
                        // A repeated line is Whisper stuttering; the finished text drops it too.
                        lines = (state.lines + clean.filter { it.text != state.lines.lastOrNull()?.text }).takeLast(Writing.KEPT_LINES)
                    )
                    setWriting(jobId, state)
                }
            ) { percent ->
                if (percent in 0..100 && percent != state.percent) {
                    state = state.copy(percent = percent, second = maxOf(state.second, percent / 100.0 * job.durationSec))
                    tell(state)
                }
            }
            if (maker != null) { inkFile.delete(); inkPart.renameTo(inkFile) }

            tell(state.copy(stage = Writing.Stage.SORTING, percent = 100))

            val segments = correctSegments(rawSegments)
            val correctedTranscript = paragraphText(segments)

            // Empty-transcript path: Whisper found no speech (silent/very short
            // recording). Treat as a successful no-op with a placeholder note so the
            // sermon list shows "Done", not a red "Failed" badge.
            if (correctedTranscript.isBlank()) {
                withContext(NonCancellable) {
                    // IMPORTANT: update the job row via `@Update` (not `@Insert REPLACE`),
                    // otherwise the row is delete-and-reinserted and the CASCADE foreign
                    // key on sermon_segments would wipe out the segments we just wrote.
                    sermonDao.updateJob(
                        // Read again: the title may have been changed while Whisper was running.
                        (sermonDao.getJobById(jobId) ?: job).copy(
                            status = "Done",
                            errorMessage = null,
                            summary = null,
                            outline = null,
                            bibleRefs = null,
                            properNouns = null,
                            keywords = null
                        )
                    )
                    writePlaceholderSegment(jobId, job.durationSec, isKo)
                }
                TranscriptionNotificationHelper.showDone(context, jobId, title)
                return@withContext true
            }

            val latest = sermonDao.getJobById(jobId) ?: job
            val finalTitle = computeOfflineTitle(latest.title, correctedTranscript)
            val summary = OfflineTextProcessor.generateSummary(finalTitle, correctedTranscript)
            val refs = OfflineTextProcessor.extractBibleReferences(correctedTranscript)
            val outline = OfflineTextProcessor.generateSermonOutline(finalTitle, correctedTranscript, refs)
            val nouns = OfflineTextProcessor.extractProperNouns(correctedTranscript)
            val keywords = OfflineTextProcessor.extractKeywords(correctedTranscript)

            // Persist final state under NonCancellable so a late scope cancellation can't
            // leave the job stuck at Transcribing with completed text already in memory.
            // Order matters: update the parent row FIRST via `@Update`, then write child
            // segments. `@Insert REPLACE` would delete-and-reinsert the parent, which
            // CASCADEs to wipe the segments we'd just written (foreign key on
            // sermon_segments.jobId). Using `@Update` keeps the row's primary key stable.
            withContext(NonCancellable) {
                sermonDao.updateJob(
                    latest.copy(
                        title = finalTitle,
                        status = "Done",
                        errorMessage = null,
                        summary = summary,
                        outline = outline,
                        bibleRefs = refs,
                        properNouns = nouns,
                        keywords = keywords
                    )
                )
                writeTimedSegments(jobId, segments)
            }

            TranscriptionNotificationHelper.showDone(context, jobId, finalTitle)
            return@withContext true
        } catch (t: Throwable) {
            // Catch Throwable, not just Exception: OutOfMemoryError (the most common
            // failure on long recordings / low-memory devices) is an Error, so a
            // `catch (Exception)` would silently miss it — leaving the ongoing progress
            // notification frozen in the status bar and never marking the job failed here.
            val isCancelled = t is kotlinx.coroutines.CancellationException
            val errorMsg = when {
                isCancelled -> null
                t is OutOfMemoryError ->
                    if (isKo) "메모리가 모자라 끝까지 옮기지 못했어요. 다른 앱을 닫거나 더 작은 모델로 바꿔 다시 해 보세요."
                    else "Ran out of memory while transcribing. Close other apps or pick a smaller model, then try again."
                else -> t.localizedMessage ?: "Transcription failed"
            }

            withContext(NonCancellable) { settleUnfinished(jobId, errorMsg) }

            // On any terminal failure/cancellation, REMOVE the status-bar progress
            // notification rather than leaving a stuck/ongoing entry behind. The failure
            // is already surfaced in-app on the detail screen.
            TranscriptionNotificationHelper.dismissNotification(context, jobId)

            if (t is kotlinx.coroutines.CancellationException) throw t
            return@withContext false
        } finally {
            setWriting(jobId, null)
        }
    }

    /**
     * End an attempt that produced no new text. The recording is untouched, so a sermon
     * that already had a transcript goes back to it, and one that had none waits to be
     * transcribed again.
     *
     * @param error what went wrong, or null when the user stopped it.
     */
    private suspend fun settleUnfinished(jobId: String, error: String?) {
        val job = sermonDao.getJobById(jobId) ?: return
        val hasText = sermonDao.getSegmentsByJobId(jobId).isNotEmpty()
        val status = if (hasText) "Done" else if (error == null) "Pending" else "Failed"
        sermonDao.updateJob(job.copy(status = status, errorMessage = error))
    }

    /** Mark a job as actively transcribing (used when the live path claims a job at record start). */
    suspend fun markJobTranscribing(jobId: String) {
        withContext(NonCancellable) {
            val job = sermonDao.getJobById(jobId) ?: return@withContext
            sermonDao.updateJob(job.copy(status = "Transcribing", errorMessage = null))
        }
    }

    /**
     * Append a single live "preview" segment as a chunk finishes transcribing during
     * incremental recording, so the detail screen fills in progressively. These preview
     * segments are replaced by the properly-structured ones in [finalizeLiveTranscription].
     */
    suspend fun appendLiveSegment(jobId: String, startSec: Double, endSec: Double, text: String) {
        if (text.isBlank()) return
        val isKo = Locale.getDefault().language == "ko"
        sermonDao.insertSegments(
            listOf(
                SermonSegment(
                    jobId = jobId,
                    startSec = startSec,
                    endSec = endSec,
                    text = text.trim(),
                    speaker = if (isKo) "설교자" else "Preacher"
                )
            )
        )
    }

    /**
     * Finalize an incrementally-transcribed recording: clean + correct the accumulated raw
     * segments, run the offline NLP (title/summary/outline/refs/nouns/keywords) once, and
     * persist the final job + structured segments. Mirrors the tail of [transcribeJob] so
     * live and post-hoc transcription converge on an identical final result. Runs
     * NonCancellable so a late teardown can't strand the job mid-write.
     */
    suspend fun finalizeLiveTranscription(jobId: String, rawSegments: List<TimedText>): Boolean =
        withContext(Dispatchers.IO + NonCancellable) {
            val job = sermonDao.getJobById(jobId) ?: return@withContext false
            val isKo = Locale.getDefault().language == "ko"

            val segments = correctSegments(rawSegments)
            val corrected = paragraphText(segments)

            if (corrected.isBlank()) {
                sermonDao.updateJob(
                    job.copy(
                        status = "Done",
                        errorMessage = null,
                        summary = null,
                        outline = null, bibleRefs = null, properNouns = null, keywords = null
                    )
                )
                writePlaceholderSegment(jobId, job.durationSec, isKo)
                return@withContext true
            }

            val finalTitle = computeOfflineTitle(job.title, corrected)
            val summary = OfflineTextProcessor.generateSummary(finalTitle, corrected)
            val refs = OfflineTextProcessor.extractBibleReferences(corrected)
            val outline = OfflineTextProcessor.generateSermonOutline(finalTitle, corrected, refs)
            val nouns = OfflineTextProcessor.extractProperNouns(corrected)
            val keywords = OfflineTextProcessor.extractKeywords(corrected)

            sermonDao.updateJob(
                job.copy(
                    title = finalTitle,
                    status = "Done",
                    errorMessage = null,
                    summary = summary,
                    outline = outline,
                    bibleRefs = refs,
                    properNouns = nouns,
                    keywords = keywords
                )
            )
            // Replaces the per-chunk live preview segments with Whisper's own segments.
            writeTimedSegments(jobId, segments)
            true
        }

    /**
     * Point a job at the finished form of its recording. The original goes only after the
     * row is written, so whenever the app dies the row names a file that exists.
     */
    suspend fun updateJobAudio(jobId: String, made: RecordingFinisher.Finished) {
        withContext(NonCancellable) {
            val job = sermonDao.getJobById(jobId)
            if (job == null) { made.file.delete(); made.dropSource(); return@withContext }
            sermonDao.updateJob(job.copy(audioPath = made.file.absolutePath, durationSec = made.seconds))
            made.dropSource()
        }
    }

    /**
     * Re-run correction on the existing transcript segments entirely offline.
     */
    suspend fun runAutoCorrect(jobId: String): Boolean = withContext(Dispatchers.IO) {
        val job = sermonDao.getJobById(jobId) ?: return@withContext false
        val segments = sermonDao.getSegmentsByJobId(jobId)
        if (segments.isEmpty()) return@withContext false

        sermonDao.updateJob(job.copy(status = "Transcribing"))
        try {
            // Correct each segment in place so it keeps its position in the recording.
            val correctedSegments = segments.mapNotNull { segment ->
                val text = OfflineTextProcessor.correctTranscript(TranscriptCleaner.clean(segment.text))
                if (text.isBlank()) null else segment.copy(text = text)
            }
            if (correctedSegments.isEmpty()) {
                sermonDao.updateJob(job.copy(status = "Done"))
                return@withContext false
            }
            val corrected = Paragraphs.text(correctedSegments)

            val summary = OfflineTextProcessor.generateSummary(job.title, corrected)
            val refs = OfflineTextProcessor.extractBibleReferences(corrected)
            val outline = OfflineTextProcessor.generateSermonOutline(job.title, corrected, refs)
            val nouns = OfflineTextProcessor.extractProperNouns(corrected)
            val keywords = OfflineTextProcessor.extractKeywords(corrected)

            // Update parent row first, then rewrite child segments — see transcribeJob
            // for the CASCADE/REPLACE rationale.
            sermonDao.updateJob(
                job.copy(
                    status = "Done",
                    summary = summary,
                    outline = outline,
                    bibleRefs = refs,
                    properNouns = nouns,
                    keywords = keywords
                )
            )
            sermonDao.deleteSegmentsByJobId(jobId)
            sermonDao.insertSegments(correctedSegments)
            true
        } catch (e: Exception) {
            sermonDao.updateJob(job.copy(status = "Done", errorMessage = e.localizedMessage))
            false
        }
    }

    /**
     * Regenerate outline + summary from existing segments entirely offline.
     */
    suspend fun regenerateOutline(jobId: String): Boolean = withContext(Dispatchers.IO) {
        val job = sermonDao.getJobById(jobId) ?: return@withContext false
        val segments = sermonDao.getSegmentsByJobId(jobId)
        if (segments.isEmpty()) return@withContext false

        try {
            val text = Paragraphs.text(segments)
            val refs = OfflineTextProcessor.extractBibleReferences(text)
            val newOutline = OfflineTextProcessor.generateSermonOutline(job.title, text, refs)
            val newSummary = OfflineTextProcessor.generateSummary(job.title, text)
            sermonDao.updateJob(
                job.copy(
                    outline = newOutline,
                    summary = newSummary,
                    bibleRefs = refs
                )
            )
            true
        } catch (e: Exception) {
            false
        }
    }

    /* ---------------------- helpers ---------------------- */

    /** The transcript as the reader sees it, so the outline has one point per paragraph. */
    private fun paragraphText(segments: List<TimedText>): String =
        Paragraphs.text(segments.map { SermonSegment(jobId = "", startSec = it.startSec, endSec = it.endSec, text = it.text) })

    /**
     * Clean and correct each Whisper segment on its own, dropping the ones that end up
     * empty. Segments keep their times, so the transcript never needs re-timing.
     */
    private fun correctSegments(raw: List<TimedText>): List<TimedText> =
        raw.mapNotNull { segment ->
            val text = OfflineTextProcessor.correctTranscript(TranscriptCleaner.clean(segment.text))
            if (text.isBlank()) null else segment.copy(text = text)
        }

    /** Replace a job's segments with [segments], keeping the times Whisper reported. */
    private suspend fun writeTimedSegments(jobId: String, segments: List<TimedText>) {
        if (segments.isEmpty()) return

        val isKo = Locale.getDefault().language == "ko"
        val speakerLabel = if (isKo) "설교자" else "Preacher"

        sermonDao.deleteSegmentsByJobId(jobId)
        sermonDao.insertSegments(
            segments.map { segment ->
                SermonSegment(
                    jobId = jobId,
                    startSec = segment.startSec,
                    endSec = segment.endSec,
                    text = segment.text,
                    speaker = speakerLabel
                )
            }
        )
    }

    /**
     * Write a single placeholder segment for jobs where Whisper recognized no speech.
     * Without this, the detail screen would say "no transcript records yet" which is
     * indistinguishable from a job that never ran.
     */
    private suspend fun writePlaceholderSegment(jobId: String, totalDurationSec: Double, isKo: Boolean) {
        val text = if (isKo)
            "알아들은 말이 없어요. 녹음이 아주 짧거나 소리가 거의 없을 수 있어요."
        else
            "No speech was recognized. The recording may be very short or almost silent."
        val speakerLabel = if (isKo) "설교자" else "Preacher"
        val segment = SermonSegment(
            jobId = jobId,
            startSec = 0.0,
            endSec = totalDurationSec.coerceAtLeast(0.0),
            text = text,
            speaker = speakerLabel
        )
        sermonDao.deleteSegmentsByJobId(jobId)
        sermonDao.insertSegments(listOf(segment))
    }

    private fun computeOfflineTitle(currentTitle: String, transcript: String): String {
        val placeholderTitles = setOf("Untitled sermon", "Untitled Sermon", "제목 없는 설교", "무제 설교", "")
        val needsAutoTitle = currentTitle.trim() in placeholderTitles ||
            currentTitle.startsWith("Sermon_Rec_")
        return if (needsAutoTitle) fallbackTitleFromTranscript(transcript) else currentTitle
    }

    private fun fallbackTitleFromTranscript(transcript: String): String {
        val firstSentence = transcript
            .split(Regex("[.。\\n]"))
            .firstOrNull { it.isNotBlank() }
            ?.trim()
            ?: transcript.take(40)
        return firstSentence.take(40)
    }

    companion object {
        // See resetStuckTranscribingJobs: the sweep is a once-per-process step.
        private val startupSweepDone = java.util.concurrent.atomic.AtomicBoolean(false)

        @androidx.annotation.VisibleForTesting
        internal fun resetStartupSweepForTest() = startupSweepDone.set(false)

        private val _writing = kotlinx.coroutines.flow.MutableStateFlow<Map<String, Writing>>(emptyMap())
        /** What each transcription in this process is doing right now. */
        val writing: kotlinx.coroutines.flow.StateFlow<Map<String, Writing>> = _writing

        internal fun setWriting(jobId: String, state: Writing?) {
            _writing.update { if (state == null) it - jobId else it + (jobId to state) }
        }
    }
}
