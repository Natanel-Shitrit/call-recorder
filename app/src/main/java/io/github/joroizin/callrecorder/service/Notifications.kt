package io.github.joroizin.callrecorder.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import io.github.joroizin.callrecorder.R
import io.github.joroizin.callrecorder.data.CallKind
import io.github.joroizin.callrecorder.ui.MainActivity

object Notifications {
    private const val CHANNEL_RECORDING = "recording"
    private const val CHANNEL_ALERTS = "alerts"
    const val ID_RECORDING = 1
    private const val ID_ALERT = 2

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_RECORDING,
                context.getString(R.string.channel_recording),
                NotificationManager.IMPORTANCE_LOW,
            ).apply { setShowBadge(false) }
        )
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ALERTS,
                context.getString(R.string.channel_alerts),
                NotificationManager.IMPORTANCE_DEFAULT,
            )
        )
    }

    fun recording(context: Context, kind: CallKind, startedAt: Long, highQuality: Boolean = false): Notification {
        val stop = PendingIntent.getService(
            context,
            1,
            Intent(context, RecorderAccessibilityService::class.java)
                .setAction(RecorderAccessibilityService.ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(context, CHANNEL_RECORDING)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle(if (kind == CallKind.VOIP) "Recording internet call" else "Recording call")
            .setContentText(qualityLabel(highQuality))
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp(context))
            .setOngoing(true)
            .setWhen(startedAt)
            .setUsesChronometer(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(context, R.drawable.ic_stop), "Stop recording", stop
                ).build()
            )
            .build()
    }

    /** How the recording in progress is being made, in the words used throughout the app. */
    fun qualityLabel(highQuality: Boolean): String =
        if (highQuality) "High quality" else "Standard quality (microphone)"

    /** Replaces the ongoing notification, for when the quality changes during a call. */
    fun updateRecording(context: Context, kind: CallKind, startedAt: Long, highQuality: Boolean) {
        context.getSystemService(NotificationManager::class.java)
            .notify(ID_RECORDING, recording(context, kind, startedAt, highQuality))
    }

    /** Tells the user that a call was not (properly) recorded. */
    fun alert(context: Context, title: String, text: String) {
        val notification = Notification.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_warning)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(ID_ALERT, notification)
    }

    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}
