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
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

enum class NotificationDownloadState(val statusLabel: String, val badgeLabel: String) {
    DOWNLOADING(statusLabel = "MENGUNDUH", badgeLabel = "AKTIF"),
    PAUSED(statusLabel = "DIJEDA", badgeLabel = "JEDA"),
    COMPLETED(statusLabel = "SELESAI", badgeLabel = "TERSIMPAN"),
    FAILED(statusLabel = "GAGAL", badgeLabel = "ERROR")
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
    @ColorInt val onAccent: Int
)

/**
 * Pure metadata payload used by both Custom Island RemoteViews and unit tests.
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
    val isIndeterminate: Boolean
)

object CustomNotificationThemeResolver {

    /** Prototype warm obsidian semantic accents (used harmonized when theme uses neutral white/monochrome accent). */
    private const val OBSIDIAN_CHAMPAGNE = 0xFFCBB07C.toInt()
    private const val LIGHT_CHAMPAGNE = 0xFF8C6B32.toInt()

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
            NotificationDownloadState.PAUSED -> tokens.warning.toArgb()
            NotificationDownloadState.COMPLETED -> tokens.success.toArgb()
            NotificationDownloadState.FAILED -> tokens.error.toArgb()
        }

        val stateSoftAlpha = if (isDark) 0.18f else 0.14f
        val stateSoftBg = compositeOver(withAlpha(stateAccent, stateSoftAlpha), islandBg)
        val trackBg = if (isDark) {
            compositeOver(withAlpha(textPrimary, 0.11f), islandBg)
        } else {
            compositeOver(withAlpha(textPrimary, 0.10f), islandBg)
        }
        val borderColor = if (isDark) {
            compositeOver(withAlpha(textPrimary, 0.12f), islandBg)
        } else {
            compositeOver(withAlpha(textPrimary, 0.14f), islandBg)
        }
        val borderAccent = compositeOver(withAlpha(stateAccent, if (isDark) 0.34f else 0.38f), islandBg)
        val thumbBg = if (isDark) {
            compositeOver(withAlpha(stateAccent, 0.10f), elevatedBg)
        } else {
            compositeOver(withAlpha(stateAccent, 0.08f), elevatedBg)
        }
        val badgeBg = if (isDark) {
            compositeOver(withAlpha(textPrimary, 0.09f), elevatedBg)
        } else {
            compositeOver(withAlpha(textPrimary, 0.08f), elevatedBg)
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
            onAccent = onAccent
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

    fun resolvePlatformLabel(vararg candidates: String?): String {
        val joined = candidates.filterNotNull().joinToString(" ").lowercase(Locale.US)
        return when {
            joined.contains("youtube") || joined.contains("youtu.be") -> "YouTube"
            joined.contains("tiktok") -> "TikTok"
            joined.contains("facebook") || joined.contains("fb.watch") || joined.contains("fb.com") -> "Facebook"
            joined.contains("instagram") || joined.contains("instaloader") -> "Instagram"
            else -> "Media"
        }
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
        etaLabel: String? = null
    ): NotificationDisplayMeta {
        val clamped = progress.coerceIn(0, 100)
        val indeterminate = state == NotificationDownloadState.DOWNLOADING && progress <= 0
        val cleanTitle = stripAppPrefix(rawTitle, appName).ifBlank { appName.ifBlank { "Media" } }
        val resolvedPlatform = platformLabel?.trim()?.takeIf { it.isNotEmpty() }
            ?: resolvePlatformLabel(rawTitle, statusText)
        val resolvedFormat = resolveFormatBadge(cleanTitle, formatBadge)
        val percentLabel = when (state) {
            NotificationDownloadState.COMPLETED -> "100%"
            NotificationDownloadState.FAILED -> "ERR"
            NotificationDownloadState.PAUSED -> if (progress > 0) "$clamped%" else "JEDA"
            NotificationDownloadState.DOWNLOADING -> if (indeterminate) "•••" else "$clamped%"
        }
        val cleanStatus = statusText.trim().ifBlank {
            when (state) {
                NotificationDownloadState.DOWNLOADING -> "Memproses unduhan media..."
                NotificationDownloadState.PAUSED -> "Unduhan dijeda sementara"
                NotificationDownloadState.COMPLETED -> "Tersimpan di perangkat"
                NotificationDownloadState.FAILED -> "Gagal memproses unduhan"
            }
        }
        val resolvedSize = sizeLabel?.trim()?.takeIf { it.isNotEmpty() } ?: "—"
        val resolvedSpeed = speedLabel?.trim()?.takeIf { it.isNotEmpty() }
            ?: if (state == NotificationDownloadState.DOWNLOADING) "Aktif" else "—"
        val resolvedEta = etaLabel?.trim()?.takeIf { it.isNotEmpty() }
            ?: when (state) {
                NotificationDownloadState.COMPLETED -> "Selesai"
                NotificationDownloadState.PAUSED -> "Dijeda"
                NotificationDownloadState.FAILED -> "—"
                NotificationDownloadState.DOWNLOADING -> if (indeterminate) "Menghitung" else "—"
            }

        return NotificationDisplayMeta(
            appName = appName,
            mediaTitle = cleanTitle,
            detailLine = cleanStatus,
            platformLabel = resolvedPlatform,
            formatBadge = resolvedFormat,
            sizeLabel = resolvedSize,
            speedLabel = resolvedSpeed,
            etaLabel = resolvedEta,
            statusHint = cleanStatus,
            percentLabel = percentLabel,
            progress = if (state == NotificationDownloadState.COMPLETED) 100 else clamped,
            isIndeterminate = indeterminate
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
