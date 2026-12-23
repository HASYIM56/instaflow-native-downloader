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
import android.media.AudioAttributes
import android.media.RingtoneManager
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
        const val CHANNEL_COMPLETION = "instaflow_download_complete_v2"
        const val CHANNEL_COMPLETION_NO_VIBRATE = "instaflow_download_complete_no_vib_v2"
        const val MAX_DEDUP_ENTRIES = 256
        val COMPLETION_VIBRATION_PATTERN = longArrayOf(0L, 60L, 70L, 90L)

        fun completionChannelId(vibrateOnComplete: Boolean): String {
            return if (vibrateOnComplete) CHANNEL_COMPLETION else CHANNEL_COMPLETION_NO_VIBRATE
        }

        fun stableRequestCode(jobId: String, suffix: String): Int {
            return ("$jobId::$suffix").hashCode() and 0x7FFFFFFF
        }
    }

    private val notifiedCompletedLock = Any()
    private val notifiedCompletedJobIds = LinkedHashSet<String>()

    internal fun markCompletedOnce(jobId: String): Boolean {
        val cleanId = jobId.trim()
        if (cleanId.isEmpty()) return true
        synchronized(notifiedCompletedLock) {
            if (!notifiedCompletedJobIds.add(cleanId)) {
                return false
            }
            while (notifiedCompletedJobIds.size > MAX_DEDUP_ENTRIES) {
                val oldest = notifiedCompletedJobIds.iterator()
                if (oldest.hasNext()) {
                    oldest.next()
                    oldest.remove()
                }
            }
            return true
        }
    }

    fun clearCompletionGuard(jobId: String) {
        val cleanId = jobId.trim()
        if (cleanId.isEmpty()) return
        synchronized(notifiedCompletedLock) {
            notifiedCompletedJobIds.remove(cleanId)
        }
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

        val defaultSoundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val soundAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val completionChannel = NotificationChannel(
            CHANNEL_COMPLETION,
            context.getString(R.string.download_complete_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.download_complete_channel_desc)
            setShowBadge(true)
            enableVibration(true)
            vibrationPattern = COMPLETION_VIBRATION_PATTERN
            enableLights(true)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            if (defaultSoundUri != null) {
                setSound(defaultSoundUri, soundAttributes)
            }
        }

        val completionNoVibrateChannel = NotificationChannel(
            CHANNEL_COMPLETION_NO_VIBRATE,
            context.getString(R.string.download_complete_no_vib_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.download_complete_no_vib_channel_desc)
            setShowBadge(true)
            enableVibration(false)
            vibrationPattern = null
            enableLights(true)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            if (defaultSoundUri != null) {
                setSound(defaultSoundUri, soundAttributes)
            }
        }

        manager.createNotificationChannels(
            listOf(
                progressChannel,
                statusChannel,
                completionChannel,
                completionNoVibrateChannel
            )
        )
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

    private fun isChannelEnabled(channelId: String): Boolean {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return true
        val channel = manager.getNotificationChannel(channelId) ?: return true
        return channel.importance != NotificationManager.IMPORTANCE_NONE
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
            stableRequestCode(jobId, "progress"),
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
        if (!markCompletedOnce(jobId)) {
            return
        }

        val canPost = notificationsEnabled && canPostNotifications()
        if (canPost) {
            ensureChannels()
        }
        val targetChannel = completionChannelId(vibrateOnComplete)
        val channelActive = canPost && isChannelEnabled(targetChannel)

        // Avoid double vibration on Android 8+ when the HIGH-importance vibrating channel will alert.
        if (vibrateOnComplete && (!channelActive || Build.VERSION.SDK_INT < Build.VERSION_CODES.O)) {
            triggerCompletionVibration()
        }
        if (!canPost || !channelActive) return

        val timestampMs = System.currentTimeMillis()
        val openAppIntent = PendingIntent.getActivity(
            context,
            stableRequestCode(jobId, "done"),
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("navigate_tab", "history")
                putExtra("record_id", jobId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val titleText = "Download complete"
        val completionText = "$fileName · Saved to $storageLabel"
        val defaultSoundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

        val publicVersion = NotificationCompat.Builder(context, targetChannel)
            .setContentTitle(titleText)
            .setContentText(context.getString(R.string.notification_public_complete_text))
            .setSmallIcon(R.drawable.ic_stat_h56_download_done)
            .setWhen(timestampMs)
            .setShowWhen(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()

        val statusViews = RemoteViews(context.packageName, R.layout.notification_h56_status).apply {
            setTextViewText(R.id.h56_notif_title, titleText)
            setTextViewText(R.id.h56_notif_status, completionText)
        }

        val builder = NotificationCompat.Builder(context, targetChannel)
            .setContentTitle(titleText)
            .setContentText(completionText)
            .setTicker("$titleText: $fileName")
            .setSmallIcon(R.drawable.ic_stat_h56_download_done)
            .setWhen(timestampMs)
            .setShowWhen(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(statusViews)
            .setCustomBigContentView(statusViews)
            .setAutoCancel(true)
            .setOngoing(false)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(
                0,
                context.getString(R.string.notification_action_view_details),
                openAppIntent
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            var defaults = NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_LIGHTS
            if (vibrateOnComplete) {
                defaults = defaults or NotificationCompat.DEFAULT_VIBRATE
                builder.setVibrate(COMPLETION_VIBRATION_PATTERN)
            }
            builder.setDefaults(defaults)
            if (defaultSoundUri != null) {
                builder.setSound(defaultSoundUri)
            }
        }

        runCatching {
            NotificationManagerCompat.from(context).notify(
                (jobId + "_status").hashCode(),
                builder.build()
            )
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
            stableRequestCode(jobId, "fail"),
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("navigate_tab", "history")
                putExtra("record_id", jobId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_STATUS)
            .setContentTitle(title)
            .setContentText(reason)
            .setStyle(NotificationCompat.BigTextStyle().bigText(reason))
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setWhen(System.currentTimeMillis())
            .setShowWhen(true)
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setAutoCancel(true)
            .setOngoing(false)
            .setOnlyAlertOnce(true)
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
                        VibrationEffect.createWaveform(COMPLETION_VIBRATION_PATTERN, -1)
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
