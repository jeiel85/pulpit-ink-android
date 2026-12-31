package io.pulpit.ink.ui.audio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import io.pulpit.ink.MainActivity
import io.pulpit.ink.R
import io.pulpit.ink.data.api.WhisperModelConfig
import io.pulpit.ink.data.api.WhisperModelManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 받아 적는 모델을 받는 동안 켜져 있는 서비스. 모델마다 따로 받고 따로 멈춘다. */
class ModelDownloadService : Service() {
    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private val jobs = HashMap<String, Job>()
    private lateinit var models: WhisperModelManager
    private var shownAt = 0L

    override fun onCreate() {
        super.onCreate()
        models = WhisperModelManager(applicationContext)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, getString(R.string.channel_model), NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val key = intent?.getStringExtra(EXTRA_MODEL_KEY)
        when (intent?.action) {
            ACTION_START_DOWNLOAD -> { val front = enterForeground(); if (key != null && front) start(WhisperModelConfig.fromKey(key)) else if (key != null) finish(key, Result.FAILED) }
            ACTION_STOP_DOWNLOAD -> if (key != null) jobs[key]?.cancel() else jobs.values.toList().forEach { it.cancel() }
        }
        leaveIfIdle()
        return START_NOT_STICKY
    }

    private fun start(config: WhisperModelConfig) {
        val key = config.modelKey
        if (jobs[key]?.isActive == true) return
        if (filesDir.usableSpace < config.bytes + SPARE) { finish(key, Result.NO_SPACE); return }
        _downloads.update { it + (key to 0) }
        val job = scope.launch {
            val done = models.downloadModel(config) { percent ->
                _downloads.update { if (key in it) it + (key to percent) else it }
                refresh()
            }
            finish(key, if (done) Result.DONE else Result.FAILED)
        }
        jobs[key] = job
        job.invokeOnCompletion { scope.launch { jobs.remove(key); _downloads.update { it - key }; leaveIfIdle() } }
    }

    private fun finish(key: String, result: Result) {
        _downloads.update { it - key }
        _finished.update { it + (key to result) }
    }

    private fun leaveIfIdle() {
        if (jobs.values.any { it.isActive }) { refresh(force = true); return }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** 안드로이드 15부터는 하루에 쓸 수 있는 시간이 정해져 있고, 다 쓰면 바로 내려와야 한다. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "Foreground time allowance exhausted")
        jobs.values.toList().forEach { it.cancel() }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        _downloads.value = emptyMap()
        scope.cancel()
        super.onDestroy()
    }

    private fun enterForeground(): Boolean = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else startForeground(NOTIFICATION_ID, notification())
        true
    } catch (e: Exception) { Log.e(TAG, "startForeground refused", e); false }

    private fun refresh(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - shownAt < 1000) return
        shownAt = now
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification())
    }

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, ModelDownloadService::class.java).setAction(ACTION_STOP_DOWNLOAD),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val percents = _downloads.value.values
        val percent = if (percents.isEmpty()) 0 else percents.sum() / percents.size
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_ink)
            .setContentTitle(getString(R.string.model_downloading))
            .setContentText(getString(R.string.percent, percent))
            .setProgress(100, percent, percent == 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(0, getString(R.string.stop), stop)
            .build()
    }

    enum class Result { DONE, FAILED, NO_SPACE }

    companion object {
        private const val TAG = "ModelDownloadService"
        const val ACTION_START_DOWNLOAD = "io.pulpit.ink.action.START_DOWNLOAD"
        const val ACTION_STOP_DOWNLOAD = "io.pulpit.ink.action.STOP_DOWNLOAD"
        const val EXTRA_MODEL_KEY = "io.pulpit.ink.extra.MODEL_KEY"
        private const val NOTIFICATION_ID = 9001
        private const val CHANNEL_ID = "model_download_channel"
        private const val SPARE = 50L * 1024 * 1024

        /** 지금 받고 있는 모델과 받은 만큼(0~100). */
        private val _downloads = MutableStateFlow<Map<String, Int>>(emptyMap())
        val downloads = _downloads.asStateFlow()

        /** 모델마다 마지막 받기가 어떻게 끝났는지. 화면이 읽고 나면 [forget]으로 지운다. */
        private val _finished = MutableStateFlow<Map<String, Result>>(emptyMap())
        val finished = _finished.asStateFlow()

        fun forget(key: String) = _finished.update { it - key }

        fun start(context: Context, key: String) {
            forget(key)
            ContextCompat.startForegroundService(context, Intent(context, ModelDownloadService::class.java).setAction(ACTION_START_DOWNLOAD).putExtra(EXTRA_MODEL_KEY, key))
        }

        fun stop(context: Context, key: String) {
            if (key !in _downloads.value) return
            context.startService(Intent(context, ModelDownloadService::class.java).setAction(ACTION_STOP_DOWNLOAD).putExtra(EXTRA_MODEL_KEY, key))
        }
    }
}
