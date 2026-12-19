package com.instaflow.hasyim56.core.notification

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.WorkManager
import com.instaflow.hasyim56.MainActivity
import com.instaflow.hasyim56.R
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DownloadNotificationHelper @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        const val CHANNEL_PROGRESS = "instaflow_downloads"
        const val CHANNEL_STATUS = "instaflow_download_status"
    }

    fun ensureChannels() {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val progressChannel = NotificationChannel(
            CHANNEL_PROGRESS,
            context.getString(R.string.download_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.download_channel_desc)
            setShowBadge(false)
        }

        val statusChannel = NotificationChannel(
            CHANNEL_STATUS,
            context.getString(R.string.download_status_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.download_status_channel_desc)
            enableVibration(true)
        }

        manager.createNotificationChannel(progressChannel)
        manager.createNotificationChannel(statusChannel)
    }

    fun canPostNotifications(): Boolean {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            return false
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun buildProgressNotification(
        jobId: String,
        workId: UUID,
        title: String,
        statusText: String,
        progress: Int
    ): Notification {
        ensureChannels()
        val openAppIntent = PendingIntent.getActivity(
            context,
            jobId.hashCode(),
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("navigate_tab", "history")
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cancelIntent = WorkManager.getInstance(context).createCancelPendingIntent(workId)

        val clampedProgress = progress.coerceIn(0, 100)
        val isIndeterminate = progress <= 0
        val percentLabel = if (progress > 0) "$clampedProgress%" else "Preparing"

        val compactViews = RemoteViews(context.packageName, R.layout.notification_h56_download).apply {
            setTextViewText(R.id.h56_notif_title, title)
            setTextViewText(R.id.h56_notif_status, statusText)
            setTextViewText(R.id.h56_notif_percent, if (progress > 0) "$clampedProgress%" else "...")
            setProgressBar(R.id.h56_progress_bar, 100, clampedProgress, isIndeterminate)
        }

        val expandedViews = RemoteViews(context.packageName, R.layout.notification_h56_download_expanded).apply {
            setTextViewText(R.id.h56_notif_title, title)
            setTextViewText(R.id.h56_notif_status, statusText)
            setTextViewText(R.id.h56_notif_percent, percentLabel)
            setProgressBar(R.id.h56_progress_bar, 100, clampedProgress, isIndeterminate)
        }

        return NotificationCompat.Builder(context, CHANNEL_PROGRESS)
            .setContentTitle(title)
            .setContentText(statusText)
            .setSubText(percentLabel)
            .setSmallIcon(R.drawable.ic_stat_h56_download_anim)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(compactViews)
            .setCustomBigContentView(expandedViews)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, clampedProgress, isIndeterminate)
            .setContentIntent(openAppIntent)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Cancel",
                cancelIntent
            )
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .build()
    }

    @SuppressLint("MissingPermission")
    fun showOrUpdateProgressNotification(
        jobId: String,
        workId: UUID,
        title: String,
        statusText: String,
        progress: Int,
        notificationsEnabled: Boolean = true
    ) {
        if (!notificationsEnabled || !canPostNotifications()) return
        val notification = buildProgressNotification(
            jobId = jobId,
            workId = workId,
            title = title,
            statusText = statusText,
            progress = progress
        )
        runCatching {
            NotificationManagerCompat.from(context).notify(jobId.hashCode(), notification)
        }
    }

    fun cancelProgressNotification(jobId: String) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(jobId.hashCode())
        }
    }

    @SuppressLint("MissingPermission")
    fun showCompletionNotification(
        jobId: String,
        fileName: String,
        storageLabel: String,
        notificationsEnabled: Boolean,
        vibrateOnComplete: Boolean
    ) {
        cancelProgressNotification(jobId)
        if (vibrateOnComplete) {
            triggerCompletionVibration()
        }
        if (!notificationsEnabled || !canPostNotifications()) return

        ensureChannels()
        val openAppIntent = PendingIntent.getActivity(
            context,
            (jobId + "_done").hashCode(),
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("navigate_tab", "history")
                putExtra("record_id", jobId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val completionText = "$fileName · Saved to $storageLabel"
        val statusViews = RemoteViews(context.packageName, R.layout.notification_h56_status).apply {
            setTextViewText(R.id.h56_notif_title, "Download complete")
            setTextViewText(R.id.h56_notif_status, completionText)
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_STATUS)
            .setContentTitle("Download complete")
            .setContentText(completionText)
            .setSmallIcon(R.drawable.ic_stat_h56_download_done)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(statusViews)
            .setCustomBigContentView(statusViews)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify((jobId + "_status").hashCode(), notification)
        }
    }

    @SuppressLint("MissingPermission")
    fun showFailureNotification(
        jobId: String,
        title: String,
        reason: String,
        notificationsEnabled: Boolean
    ) {
        cancelProgressNotification(jobId)
        if (!notificationsEnabled || !canPostNotifications()) return

        ensureChannels()
        val openAppIntent = PendingIntent.getActivity(
            context,
            (jobId + "_fail").hashCode(),
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("navigate_tab", "history")
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_STATUS)
            .setContentTitle(title)
            .setContentText(reason)
            .setStyle(NotificationCompat.BigTextStyle().bigText(reason))
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify((jobId + "_status").hashCode(), notification)
        }
    }

    @SuppressLint("MissingPermission")
    fun triggerCompletionVibration() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                val vibrator = vm?.defaultVibrator
                if (vibrator?.hasVibrator() == true) {
                    vibrator.vibrate(
                        VibrationEffect.createWaveform(longArrayOf(0L, 45L, 65L, 70L), -1)
                    )
                }
            } else {
                @Suppress("DEPRECATION")
                val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                if (vibrator?.hasVibrator() == true) {
                    vibrator.vibrate(
                        VibrationEffect.createOneShot(75L, VibrationEffect.DEFAULT_AMPLITUDE)
                    )
                }
            }
        }
    }
}
