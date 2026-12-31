package io.pulpit.ink.ui.audio

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.content.ContextCompat
import io.pulpit.ink.data.repository.TranscriptionRunner
import io.pulpit.ink.data.text.TranscriptionNotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Keeps the process in the foreground while sermons are being transcribed.
 *
 * Transcribing a full sermon takes minutes. The work itself runs in
 * [TranscriptionRunner]'s process-wide scope; without a foreground service the system
 * is free to kill the process as soon as the user leaves the app, which ends the
 * transcription. This service does no work of its own — it hands each job to the
 * runner and stays up until every job it was given has finished.
 */
class TranscriptionService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // Work handed to the runner that this service is still waiting on. Main thread only.
    private val watching = HashSet<Job>()
    private var lastStart = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        // Started with startForegroundService(): startForeground() has to come first.
        val inForeground = enterForeground()

        val jobId = intent?.getStringExtra(EXTRA_JOB_ID)
        if (jobId != null) {
            // Submit even if going foreground failed — losing the protection must not
            // lose the transcription.
            val work = TranscriptionRunner.submit(
                context = applicationContext,
                jobId = jobId,
                topicHint = intent?.getStringExtra(EXTRA_TOPIC),
                modelKey = intent?.getStringExtra(EXTRA_MODEL_KEY) ?: "base"
            )
            if (inForeground) {
                watching.add(work)
                scope.launch {
                    work.join()
                    watching.remove(work)
                    stopIfIdle()
                }
            }
        }
        stopIfIdle()
        return START_NOT_STICKY
    }

    private fun enterForeground(): Boolean {
        return try {
            val notification = TranscriptionNotificationHelper.buildServiceNotification(this)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (e: Exception) {
            // e.g. the daily dataSync allowance is used up (Android 15+).
            Log.w(TAG, "Could not enter the foreground; transcription continues unprotected", e)
            false
        }
    }

    private fun stopIfIdle() {
        if (watching.isNotEmpty()) return
        stopForeground(STOP_FOREGROUND_REMOVE)
        // Not while a start that has not arrived yet carries another sermon.
        stopSelf(lastStart)
    }

    /**
     * Android 15+ limits dataSync foreground services to a daily allowance and requires
     * the service to stop when it runs out. The runner keeps working as an ordinary
     * background task.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "Foreground time allowance exhausted; leaving the foreground")
        watching.clear()
        stopIfIdle()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "TranscriptionService"
        private const val NOTIFICATION_ID = 4107
        private const val EXTRA_JOB_ID = "extra_job_id"
        private const val EXTRA_TOPIC = "extra_topic"
        private const val EXTRA_MODEL_KEY = "extra_model_key"

        /**
         * Transcribe [jobId] under foreground protection. Falls back to running it
         * unprotected when the system refuses to start a foreground service (the app is
         * in the background and not exempt).
         */
        fun start(context: Context, jobId: String, topicHint: String?, modelKey: String) {
            val appContext = context.applicationContext
            val intent = Intent(appContext, TranscriptionService::class.java).apply {
                putExtra(EXTRA_JOB_ID, jobId)
                putExtra(EXTRA_TOPIC, topicHint)
                putExtra(EXTRA_MODEL_KEY, modelKey)
            }
            try {
                ContextCompat.startForegroundService(appContext, intent)
            } catch (e: Exception) {
                Log.w(TAG, "Foreground service start refused; transcribing without it", e)
                TranscriptionRunner.submit(appContext, jobId, topicHint, modelKey)
            }
        }
    }
}
