package io.pulpit.ink.ui.audio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.annotation.RequiresApi
import io.pulpit.ink.MainActivity
import io.pulpit.ink.R
import io.pulpit.ink.data.db.AppDatabase
import io.pulpit.ink.data.repository.LiveTranscriptionController
import io.pulpit.ink.data.repository.SermonRepository
import io.pulpit.ink.data.storage.RecordingFiles
import io.pulpit.ink.data.storage.RecordingFinisher
import io.pulpit.ink.data.text.TranscriptionNotificationHelper
import io.pulpit.ink.data.voice.VoiceInk
import io.pulpit.ink.data.voice.VoiceInkMaker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID

/**
 * 설교를 녹음하는 동안 켜져 있는 서비스.
 *
 * 녹음을 잃지 않는 것이 먼저다. 시작할 때 목록에 'Recording' 줄을 먼저 남기고 소리와 붓줄을 파일에
 * 바로바로 이어 쓴다. 앱이 꺼져도 다음에 열 때 그 줄을 찾아 끊기기 전까지를 되살린다
 * ([SermonRepository.recoverInterruptedRecordings]). 마치면 소리부터 저장하고 글로 옮기는 일은 그다음에 한다.
 */
class AudioRecordingService : Service() {
    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private lateinit var repository: SermonRepository

    private var recorder: SermonRecorder? = null
    private var live: LiveTranscriptionController? = null
    private var maker: VoiceInkMaker? = null
    private var inkOut: FileOutputStream? = null
    private var timer: Job? = null
    private var starting = false
    private var ending = false
    /** 소리를 옮겨 담거나 글로 옮기느라 아직 끝나지 않은 앞 녹음의 수. 메인 스레드에서만 센다. */
    private var finishing = 0
    private var lastStart = 0
    private var mediaSession: MediaSession? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var micWatch: AudioManager.AudioRecordingCallback? = null

    override fun onCreate() {
        super.onCreate()
        repository = SermonRepository(AppDatabase.getDatabase(applicationContext).sermonDao())
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        when (intent?.action) {
            ACTION_START -> begin(intent.getStringExtra(EXTRA_TITLE).orEmpty().trim(), intent.getStringExtra(EXTRA_TOPIC).orEmpty().trim())
            ACTION_STOP -> end(intent.getStringExtra(EXTRA_TITLE), intent.getStringExtra(EXTRA_TOPIC))
            ACTION_CANCEL -> discard()
            else -> leave()
        }
        return START_NOT_STICKY
    }

    /* ---------- 시작 ---------- */

    private fun begin(title: String, topic: String) {
        // startForegroundService()로 불렸으므로 무엇보다 먼저 전면으로 올라가야 한다.
        val front = enterForeground(title)
        if (starting || _session.value != null) return
        if (!front) { fail(StartFailure.MIC_UNAVAILABLE); return }

        val dir = try { RecordingFiles.recordingsDir(filesDir) } catch (e: IOException) { Log.e(TAG, "Cannot prepare recordings directory", e); fail(StartFailure.NO_SPACE); return }
        if (dir.usableSpace < SermonRecorder.LEAST_FREE * 2) { fail(StartFailure.NO_SPACE); return }

        starting = true
        val file = File(dir, "Sermon_Rec_${System.currentTimeMillis()}.aac")
        // 목록에 줄을 쓰기 전에 세션을 알려, 되살리기가 지금 하는 녹음을 끊긴 것으로 보지 않게 한다.
        val session = Session(UUID.randomUUID().toString(), title, topic, file)
        _session.value = session
        scope.launch {
            val listed = withContext(Dispatchers.IO) {
                try { repository.beginRecording(session.jobId, title.ifEmpty { getString(R.string.untitled) }, file.absolutePath); true }
                catch (e: Exception) { Log.e(TAG, "Cannot list the recording", e); false }
            }
            val started = listed && startMicrophone(session)
            starting = false
            if (!started) {
                withContext(Dispatchers.IO) { if (listed) repository.deleteJob(session.jobId, listOf(filesDir)); file.delete() }
                closeInk(); live?.abort(); live = null; maker = null; _voice.value = null; _session.value = null
                fail(if (listed) StartFailure.MIC_UNAVAILABLE else StartFailure.NO_SPACE)
                return@launch
            }
            holdAwake()
            watchMicrophone()
            openMediaSession(title)
            _trouble.value = null
            _durationSec.value = 0.0
            _isRecording.value = true
            showNotification()
            timer = scope.launch { while (isActive) { _durationSec.value = recorder?.seconds ?: 0.0; delay(200) } }
        }
    }

    private fun startMicrophone(session: Session): Boolean {
        inkOut = try {
            FileOutputStream(VoiceInk.file(filesDir, session.jobId).apply { parentFile?.mkdirs() })
        } catch (e: IOException) { Log.w(TAG, "Voice strokes will not be saved", e); null }
        val ink = VoiceInkMaker(SermonRecorder.RATE) { step ->
            try { inkOut?.write(step) } catch (e: IOException) { Log.w(TAG, "Voice strokes stopped", e); closeInk() }
        }
        maker = ink

        val prefs = getSharedPreferences("whisper_prefs", Context.MODE_PRIVATE)
        if (prefs.getBoolean("incremental_transcription", false)) {
            // 모델이 없으면 false다. 그때는 녹음만 하고 마친 뒤에 옮긴다.
            val controller = LiveTranscriptionController(applicationContext, session.jobId, prefs.getString("selected_model", "base") ?: "base", SermonRecorder.RATE, topicHint = session.topic)
            if (controller.start()) live = controller
        }
        val writer = live
        val machine = SermonRecorder(
            onPcm = { samples, count -> ink.feed(samples, count); writer?.feed(samples, count) },
            onTrouble = { trouble -> scope.launch { onTrouble(trouble) } },
        )
        if (!machine.start(session.file)) return false
        recorder = machine
        _voice.value = ink
        return true
    }

    private fun fail(reason: StartFailure) {
        _startFailures.tryEmit(reason)
        leave()
    }

    /**
     * 할 일이 없을 때만 내려온다. 앞 녹음을 마무리하는 사이에 새 녹음을 시작할 수 있으므로,
     * 먼저 끝난 쪽이 나중 녹음의 서비스를 내리면 안 된다. 아직 받지 못한 시작 요청이 있어도 내려오지 않는다.
     */
    private fun leave() {
        if (starting || _session.value != null || finishing > 0) return
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(lastStart)
    }

    /* ---------- 도중 ---------- */

    private fun onTrouble(trouble: SermonRecorder.Trouble) {
        when (trouble) {
            SermonRecorder.Trouble.MIC_LOST -> _trouble.value = Trouble.MIC_LOST
            SermonRecorder.Trouble.MIC_BACK -> _trouble.value = null
            SermonRecorder.Trouble.STORAGE_FULL -> end(null, null, note = getString(R.string.note_storage_full))
            SermonRecorder.Trouble.BROKEN -> end(null, null, note = getString(R.string.note_broken))
        }
        if (_isRecording.value && !ending) showNotification()
    }

    /** 통화나 다른 앱이 마이크를 쓰면 안드로이드는 오류 없이 무음을 준다. 그 사실을 화면과 알림에 알린다. */
    private fun watchMicrophone() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val watch = @RequiresApi(Build.VERSION_CODES.Q) object : AudioManager.AudioRecordingCallback() {
            override fun onRecordingConfigChanged(configs: List<AudioRecordingConfiguration>) {
                val mine = configs.firstOrNull { it.clientAudioSessionId == recorder?.sessionId } ?: return
                val now = if (mine.isClientSilenced) Trouble.SILENCED else null
                if (_trouble.value == Trouble.MIC_LOST || _trouble.value == now) return
                _trouble.value = now
                if (_isRecording.value) showNotification()
            }
        }
        getSystemService(AudioManager::class.java)?.registerAudioRecordingCallback(watch, Handler(Looper.getMainLooper()))
        micWatch = watch
    }

    private fun holdAwake() {
        val lock = getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PulpitInk:recording") ?: return
        lock.setReferenceCounted(false)
        lock.acquire(12 * 60 * 60 * 1000L)
        wakeLock = lock
    }

    /* ---------- 마치기 ---------- */

    private fun end(title: String?, topic: String?, note: String? = null) {
        val session = _session.value
        val machine = recorder
        if (session == null || machine == null || ending) { leave(); return }
        ending = true; finishing++
        letGoOfPhone()
        showNotification(ended = true)
        val writer = live; live = null
        saving.launch {
            val seconds = keep(session, machine, title, if (writer != null) "Transcribing" else "Pending", note)
            // 글로 옮기는 서비스를 먼저 올린 뒤에 내려와야 그 사이에 앱이 정리되지 않는다.
            withContext(Dispatchers.Main) { _newJobIdFlow.emit(session.jobId) }
            polish(session, seconds)
            var written = false
            if (writer != null) {
                writer.stop()
                written = writer.awaitCompletion(60 * 60 * 1000L) && !writer.failed
            }
            withContext(Dispatchers.Main) {
                if (!written) {
                    val model = getSharedPreferences("whisper_prefs", Context.MODE_PRIVATE).getString("selected_model", "base") ?: "base"
                    TranscriptionService.start(applicationContext, session.jobId, (topic ?: session.topic).ifBlank { null }, model)
                }
                if (note != null) TranscriptionNotificationHelper.showNote(applicationContext, session.jobId, note)
                finishing--
                leave()
            }
        }
    }

    private suspend fun keep(session: Session, machine: SermonRecorder, title: String?, status: String, note: String?): Double {
        val seconds = machine.stop()
        closeInk()
        try { repository.endRecording(session.jobId, title, seconds, status, note) } catch (e: Exception) { Log.e(TAG, "Could not save the recording's row; it will be recovered next time", e) }
        withContext(Dispatchers.Main) { clearState() }
        return seconds
    }

    /** 넘겨 듣기 좋은 .m4a로 옮겨 담는다. 안 되면 이어 쓴 파일을 그대로 쓴다. */
    private suspend fun polish(session: Session, seconds: Double) {
        try {
            RecordingFinisher.finish(session.file, seconds)?.let { repository.updateJobAudio(session.jobId, it) }
        } catch (e: Exception) { Log.e(TAG, "Keeping the raw recording", e) }
    }

    private fun discard() {
        val session = _session.value
        val machine = recorder
        if (session == null || machine == null || ending) { leave(); return }
        ending = true; finishing++
        letGoOfPhone()
        val writer = live; live = null
        saving.launch {
            writer?.abort()
            machine.stop()
            closeInk()
            writer?.awaitCompletion(5000)
            repository.deleteJob(session.jobId, listOf(filesDir))
            withContext(Dispatchers.Main) {
                clearState()
                finishing--
                leave()
            }
        }
    }

    private fun letGoOfPhone() {
        timer?.cancel(); timer = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) micWatch?.let { getSystemService(AudioManager::class.java)?.unregisterAudioRecordingCallback(it) }
        micWatch = null
        try { mediaSession?.isActive = false; mediaSession?.release() } catch (e: Exception) { Log.w(TAG, "MediaSession release failed", e) }
        mediaSession = null
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    private fun clearState() {
        recorder = null; maker = null; ending = false
        _isRecording.value = false
        _voice.value = null
        _trouble.value = null
        _session.value = null
    }

    private fun closeInk() {
        try { inkOut?.close() } catch (_: IOException) {}
        inkOut = null
    }

    override fun onDestroy() {
        // 마치기를 거치지 않고 내려가는 경우에도 여기까지의 소리는 저장한다.
        val session = _session.value; val machine = recorder
        if (session != null && machine != null && !ending) {
            Log.w(TAG, "Destroyed while recording; saving what was captured")
            ending = true
            live?.abort(); live = null
            letGoOfPhone()
            saving.launch { polish(session, keep(session, machine, null, "Pending", getString(R.string.note_cut_off))) }
        }
        scope.cancel()
        super.onDestroy()
    }

    /* ---------- 알림 ---------- */

    private fun enterForeground(title: String): Boolean = try {
        createChannel()
        val notification = notification(_session.value?.title ?: title, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        else startForeground(NOTIFICATION_ID, notification)
        true
    } catch (e: Exception) {
        // 안드로이드 14부터는 마이크 권한이 거둬진 뒤에 시작하면 SecurityException이 난다.
        Log.e(TAG, "startForeground refused", e); false
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.channel_recording), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) }
        )
    }

    private fun showNotification(ended: Boolean = false) =
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(_session.value?.title.orEmpty(), ended))

    private fun notification(title: String, ended: Boolean): Notification {
        val text = when {
            ended -> R.string.recording_saving
            _trouble.value != null -> R.string.recording_silent
            else -> R.string.recording_on
        }
        val open = PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP; putExtra(MainActivity.EXTRA_RECORDING, true) },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        @Suppress("DEPRECATION")
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, CHANNEL_ID) else Notification.Builder(this)
        builder.setSmallIcon(R.drawable.ic_stat_ink)
            .setContentTitle(title.ifBlank { getString(R.string.untitled) })
            .setContentText(getString(text))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
        if (!ended) {
            // 시간은 시스템이 센다. 한 시간 동안 알림을 1초마다 새로 그리지 않는다.
            builder.setUsesChronometer(true).setShowWhen(true).setWhen(System.currentTimeMillis() - ((recorder?.seconds ?: 0.0) * 1000).toLong())
            // 알림에서는 마치기만 할 수 있다. 버리기는 되돌릴 수 없어서 앱 안에서 물어보고 한다.
            val finish = PendingIntent.getService(this, 1, Intent(this, AudioRecordingService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            @Suppress("DEPRECATION")
            builder.addAction(Notification.Action.Builder(R.drawable.ic_action_finish, getString(R.string.recording_finish), finish).build())
            mediaSession?.let { builder.setStyle(Notification.MediaStyle().setMediaSession(it.sessionToken).setShowActionsInCompactView(0)) }
        }
        return builder.build()
    }

    /** 빠른 설정과 잠금 화면에 녹음 시간과 '마치기'를 띄운다. */
    private fun openMediaSession(title: String) {
        try {
            mediaSession = MediaSession(applicationContext, "SermonRecording").apply {
                setMetadata(MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, title.ifBlank { getString(R.string.untitled) })
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, getString(R.string.recording_on))
                    .build())
                setPlaybackState(PlaybackState.Builder()
                    .setState(PlaybackState.STATE_PLAYING, 0L, 1f)
                    .addCustomAction(PlaybackState.CustomAction.Builder(CUSTOM_ACTION_COMPLETE, getString(R.string.recording_finish), R.drawable.ic_action_finish).build())
                    .build())
                setCallback(object : MediaSession.Callback() {
                    override fun onCustomAction(action: String, extras: Bundle?) { if (action == CUSTOM_ACTION_COMPLETE) end(null, null) }
                })
                isActive = true
            }
        } catch (e: Exception) { Log.e(TAG, "MediaSession unavailable", e) }
    }

    /** 지금 하는 녹음 하나. */
    class Session(val jobId: String, @Volatile var title: String, val topic: String, val file: File)

    enum class Trouble { MIC_LOST, SILENCED }
    enum class StartFailure { MIC_UNAVAILABLE, NO_SPACE }

    companion object {
        private const val TAG = "AudioRecordingService"
        const val CHANNEL_ID = "recording_channel"
        const val NOTIFICATION_ID = 5005

        const val ACTION_START = "io.pulpit.ink.ACTION_START"
        const val ACTION_STOP = "io.pulpit.ink.ACTION_STOP"
        const val ACTION_CANCEL = "io.pulpit.ink.ACTION_CANCEL"
        const val CUSTOM_ACTION_COMPLETE = "io.pulpit.ink.CUSTOM_COMPLETE"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_TOPIC = "extra_topic"

        /** 저장은 서비스가 내려가도 끝까지 한다. */
        private val saving = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        private val _isRecording = MutableStateFlow(false)
        val isRecording = _isRecording.asStateFlow()

        /** 지금까지 파일에 쓴 소리의 길이(초). 시계가 아니라 표본 수로 센다. */
        private val _durationSec = MutableStateFlow(0.0)
        val durationSec = _durationSec.asStateFlow()

        private val _session = MutableStateFlow<Session?>(null)
        val session = _session.asStateFlow()

        /** 지금 들어오는 목소리의 붓줄. */
        private val _voice = MutableStateFlow<VoiceInkMaker?>(null)
        val voice = _voice.asStateFlow()

        private val _trouble = MutableStateFlow<Trouble?>(null)
        val trouble = _trouble.asStateFlow()

        private val _startFailures = MutableSharedFlow<StartFailure>(extraBufferCapacity = 1)
        val startFailures = _startFailures.asSharedFlow()

        private val _newJobIdFlow = MutableSharedFlow<String>(extraBufferCapacity = 1)
        val newJobIdFlow = _newJobIdFlow.asSharedFlow()
    }
}
