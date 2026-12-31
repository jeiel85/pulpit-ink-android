package io.pulpit.ink.data.text

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import io.pulpit.ink.MainActivity
import io.pulpit.ink.R
import io.pulpit.ink.data.repository.Writing

/**
 * Handles creation and dynamic updates of system status bar notifications
 * with real-time ProgressBars for local Whisper speech transcription.
 */
object TranscriptionNotificationHelper {
    private const val CHANNEL_ID = "transcription_channel"
    
    /**
     * Set up low-priority notification channel (Android 8.0+).
     * Using low priority prevents annoying sound/vibration alerts during active progression updates.
     */
    private fun createNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.channel_writing),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = context.getString(R.string.writing_service_desc)
                    enableLights(false)
                    enableVibration(false)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    /**
     * The fixed notification [io.pulpit.ink.ui.audio.TranscriptionService] shows while it
     * keeps the process in the foreground. Per-sermon progress is shown separately by
     * [showProgress].
     */
    fun buildServiceNotification(context: Context): android.app.Notification {
        createNotificationChannel(context)
        val openApp = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_ink)
            .setContentTitle(context.getString(R.string.writing_service))
            .setContentText(context.getString(R.string.writing_service_desc))
            .setContentIntent(openApp)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    /** Create or update the progress notification of one sermon. */
    fun showProgress(context: Context, jobId: String, title: String, state: Writing) {
        val stage = context.getString(when (state.stage) {
            Writing.Stage.OPENING -> R.string.writing_opening
            Writing.Stage.WRITING -> R.string.writing_writing
            Writing.Stage.SORTING -> R.string.writing_sorting
        })
        post(context, jobId, NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_ink)
            .setContentTitle(title)
            .setContentText(stage)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, state.percent, state.stage != Writing.Stage.WRITING))
    }

    fun showDone(context: Context, jobId: String, title: String) = post(context, jobId, NotificationCompat.Builder(context, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_stat_ink)
        .setContentTitle(title)
        .setContentText(context.getString(R.string.writing_done))
        .setAutoCancel(true)
        .setOnlyAlertOnce(true))

    /** Tell the user why a recording ended by itself; they may be looking at another app. */
    fun showNote(context: Context, jobId: String, note: String) = post(context, jobId, NotificationCompat.Builder(context, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_stat_ink)
        .setContentTitle(context.getString(R.string.recording_ended))
        .setContentText(note)
        .setStyle(NotificationCompat.BigTextStyle().bigText(note))
        .setAutoCancel(true), tag = "note")

    private fun post(context: Context, jobId: String, builder: NotificationCompat.Builder, tag: String? = null) {
        createNotificationChannel(context)
        val id = jobId.hashCode()
        val open = PendingIntent.getActivity(
            context, id,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(MainActivity.EXTRA_JOB, jobId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
            .notify(tag, id, builder.setContentIntent(open).setPriority(NotificationCompat.PRIORITY_LOW).build())
    }

    /**
     * Manually dismiss the progression notification from status bar.
     */
    fun dismissNotification(context: Context, jobId: String) {
        val notificationId = jobId.hashCode()
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.cancel(notificationId)
    }
}
