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
import android.content.res.ColorStateList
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
import com.instaflow.hasyim56.ui.theme.ThemeSyncPrefs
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

    internal fun isCustomBarEnabled(overrideValue: Boolean? = null): Boolean {
        return overrideValue ?: runCatching {
            NotificationStylePrefs.isCustomNotificationBarEnabled(context)
        }.getOrDefault(NotificationStylePrefs.DEFAULT_CUSTOM_BAR_ENABLED)
    }

    internal fun resolveActivePalette(state: NotificationDownloadState): CustomNotificationPalette {
        val theme = runCatching { ThemeSyncPrefs.getSavedTheme(context) }
            .getOrDefault(com.instaflow.hasyim56.domain.model.AppTheme.PITCH_BLACK)
        return CustomNotificationThemeResolver.resolvePalette(theme, state)
    }

    internal fun resolveAppName(): String = CustomNotificationThemeResolver.resolveAppName(context)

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

    private fun stateIconRes(state: NotificationDownloadState): Int = when (state) {
        NotificationDownloadState.DOWNLOADING -> R.drawable.ic_notif_island_download
        NotificationDownloadState.PAUSED -> R.drawable.ic_notif_island_pause
        NotificationDownloadState.COMPLETED -> R.drawable.ic_notif_island_done
        NotificationDownloadState.FAILED -> R.drawable.ic_notif_island_error
    }

    private fun stateLabelText(state: NotificationDownloadState): String {
        val resId = when (state) {
            NotificationDownloadState.DOWNLOADING -> R.string.notif_island_state_downloading
            NotificationDownloadState.PAUSED -> R.string.notif_island_state_paused
            NotificationDownloadState.COMPLETED -> R.string.notif_island_state_completed
            NotificationDownloadState.FAILED -> R.string.notif_island_state_failed
        }
        return runCatching { context.getString(resId) }.getOrDefault(state.statusLabel)
    }

    private fun applyProgressBarTint(views: RemoteViews, viewId: Int, palette: CustomNotificationPalette) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                views.setColorStateList(
                    viewId,
                    "setProgressTintList",
                    ColorStateList.valueOf(palette.stateAccent)
                )
                views.setColorStateList(
                    viewId,
                    "setProgressBackgroundTintList",
                    ColorStateList.valueOf(palette.trackBg)
                )
                views.setColorStateList(
                    viewId,
                    "setIndeterminateTintList",
                    ColorStateList.valueOf(palette.stateAccent)
                )
            }
        }
    }

    private fun bindIslandHeader(
        views: RemoteViews,
        palette: CustomNotificationPalette,
        state: NotificationDownloadState,
        appName: String,
        includeStatePill: Boolean
    ) {
        views.setInt(R.id.island_card_bg, "setColorFilter", palette.islandBg)
        views.setInt(R.id.island_card_border, "setColorFilter", palette.borderAccent)
        views.setInt(R.id.island_glyph_bg, "setColorFilter", palette.stateSoftBg)
        views.setImageViewResource(R.id.island_glyph_icon, stateIconRes(state))
        views.setInt(R.id.island_glyph_icon, "setColorFilter", palette.stateAccent)
        views.setInt(R.id.island_status_dot, "setColorFilter", palette.stateAccent)
        views.setTextViewText(R.id.island_status_label, stateLabelText(state))
        views.setTextColor(R.id.island_status_label, palette.stateAccent)
        views.setTextColor(R.id.island_app_sep, palette.textMuted)
        views.setTextViewText(R.id.island_app_name, appName)
        views.setTextColor(R.id.island_app_name, palette.textSecondary)

        if (includeStatePill) {
            views.setInt(R.id.island_state_pill_bg, "setColorFilter", palette.stateSoftBg)
            views.setTextViewText(R.id.island_state_pill_text, state.badgeLabel)
            views.setTextColor(R.id.island_state_pill_text, palette.stateAccent)
        }
    }

    private fun buildIslandCollapsedViews(
        meta: NotificationDisplayMeta,
        palette: CustomNotificationPalette,
        state: NotificationDownloadState
    ): RemoteViews {
        return RemoteViews(context.packageName, R.layout.notification_island_collapsed).apply {
            bindIslandHeader(this, palette, state, meta.appName, includeStatePill = false)
            setTextViewText(R.id.island_title, meta.mediaTitle)
            setTextColor(R.id.island_title, palette.textPrimary)
            setTextViewText(R.id.island_percent, meta.percentLabel)
            setTextColor(R.id.island_percent, palette.stateAccent)
            setProgressBar(R.id.island_progress_bar, 100, meta.progress, meta.isIndeterminate)
            applyProgressBarTint(this, R.id.island_progress_bar, palette)
        }
    }

    private fun buildIslandExpandedViews(
        meta: NotificationDisplayMeta,
        palette: CustomNotificationPalette,
        state: NotificationDownloadState
    ): RemoteViews {
        return RemoteViews(context.packageName, R.layout.notification_island_expanded).apply {
            bindIslandHeader(this, palette, state, meta.appName, includeStatePill = true)

            setInt(R.id.island_thumb_bg, "setColorFilter", palette.thumbBg)
            setInt(R.id.island_thumb_play, "setColorFilter", palette.stateAccent)

            setTextViewText(R.id.island_title, meta.mediaTitle)
            setTextColor(R.id.island_title, palette.textPrimary)
            setTextViewText(R.id.island_subtitle, meta.detailLine)
            setTextColor(R.id.island_subtitle, palette.textSecondary)

            setInt(R.id.island_format_badge_bg, "setColorFilter", palette.badgeBg)
            setTextViewText(R.id.island_format_badge, meta.formatBadge)
            setTextColor(R.id.island_format_badge, palette.badgeText)

            setInt(R.id.island_platform_badge_bg, "setColorFilter", palette.stateSoftBg)
            setTextViewText(R.id.island_platform_badge, meta.platformLabel)
            setTextColor(R.id.island_platform_badge, palette.stateAccent)

            setProgressBar(R.id.island_progress_bar, 100, meta.progress, meta.isIndeterminate)
            applyProgressBarTint(this, R.id.island_progress_bar, palette)
            setTextViewText(R.id.island_percent, meta.percentLabel)
            setTextColor(R.id.island_percent, palette.stateAccent)

            setInt(R.id.island_meta_box_bg, "setColorFilter", palette.elevatedBg)
            setTextColor(R.id.island_meta_size_label, palette.textMuted)
            setTextViewText(R.id.island_meta_size_value, meta.sizeLabel)
            setTextColor(R.id.island_meta_size_value, palette.textPrimary)

            setTextColor(R.id.island_meta_platform_label, palette.textMuted)
            setTextViewText(R.id.island_meta_platform_value, meta.platformLabel)
            setTextColor(R.id.island_meta_platform_value, palette.textPrimary)

            setTextColor(R.id.island_meta_speed_label, palette.textMuted)
            setTextViewText(R.id.island_meta_speed_value, meta.speedLabel)
            setTextColor(R.id.island_meta_speed_value, palette.textPrimary)

            setTextColor(R.id.island_meta_eta_label, palette.textMuted)
            setTextViewText(R.id.island_meta_eta_value, meta.etaLabel)
            setTextColor(R.id.island_meta_eta_value, palette.stateAccent)
        }
    }

    private fun buildIslandStatusViews(
        meta: NotificationDisplayMeta,
        palette: CustomNotificationPalette,
        state: NotificationDownloadState
    ): RemoteViews {
        return RemoteViews(context.packageName, R.layout.notification_island_status).apply {
            bindIslandHeader(this, palette, state, meta.appName, includeStatePill = true)
            setTextViewText(R.id.island_title, meta.mediaTitle)
            setTextColor(R.id.island_title, palette.textPrimary)
            setTextViewText(R.id.island_subtitle, meta.detailLine)
            setTextColor(R.id.island_subtitle, palette.textSecondary)
        }
    }

    fun buildProgressNotification(
        jobId: String,
        workId: UUID,
        title: String,
        statusText: String,
        progress: Int,
        customBarEnabled: Boolean? = null,
        state: NotificationDownloadState = NotificationDownloadState.DOWNLOADING,
        platformLabel: String? = null,
        formatBadge: String? = null,
        sizeLabel: String? = null,
        speedLabel: String? = null,
        etaLabel: String? = null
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
        val isIndeterminate = state == NotificationDownloadState.DOWNLOADING && progress <= 0
        val appName = resolveAppName()
        val meta = CustomNotificationThemeResolver.buildDisplayMeta(
            appName = appName,
            rawTitle = title,
            statusText = statusText,
            progress = progress,
            state = state,
            platformLabel = platformLabel,
            formatBadge = formatBadge,
            sizeLabel = sizeLabel,
            speedLabel = speedLabel,
            etaLabel = etaLabel
        )
        val standardPercentLabel = if (progress > 0) "$clampedProgress%" else "Preparing"

        val useCustom = CustomNotificationThemeResolver.resolveLayoutMode(
            customEnabled = isCustomBarEnabled(customBarEnabled)
        ) == NotificationLayoutMode.CUSTOM_ISLAND

        val builder = NotificationCompat.Builder(context, CHANNEL_PROGRESS)
            .setContentTitle(if (useCustom) meta.mediaTitle else title)
            .setContentText(meta.detailLine)
            .setSubText(standardPercentLabel)
            .setSmallIcon(R.drawable.ic_stat_h56_download_anim)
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

        if (useCustom) {
            val palette = resolveActivePalette(state)
            val customViewsApplied = runCatching {
                val compactViews = buildIslandCollapsedViews(meta, palette, state)
                val expandedViews = buildIslandExpandedViews(meta, palette, state)
                builder
                    .setColor(palette.stateAccent)
                    .setStyle(NotificationCompat.DecoratedCustomViewStyle())
                    .setCustomContentView(compactViews)
                    .setCustomBigContentView(expandedViews)
            }.isSuccess
            if (!customViewsApplied) {
                // Safe fallback to standard Android system layout if OEM RemoteViews inflation fails
                builder.setStyle(null)
            }
        }

        return builder.build()
    }

    @SuppressLint("MissingPermission")
    fun showOrUpdateProgressNotification(
        jobId: String,
        workId: UUID,
        title: String,
        statusText: String,
        progress: Int,
        notificationsEnabled: Boolean = true,
        customBarEnabled: Boolean? = null,
        state: NotificationDownloadState = NotificationDownloadState.DOWNLOADING,
        platformLabel: String? = null,
        formatBadge: String? = null,
        sizeLabel: String? = null,
        speedLabel: String? = null,
        etaLabel: String? = null
    ) {
        if (!notificationsEnabled || !canPostNotifications()) return
        val notification = buildProgressNotification(
            jobId = jobId,
            workId = workId,
            title = title,
            statusText = statusText,
            progress = progress,
            customBarEnabled = customBarEnabled,
            state = state,
            platformLabel = platformLabel,
            formatBadge = formatBadge,
            sizeLabel = sizeLabel,
            speedLabel = speedLabel,
            etaLabel = etaLabel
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
        vibrateOnComplete: Boolean,
        customBarEnabled: Boolean? = null,
        platformLabel: String? = null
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

        val useCustom = CustomNotificationThemeResolver.resolveLayoutMode(
            customEnabled = isCustomBarEnabled(customBarEnabled)
        ) == NotificationLayoutMode.CUSTOM_ISLAND

        if (useCustom) {
            val palette = resolveActivePalette(NotificationDownloadState.COMPLETED)
            val meta = CustomNotificationThemeResolver.buildDisplayMeta(
                appName = resolveAppName(),
                rawTitle = fileName,
                statusText = "Saved to $storageLabel",
                progress = 100,
                state = NotificationDownloadState.COMPLETED,
                platformLabel = platformLabel ?: CustomNotificationThemeResolver.resolvePlatformLabel(fileName, storageLabel)
            )
            val customApplied = runCatching {
                val statusViews = buildIslandStatusViews(meta, palette, NotificationDownloadState.COMPLETED)
                builder
                    .setColor(palette.stateAccent)
                    .setStyle(NotificationCompat.DecoratedCustomViewStyle())
                    .setCustomContentView(statusViews)
                    .setCustomBigContentView(statusViews)
            }.isSuccess
            if (!customApplied) {
                builder.setStyle(NotificationCompat.BigTextStyle().bigText(completionText))
            }
        } else {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(completionText))
        }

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
        notificationsEnabled: Boolean,
        customBarEnabled: Boolean? = null,
        platformLabel: String? = null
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

        val builder = NotificationCompat.Builder(context, CHANNEL_STATUS)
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

        val useCustom = CustomNotificationThemeResolver.resolveLayoutMode(
            customEnabled = isCustomBarEnabled(customBarEnabled)
        ) == NotificationLayoutMode.CUSTOM_ISLAND

        if (useCustom) {
            val palette = resolveActivePalette(NotificationDownloadState.FAILED)
            val meta = CustomNotificationThemeResolver.buildDisplayMeta(
                appName = resolveAppName(),
                rawTitle = title,
                statusText = reason,
                progress = 0,
                state = NotificationDownloadState.FAILED,
                platformLabel = platformLabel ?: CustomNotificationThemeResolver.resolvePlatformLabel(title, reason)
            )
            val customApplied = runCatching {
                val statusViews = buildIslandStatusViews(meta, palette, NotificationDownloadState.FAILED)
                builder
                    .setColor(palette.stateAccent)
                    .setStyle(NotificationCompat.DecoratedCustomViewStyle())
                    .setCustomContentView(statusViews)
                    .setCustomBigContentView(statusViews)
            }.isSuccess
            if (!customApplied) {
                builder.setStyle(NotificationCompat.BigTextStyle().bigText(reason))
            }
        }

        runCatching {
            NotificationManagerCompat.from(context).notify((jobId + "_status").hashCode(), builder.build())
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
