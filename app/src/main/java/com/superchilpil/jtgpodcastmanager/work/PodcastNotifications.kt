package com.superchilpil.jtgpodcastmanager.work

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.ForegroundInfo

object PodcastNotifications {
    private const val CHANNEL_ID = "podcast_sync"
    private const val DOWNLOAD_NOTIFICATION_ID = 4101
    private const val WATCH_NOTIFICATION_ID = 4102
    private const val PLAYLIST_NOTIFICATION_ID = 4103

    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Podcast synchronization",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Podcast downloads and Wear OS watch synchronization"
                }
            )
        }
    }

    fun foregroundInfo(
        context: Context,
        title: String,
        text: String,
        notificationId: Int,
        progress: Int? = null,
        maximum: Int? = null
    ): ForegroundInfo {
        createChannel(context)
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        if (progress != null && maximum != null && maximum > 0) {
            builder.setProgress(maximum, progress.coerceIn(0, maximum), false)
        } else {
            builder.setProgress(0, 0, true)
        }
        val notification = builder.build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    fun show(context: Context, title: String, text: String, notificationId: Int = DOWNLOAD_NOTIFICATION_ID) {
        createChannel(context)
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        val notification: Notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        manager.notify(notificationId, notification)
    }

    const val DOWNLOAD_ID = DOWNLOAD_NOTIFICATION_ID
    const val WATCH_ID = WATCH_NOTIFICATION_ID
    const val PLAYLIST_ID = PLAYLIST_NOTIFICATION_ID
}
