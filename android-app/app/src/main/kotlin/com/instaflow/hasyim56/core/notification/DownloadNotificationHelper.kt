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
import android.graphics.Color
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.WorkManager
import com.instaflow.hasyim56.MainActivity
import com.instaflow.hasyim56.R
import com.instaflow.hasyim56.core.logging.InstaFlowLog
import com.instaflow.hasyim56.ui.theme.ThemeSyncPrefs
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DownloadNotificationHelper @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private const val TAG = "DownloadNotifHelper"
        const val CHANNEL_PROGRESS = "instaflow_downloads"
        const val CHANNEL_STATUS = "instaflow_download_status"
        const val CHANNEL_COMPLETION = "instaflow_download_complete_v2"
        const val CHANNEL_COMPLETION_NO_VIBRATE = "instaflow_download_complete_no_vib_v2"
        const val MAX_DEDUP_ENTRIES = 256
        private const val MAX_ACTIVE_SNAPSHOTS = 16
        private const val MAX_EXPANDED_CARD_SCALE = 0.5f
        private const val MAX_COMPACT_CARD_SCALE = 0.75f
        private const val MAX_STATUS_CARD_SCALE = 0.65f
        private const val MAX_DETAIL_BITMAP_SCALE = 0.75f
        private const val FALLBACK_PROGRESS_NOTIF_ID = 1001
        private const val FALLBACK_STATUS_NOTIF_ID = 1002
        val COMPLETION_VIBRATION_PATTERN = longArrayOf(0L, 60L, 70L, 90L)

        fun completionChannelId(vibrateOnComplete: Boolean): String {
            return if (vibrateOnComplete) CHANNEL_COMPLETION else CHANNEL_COMPLETION_NO_VIBRATE
        }

        fun stableRequestCode(jobId: String, suffix: String): Int {
            return ("$jobId::$suffix").hashCode() and 0x7FFFFFFF
        }

        /**
         * Returns a stable, strictly positive notification ID for active download progress.
         * Never returns 0 so dismiss/cancel receivers always match cleanly.
         */
        fun progressNotificationId(jobId: String): Int {
            val raw = jobId.hashCode() and 0x7FFFFFFF
            return if (raw == 0) FALLBACK_PROGRESS_NOTIF_ID else raw
        }

        /**
         * Returns a stable, strictly positive notification ID for terminal status notifications
         * (completed/failed/cancelled), guaranteed distinct from [progressNotificationId].
         */
        fun statusNotificationId(jobId: String): Int {
            val progressId = progressNotificationId(jobId)
            val raw = ("${jobId}_status").hashCode() and 0x7FFFFFFF
            val candidate = when {
                raw == 0 -> progressId + 1
                raw == progressId -> (progressId xor 0x5A5A) and 0x7FFFFFFF
                else -> raw
            }
            return if (candidate == 0 || candidate == progressId) {
                if (progressId == FALLBACK_STATUS_NOTIF_ID) FALLBACK_STATUS_NOTIF_ID + 1 else FALLBACK_STATUS_NOTIF_ID
            } else {
                candidate
            }
        }
    }

    private data class ActiveNotificationSnapshot(
        val jobId: String,
        val workId: UUID,
        val title: String,
        val statusText: String,
        val progress: Int,
        val state: NotificationDownloadState,
        val platformLabel: String?,
        val formatBadge: String?,
        val sizeLabel: String?,
        val speedLabel: String?,
        val etaLabel: String?,
        val notificationsEnabled: Boolean
    )

    private val notifiedCompletedLock = Any()
    private val notifiedCompletedJobIds = LinkedHashSet<String>()
    private val terminalJobIds = LinkedHashSet<String>()

    private val activeLock = Any()
    private val activeSnapshots = LinkedHashMap<String, ActiveNotificationSnapshot>(8, 0.75f, true)

    private val progressTracker = DownloadProgressTracker()

    fun registerJobMetadata(metadata: NotificationJobMetadata) {
        progressTracker.registerMetadata(metadata)
    }

    fun recordDownloadSample(
        jobId: String,
        bytesDownloaded: Long,
        totalBytes: Long
    ): NotificationJobMetadata = progressTracker.recordSample(jobId, bytesDownloaded, totalBytes)

    fun clearJobTracking(jobId: String) {
        progressTracker.remove(jobId)
        synchronized(activeLock) {
            activeSnapshots.remove(jobId.trim())
        }
    }

    /**
     * Records the latest active download notification snapshot even when updates are delivered
     * through WorkManager's `setForeground(...)` path, ensuring live theme/toggle refreshes work.
     */
    fun recordActiveSnapshot(
        jobId: String,
        workId: UUID,
        title: String,
        statusText: String,
        progress: Int,
        state: NotificationDownloadState,
        platformLabel: String? = null,
        formatBadge: String? = null,
        sizeLabel: String? = null,
        speedLabel: String? = null,
        etaLabel: String? = null,
        notificationsEnabled: Boolean = true
    ) {
        val cleanId = jobId.trim()
        if (cleanId.isEmpty() || !state.isActive || isTerminal(cleanId)) return
        synchronized(activeLock) {
            val previous = activeSnapshots[cleanId]
            activeSnapshots[cleanId] = ActiveNotificationSnapshot(
                jobId = jobId,
                workId = workId,
                title = title,
                statusText = statusText,
                progress = progress,
                state = state,
                platformLabel = platformLabel ?: previous?.platformLabel,
                formatBadge = formatBadge ?: previous?.formatBadge,
                sizeLabel = sizeLabel ?: previous?.sizeLabel,
                speedLabel = speedLabel ?: previous?.speedLabel,
                etaLabel = etaLabel ?: previous?.etaLabel,
                notificationsEnabled = notificationsEnabled
            )
            while (activeSnapshots.size > MAX_ACTIVE_SNAPSHOTS) {
                val oldest = activeSnapshots.iterator()
                if (oldest.hasNext()) {
                    oldest.next()
                    oldest.remove()
                }
            }
        }
    }

    /**
     * Re-renders all currently active download progress notifications using the latest
     * theme palette and Custom Notification Bar toggle preference.
     * Skips any job that has already reached a terminal state.
     */
    fun refreshActiveNotifications() {
        if (!canPostNotifications()) return
        val snapshots = synchronized(activeLock) { activeSnapshots.values.toList() }
        snapshots.forEach { snap ->
            if (snap.notificationsEnabled && snap.state.isActive && !isTerminal(snap.jobId)) {
                showOrUpdateProgressNotification(
                    jobId = snap.jobId,
                    workId = snap.workId,
                    title = snap.title,
                    statusText = snap.statusText,
                    progress = snap.progress,
                    notificationsEnabled = snap.notificationsEnabled,
                    state = snap.state,
                    platformLabel = snap.platformLabel,
                    formatBadge = snap.formatBadge,
                    sizeLabel = snap.sizeLabel,
                    speedLabel = snap.speedLabel,
                    etaLabel = snap.etaLabel
                )
            }
        }
    }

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
            markTerminalLocked(cleanId)
            return true
        }
    }

    internal fun markTerminal(jobId: String): Boolean {
        val cleanId = jobId.trim()
        if (cleanId.isEmpty()) return true
        synchronized(notifiedCompletedLock) {
            return markTerminalLocked(cleanId)
        }
    }

    private fun markTerminalLocked(cleanId: String): Boolean {
        if (!terminalJobIds.add(cleanId)) {
            return false
        }
        while (terminalJobIds.size > MAX_DEDUP_ENTRIES) {
            val oldest = terminalJobIds.iterator()
            if (oldest.hasNext()) {
                oldest.next()
                oldest.remove()
            }
        }
        return true
    }

    internal fun isTerminal(jobId: String): Boolean {
        val cleanId = jobId.trim()
        if (cleanId.isEmpty()) return false
        synchronized(notifiedCompletedLock) {
            return terminalJobIds.contains(cleanId) || notifiedCompletedJobIds.contains(cleanId)
        }
    }

    fun clearCompletionGuard(jobId: String) {
        val cleanId = jobId.trim()
        if (cleanId.isEmpty()) return
        synchronized(notifiedCompletedLock) {
            notifiedCompletedJobIds.remove(cleanId)
            terminalJobIds.remove(cleanId)
        }
    }

    fun clearTerminalState(jobId: String) {
        clearCompletionGuard(jobId)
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
        NotificationDownloadState.PREPARING -> R.drawable.ic_notif_island_download
        NotificationDownloadState.DOWNLOADING -> R.drawable.ic_notif_island_download
        NotificationDownloadState.PROCESSING -> R.drawable.ic_notif_island_processing
        NotificationDownloadState.PAUSED -> R.drawable.ic_notif_island_pause
        NotificationDownloadState.COMPLETED -> R.drawable.ic_notif_island_done
        NotificationDownloadState.FAILED -> R.drawable.ic_notif_island_error
        NotificationDownloadState.CANCELLED -> R.drawable.ic_notif_island_cancelled
    }

    private fun stateLabelText(state: NotificationDownloadState): String {
        val resId = when (state) {
            NotificationDownloadState.PREPARING -> R.string.notif_island_state_preparing
            NotificationDownloadState.DOWNLOADING -> R.string.notif_island_state_downloading
            NotificationDownloadState.PROCESSING -> R.string.notif_island_state_processing
            NotificationDownloadState.PAUSED -> R.string.notif_island_state_paused
            NotificationDownloadState.COMPLETED -> R.string.notif_island_state_completed
            NotificationDownloadState.FAILED -> R.string.notif_island_state_failed
            NotificationDownloadState.CANCELLED -> R.string.notif_island_state_cancelled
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

    private fun dp(value: Float): Int = CustomNotificationThemeResolver.dpToPx(context, value)

    /**
     * Computes density-capped bitmap pixel dimensions so RemoteViews payloads stay well under
     * Android's Binder / SystemForegroundService / SystemUI IPC limits on xxhdpi/xxxhdpi devices.
     */
    private fun bitmapPx(valueDp: Float, maxScale: Float): Int {
        val rawDensity = context.resources?.displayMetrics?.density ?: 1.5f
        val safeMax = max(0.25f, maxScale)
        val safeMin = kotlin.math.min(0.75f, safeMax)
        val safeScale = rawDensity.coerceIn(safeMin, safeMax)
        return max(1, (valueDp * safeScale).roundToInt())
    }

    private fun bindIslandChrome(
        views: RemoteViews,
        palette: CustomNotificationPalette,
        state: NotificationDownloadState,
        meta: NotificationDisplayMeta,
        cardHeightDp: Float,
        sidebarWidthDp: Float,
        includeStatePill: Boolean,
        cardMaxScale: Float = MAX_DETAIL_BITMAP_SCALE
    ) {
        val rawDensity = context.resources?.displayMetrics?.density ?: 1.5f
        val safeCardMax = max(0.25f, cardMaxScale)
        val cardScale = rawDensity.coerceIn(kotlin.math.min(0.75f, safeCardMax), safeCardMax)
        val radiusPx = 18f * cardScale
        val strokePx = max(1f, 1f * cardScale)
        val cardW = bitmapPx(360f, safeCardMax)
        val cardH = bitmapPx(cardHeightDp, safeCardMax)

        val sideScale = rawDensity.coerceIn(kotlin.math.min(0.75f, MAX_DETAIL_BITMAP_SCALE), MAX_DETAIL_BITMAP_SCALE)
        val sideW = bitmapPx(sidebarWidthDp, MAX_DETAIL_BITMAP_SCALE)
        val sideH = bitmapPx(cardHeightDp, MAX_DETAIL_BITMAP_SCALE)

        val cardBmp = NotificationGraphicsRenderer.renderCardBackground(
            widthPx = cardW,
            heightPx = cardH,
            cornerRadiusPx = radiusPx,
            palette = palette,
            strokeWidthPx = strokePx
        )
        views.setImageViewBitmap(R.id.island_card_bg, cardBmp)
        views.setViewVisibility(R.id.island_card_border, View.GONE)

        val sidebarBmp = NotificationGraphicsRenderer.renderSidebarArtwork(
            widthPx = sideW,
            heightPx = sideH,
            cornerRadiusPx = 18f * sideScale,
            palette = palette,
            progress = meta.progress,
            railWidthPx = max(1.5f, 2.5f * sideScale)
        )
        views.setImageViewBitmap(R.id.island_sidebar_bg, sidebarBmp)

        views.setInt(R.id.island_glyph_bg, "setColorFilter", palette.stateSoftBg)
        views.setImageViewResource(R.id.island_glyph_icon, stateIconRes(state))
        views.setInt(R.id.island_glyph_icon, "setColorFilter", palette.stateAccent)
        views.setTextViewText(R.id.island_side_pct, meta.percentLabel)
        views.setTextColor(R.id.island_side_pct, palette.stateAccent)

        views.setInt(R.id.island_status_dot, "setColorFilter", palette.stateAccent)
        views.setTextViewText(R.id.island_status_label, stateLabelText(state))
        views.setTextColor(R.id.island_status_label, palette.stateAccent)
        views.setTextColor(R.id.island_app_sep, palette.textMuted)
        views.setTextViewText(R.id.island_app_name, meta.appName)
        views.setTextColor(R.id.island_app_name, palette.textSecondary)

        if (includeStatePill) {
            views.setInt(R.id.island_state_pill_bg, "setColorFilter", palette.stateSoftBg)
            views.setTextViewText(R.id.island_state_pill_text, state.badgeLabel)
            views.setTextColor(R.id.island_state_pill_text, palette.stateAccent)
        }
    }

    private fun bindProgressVisual(
        views: RemoteViews,
        meta: NotificationDisplayMeta,
        palette: CustomNotificationPalette
    ) {
        // Always use native RemoteViews ProgressBar for both determinate and indeterminate progress.
        // Avoids per-tick bitmap allocations and keeps progress IPC payloads well under Binder limits.
        views.setViewVisibility(R.id.island_progress_bar, View.VISIBLE)
        views.setViewVisibility(R.id.island_progress_art, View.GONE)
        views.setProgressBar(
            R.id.island_progress_bar,
            100,
            meta.progress.coerceIn(0, 100),
            meta.isIndeterminate
        )
        applyProgressBarTint(views, R.id.island_progress_bar, palette)
    }

    private fun buildDismissPendingIntent(notifId: Int, jobId: String): PendingIntent {
        val intent = Intent(context, DownloadNotificationActionReceiver::class.java).apply {
            action = DownloadNotificationActionReceiver.ACTION_DISMISS_NOTIF
            putExtra(DownloadNotificationActionReceiver.EXTRA_NOTIF_ID, notifId)
        }
        return PendingIntent.getBroadcast(
            context,
            stableRequestCode(jobId, "dismiss"),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildCancelBroadcastIntent(jobId: String, workId: UUID, title: String): PendingIntent {
        val intent = Intent(context, DownloadNotificationActionReceiver::class.java).apply {
            action = DownloadNotificationActionReceiver.ACTION_CANCEL_JOB
            putExtra(DownloadNotificationActionReceiver.EXTRA_JOB_ID, jobId)
            putExtra(DownloadNotificationActionReceiver.EXTRA_WORK_ID, workId.toString())
            putExtra(DownloadNotificationActionReceiver.EXTRA_TITLE, title)
        }
        return PendingIntent.getBroadcast(
            context,
            stableRequestCode(jobId, "cancel_btn"),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildIslandCollapsedViews(
        meta: NotificationDisplayMeta,
        palette: CustomNotificationPalette,
        state: NotificationDownloadState
    ): RemoteViews {
        return RemoteViews(context.packageName, R.layout.notification_island_collapsed).apply {
            bindIslandChrome(
                views = this,
                palette = palette,
                state = state,
                meta = meta,
                cardHeightDp = 68f,
                sidebarWidthDp = 40f,
                includeStatePill = false,
                cardMaxScale = MAX_COMPACT_CARD_SCALE
            )

            val showSpeed = state == NotificationDownloadState.DOWNLOADING && meta.liveSpeedValue != "0"
            setViewVisibility(R.id.island_live_speed_pill, if (showSpeed) View.VISIBLE else View.GONE)
            if (showSpeed) {
                setInt(R.id.island_live_speed_bg, "setColorFilter", palette.stateSoftBg)
                setTextViewText(R.id.island_live_speed_val, meta.liveSpeedValue)
                setTextColor(R.id.island_live_speed_val, palette.textPrimary)
                setTextViewText(R.id.island_live_speed_unit, meta.liveSpeedUnit)
                setTextColor(R.id.island_live_speed_unit, palette.stateAccent)
            }

            setTextViewText(R.id.island_title, meta.mediaTitle)
            setTextColor(R.id.island_title, palette.textPrimary)
            setTextViewText(R.id.island_percent, meta.percentLabel)
            setTextColor(R.id.island_percent, palette.stateAccent)

            bindProgressVisual(
                views = this,
                meta = meta,
                palette = palette
            )
        }
    }

    private fun buildIslandExpandedViews(
        meta: NotificationDisplayMeta,
        palette: CustomNotificationPalette,
        state: NotificationDownloadState,
        thumbnailUrl: String?,
        secondaryActionIntent: PendingIntent?,
        primaryActionIntent: PendingIntent? = null
    ): RemoteViews {
        return RemoteViews(context.packageName, R.layout.notification_island_expanded).apply {
            bindIslandChrome(
                views = this,
                palette = palette,
                state = state,
                meta = meta,
                cardHeightDp = 224f,
                sidebarWidthDp = 42f,
                includeStatePill = true,
                cardMaxScale = MAX_EXPANDED_CARD_SCALE
            )

            setInt(R.id.island_header_divider, "setColorFilter", palette.dividerColor)

            // Header live speed pill
            val showSpeed = state == NotificationDownloadState.DOWNLOADING
            setViewVisibility(R.id.island_live_speed_pill, if (showSpeed) View.VISIBLE else View.GONE)
            if (showSpeed) {
                setInt(R.id.island_live_speed_bg, "setColorFilter", palette.controlBg)
                setTextViewText(R.id.island_live_speed_val, meta.liveSpeedValue)
                setTextColor(R.id.island_live_speed_val, palette.textPrimary)
                setTextViewText(R.id.island_live_speed_unit, meta.liveSpeedUnit)
                setTextColor(R.id.island_live_speed_unit, palette.stateAccent)
            }

            // Real cached thumbnail or prototype geometric gradient card
            val rawThumb = NotificationThumbnailLoader.getCached(thumbnailUrl)
            val thumbScale = (context.resources?.displayMetrics?.density ?: 2f).coerceIn(0.75f, MAX_DETAIL_BITMAP_SCALE)
            val thumbBmp = NotificationGraphicsRenderer.renderThumbnailCard(
                widthPx = bitmapPx(86f, MAX_DETAIL_BITMAP_SCALE),
                heightPx = bitmapPx(49f, MAX_DETAIL_BITMAP_SCALE),
                cornerRadiusPx = 10f * thumbScale,
                palette = palette,
                source = rawThumb
            )
            setImageViewBitmap(R.id.island_thumb_image, thumbBmp)
            setInt(R.id.island_thumb_bg, "setColorFilter", palette.thumbBg)
            setInt(
                R.id.island_thumb_play_bg,
                "setColorFilter",
                CustomNotificationThemeResolver.withAlpha(0xFF0E0D0B.toInt(), 0.72f)
            )
            setInt(R.id.island_thumb_play, "setColorFilter", Color.WHITE)

            if (meta.durationLabel.isNotBlank()) {
                setViewVisibility(R.id.island_duration_badge, View.VISIBLE)
                setTextViewText(R.id.island_duration_badge, meta.durationLabel)
                setTextColor(R.id.island_duration_badge, Color.WHITE)
            } else {
                setViewVisibility(R.id.island_duration_badge, View.GONE)
            }

            // Title & monospace filename / status line
            setTextViewText(R.id.island_title, meta.mediaTitle)
            setTextColor(R.id.island_title, palette.textPrimary)
            setTextViewText(
                R.id.island_subtitle,
                meta.fileName.ifBlank { meta.detailLine }
            )
            setTextColor(R.id.island_subtitle, palette.textSecondary)

            // Badges: resolution + format + codec + platform
            if (meta.resolutionBadge.isNotBlank()) {
                setViewVisibility(R.id.island_res_badge_wrap, View.VISIBLE)
                setInt(R.id.island_res_badge_bg, "setColorFilter", palette.stateSoftBg)
                setTextViewText(R.id.island_res_badge, meta.resolutionBadge)
                setTextColor(R.id.island_res_badge, palette.stateAccent)
            } else {
                setViewVisibility(R.id.island_res_badge_wrap, View.GONE)
            }

            setInt(R.id.island_format_badge_bg, "setColorFilter", palette.badgeBg)
            setTextViewText(R.id.island_format_badge, meta.formatBadge)
            setTextColor(R.id.island_format_badge, palette.badgeText)

            if (meta.codecBadge.isNotBlank()) {
                setViewVisibility(R.id.island_codec_badge_wrap, View.VISIBLE)
                setInt(R.id.island_codec_badge_bg, "setColorFilter", palette.badgeBg)
                setTextViewText(R.id.island_codec_badge, meta.codecBadge)
                setTextColor(R.id.island_codec_badge, palette.badgeText)
            } else {
                setViewVisibility(R.id.island_codec_badge_wrap, View.GONE)
            }

            setInt(R.id.island_platform_badge_bg, "setColorFilter", palette.stateSoftBg)
            setTextViewText(R.id.island_platform_badge, meta.platformLabel)
            setTextColor(R.id.island_platform_badge, palette.stateAccent)

            // Native horizontal progress bar + percent
            bindProgressVisual(
                views = this,
                meta = meta,
                palette = palette
            )
            setTextViewText(R.id.island_percent, meta.percentLabel)
            setTextColor(R.id.island_percent, palette.stateAccent)

            // Live sparkline + inline telemetry row
            val sparkBmp = NotificationGraphicsRenderer.renderSparkline(
                widthPx = bitmapPx(54f, MAX_DETAIL_BITMAP_SCALE),
                heightPx = bitmapPx(12f, MAX_DETAIL_BITMAP_SCALE),
                samples = meta.speedHistory,
                palette = palette
            )
            setImageViewBitmap(R.id.island_sparkline, sparkBmp)
            setTextViewText(R.id.island_size_inline, meta.sizeInlineLabel)
            setTextColor(R.id.island_size_inline, palette.textMuted)
            setTextViewText(R.id.island_eta_inline, meta.etaInlineLabel)
            setTextColor(R.id.island_eta_inline, palette.textSecondary)

            // 2x2 metadata grid box with tinted prototype icons
            setInt(R.id.island_meta_box_bg, "setColorFilter", palette.metaBoxBg)
            setInt(R.id.island_meta_size_icon, "setColorFilter", palette.stateAccent)
            setTextColor(R.id.island_meta_size_label, palette.textMuted)
            setTextViewText(R.id.island_meta_size_value, meta.sizeLabel)
            setTextColor(R.id.island_meta_size_value, palette.textPrimary)

            setInt(R.id.island_meta_platform_icon, "setColorFilter", palette.stateAccent)
            setTextColor(R.id.island_meta_platform_label, palette.textMuted)
            setTextViewText(R.id.island_meta_platform_value, meta.platformLabel)
            setTextColor(R.id.island_meta_platform_value, palette.textPrimary)

            setInt(R.id.island_meta_speed_icon, "setColorFilter", palette.stateAccent)
            setTextColor(R.id.island_meta_speed_label, palette.textMuted)
            setTextViewText(R.id.island_meta_speed_value, meta.speedLabel)
            setTextColor(R.id.island_meta_speed_value, palette.textPrimary)

            setInt(R.id.island_meta_eta_icon, "setColorFilter", palette.stateAccent)
            setTextColor(R.id.island_meta_eta_label, palette.textMuted)
            setTextViewText(R.id.island_meta_eta_value, meta.etaLabel)
            setTextColor(R.id.island_meta_eta_value, palette.stateAccent)

            // Integrated action bar
            setTextViewText(R.id.island_action_hint, meta.statusHint)
            setTextColor(R.id.island_action_hint, palette.textMuted)

            if (primaryActionIntent != null) {
                setViewVisibility(R.id.island_btn_primary, View.VISIBLE)
                setInt(R.id.island_btn_primary_bg, "setColorFilter", palette.stateSoftBg)
                setInt(R.id.island_btn_primary_icon, "setColorFilter", palette.stateAccent)
                setTextColor(R.id.island_btn_primary_label, palette.stateAccent)
                setOnClickPendingIntent(R.id.island_btn_primary, primaryActionIntent)
            } else {
                setViewVisibility(R.id.island_btn_primary, View.GONE)
            }

            if (secondaryActionIntent != null) {
                setViewVisibility(R.id.island_btn_secondary, View.VISIBLE)
                setInt(R.id.island_btn_secondary_bg, "setColorFilter", palette.controlBg)
                setInt(R.id.island_btn_secondary_border, "setColorFilter", palette.controlBorder)
                val secLabel = if (state.isActive) {
                    runCatching { context.getString(R.string.notif_island_action_cancel) }.getOrDefault("Batal")
                } else {
                    runCatching { context.getString(R.string.notif_island_action_close) }.getOrDefault("Tutup")
                }
                setTextViewText(R.id.island_btn_secondary_label, secLabel)
                setTextColor(R.id.island_btn_secondary_label, palette.textPrimary)
                setInt(R.id.island_btn_secondary_icon, "setColorFilter", palette.textSecondary)
                setOnClickPendingIntent(R.id.island_btn_secondary, secondaryActionIntent)
            } else {
                setViewVisibility(R.id.island_btn_secondary, View.GONE)
            }
        }
    }

    private fun buildIslandStatusViews(
        meta: NotificationDisplayMeta,
        palette: CustomNotificationPalette,
        state: NotificationDownloadState,
        thumbnailUrl: String?,
        primaryActionIntent: PendingIntent? = null,
        primaryLabel: String? = null,
        primaryIconRes: Int = R.drawable.ic_notif_btn_open,
        dismissIntent: PendingIntent? = null
    ): RemoteViews {
        return RemoteViews(context.packageName, R.layout.notification_island_status).apply {
            bindIslandChrome(
                views = this,
                palette = palette,
                state = state,
                meta = meta,
                cardHeightDp = 96f,
                sidebarWidthDp = 40f,
                includeStatePill = true,
                cardMaxScale = MAX_STATUS_CARD_SCALE
            )

            val cachedThumb = NotificationThumbnailLoader.getCached(thumbnailUrl)
            if (cachedThumb != null) {
                val thumbScale = (context.resources?.displayMetrics?.density ?: 2f).coerceIn(0.75f, MAX_DETAIL_BITMAP_SCALE)
                val thumbBmp = NotificationGraphicsRenderer.renderThumbnailCard(
                    widthPx = bitmapPx(56f, MAX_DETAIL_BITMAP_SCALE),
                    heightPx = bitmapPx(32f, MAX_DETAIL_BITMAP_SCALE),
                    cornerRadiusPx = 7f * thumbScale,
                    palette = palette,
                    source = cachedThumb
                )
                setViewVisibility(R.id.island_thumb_image, View.VISIBLE)
                setImageViewBitmap(R.id.island_thumb_image, thumbBmp)
            } else {
                setViewVisibility(R.id.island_thumb_image, View.GONE)
            }

            setTextViewText(R.id.island_title, meta.mediaTitle)
            setTextColor(R.id.island_title, palette.textPrimary)
            setTextViewText(R.id.island_subtitle, meta.detailLine)
            setTextColor(R.id.island_subtitle, palette.textSecondary)

            setInt(R.id.island_platform_badge_bg, "setColorFilter", palette.stateSoftBg)
            setTextViewText(R.id.island_platform_badge, meta.platformLabel)
            setTextColor(R.id.island_platform_badge, palette.stateAccent)
            setTextViewText(R.id.island_size_inline, meta.sizeInlineLabel)
            setTextColor(R.id.island_size_inline, palette.textMuted)

            if (primaryActionIntent != null && !primaryLabel.isNullOrBlank()) {
                setViewVisibility(R.id.island_btn_primary, View.VISIBLE)
                setInt(R.id.island_btn_primary_bg, "setColorFilter", palette.stateSoftBg)
                setImageViewResource(R.id.island_btn_primary_icon, primaryIconRes)
                setInt(R.id.island_btn_primary_icon, "setColorFilter", palette.stateAccent)
                setTextViewText(R.id.island_btn_primary_label, primaryLabel)
                setTextColor(R.id.island_btn_primary_label, palette.stateAccent)
                setOnClickPendingIntent(R.id.island_btn_primary, primaryActionIntent)
            } else {
                setViewVisibility(R.id.island_btn_primary, View.GONE)
            }

            if (dismissIntent != null) {
                setViewVisibility(R.id.island_btn_secondary, View.VISIBLE)
                setInt(R.id.island_btn_secondary_bg, "setColorFilter", palette.controlBg)
                setInt(R.id.island_btn_secondary_border, "setColorFilter", palette.controlBorder)
                setInt(R.id.island_btn_secondary_icon, "setColorFilter", palette.textSecondary)
                val closeLabel = runCatching { context.getString(R.string.notif_island_action_close) }.getOrDefault("Tutup")
                setTextViewText(R.id.island_btn_secondary_label, closeLabel)
                setTextColor(R.id.island_btn_secondary_label, palette.textPrimary)
                setOnClickPendingIntent(R.id.island_btn_secondary, dismissIntent)
            } else {
                setViewVisibility(R.id.island_btn_secondary, View.GONE)
            }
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

        val cancelIntent = runCatching {
            WorkManager.getInstance(context).createCancelPendingIntent(workId)
        }.getOrNull()
        val tracked = progressTracker.snapshot(jobId)

        val clampedProgress = progress.coerceIn(0, 100)
        val appName = resolveAppName()
        val resolvedTitle = tracked?.title?.takeIf { it.isNotBlank() } ?: title
        val resolvedFileName = tracked?.fileName?.takeIf { it.isNotBlank() }
        val meta = CustomNotificationThemeResolver.buildDisplayMeta(
            appName = appName,
            rawTitle = resolvedTitle,
            statusText = statusText,
            progress = clampedProgress,
            state = state,
            platformLabel = platformLabel ?: tracked?.platformLabel,
            formatBadge = formatBadge ?: tracked?.formatBadge,
            sizeLabel = sizeLabel,
            speedLabel = speedLabel,
            etaLabel = etaLabel,
            fileName = resolvedFileName,
            resolutionBadge = tracked?.resolutionBadge,
            codecBadge = tracked?.codecBadge,
            durationLabel = tracked?.durationLabel,
            bytesDownloaded = tracked?.bytesDownloaded ?: 0L,
            totalBytes = tracked?.totalBytes ?: 0L,
            speedBytesPerSec = tracked?.speedBytesPerSec ?: 0L,
            speedHistory = tracked?.speedHistory ?: emptyList(),
            etaSeconds = tracked?.etaSeconds ?: -1L,
            elapsedSeconds = tracked?.elapsedSeconds ?: 0L
        )
        val standardPercentLabel = when {
            state == NotificationDownloadState.PREPARING && clampedProgress <= 0 -> "Preparing"
            meta.isIndeterminate && clampedProgress <= 0 -> "Preparing"
            clampedProgress > 0 -> "$clampedProgress%"
            else -> "Preparing"
        }

        val useCustom = CustomNotificationThemeResolver.resolveLayoutMode(
            customEnabled = isCustomBarEnabled(customBarEnabled)
        ) == NotificationLayoutMode.CUSTOM_ISLAND

        val builder = NotificationCompat.Builder(context, CHANNEL_PROGRESS)
            .setContentTitle(if (useCustom) meta.mediaTitle else title)
            .setContentText(meta.detailLine)
            .setSubText(standardPercentLabel)
            .setSmallIcon(R.drawable.ic_stat_h56_dl_00)
            .setOngoing(state.isActive)
            .setOnlyAlertOnce(true)
            .setProgress(100, clampedProgress, meta.isIndeterminate)
            .setContentIntent(openAppIntent)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

        if (useCustom) {
            val palette = resolveActivePalette(state)
            val customCancelIntent = buildCancelBroadcastIntent(jobId, workId, meta.mediaTitle)
            val customViewsApplied = runCatching {
                val compactViews = buildIslandCollapsedViews(meta, palette, state)
                val expandedViews = buildIslandExpandedViews(
                    meta = meta,
                    palette = palette,
                    state = state,
                    thumbnailUrl = tracked?.thumbnailUrl,
                    secondaryActionIntent = customCancelIntent,
                    primaryActionIntent = null
                )
                // Omit setCustomHeadsUpContentView on IMPORTANCE_LOW progress notifications
                // to avoid duplicating collapsed RemoteViews & bitmaps in the Binder parcel.
                builder
                    .setColor(palette.stateAccent)
                    .setStyle(NotificationCompat.DecoratedCustomViewStyle())
                    .setCustomContentView(compactViews)
                    .setCustomBigContentView(expandedViews)
            }.onFailure { err ->
                InstaFlowLog.w(TAG, "Custom progress RemoteViews failed for jobId=$jobId state=$state; falling back to system template", err)
            }.isSuccess
            if (!customViewsApplied) {
                // Safe fallback to standard Android system layout if OEM RemoteViews inflation fails
                builder.setStyle(null)
                if (cancelIntent != null) {
                    builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelIntent)
                }
            }
        } else if (cancelIntent != null) {
            builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelIntent)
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
        if (!state.isActive || isTerminal(jobId)) return
        recordActiveSnapshot(
            jobId = jobId,
            workId = workId,
            title = title,
            statusText = statusText,
            progress = progress,
            state = state,
            platformLabel = platformLabel,
            formatBadge = formatBadge,
            sizeLabel = sizeLabel,
            speedLabel = speedLabel,
            etaLabel = etaLabel,
            notificationsEnabled = notificationsEnabled
        )
        if (!notificationsEnabled || !canPostNotifications()) return
        ensureChannels()
        if (!isChannelEnabled(CHANNEL_PROGRESS)) {
            InstaFlowLog.w(TAG, "Progress notification channel disabled by user for jobId=$jobId")
            return
        }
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
            NotificationManagerCompat.from(context).notify(progressNotificationId(jobId), notification)
        }.onFailure { err ->
            InstaFlowLog.w(TAG, "Failed to post progress notification for jobId=$jobId", err)
        }
    }

    fun cancelProgressNotification(jobId: String) {
        synchronized(activeLock) {
            activeSnapshots.remove(jobId.trim())
        }
        runCatching {
            NotificationManagerCompat.from(context).cancel(progressNotificationId(jobId))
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
        val tracked = progressTracker.snapshot(jobId)
        cancelProgressNotification(jobId)
        progressTracker.remove(jobId)
        if (isTerminal(jobId)) {
            return
        }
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
        val statusNotifId = statusNotificationId(jobId)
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
            .setPriority(NotificationCompat.PRIORITY_HIGH)

        val useCustom = CustomNotificationThemeResolver.resolveLayoutMode(
            customEnabled = isCustomBarEnabled(customBarEnabled)
        ) == NotificationLayoutMode.CUSTOM_ISLAND

        if (useCustom) {
            val palette = resolveActivePalette(NotificationDownloadState.COMPLETED)
            val meta = CustomNotificationThemeResolver.buildDisplayMeta(
                appName = resolveAppName(),
                rawTitle = tracked?.title?.takeIf { it.isNotBlank() } ?: fileName,
                statusText = "Saved to $storageLabel",
                progress = 100,
                state = NotificationDownloadState.COMPLETED,
                platformLabel = platformLabel
                    ?: tracked?.platformLabel
                    ?: CustomNotificationThemeResolver.resolvePlatformLabel(fileName, storageLabel),
                formatBadge = tracked?.formatBadge,
                fileName = fileName,
                resolutionBadge = tracked?.resolutionBadge,
                codecBadge = tracked?.codecBadge,
                durationLabel = tracked?.durationLabel,
                bytesDownloaded = tracked?.totalBytes ?: 0L,
                totalBytes = tracked?.totalBytes ?: 0L,
                elapsedSeconds = tracked?.elapsedSeconds ?: 0L
            )
            val openLabel = runCatching { context.getString(R.string.notif_island_action_open) }.getOrDefault("Buka")
            val dismissIntent = buildDismissPendingIntent(statusNotifId, jobId)
            val customApplied = runCatching {
                val statusViews = buildIslandStatusViews(
                    meta = meta,
                    palette = palette,
                    state = NotificationDownloadState.COMPLETED,
                    thumbnailUrl = tracked?.thumbnailUrl,
                    primaryActionIntent = openAppIntent,
                    primaryLabel = openLabel,
                    primaryIconRes = R.drawable.ic_notif_btn_open,
                    dismissIntent = dismissIntent
                )
                builder
                    .setColor(palette.stateAccent)
                    .setStyle(NotificationCompat.DecoratedCustomViewStyle())
                    .setCustomContentView(statusViews)
                    .setCustomBigContentView(statusViews)
                    .setCustomHeadsUpContentView(statusViews)
            }.onFailure { err ->
                InstaFlowLog.w(TAG, "Custom completion RemoteViews failed for jobId=$jobId; falling back to BigTextStyle", err)
            }.isSuccess
            if (!customApplied) {
                builder
                    .setStyle(NotificationCompat.BigTextStyle().bigText(completionText))
                    .addAction(0, context.getString(R.string.notification_action_view_details), openAppIntent)
            }
        } else {
            builder
                .setStyle(NotificationCompat.BigTextStyle().bigText(completionText))
                .addAction(0, context.getString(R.string.notification_action_view_details), openAppIntent)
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
                statusNotifId,
                builder.build()
            )
        }.onFailure { err ->
            InstaFlowLog.w(TAG, "Failed to post completion notification for jobId=$jobId", err)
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
        val tracked = progressTracker.snapshot(jobId)
        cancelProgressNotification(jobId)
        progressTracker.remove(jobId)
        if (!markTerminal(jobId)) return
        if (!notificationsEnabled || !canPostNotifications()) return

        ensureChannels()
        if (!isChannelEnabled(CHANNEL_STATUS)) return
        val statusNotifId = statusNotificationId(jobId)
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
                rawTitle = tracked?.title?.takeIf { it.isNotBlank() } ?: title,
                statusText = reason,
                progress = 0,
                state = NotificationDownloadState.FAILED,
                platformLabel = platformLabel
                    ?: tracked?.platformLabel
                    ?: CustomNotificationThemeResolver.resolvePlatformLabel(title, reason),
                formatBadge = tracked?.formatBadge,
                fileName = tracked?.fileName
            )
            val retryLabel = runCatching { context.getString(R.string.notif_island_action_retry) }.getOrDefault("Ulangi")
            val dismissIntent = buildDismissPendingIntent(statusNotifId, jobId)
            val customApplied = runCatching {
                val statusViews = buildIslandStatusViews(
                    meta = meta,
                    palette = palette,
                    state = NotificationDownloadState.FAILED,
                    thumbnailUrl = tracked?.thumbnailUrl,
                    primaryActionIntent = openAppIntent,
                    primaryLabel = retryLabel,
                    primaryIconRes = R.drawable.ic_notif_btn_retry,
                    dismissIntent = dismissIntent
                )
                builder
                    .setColor(palette.stateAccent)
                    .setStyle(NotificationCompat.DecoratedCustomViewStyle())
                    .setCustomContentView(statusViews)
                    .setCustomBigContentView(statusViews)
            }.onFailure { err ->
                InstaFlowLog.w(TAG, "Custom failure RemoteViews failed for jobId=$jobId; falling back to BigTextStyle", err)
            }.isSuccess
            if (!customApplied) {
                builder.setStyle(NotificationCompat.BigTextStyle().bigText(reason))
            }
        } else {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(reason))
        }

        runCatching {
            NotificationManagerCompat.from(context).notify(statusNotifId, builder.build())
        }.onFailure { err ->
            InstaFlowLog.w(TAG, "Failed to post failure notification for jobId=$jobId", err)
        }
    }

    @SuppressLint("MissingPermission")
    fun showCancelledNotification(
        jobId: String,
        title: String,
        notificationsEnabled: Boolean,
        customBarEnabled: Boolean? = null,
        platformLabel: String? = null
    ) {
        val tracked = progressTracker.snapshot(jobId)
        cancelProgressNotification(jobId)
        progressTracker.remove(jobId)
        if (!markTerminal(jobId)) return
        if (!notificationsEnabled || !canPostNotifications()) return

        ensureChannels()
        if (!isChannelEnabled(CHANNEL_STATUS)) return
        val statusNotifId = statusNotificationId(jobId)
        val openAppIntent = PendingIntent.getActivity(
            context,
            stableRequestCode(jobId, "cancelled"),
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("navigate_tab", "history")
                putExtra("record_id", jobId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cancelledReason = "Unduhan dibatalkan"
        val builder = NotificationCompat.Builder(context, CHANNEL_STATUS)
            .setContentTitle(title)
            .setContentText(cancelledReason)
            .setSmallIcon(R.drawable.ic_notif_island_cancelled)
            .setWhen(System.currentTimeMillis())
            .setShowWhen(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setOngoing(false)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        val useCustom = CustomNotificationThemeResolver.resolveLayoutMode(
            customEnabled = isCustomBarEnabled(customBarEnabled)
        ) == NotificationLayoutMode.CUSTOM_ISLAND

        if (useCustom) {
            val palette = resolveActivePalette(NotificationDownloadState.CANCELLED)
            val meta = CustomNotificationThemeResolver.buildDisplayMeta(
                appName = resolveAppName(),
                rawTitle = tracked?.title?.takeIf { it.isNotBlank() } ?: title,
                statusText = cancelledReason,
                progress = 0,
                state = NotificationDownloadState.CANCELLED,
                platformLabel = platformLabel
                    ?: tracked?.platformLabel
                    ?: CustomNotificationThemeResolver.resolvePlatformLabel(title)
            )
            val dismissIntent = buildDismissPendingIntent(statusNotifId, jobId)
            runCatching {
                val statusViews = buildIslandStatusViews(
                    meta = meta,
                    palette = palette,
                    state = NotificationDownloadState.CANCELLED,
                    thumbnailUrl = tracked?.thumbnailUrl,
                    primaryActionIntent = null,
                    dismissIntent = dismissIntent
                )
                builder
                    .setColor(palette.stateAccent)
                    .setStyle(NotificationCompat.DecoratedCustomViewStyle())
                    .setCustomContentView(statusViews)
                    .setCustomBigContentView(statusViews)
            }.onFailure { err ->
                InstaFlowLog.w(TAG, "Custom cancelled RemoteViews failed for jobId=$jobId", err)
            }
        }

        runCatching {
            NotificationManagerCompat.from(context).notify(statusNotifId, builder.build())
        }.onFailure { err ->
            InstaFlowLog.w(TAG, "Failed to post cancelled notification for jobId=$jobId", err)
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
