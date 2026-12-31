package com.instaflow.hasyim56.core.notification

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.annotation.ColorInt
import androidx.compose.ui.graphics.toArgb
import com.instaflow.hasyim56.R
import com.instaflow.hasyim56.domain.model.AppTheme
import com.instaflow.hasyim56.ui.theme.MochiPalettes
import com.instaflow.hasyim56.ui.theme.MochiThemeTokens
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

enum class NotificationDownloadState(val statusLabel: String, val badgeLabel: String) {
    PREPARING(statusLabel = "MENYIAPKAN", badgeLabel = "INIT"),
    DOWNLOADING(statusLabel = "MENGUNDUH", badgeLabel = "AKTIF"),
    PROCESSING(statusLabel = "MEMPROSES", badgeLabel = "MUXING"),
    PAUSED(statusLabel = "DIJEDA", badgeLabel = "JEDA"),
    COMPLETED(statusLabel = "SELESAI", badgeLabel = "TERSIMPAN"),
    FAILED(statusLabel = "GAGAL", badgeLabel = "ERROR"),
    CANCELLED(statusLabel = "DIBATALKAN", badgeLabel = "BATAL");

    val isActive: Boolean
        get() = this == PREPARING || this == DOWNLOADING || this == PROCESSING || this == PAUSED

    val isIndeterminateByDefault: Boolean
        get() = this == PREPARING || this == PROCESSING
}

enum class NotificationLayoutMode {
    CUSTOM_ISLAND,
    SYSTEM_STANDARD
}

/**
 * Pure ARGB palette resolved from the active [MochiThemeTokens] and [NotificationDownloadState].
 * Supports all 7 native themes (both dark and light polarity) without hardcoding a single theme.
 */
data class CustomNotificationPalette(
    val theme: AppTheme,
    val state: NotificationDownloadState,
    val isDark: Boolean,
    @ColorInt val canvasBg: Int,
    @ColorInt val islandBg: Int,
    @ColorInt val elevatedBg: Int,
    @ColorInt val thumbBg: Int,
    @ColorInt val trackBg: Int,
    @ColorInt val borderColor: Int,
    @ColorInt val borderAccent: Int,
    @ColorInt val textPrimary: Int,
    @ColorInt val textSecondary: Int,
    @ColorInt val textMuted: Int,
    @ColorInt val stateAccent: Int,
    @ColorInt val stateSoftBg: Int,
    @ColorInt val badgeBg: Int,
    @ColorInt val badgeText: Int,
    @ColorInt val onAccent: Int,
    @ColorInt val sidebarBg: Int = islandBg,
    @ColorInt val metaBoxBg: Int = elevatedBg,
    @ColorInt val dividerColor: Int = borderColor,
    @ColorInt val topHighlight: Int = borderColor,
    @ColorInt val controlBg: Int = elevatedBg,
    @ColorInt val controlBorder: Int = borderColor
)

/**
 * Real metadata snapshot attached to an active or finished download job.
 * Populated from Room / WorkManager / engine callbacks — never simulated.
 */
data class NotificationJobMetadata(
    val jobId: String,
    val title: String = "",
    val fileName: String = "",
    val platformLabel: String? = null,
    val formatBadge: String? = null,
    val resolutionBadge: String? = null,
    val codecBadge: String? = null,
    val durationLabel: String? = null,
    val thumbnailUrl: String? = null,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val speedHistory: List<Long> = emptyList(),
    val etaSeconds: Long = -1L,
    val elapsedSeconds: Long = 0L,
    val errorReason: String? = null
)

/**
 * Pure metadata payload used by both Custom Island RemoteViews, Settings live preview, and unit tests.
 */
data class NotificationDisplayMeta(
    val appName: String,
    val mediaTitle: String,
    val detailLine: String,
    val platformLabel: String,
    val formatBadge: String,
    val sizeLabel: String,
    val speedLabel: String,
    val etaLabel: String,
    val statusHint: String,
    val percentLabel: String,
    val progress: Int,
    val isIndeterminate: Boolean,
    val fileName: String = "",
    val resolutionBadge: String = "",
    val codecBadge: String = "",
    val durationLabel: String = "",
    val liveSpeedValue: String = "0",
    val liveSpeedUnit: String = "KB/s",
    val sizeInlineLabel: String = "",
    val etaInlineLabel: String = "",
    val speedHistory: List<Long> = emptyList(),
    val hasSpeedData: Boolean = false
)

object CustomNotificationThemeResolver {

    /** Prototype warm obsidian semantic accents (used harmonized when theme uses neutral monochrome accent). */
    private const val OBSIDIAN_CHAMPAGNE = 0xFFCBB07C.toInt()
    private const val LIGHT_CHAMPAGNE = 0xFF8C6B32.toInt()
    private const val OBSIDIAN_OLIVE = 0xFF879871.toInt()
    private const val OBSIDIAN_COPPER = 0xFFB8845A.toInt()
    private const val OBSIDIAN_TERRACOTTA = 0xFFC4684B.toInt()

    fun resolveLayoutMode(
        customEnabled: Boolean,
        remoteViewsAvailable: Boolean = true
    ): NotificationLayoutMode {
        return if (customEnabled && remoteViewsAvailable) {
            NotificationLayoutMode.CUSTOM_ISLAND
        } else {
            NotificationLayoutMode.SYSTEM_STANDARD
        }
    }

    fun resolvePalette(
        theme: AppTheme,
        state: NotificationDownloadState
    ): CustomNotificationPalette = resolvePalette(MochiPalettes.forTheme(theme), state)

    fun resolvePalette(
        tokens: MochiThemeTokens,
        state: NotificationDownloadState
    ): CustomNotificationPalette {
        val isDark = tokens.isDark
        val canvasBg = tokens.bgBase.toArgb()
        val islandBg = tokens.bgCard.toArgb()
        val elevatedBg = tokens.bgElevated.toArgb()
        val textPrimary = tokens.textPrimary.toArgb()
        val textSecondary = tokens.textSecondary.toArgb()
        val textMuted = tokens.textTertiary.toArgb()
        val accentRaw = tokens.accent.toArgb()

        val stateAccent = when (state) {
            NotificationDownloadState.DOWNLOADING -> when {
                tokens.theme == AppTheme.VELORIS ||
                    tokens.theme == AppTheme.DARK_SMOOTH_MINT -> accentRaw
                tokens.theme == AppTheme.MINIMAL_WHITE -> LIGHT_CHAMPAGNE
                tokens.theme == AppTheme.DARK_SILVER -> tokens.pastelSky.toArgb()
                tokens.theme == AppTheme.MATTE_TACTILE -> tokens.pastelPeach.toArgb()
                else -> OBSIDIAN_CHAMPAGNE
            }
            NotificationDownloadState.PREPARING -> when {
                tokens.theme == AppTheme.VELORIS ||
                    tokens.theme == AppTheme.DARK_SMOOTH_MINT -> tokens.accentSoft.toArgb()
                tokens.theme == AppTheme.MINIMAL_WHITE -> tokens.pastelSky.toArgb()
                else -> tokens.pastelSky.toArgb()
            }
            NotificationDownloadState.PROCESSING -> when {
                tokens.theme == AppTheme.VELORIS -> tokens.accentGold.toArgb()
                tokens.theme == AppTheme.DARK_SMOOTH_MINT -> tokens.pastelLilac.toArgb()
                tokens.theme == AppTheme.MINIMAL_WHITE -> tokens.pastelLilac.toArgb()
                else -> tokens.pastelLilac.toArgb()
            }
            NotificationDownloadState.PAUSED -> when {
                tokens.theme == AppTheme.PITCH_BLACK || tokens.theme == AppTheme.SOFT_CHARCOAL -> OBSIDIAN_COPPER
                else -> tokens.warning.toArgb()
            }
            NotificationDownloadState.COMPLETED -> when {
                tokens.theme == AppTheme.PITCH_BLACK || tokens.theme == AppTheme.SOFT_CHARCOAL -> OBSIDIAN_OLIVE
                else -> tokens.success.toArgb()
            }
            NotificationDownloadState.FAILED -> when {
                tokens.theme == AppTheme.PITCH_BLACK || tokens.theme == AppTheme.SOFT_CHARCOAL -> OBSIDIAN_TERRACOTTA
                else -> tokens.error.toArgb()
            }
            NotificationDownloadState.CANCELLED -> compositeOver(
                withAlpha(tokens.error.toArgb(), if (isDark) 0.72f else 0.76f),
                textSecondary
            )
        }

        val stateSoftAlpha = if (isDark) 0.17f else 0.13f
        val stateSoftBg = compositeOver(withAlpha(stateAccent, stateSoftAlpha), islandBg)
        val sidebarBg = if (isDark) {
            compositeOver(withAlpha(Color.BLACK, 0.34f), islandBg)
        } else {
            compositeOver(withAlpha(textPrimary, 0.045f), elevatedBg)
        }
        val metaBoxBg = if (isDark) {
            compositeOver(withAlpha(Color.BLACK, 0.28f), islandBg)
        } else {
            compositeOver(withAlpha(textPrimary, 0.035f), elevatedBg)
        }
        val trackBg = if (isDark) {
            compositeOver(withAlpha(textPrimary, 0.10f), islandBg)
        } else {
            compositeOver(withAlpha(textPrimary, 0.11f), islandBg)
        }
        val borderColor = if (isDark) {
            compositeOver(withAlpha(textPrimary, 0.10f), islandBg)
        } else {
            compositeOver(withAlpha(textPrimary, 0.13f), islandBg)
        }
        val dividerColor = if (isDark) {
            compositeOver(withAlpha(textPrimary, 0.075f), islandBg)
        } else {
            compositeOver(withAlpha(textPrimary, 0.09f), islandBg)
        }
        val topHighlight = if (isDark) {
            withAlpha(textPrimary, 0.16f)
        } else {
            withAlpha(Color.WHITE, 0.85f)
        }
        val borderAccent = compositeOver(withAlpha(stateAccent, if (isDark) 0.34f else 0.40f), islandBg)
        val thumbBg = if (isDark) {
            compositeOver(withAlpha(stateAccent, 0.12f), elevatedBg)
        } else {
            compositeOver(withAlpha(stateAccent, 0.09f), elevatedBg)
        }
        val badgeBg = if (isDark) {
            compositeOver(withAlpha(textPrimary, 0.08f), elevatedBg)
        } else {
            compositeOver(withAlpha(textPrimary, 0.07f), elevatedBg)
        }
        val controlBg = if (isDark) {
            compositeOver(withAlpha(textPrimary, 0.065f), islandBg)
        } else {
            compositeOver(withAlpha(textPrimary, 0.055f), islandBg)
        }
        val controlBorder = if (isDark) {
            compositeOver(withAlpha(textPrimary, 0.12f), islandBg)
        } else {
            compositeOver(withAlpha(textPrimary, 0.16f), islandBg)
        }
        val badgeText = textSecondary
        val onAccent = if (contrastRatio(Color.BLACK, stateAccent) >= contrastRatio(Color.WHITE, stateAccent)) {
            Color.BLACK
        } else {
            Color.WHITE
        }

        return CustomNotificationPalette(
            theme = tokens.theme,
            state = state,
            isDark = isDark,
            canvasBg = canvasBg,
            islandBg = islandBg,
            elevatedBg = elevatedBg,
            thumbBg = thumbBg,
            trackBg = trackBg,
            borderColor = borderColor,
            borderAccent = borderAccent,
            textPrimary = textPrimary,
            textSecondary = textSecondary,
            textMuted = textMuted,
            stateAccent = stateAccent,
            stateSoftBg = stateSoftBg,
            badgeBg = badgeBg,
            badgeText = badgeText,
            onAccent = onAccent,
            sidebarBg = sidebarBg,
            metaBoxBg = metaBoxBg,
            dividerColor = dividerColor,
            topHighlight = topHighlight,
            controlBg = controlBg,
            controlBorder = controlBorder
        )
    }

    /**
     * Resolves the application display name dynamically from Android resources / PackageManager.
     * Never hardcodes the app name string in the notification header.
     */
    fun resolveAppName(context: Context): String {
        val fromPackageManager = runCatching {
            val pm = context.packageManager
            val appInfo = context.applicationInfo
            if (pm != null && appInfo != null) {
                pm.getApplicationLabel(appInfo)?.toString()?.trim()
            } else {
                null
            }
        }.getOrNull()
        if (!fromPackageManager.isNullOrBlank()) {
            return fromPackageManager
        }
        val fromStringRes = runCatching {
            context.getString(R.string.app_name).trim()
        }.getOrNull()
        return fromStringRes.orEmpty()
    }

    /** Removes a redundant leading `"<AppName> · "` prefix when the app name is already in the header. */
    fun stripAppPrefix(rawTitle: String, appName: String): String {
        val cleanTitle = rawTitle.trim()
        val cleanApp = appName.trim()
        if (cleanApp.isEmpty() || cleanTitle.isEmpty()) return cleanTitle
        val separators = listOf(" · ", " - ", " | ", ": ")
        for (sep in separators) {
            val prefix = "$cleanApp$sep"
            if (cleanTitle.startsWith(prefix, ignoreCase = true)) {
                val stripped = cleanTitle.substring(prefix.length).trim()
                if (stripped.isNotEmpty()) return stripped
            }
        }
        return cleanTitle
    }

    private val YOUTUBE_DOMAIN_REGEX = Regex(
        """(?:^|[^a-z0-9-])(?:youtube\.com|youtu\.be|yt\.be)(?=$|[/?#:\s])"""
    )
    private val TIKTOK_DOMAIN_REGEX = Regex(
        """(?:^|[^a-z0-9-])tiktok\.com(?=$|[/?#:\s])"""
    )
    private val FACEBOOK_DOMAIN_REGEX = Regex(
        """(?:^|[^a-z0-9-])(?:facebook\.com|fb\.watch|fb\.com|fb\.me|fb\.gg)(?=$|[/?#:\s])"""
    )
    private val INSTAGRAM_DOMAIN_REGEX = Regex(
        """(?:^|[^a-z0-9-])(?:instagram\.com|instagr\.am)(?=$|[/?#:\s])"""
    )

    private val PLATFORM_DOMAIN_MATCHERS: List<Pair<Regex, String>> = listOf(
        YOUTUBE_DOMAIN_REGEX to "YouTube",
        TIKTOK_DOMAIN_REGEX to "TikTok",
        FACEBOOK_DOMAIN_REGEX to "Facebook",
        INSTAGRAM_DOMAIN_REGEX to "Instagram"
    )

    private val URL_TOKEN_REGEX = Regex("""https?://\S+""")

    private val YOUTUBE_PLATFORM_REGEX = Regex(
        """(?:^|[^a-z0-9])(?:youtube|youtu\.be|yt\.be|yt[_-])"""
    )
    private val TIKTOK_PLATFORM_REGEX = Regex(
        """(?:^|[^a-z0-9])(?:tiktok|tt[_-])"""
    )
    private val FACEBOOK_PLATFORM_REGEX = Regex(
        """(?:^|[^a-z0-9])(?:facebook|fb\.watch|fb\.com|fb\.me|fb\.gg|fb[_-])"""
    )
    private val INSTAGRAM_PLATFORM_REGEX = Regex(
        """(?:^|[^a-z0-9])(?:instagram|instagr\.am|instaloader|ig[_-])"""
    )

    private val PLATFORM_MATCHERS: List<Pair<Regex, String>> = listOf(
        YOUTUBE_PLATFORM_REGEX to "YouTube",
        TIKTOK_PLATFORM_REGEX to "TikTok",
        FACEBOOK_PLATFORM_REGEX to "Facebook",
        INSTAGRAM_PLATFORM_REGEX to "Instagram"
    )

    private fun matchPlatformInText(
        text: String,
        matchers: List<Pair<Regex, String>>
    ): String? {
        var bestLabel: String? = null
        var bestIndex = Int.MAX_VALUE
        for ((regex, label) in matchers) {
            val match = regex.find(text) ?: continue
            if (match.range.first < bestIndex) {
                bestIndex = match.range.first
                bestLabel = label
            }
        }
        return bestLabel
    }

    fun resolvePlatformLabel(vararg candidates: String?): String {
        val normalized = candidates
            .asSequence()
            .filterNotNull()
            .map { it.trim().lowercase(Locale.US) }
            .filter { it.isNotEmpty() }
            .toList()
        if (normalized.isEmpty()) return "Media"

        // Pass 1: Trust explicit URL/domain matches first (in candidate priority order).
        for (text in normalized) {
            matchPlatformInText(text, PLATFORM_DOMAIN_MATCHERS)?.let { return it }
        }

        // Pass 2: Fall back to full platform names and boundary-safe shorthand prefixes
        // (e.g., fb_, yt_, ig_, tt_) evaluated per candidate so earlier inputs win.
        // Strip unmatched URLs so spoofed hosts or shared CDN domains cannot trigger false positives.
        for (text in normalized) {
            val nonUrlText = URL_TOKEN_REGEX.replace(text, " ").trim()
            if (nonUrlText.isEmpty()) continue
            matchPlatformInText(nonUrlText, PLATFORM_MATCHERS)?.let { return it }
        }

        return "Media"
    }

    fun resolveFormatBadge(fileNameOrHint: String?, explicitBadge: String? = null): String {
        val explicit = explicitBadge?.trim()?.uppercase(Locale.US)
        if (!explicit.isNullOrEmpty()) return explicit.take(10)
        val ext = fileNameOrHint
            ?.substringAfterLast('.', "")
            ?.substringBefore(' ')
            ?.substringBefore('·')
            ?.trim()
            ?.uppercase(Locale.US)
        return if (!ext.isNullOrEmpty() && ext.length in 2..5 && ext.all { it.isLetterOrDigit() }) {
            ext
        } else {
            "MEDIA"
        }
    }

    fun parseResolutionBadge(formatLabel: String?, formatId: String? = null): String {
        val combined = listOfNotNull(formatLabel, formatId).joinToString(" ")
        val lower = combined.lowercase(Locale.US)
        return when {
            lower.contains("2160") || Regex("\\b4k\\b").containsMatchIn(lower) -> "4K"
            lower.contains("1440") || Regex("\\b2k\\b").containsMatchIn(lower) -> "1440p"
            lower.contains("1080") -> "1080p"
            lower.contains("720") -> "720p"
            lower.contains("480") -> "480p"
            lower.contains("360") -> "360p"
            lower.contains("240") -> "240p"
            lower.contains("audio") || lower.contains("mp3") || lower.contains("m4a") || lower.contains("opus") -> "AUDIO"
            lower.contains("image") || lower.contains("photo") || lower.contains("carousel_image") -> "FOTO"
            else -> ""
        }
    }

    fun parseCodecBadge(formatLabel: String?, container: String? = null): String {
        val lower = listOfNotNull(formatLabel, container).joinToString(" ").lowercase(Locale.US)
        return when {
            lower.contains("av1") || lower.contains("av01") -> "AV1"
            lower.contains("hevc") || lower.contains("h265") || lower.contains("h.265") -> "HEVC"
            lower.contains("h264") || lower.contains("h.264") || lower.contains("avc") -> "H.264"
            lower.contains("vp9") -> "VP9"
            lower.contains("opus") -> "OPUS"
            lower.contains("flac") -> "FLAC"
            lower.contains("aac") || lower.contains("m4a") -> "AAC"
            lower.contains("mp3") -> "MP3"
            else -> ""
        }
    }

    fun formatDurationLabel(durationSec: Double?): String {
        if (durationSec == null || !durationSec.isFinite() || durationSec <= 0.0) return ""
        val total = durationSec.roundToInt()
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) {
            String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.US, "%d:%02d", m, s)
        }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "—"
        val units = arrayOf("B", "KB", "MB", "GB")
        var value = bytes.toDouble()
        var idx = 0
        while (value >= 1024.0 && idx < units.lastIndex) {
            value /= 1024.0
            idx++
        }
        return if (idx == 0) {
            "${bytes} B"
        } else {
            String.format(Locale.US, "%.1f %s", value, units[idx])
        }
    }

    fun formatSpeedParts(bytesPerSec: Long): Pair<String, String> {
        if (bytesPerSec <= 0L) return "0" to "KB/s"
        val kbps = bytesPerSec.toDouble() / 1024.0
        if (kbps < 1024.0) {
            val formatted = if (kbps >= 100.0) {
                String.format(Locale.US, "%.0f", kbps)
            } else {
                String.format(Locale.US, "%.1f", kbps)
            }
            return formatted to "KB/s"
        }
        val mbps = kbps / 1024.0
        if (mbps < 1024.0) {
            val formatted = if (mbps >= 100.0) {
                String.format(Locale.US, "%.0f", mbps)
            } else {
                String.format(Locale.US, "%.1f", mbps)
            }
            return formatted to "MB/s"
        }
        return String.format(Locale.US, "%.2f", mbps / 1024.0) to "GB/s"
    }

    fun formatEta(seconds: Long): String {
        if (seconds <= 0L) return "—"
        val hours = seconds / 3600L
        val mins = (seconds % 3600L) / 60L
        val secs = seconds % 60L
        return when {
            hours > 0L -> "${hours}j ${mins}m"
            mins > 0L -> "${mins}m ${secs}d"
            else -> "${secs}d"
        }
    }

    /** Prototype-style natural Indonesian ETA wording for inline telemetry row. */
    fun formatEtaNatural(seconds: Double): String {
        if (!seconds.isFinite() || seconds < 0.0) return "—"
        if (seconds < 1.0) return "< 1 dtk"
        val totalSec = ceil(seconds).toLong()
        if (totalSec < 60L) return "$totalSec dtk"
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return if (h > 0L) {
            "${h} j ${m} mnt"
        } else {
            "${m} mnt ${if (s < 10L) "0" else ""}${s} dtk"
        }
    }

    fun buildDisplayMeta(
        appName: String,
        rawTitle: String,
        statusText: String,
        progress: Int,
        state: NotificationDownloadState,
        platformLabel: String? = null,
        formatBadge: String? = null,
        sizeLabel: String? = null,
        speedLabel: String? = null,
        etaLabel: String? = null,
        fileName: String? = null,
        resolutionBadge: String? = null,
        codecBadge: String? = null,
        durationLabel: String? = null,
        bytesDownloaded: Long = 0L,
        totalBytes: Long = 0L,
        speedBytesPerSec: Long = 0L,
        speedHistory: List<Long> = emptyList(),
        etaSeconds: Long = -1L,
        elapsedSeconds: Long = 0L
    ): NotificationDisplayMeta {
        val clamped = progress.coerceIn(0, 100)
        val indeterminate = when (state) {
            NotificationDownloadState.PREPARING,
            NotificationDownloadState.PROCESSING -> progress <= 0 || progress < 100 && state == NotificationDownloadState.PREPARING
            NotificationDownloadState.DOWNLOADING -> progress <= 0
            else -> false
        }
        val cleanTitle = stripAppPrefix(rawTitle, appName).ifBlank { appName.ifBlank { "Media" } }
        val resolvedFileName = fileName?.trim()?.takeIf { it.isNotEmpty() }
            ?: cleanTitle.takeIf { it.contains('.') }.orEmpty()
        val resolvedPlatform = platformLabel?.trim()?.takeIf { it.isNotEmpty() }
            ?: resolvePlatformLabel(rawTitle, resolvedFileName, statusText)
        val resolvedFormat = resolveFormatBadge(resolvedFileName.ifEmpty { cleanTitle }, formatBadge)
        val resolvedResolution = resolutionBadge?.trim()?.takeIf { it.isNotEmpty() }.orEmpty()
        val resolvedCodec = codecBadge?.trim()?.takeIf { it.isNotEmpty() }.orEmpty()
        val resolvedDuration = durationLabel?.trim()?.takeIf { it.isNotEmpty() }.orEmpty()

        val percentLabel = when (state) {
            NotificationDownloadState.COMPLETED -> "100%"
            NotificationDownloadState.FAILED -> "ERR"
            NotificationDownloadState.CANCELLED -> "BATAL"
            NotificationDownloadState.PAUSED -> if (progress > 0) "$clamped%" else "JEDA"
            NotificationDownloadState.PREPARING -> if (progress > 0) "$clamped%" else "•••"
            NotificationDownloadState.PROCESSING -> if (progress > 0) "$clamped%" else "•••"
            NotificationDownloadState.DOWNLOADING -> if (indeterminate) "•••" else "$clamped%"
        }

        val cleanStatus = statusText.trim().ifBlank {
            when (state) {
                NotificationDownloadState.PREPARING -> "Menghubungkan ke stream..."
                NotificationDownloadState.DOWNLOADING -> "Memproses unduhan media..."
                NotificationDownloadState.PROCESSING -> "Menggabungkan video & audio..."
                NotificationDownloadState.PAUSED -> "Unduhan dijeda sementara"
                NotificationDownloadState.COMPLETED -> "Tersimpan di perangkat"
                NotificationDownloadState.FAILED -> "Gagal memproses unduhan"
                NotificationDownloadState.CANCELLED -> "Unduhan dibatalkan"
            }
        }

        val computedSize = when {
            !sizeLabel.isNullOrBlank() -> sizeLabel.trim()
            totalBytes > 0L && bytesDownloaded > 0L ->
                "${formatBytes(bytesDownloaded.coerceAtMost(totalBytes))} / ${formatBytes(totalBytes)}"
            totalBytes > 0L -> formatBytes(totalBytes)
            bytesDownloaded > 0L -> formatBytes(bytesDownloaded)
            else -> "—"
        }

        val hasRealSpeed = speedBytesPerSec > 0L
        val (liveVal, liveUnit) = if (state == NotificationDownloadState.DOWNLOADING && hasRealSpeed) {
            formatSpeedParts(speedBytesPerSec)
        } else {
            "0" to "KB/s"
        }

        val resolvedSpeed = when {
            !speedLabel.isNullOrBlank() -> speedLabel.trim()
            state == NotificationDownloadState.DOWNLOADING && hasRealSpeed -> "$liveVal $liveUnit"
            state == NotificationDownloadState.DOWNLOADING -> "Aktif"
            state == NotificationDownloadState.PROCESSING -> "Lokal"
            state == NotificationDownloadState.PREPARING -> "Inisialisasi"
            state == NotificationDownloadState.COMPLETED -> "Selesai"
            state == NotificationDownloadState.FAILED -> "Terputus"
            state == NotificationDownloadState.CANCELLED -> "Dibatalkan"
            else -> "—"
        }

        val resolvedEta = when {
            !etaLabel.isNullOrBlank() -> etaLabel.trim()
            state == NotificationDownloadState.COMPLETED -> "Selesai"
            state == NotificationDownloadState.PAUSED -> "Dijeda"
            state == NotificationDownloadState.CANCELLED -> "—"
            state == NotificationDownloadState.FAILED -> "—"
            state == NotificationDownloadState.PREPARING -> "Menghitung"
            state == NotificationDownloadState.PROCESSING -> "Hampir selesai"
            etaSeconds > 0L -> formatEta(etaSeconds)
            else -> if (indeterminate) "Menghitung" else "—"
        }

        val etaInline = when (state) {
            NotificationDownloadState.PREPARING -> "Menyiapkan…"
            NotificationDownloadState.DOWNLOADING -> when {
                etaSeconds > 0L -> "Sisa ${formatEtaNatural(etaSeconds.toDouble())}"
                !etaLabel.isNullOrBlank() && etaLabel != "—" -> "Sisa $etaLabel"
                else -> "Menghitung…"
            }
            NotificationDownloadState.PROCESSING -> "Memproses file…"
            NotificationDownloadState.PAUSED -> "Dijeda di $clamped%"
            NotificationDownloadState.COMPLETED -> if (elapsedSeconds > 0L) {
                "Selesai · ${formatEtaNatural(elapsedSeconds.toDouble())}"
            } else {
                "Selesai"
            }
            NotificationDownloadState.FAILED -> "Koneksi terputus"
            NotificationDownloadState.CANCELLED -> "Dibatalkan"
        }

        val hint = when (state) {
            NotificationDownloadState.PREPARING -> "Menghubungkan ke stream $resolvedPlatform…"
            NotificationDownloadState.DOWNLOADING -> "Ketuk untuk pantau progres real-time"
            NotificationDownloadState.PROCESSING -> "Finalisasi & penyimpanan media…"
            NotificationDownloadState.PAUSED -> "Unduhan ditahan di $clamped%"
            NotificationDownloadState.COMPLETED -> "File tersimpan dan siap diputar"
            NotificationDownloadState.FAILED -> cleanStatus
            NotificationDownloadState.CANCELLED -> "Unduhan dibatalkan oleh pengguna"
        }

        return NotificationDisplayMeta(
            appName = appName,
            mediaTitle = cleanTitle,
            detailLine = cleanStatus,
            platformLabel = resolvedPlatform,
            formatBadge = resolvedFormat,
            sizeLabel = computedSize,
            speedLabel = resolvedSpeed,
            etaLabel = resolvedEta,
            statusHint = hint,
            percentLabel = percentLabel,
            progress = if (state == NotificationDownloadState.COMPLETED) 100 else clamped,
            isIndeterminate = indeterminate,
            fileName = resolvedFileName,
            resolutionBadge = resolvedResolution,
            codecBadge = resolvedCodec,
            durationLabel = resolvedDuration,
            liveSpeedValue = liveVal,
            liveSpeedUnit = liveUnit,
            sizeInlineLabel = if (computedSize == "—") resolvedPlatform else computedSize,
            etaInlineLabel = etaInline,
            speedHistory = speedHistory,
            hasSpeedData = speedHistory.any { it > 0L }
        )
    }

    /** Creates an anti-aliased rounded rectangle bitmap for API-safe RemoteViews card/pill backgrounds. */
    fun createRoundedRectBitmap(
        widthPx: Int,
        heightPx: Int,
        cornerRadiusPx: Float,
        @ColorInt fillColor: Int,
        @ColorInt strokeColor: Int = Color.TRANSPARENT,
        strokeWidthPx: Float = 0f
    ): Bitmap {
        val safeW = max(2, widthPx)
        val safeH = max(2, heightPx)
        val bitmap = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val halfStroke = if (strokeColor != Color.TRANSPARENT && strokeWidthPx > 0f) strokeWidthPx / 2f else 0f
        val rect = RectF(halfStroke, halfStroke, safeW - halfStroke, safeH - halfStroke)
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = fillColor
        }
        val radius = min(cornerRadiusPx, min(safeW, safeH) / 2f)
        canvas.drawRoundRect(rect, radius, radius, fillPaint)
        if (strokeColor != Color.TRANSPARENT && strokeWidthPx > 0f) {
            val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = strokeColor
                strokeWidth = strokeWidthPx
            }
            canvas.drawRoundRect(rect, radius, radius, strokePaint)
        }
        return bitmap
    }

    @ColorInt
    fun withAlpha(@ColorInt color: Int, alphaFraction: Float): Int {
        val alpha = (alphaFraction.coerceIn(0f, 1f) * 255f).roundToInt()
        return (color and 0x00FFFFFF) or (alpha shl 24)
    }

    @ColorInt
    fun compositeOver(@ColorInt foreground: Int, @ColorInt background: Int): Int {
        val fgA = ((foreground ushr 24) and 0xFF) / 255f
        val invA = 1f - fgA
        val fgR = (foreground ushr 16) and 0xFF
        val fgG = (foreground ushr 8) and 0xFF
        val fgB = foreground and 0xFF

        val bgR = (background ushr 16) and 0xFF
        val bgG = (background ushr 8) and 0xFF
        val bgB = background and 0xFF

        val r = (fgR * fgA + bgR * invA).roundToInt().coerceIn(0, 255)
        val g = (fgG * fgA + bgG * invA).roundToInt().coerceIn(0, 255)
        val b = (fgB * fgA + bgB * invA).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    fun relativeLuminance(@ColorInt color: Int): Double {
        fun channel(c: Int): Double {
            val s = c / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        val r = channel((color ushr 16) and 0xFF)
        val g = channel((color ushr 8) and 0xFF)
        val b = channel(color and 0xFF)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    fun contrastRatio(@ColorInt colorA: Int, @ColorInt colorB: Int): Double {
        val lumA = relativeLuminance(colorA)
        val lumB = relativeLuminance(colorB)
        val lighter = max(lumA, lumB)
        val darker = min(lumA, lumB)
        return (lighter + 0.05) / (darker + 0.05)
    }

    fun dpToPx(context: Context, dp: Float): Int {
        val density = context.resources?.displayMetrics?.density ?: 2f
        return max(1, (dp * density).roundToInt())
    }
}
