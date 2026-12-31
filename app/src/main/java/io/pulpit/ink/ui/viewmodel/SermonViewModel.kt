package io.pulpit.ink.ui.viewmodel

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import android.util.LruCache
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.pulpit.ink.R
import io.pulpit.ink.data.api.WhisperModelConfig
import io.pulpit.ink.data.api.WhisperModelManager
import io.pulpit.ink.data.api.WhisperOptions
import io.pulpit.ink.data.model.SermonJob
import io.pulpit.ink.data.model.SermonSegment
import io.pulpit.ink.data.repository.SermonRepository
import io.pulpit.ink.data.repository.TranscriptionRunner
import io.pulpit.ink.data.storage.RecordingFinisher
import io.pulpit.ink.data.voice.VoiceInk
import io.pulpit.ink.data.voice.VoiceInkMaker
import io.pulpit.ink.ui.audio.AudioDecoder
import io.pulpit.ink.ui.audio.AudioRecordingService
import io.pulpit.ink.ui.audio.ModelDownloadService
import io.pulpit.ink.ui.audio.SermonPlayer
import io.pulpit.ink.ui.audio.TranscriptionService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/** 화면들이 쓰는 상태와 할 일. 녹음·전사·모델 받기는 서비스가 하고, 여기서는 시키고 지켜본다. */
class SermonViewModel(private val context: Context, private val repository: SermonRepository) : ViewModel() {
    private val models = WhisperModelManager(context)
    private val prefs = context.getSharedPreferences(WhisperOptions.PREFS, Context.MODE_PRIVATE)
    val player = SermonPlayer(context)

    /* ---------- 서재 ---------- */

    /** [hit]는 찾는 말이 들어 있는 본문의 한 대목. */
    data class Entry(val job: SermonJob, val hit: String? = null)

    val query = MutableStateFlow("")

    /** null이면 아직 읽는 중이다. */
    @OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
    val shelf: StateFlow<List<Entry>?> = combine(repository.allJobs, query.debounce { if (it.isBlank()) 0 else 160 }) { jobs, asked -> jobs to asked.trim() }
        .mapLatest { (jobs, asked) -> if (asked.isEmpty()) jobs.map { Entry(it) } else search(jobs, asked) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private suspend fun search(jobs: List<SermonJob>, asked: String): List<Entry> {
        val inText = repository.jobsMentioning(asked)
        return jobs.mapNotNull { job ->
            val hit = inText[job.id]
            if (hit != null || listOf(job.title, job.summary, job.keywords, job.bibleRefs).any { it?.contains(asked, true) == true }) Entry(job, hit) else null
        }
    }

    private val strokes = LruCache<String, VoiceInk>(200)

    /** 목록에 그릴 만큼 줄인 붓줄. 아직 없으면 null. */
    suspend fun strokeOf(jobId: String): VoiceInk? = strokes.get(jobId) ?: withContext(Dispatchers.IO) {
        VoiceInk.read(VoiceInk.file(context.filesDir, jobId))?.shrink(SHELF_POINTS)?.also { strokes.put(jobId, it) }
    }

    /* ---------- 설교 하나 ---------- */

    private val opened = MutableStateFlow<String?>(null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val sermon: StateFlow<SermonJob?> = opened.flatMapLatest { id -> if (id == null) flowOf(null) else repository.getJobByIdFlow(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val segments: StateFlow<List<SermonSegment>> = opened.flatMapLatest { id -> if (id == null) flowOf(emptyList()) else repository.getSegmentsFlow(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _ink = MutableStateFlow<VoiceInk?>(null)
    /** 펼친 설교의 붓줄 전체. */
    val ink = _ink.asStateFlow()
    private var inking: Job? = null

    val writing = SermonRepository.writing
    val pending = TranscriptionRunner.pending

    fun open(jobId: String) {
        if (opened.value == jobId) return
        player.close()
        inking?.cancel()
        _ink.value = null
        opened.value = jobId
    }

    /** 붓줄이 없는 옛 녹음은 소리를 한 번 읽어 긋는다. 화면에는 긋는 대로 보인다. */
    fun drawInk(job: SermonJob) {
        if (_ink.value != null || inking?.isActive == true) return
        inking = viewModelScope.launch(Dispatchers.IO) {
            val file = VoiceInk.file(context.filesDir, job.id)
            VoiceInk.read(file)?.let { _ink.value = it; return@launch }
            val audio = File(job.audioPath)
            if (!audio.isFile || job.status == "Recording") return@launch
            val maker = VoiceInkMaker(16_000)
            try {
                AudioDecoder.decodeToPcmStreaming(audio, context, chunkSeconds = 20) { pcm, _, _ -> ensureActive(); maker.feed(pcm); _ink.value = maker.copy() }
                val whole = maker.copy()
                if (whole.size > 0) { file.parentFile?.mkdirs(); file.outputStream().use { whole.writeTo(it) }; strokes.remove(job.id) }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w(TAG, "Voice strokes not made", e) }
        }
    }

    fun edit(segmentId: Int, text: String) { viewModelScope.launch { repository.updateSegmentText(segmentId, text.trim()) } }
    fun rename(jobId: String, title: String) { viewModelScope.launch { repository.renameJob(jobId, title) } }

    fun delete(jobId: String) {
        // 지금 하는 녹음은 녹음 화면에서 버린다. 여기서 지우면 소리가 갈 곳 없이 흘러간다.
        if (session.value?.jobId == jobId) return
        if (opened.value == jobId) { player.close(); inking?.cancel(); opened.value = null; _ink.value = null }
        strokes.remove(jobId)
        viewModelScope.launch { repository.deleteJob(jobId, ownedAudioRoots = listOf(context.filesDir, context.cacheDir)); say(R.string.said_deleted) }
    }

    fun tidy(jobId: String) { viewModelScope.launch { say(if (repository.runAutoCorrect(jobId)) R.string.said_tidied else R.string.said_failed) } }
    fun rebuildOutline(jobId: String) { viewModelScope.launch { say(if (repository.regenerateOutline(jobId)) R.string.said_outlined else R.string.said_failed) } }

    fun transcribe(jobId: String) = TranscriptionService.start(context, jobId, null, model.value)
    fun stopTranscribing(jobId: String) = TranscriptionRunner.cancel(jobId)

    /* ---------- 녹음 ---------- */

    val recording = AudioRecordingService.isRecording
    val seconds = AudioRecordingService.durationSec
    val session = AudioRecordingService.session
    val voice = AudioRecordingService.voice
    val trouble = AudioRecordingService.trouble

    /** '녹음하면서 받아 적기'를 켰을 때 방금 적힌 글. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val heard: Flow<String?> = session.flatMapLatest { s -> if (s == null) flowOf(emptyList()) else repository.getSegmentsFlow(s.jobId) }
        .mapLatest { it.lastOrNull()?.text?.takeLast(90) }.distinctUntilChanged()

    fun startRecording(title: String, topic: String) {
        if (session.value != null) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { say(R.string.said_mic_permission); return }
        player.pause()
        ContextCompat.startForegroundService(context, service(AudioRecordingService.ACTION_START).putExtra(AudioRecordingService.EXTRA_TITLE, title).putExtra(AudioRecordingService.EXTRA_TOPIC, topic))
    }

    /** 녹음하면서 적은 제목을 바로 저장한다. 서재에 다녀오거나 알림에서 마치거나 앱이 꺼져도 남는다. */
    fun nameRecording(title: String) { session.value?.let { it.title = title; if (title.isNotBlank()) rename(it.jobId, title) } }
    fun finishRecording(title: String?) { if (recording.value) context.startService(service(AudioRecordingService.ACTION_STOP).putExtra(AudioRecordingService.EXTRA_TITLE, title)) }
    fun discardRecording() { if (recording.value) context.startService(service(AudioRecordingService.ACTION_CANCEL)) }
    private fun service(action: String) = Intent(context, AudioRecordingService::class.java).setAction(action)

    /* ---------- 가져오기 ---------- */

    val importing = MutableStateFlow(false)

    fun import(uri: Uri) {
        if (importing.value) return
        importing.value = true
        viewModelScope.launch {
            val jobId = withContext(Dispatchers.IO) { bringIn(uri) }
            importing.value = false
            if (jobId == null) { say(R.string.said_import_failed); return@launch }
            _created.emit(jobId)
            if (installed.value.isNotEmpty()) transcribe(jobId)
        }
    }

    private suspend fun bringIn(uri: Uri): String? {
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }.orEmpty()
        val ending = name.substringAfterLast('.', "").filter { it.isLetterOrDigit() }.take(5).ifEmpty { "m4a" }
        val copy = File(context.filesDir, "imported_sermon_${System.currentTimeMillis()}.$ending")
        return try {
            context.contentResolver.openInputStream(uri)?.use { from -> copy.outputStream().use { from.copyTo(it) } } ?: throw IOException("Nothing to read")
            val length = RecordingFinisher.length(copy) ?: throw IOException("Not a playable audio file")
            repository.createNewJob(name.substringBeforeLast('.').trim().ifBlank { context.getString(R.string.untitled) }, copy.absolutePath, length)
        } catch (e: Exception) {
            copy.delete()
            if (e is CancellationException) throw e
            Log.e(TAG, "Import failed", e); null
        }
    }

    /* ---------- 모델과 설정 ---------- */

    private val _installed = MutableStateFlow(WhisperModelConfig.entries.filter { models.isModelDownloaded(it) }.map { it.modelKey }.toSet())
    val installed = _installed.asStateFlow()
    val downloads = ModelDownloadService.downloads
    val model = MutableStateFlow(prefs.getString("selected_model", null) ?: _installed.value.firstOrNull() ?: "base")
    val haptics = MutableStateFlow(prefs.getBoolean("haptic_feedback_enabled", true))
    val preset = MutableStateFlow(prefs.getString("selected_audio_preset", "sermon") ?: "sermon")
    val live = MutableStateFlow(prefs.getBoolean("incremental_transcription", false))
    val language = MutableStateFlow(WhisperOptions.languageSetting(context))
    val welcomed = MutableStateFlow(prefs.getBoolean("onboarding_completed", false))

    fun download(key: String) = try { ModelDownloadService.start(context, key) } catch (e: IllegalStateException) { Log.w(TAG, "Download refused", e); say(R.string.said_download_failed) }
    fun stopDownload(key: String) = ModelDownloadService.stop(context, key)
    fun chooseModel(key: String) { model.value = key; prefs.edit().putString("selected_model", key).apply() }
    fun deleteModel(key: String) {
        models.deleteModel(WhisperModelConfig.fromKey(key))
        refreshModels()
        if (model.value == key) _installed.value.firstOrNull()?.let { chooseModel(it) }
    }
    fun setHaptics(on: Boolean) { haptics.value = on; prefs.edit().putBoolean("haptic_feedback_enabled", on).apply() }
    fun setPreset(key: String) { preset.value = key; prefs.edit().putString("selected_audio_preset", key).apply() }
    fun setLive(on: Boolean) { live.value = on; prefs.edit().putBoolean("incremental_transcription", on).apply() }
    fun setLanguage(key: String) { language.value = key; prefs.edit().putString(WhisperOptions.PREF_LANGUAGE, key).apply() }
    fun welcome() { welcomed.value = true; prefs.edit().putBoolean("onboarding_completed", true).apply() }
    private fun refreshModels() { _installed.value = WhisperModelConfig.entries.filter { models.isModelDownloaded(it) }.map { it.modelKey }.toSet() }

    /* ---------- 알림 ---------- */

    private val _said = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val said = _said.asSharedFlow()
    private fun say(id: Int) { _said.tryEmit(context.getString(id)) }

    private val _created = MutableSharedFlow<String>()
    /** 방금 녹음을 마쳤거나 가져온 설교. 화면이 그 설교를 펼친다. */
    val created = _created.asSharedFlow()

    init {
        settleLeftovers()
        viewModelScope.launch { AudioRecordingService.newJobIdFlow.collect { _created.emit(it) } }
        viewModelScope.launch {
            AudioRecordingService.startFailures.collect { say(if (it == AudioRecordingService.StartFailure.NO_SPACE) R.string.said_no_space else R.string.said_mic_busy) }
        }
        viewModelScope.launch {
            ModelDownloadService.finished.onEach { refreshModels() }.collect { ends ->
                ends.forEach { (key, how) ->
                    ModelDownloadService.forget(key)
                    when (how) {
                        ModelDownloadService.Result.DONE -> { if (model.value !in installed.value) chooseModel(key); say(R.string.said_model_ready) }
                        ModelDownloadService.Result.NO_SPACE -> say(R.string.said_no_space)
                        ModelDownloadService.Result.FAILED -> say(R.string.said_download_failed)
                    }
                }
            }
        }
    }

    /** 앱이 꺼져 멈춘 전사와 끊긴 녹음을 정리한다. 화면이 닫혀도 끝까지 한다. */
    private fun settleLeftovers() {
        if (!settled.compareAndSet(false, true)) return
        chores.launch {
            val finish: suspend (SermonJob) -> RecordingFinisher.Finished? = { RecordingFinisher.finish(File(it.audioPath), it.durationSec) }
            repository.resetStuckTranscribingJobs(repair = finish)
            if (repository.recoverInterruptedRecordings({ it == AudioRecordingService.session.value?.jobId }, finish) > 0) say(R.string.said_recovered)
        }
    }

    override fun onCleared() { player.close() }

    companion object {
        private const val TAG = "SermonViewModel"
        const val SHELF_POINTS = 260
        private val settled = AtomicBoolean(false)
        private val chores = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}

class SermonViewModelFactory(private val context: Context, private val repository: SermonRepository) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = SermonViewModel(context, repository) as T
}
