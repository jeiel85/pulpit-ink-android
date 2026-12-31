package io.pulpit.ink.ui.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/** 녹음 하나를 듣는다. 전화가 오거나 이어폰이 빠지면 멈춘다. 메인 스레드에서만 부른다. */
class SermonPlayer(context: Context) {
    data class State(val path: String? = null, val playing: Boolean = false, val positionMs: Int = 0, val durationMs: Int = 0, val failed: Boolean = false)

    private val context = context.applicationContext
    private val audio = context.getSystemService(AudioManager::class.java)
    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private var player: MediaPlayer? = null
    private var ticker: Job? = null
    private var focus: AudioFocusRequest? = null
    private var listening = false

    private val _state = MutableStateFlow(State())
    val state = _state.asStateFlow()

    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val onFocus = AudioManager.OnAudioFocusChangeListener { if (it < 0) pause() }
    private val unplugged = object : BroadcastReceiver() { override fun onReceive(c: Context?, i: Intent?) = pause() }

    fun toggle(path: String) { if (_state.value.playing) pause() else play(path) }

    /** [fromMs]를 주면 그 자리부터, 아니면 멈춘 자리부터 듣는다. */
    fun play(path: String, fromMs: Int? = null) {
        val ready = if (_state.value.path == path) player else open(path)
        if (ready == null) return
        if (!takeFocus()) return
        if (fromMs != null) ready.seekTo(fromMs.coerceIn(0, ready.duration.coerceAtLeast(0)))
        ready.start()
        if (!listening) { ContextCompat.registerReceiver(context, unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED); listening = true }
        _state.value = _state.value.copy(playing = true, positionMs = fromMs ?: ready.currentPosition)
        ticker?.cancel()
        ticker = scope.launch {
            while (isActive) {
                delay(50)
                val now = player ?: break
                if (now.isPlaying) _state.value = _state.value.copy(positionMs = now.currentPosition)
            }
        }
    }

    fun pause() {
        ticker?.cancel(); ticker = null
        player?.let { if (it.isPlaying) it.pause() }
        letGo()
        if (_state.value.playing) _state.value = _state.value.copy(playing = false)
    }

    fun seek(path: String, ms: Int) {
        val ready = if (_state.value.path == path) player else open(path)
        if (ready == null) return
        val to = ms.coerceIn(0, _state.value.durationMs)
        ready.seekTo(to)
        _state.value = _state.value.copy(positionMs = to)
    }

    fun close() {
        pause()
        player?.release(); player = null
        _state.value = State()
    }

    private fun open(path: String): MediaPlayer? {
        close()
        if (!File(path).isFile) { _state.value = State(path = path, failed = true); return null }
        val made = MediaPlayer()
        return try {
            made.setAudioAttributes(attributes)
            made.setDataSource(path)
            made.prepare()
            made.setOnCompletionListener { pause(); made.seekTo(0); _state.value = _state.value.copy(positionMs = 0) }
            made.setOnErrorListener { _, what, extra -> Log.e(TAG, "Playback error $what/$extra"); close(); _state.value = State(path = path, failed = true); true }
            player = made
            _state.value = State(path = path, durationMs = made.duration.coerceAtLeast(0))
            made
        } catch (e: Exception) {
            Log.e(TAG, "Cannot play ${File(path).name}", e)
            made.release(); _state.value = State(path = path, failed = true); null
        }
    }

    private fun takeFocus(): Boolean {
        val manager = audio ?: return true
        val answer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val request = focus ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attributes).setOnAudioFocusChangeListener(onFocus).setWillPauseWhenDucked(true).build().also { focus = it }
            manager.requestAudioFocus(request)
        } else {
            @Suppress("DEPRECATION")
            manager.requestAudioFocus(onFocus, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        }
        return answer == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun letGo() {
        if (listening) { context.unregisterReceiver(unplugged); listening = false }
        val manager = audio ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) focus?.let { manager.abandonAudioFocusRequest(it) }
        else @Suppress("DEPRECATION") manager.abandonAudioFocus(onFocus)
    }

    private companion object { const val TAG = "SermonPlayer" }
}
