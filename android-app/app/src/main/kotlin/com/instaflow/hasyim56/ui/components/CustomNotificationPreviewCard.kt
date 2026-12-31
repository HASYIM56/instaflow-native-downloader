package com.instaflow.hasyim56.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.instaflow.hasyim56.R
import com.instaflow.hasyim56.core.notification.CustomNotificationThemeResolver
import com.instaflow.hasyim56.core.notification.NotificationDownloadState
import com.instaflow.hasyim56.ui.theme.AppThemeTokens
import kotlin.math.PI
import kotlin.math.sin

private data class PreviewSample(
    val state: NotificationDownloadState,
    val chipLabel: String,
    val title: String,
    val fileName: String,
    val platform: String,
    val format: String,
    val resolution: String,
    val codec: String,
    val duration: String,
    val progress: Int,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long,
    val etaSeconds: Long,
    val elapsedSeconds: Long,
    val statusText: String,
    val speedHistory: List<Long>
)

private val PREVIEW_STATES = listOf(
    PreviewSample(
        state = NotificationDownloadState.PREPARING,
        chipLabel = "Preparing",
        title = "Cinematic Night Drive · Kyoto",
        fileName = "yt_kyoto_night_1080p.mp4",
        platform = "YouTube",
        format = "MP4",
        resolution = "1080p",
        codec = "H.264",
        duration = "04:18",
        progress = 12,
        bytesDownloaded = 0L,
        totalBytes = 44_040_192L,
        speedBytesPerSec = 0L,
        etaSeconds = -1L,
        elapsedSeconds = 2L,
        statusText = "Menghubungkan ke stream YouTube…",
        speedHistory = listOf(0L, 0L, 0L, 0L)
    ),
    PreviewSample(
        state = NotificationDownloadState.DOWNLOADING,
        chipLabel = "Downloading",
        title = "Cinematic Night Drive · Kyoto",
        fileName = "yt_kyoto_night_1080p.mp4",
        platform = "YouTube",
        format = "MP4",
        resolution = "1080p",
        codec = "H.264",
        duration = "04:18",
        progress = 68,
        bytesDownloaded = 29_947_330L,
        totalBytes = 44_040_192L,
        speedBytesPerSec = 4_404_019L,
        etaSeconds = 3L,
        elapsedSeconds = 7L,
        statusText = "Mengunduh stream video 1080p",
        speedHistory = listOf(
            1_800_000L, 2_400_000L, 3_100_000L, 2_900_000L, 3_800_000L,
            4_200_000L, 4_000_000L, 4_600_000L, 4_300_000L, 4_450_000L,
            4_700_000L, 4_404_019L
        )
    ),
    PreviewSample(
        state = NotificationDownloadState.PROCESSING,
        chipLabel = "Processing",
        title = "Cinematic Night Drive · Kyoto",
        fileName = "yt_kyoto_night_1080p.mp4",
        platform = "YouTube",
        format = "MP4",
        resolution = "1080p",
        codec = "H.264",
        duration = "04:18",
        progress = 89,
        bytesDownloaded = 44_040_192L,
        totalBytes = 44_040_192L,
        speedBytesPerSec = 0L,
        etaSeconds = -1L,
        elapsedSeconds = 11L,
        statusText = "Menggabungkan video & audio (muxing)…",
        speedHistory = listOf(4_100_000L, 3_700_000L, 2_600_000L, 1_500_000L, 700_000L, 200_000L)
    ),
    PreviewSample(
        state = NotificationDownloadState.COMPLETED,
        chipLabel = "Completed",
        title = "Cinematic Night Drive · Kyoto",
        fileName = "yt_kyoto_night_1080p.mp4",
        platform = "YouTube",
        format = "MP4",
        resolution = "1080p",
        codec = "H.264",
        duration = "04:18",
        progress = 100,
        bytesDownloaded = 44_040_192L,
        totalBytes = 44_040_192L,
        speedBytesPerSec = 0L,
        etaSeconds = 0L,
        elapsedSeconds = 12L,
        statusText = "Tersimpan di Movies/InstaFlow/Youtube",
        speedHistory = listOf(2_200_000L, 3_500_000L, 4_200_000L, 4_700_000L, 4_500_000L, 4_100_000L)
    ),
    PreviewSample(
        state = NotificationDownloadState.FAILED,
        chipLabel = "Failed",
        title = "Street Reel · Tokyo Rain",
        fileName = "ig_tokyo_rain_reel.mp4",
        platform = "Instagram",
        format = "MP4",
        resolution = "1080p",
        codec = "AAC",
        duration = "00:46",
        progress = 41,
        bytesDownloaded = 7_549_747L,
        totalBytes = 18_350_080L,
        speedBytesPerSec = 0L,
        etaSeconds = -1L,
        elapsedSeconds = 6L,
        statusText = "Koneksi terputus saat mengunduh",
        speedHistory = listOf(2_100_000L, 1_900_000L, 900_000L, 250_000L, 0L, 0L)
    ),
    PreviewSample(
        state = NotificationDownloadState.CANCELLED,
        chipLabel = "Cancelled",
        title = "Acoustic Session Live",
        fileName = "tt_acoustic_session.mp4",
        platform = "TikTok",
        format = "MP4",
        resolution = "720p",
        codec = "H.264",
        duration = "01:12",
        progress = 28,
        bytesDownloaded = 3_932_160L,
        totalBytes = 14_155_776L,
        speedBytesPerSec = 0L,
        etaSeconds = -1L,
        elapsedSeconds = 4L,
        statusText = "Unduhan dibatalkan oleh pengguna",
        speedHistory = listOf(1_600_000L, 1_800_000L, 1_400_000L, 0L, 0L)
    )
)

/**
 * Interactive Jetpack Compose preview of the Custom Notification Bar UI (Obsidian Island v2).
 * Adapts live to the active native theme tokens and lets users inspect every download state
 * in expanded or compact mode. Sample values are illustrative for preview only — real system
 * notifications strictly use live downloader metadata and telemetry.
 */
@Composable
fun CustomNotificationPreviewCard(
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    val tokens = AppThemeTokens.current
    var selectedState by remember { mutableStateOf(NotificationDownloadState.DOWNLOADING) }
    var isExpanded by remember { mutableStateOf(true) }

    val sample = remember(selectedState) {
        PREVIEW_STATES.firstOrNull { it.state == selectedState } ?: PREVIEW_STATES[1]
    }
    val palette = remember(tokens, selectedState) {
        CustomNotificationThemeResolver.resolvePalette(tokens, selectedState)
    }
    val appName = stringResource(id = R.string.app_name)
    val meta = remember(appName, sample) {
        CustomNotificationThemeResolver.buildDisplayMeta(
            appName = appName,
            rawTitle = sample.title,
            statusText = sample.statusText,
            progress = sample.progress,
            state = sample.state,
            platformLabel = sample.platform,
            formatBadge = sample.format,
            fileName = sample.fileName,
            resolutionBadge = sample.resolution,
            codecBadge = sample.codec,
            durationLabel = sample.duration,
            bytesDownloaded = sample.bytesDownloaded,
            totalBytes = sample.totalBytes,
            speedBytesPerSec = sample.speedBytesPerSec,
            speedHistory = sample.speedHistory,
            etaSeconds = sample.etaSeconds,
            elapsedSeconds = sample.elapsedSeconds
        )
    }

    val stateAccent by animateColorAsState(
        targetValue = Color(palette.stateAccent),
        animationSpec = tween(280),
        label = "notifPreviewAccent"
    )
    val stateSoft by animateColorAsState(
        targetValue = Color(palette.stateSoftBg),
        animationSpec = tween(280),
        label = "notifPreviewSoft"
    )
    val borderAccent by animateColorAsState(
        targetValue = Color(palette.borderAccent),
        animationSpec = tween(280),
        label = "notifPreviewBorder"
    )
    val animatedProgress by animateFloatAsState(
        targetValue = (sample.progress / 100f).coerceIn(0f, 1f),
        animationSpec = tween(380, easing = FastOutSlowInEasing),
        label = "notifPreviewProgress"
    )

    val isAnimating = enabled && (
        sample.state == NotificationDownloadState.DOWNLOADING ||
            sample.state == NotificationDownloadState.PREPARING ||
            sample.state == NotificationDownloadState.PROCESSING
        )
    val infinite = rememberInfiniteTransition(label = "islandMotion")
    val wavePhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(9000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wavePhase"
    )
    val stripeOffset by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 28f,
        animationSpec = infiniteRepeatable(
            animation = tween(1000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "stripeOffset"
    )
    val shimmerProgress by infinite.animateFloat(
        initialValue = -0.35f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(2100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmerProgress"
    )
    val pulseFactor by infinite.animateFloat(
        initialValue = 0.65f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1350, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseFactor"
    )
    val dashOffset by infinite.animateFloat(
        initialValue = 0f,
        targetValue = -120f,
        animationSpec = infiniteRepeatable(
            animation = tween(8500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "dashOffset"
    )

    val islandBg = Color(palette.islandBg)
    val sidebarBg = Color(palette.sidebarBg)
    val metaBoxBg = Color(palette.metaBoxBg)
    val trackBg = Color(palette.trackBg)
    val dividerColor = Color(palette.dividerColor)
    val topHighlight = Color(palette.topHighlight)
    val textPrimary = Color(palette.textPrimary)
    val textSecondary = Color(palette.textSecondary)
    val textMuted = Color(palette.textMuted)
    val controlBg = Color(palette.controlBg)
    val controlBorder = Color(palette.controlBorder)
    val badgeBg = Color(palette.badgeBg)
    val badgeText = Color(palette.badgeText)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("custom_notification_preview_card"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Preview header + theme label
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "PRATINJAU DESAIN ISLAND",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.9.sp
                ),
                color = tokens.textTertiary
            )
            Text(
                text = if (enabled) "Aktif · ${tokens.theme.label}" else "Nonaktif (Sistem)",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = if (enabled) stateAccent else tokens.textTertiary
            )
        }

        // Scrollable state switcher chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            PREVIEW_STATES.forEach { item ->
                val active = item.state == selectedState
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (active) stateSoft else tokens.bgElevated)
                        .border(
                            1.dp,
                            if (active) stateAccent.copy(alpha = 0.5f) else tokens.borderSubtle,
                            CircleShape
                        )
                        .clickable { selectedState = item.state }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = item.chipLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.5.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium
                        ),
                        color = if (active) stateAccent else tokens.textSecondary,
                        maxLines = 1
                    )
                }
            }
        }

        // Main Obsidian Island v2 Preview Card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (enabled) 1f else 0.48f)
                .clip(RoundedCornerShape(22.dp))
                .background(islandBg)
                .border(1.dp, borderAccent, RoundedCornerShape(22.dp))
        ) {
            // Ambient radial glows + drifting bottom waves + top specular highlight
            Canvas(modifier = Modifier.matchParentSize()) {
                val w = size.width
                val h = size.height
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(stateAccent.copy(alpha = if (palette.isDark) 0.16f else 0.11f), Color.Transparent),
                        center = Offset(w * 0.22f, h * 0.1f),
                        radius = w * 0.48f
                    ),
                    radius = w * 0.48f,
                    center = Offset(w * 0.22f, h * 0.1f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(stateAccent.copy(alpha = if (palette.isDark) 0.12f else 0.08f), Color.Transparent),
                        center = Offset(w * 0.9f, h * 0.92f),
                        radius = w * 0.44f
                    ),
                    radius = w * 0.44f,
                    center = Offset(w * 0.9f, h * 0.92f)
                )

                val waveIntensity = when (sample.state) {
                    NotificationDownloadState.PAUSED,
                    NotificationDownloadState.CANCELLED -> 0.55f
                    NotificationDownloadState.FAILED -> 0.7f
                    else -> 1f
                }
                val shift = if (isAnimating) sin(wavePhase.toDouble()).toFloat() * 14f else 0f
                val waveFar = Path().apply {
                    moveTo(0f, h * 0.76f)
                    cubicTo(
                        w * 0.26f + shift, h * 0.62f,
                        w * 0.56f - shift, h * 0.88f,
                        w, h * 0.68f
                    )
                    lineTo(w, h)
                    lineTo(0f, h)
                    close()
                }
                drawPath(waveFar, stateAccent.copy(alpha = 0.05f * waveIntensity))

                val waveMid = Path().apply {
                    moveTo(0f, h * 0.84f)
                    cubicTo(
                        w * 0.30f - shift, h * 0.74f,
                        w * 0.68f + shift, h * 0.93f,
                        w, h * 0.79f
                    )
                    lineTo(w, h)
                    lineTo(0f, h)
                    close()
                }
                drawPath(waveMid, stateAccent.copy(alpha = 0.065f * waveIntensity))

                // Top specular hairline
                drawLine(
                    brush = Brush.horizontalGradient(
                        colors = listOf(Color.Transparent, topHighlight, Color.Transparent)
                    ),
                    start = Offset(16f, 1f),
                    end = Offset(w - 16f, 1f),
                    strokeWidth = 1.5f
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
            ) {
                // Left Interactive Abstract-Curved Sidebar
                Box(
                    modifier = Modifier
                        .width(42.dp)
                        .fillMaxHeight()
                        .background(sidebarBg)
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val w = size.width
                        val h = size.height
                        val breathShift = if (isAnimating) (pulseFactor - 0.82f) * 8f else 0f

                        // Outer dashed flowing arc
                        drawPath(
                            path = Path().apply {
                                moveTo(-4f, h * 0.06f)
                                cubicTo(w * 1.15f, h * 0.25f, w * -0.15f, h * 0.65f, w * 1.05f, h * 0.94f)
                            },
                            color = stateAccent.copy(alpha = 0.30f),
                            style = Stroke(
                                width = 1.4.dp.toPx(),
                                cap = StrokeCap.Round,
                                pathEffect = PathEffect.dashPathEffect(
                                    floatArrayOf(28f, 14f),
                                    if (isAnimating) dashOffset else 0f
                                )
                            )
                        )
                        // Mid breathing arc
                        drawPath(
                            path = Path().apply {
                                moveTo(w * 0.12f + breathShift, h * 0.16f)
                                cubicTo(w * 0.98f, h * 0.34f, w * 0.08f, h * 0.72f, w * 0.95f + breathShift, h * 0.88f)
                            },
                            color = stateAccent.copy(alpha = if (isAnimating) 0.36f + (pulseFactor - 0.65f) * 0.45f else 0.34f),
                            style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round)
                        )
                        // Inner soft curve
                        drawPath(
                            path = Path().apply {
                                moveTo(w * 0.35f, h * 0.26f)
                                cubicTo(w * 0.82f, h * 0.48f, w * 0.24f, h * 0.62f, w * 0.76f, h * 0.80f)
                            },
                            color = stateAccent.copy(alpha = 0.20f),
                            style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
                        )

                        // Left vertical progress rail track & fill
                        val railTop = 14.dp.toPx()
                        val railBottom = h - 14.dp.toPx()
                        val railHeight = (railBottom - railTop).coerceAtLeast(8f)
                        val railW = 2.5.dp.toPx()
                        drawRoundRect(
                            color = textPrimary.copy(alpha = 0.08f),
                            topLeft = Offset(0f, railTop),
                            size = Size(railW, railHeight),
                            cornerRadius = CornerRadius(4f, 4f)
                        )
                        val fillH = (railHeight * animatedProgress).coerceIn(0f, railHeight)
                        if (fillH > 1f) {
                            drawRoundRect(
                                color = stateAccent,
                                topLeft = Offset(0f, railTop),
                                size = Size(railW, fillH),
                                cornerRadius = CornerRadius(4f, 4f)
                            )
                        }

                        // Right hairline separator
                        drawLine(
                            color = dividerColor,
                            start = Offset(w - 0.5f, 0f),
                            end = Offset(w - 0.5f, h),
                            strokeWidth = 1f
                        )
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        // Glyph Badge
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(stateSoft)
                                .border(1.dp, textPrimary.copy(alpha = 0.12f), RoundedCornerShape(9.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            val iconRes = when (sample.state) {
                                NotificationDownloadState.PREPARING,
                                NotificationDownloadState.DOWNLOADING -> R.drawable.ic_notif_island_download
                                NotificationDownloadState.PROCESSING -> R.drawable.ic_notif_island_processing
                                NotificationDownloadState.PAUSED -> R.drawable.ic_notif_island_pause
                                NotificationDownloadState.COMPLETED -> R.drawable.ic_notif_island_done
                                NotificationDownloadState.FAILED -> R.drawable.ic_notif_island_error
                                NotificationDownloadState.CANCELLED -> R.drawable.ic_notif_island_cancelled
                            }
                            Icon(
                                painter = painterResource(id = iconRes),
                                contentDescription = null,
                                tint = stateAccent,
                                modifier = Modifier
                                    .size(14.dp)
                                    .graphicsLayer {
                                        if (isAnimating && sample.state == NotificationDownloadState.DOWNLOADING) {
                                            translationY = (pulseFactor - 0.82f) * 5f
                                        }
                                    }
                            )
                        }

                        // Rotated Vertical Percent Label
                        Text(
                            text = meta.percentLabel,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.6.sp,
                            color = stateAccent,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier
                                .verticalLayout()
                                .rotate(-90f)
                        )
                    }
                }

                // Main Card Body
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 13.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Header Bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            // Pulsing Status Dot
                            Box(
                                modifier = Modifier
                                    .size(6.5.dp)
                                    .graphicsLayer {
                                        alpha = if (isAnimating) pulseFactor else 1f
                                    }
                                    .background(stateAccent, CircleShape)
                            )
                            Text(
                                text = sample.state.statusLabel,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.sp,
                                color = stateAccent,
                                maxLines = 1
                            )
                            if (sample.state == NotificationDownloadState.DOWNLOADING) {
                                Row(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(controlBg)
                                        .border(1.dp, controlBorder, CircleShape)
                                        .padding(horizontal = 6.5.dp, vertical = 1.5.dp),
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = meta.liveSpeedValue,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = textPrimary,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = meta.liveSpeedUnit,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 8.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = stateAccent,
                                        maxLines = 1
                                    )
                                }
                            }
                        }

                        // Compact / Expanded toggle button
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(controlBg)
                                .border(1.dp, controlBorder, CircleShape)
                                .clickable { isExpanded = !isExpanded }
                                .padding(horizontal = 7.dp, vertical = 2.5.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (isExpanded) "Compact" else "Expand",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Medium,
                                color = textSecondary,
                                maxLines = 1
                            )
                        }
                    }

                    HorizontalDivider(color = dividerColor, thickness = 0.8.dp)

                    // Main Thumbnail + Metadata Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // 16:9 atmospheric preview thumbnail
                        Box(
                            modifier = Modifier
                                .width(if (isExpanded) 90.dp else 72.dp)
                                .aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(10.dp))
                                .border(1.dp, textPrimary.copy(alpha = 0.11f), RoundedCornerShape(10.dp))
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val tw = size.width
                                val th = size.height
                                drawRect(
                                    brush = Brush.verticalGradient(
                                        colors = listOf(
                                            Color(0xFF1F1C18),
                                            Color(0xFF2B241C),
                                            Color(0xFF141310)
                                        )
                                    )
                                )
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        colors = listOf(stateAccent.copy(alpha = 0.42f), Color.Transparent),
                                        center = Offset(tw * 0.72f, th * 0.3f),
                                        radius = tw * 0.42f
                                    ),
                                    radius = tw * 0.42f,
                                    center = Offset(tw * 0.72f, th * 0.3f)
                                )
                                // Stylized horizon ridge silhouette
                                val hill = Path().apply {
                                    moveTo(0f, th * 0.74f)
                                    quadraticTo(tw * 0.28f, th * 0.50f, tw * 0.55f, th * 0.68f)
                                    quadraticTo(tw * 0.80f, th * 0.82f, tw, th * 0.58f)
                                    lineTo(tw, th)
                                    lineTo(0f, th)
                                    close()
                                }
                                drawPath(hill, Color(0xFF0E0D0B).copy(alpha = 0.72f))
                                // Vignette overlay
                                drawRect(
                                    brush = Brush.verticalGradient(
                                        colors = listOf(Color.Transparent, Color(0xB8080807))
                                    )
                                )
                            }
                            // Centered mini play circle
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .align(Alignment.Center)
                                    .clip(CircleShape)
                                    .background(Color(0xB80E0D0B))
                                    .border(1.dp, Color.White.copy(alpha = 0.38f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_notif_island_play),
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(9.dp)
                                )
                            }
                            // Duration chip
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(3.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(0xD9080807))
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = meta.durationLabel,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 7.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = meta.mediaTitle,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = meta.fileName.ifBlank { meta.detailLine },
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.5.sp,
                                color = textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (meta.resolutionBadge.isNotBlank()) {
                                    IslandChip(
                                        label = meta.resolutionBadge,
                                        bg = stateSoft,
                                        fg = stateAccent
                                    )
                                }
                                IslandChip(
                                    label = meta.formatBadge,
                                    bg = badgeBg,
                                    fg = badgeText
                                )
                                if (meta.codecBadge.isNotBlank()) {
                                    IslandChip(
                                        label = meta.codecBadge,
                                        bg = badgeBg,
                                        fg = badgeText
                                    )
                                }
                                IslandChip(
                                    label = meta.platformLabel,
                                    bg = stateSoft,
                                    fg = stateAccent
                                )
                            }
                        }
                    }

                    // Capsule Progress Bar + Percent
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(14.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val barH = 9.dp.toPx()
                                    val topY = (size.height - barH) / 2f
                                    val r = barH / 2f
                                    val w = size.width

                                    // Capsule track
                                    drawRoundRect(
                                        color = trackBg,
                                        topLeft = Offset(0f, topY),
                                        size = Size(w, barH),
                                        cornerRadius = CornerRadius(r, r)
                                    )

                                    val fillW = (w * animatedProgress).coerceIn(0f, w)
                                    if (fillW > 2f) {
                                        val fillPath = Path().apply {
                                            addRoundRect(
                                                androidx.compose.ui.geometry.RoundRect(
                                                    left = 0f,
                                                    top = topY,
                                                    right = fillW,
                                                    bottom = topY + barH,
                                                    cornerRadius = CornerRadius(r, r)
                                                )
                                            )
                                        }
                                        // Metallic vertical gradient fill
                                        drawPath(
                                            path = fillPath,
                                            brush = Brush.verticalGradient(
                                                colors = listOf(
                                                    Color.White.copy(alpha = 0.25f),
                                                    stateAccent,
                                                    stateAccent.copy(alpha = 0.85f)
                                                ),
                                                startY = topY,
                                                endY = topY + barH
                                            )
                                        )
                                        drawPath(path = fillPath, color = stateAccent.copy(alpha = 0.82f))

                                        if (sample.state == NotificationDownloadState.DOWNLOADING ||
                                            sample.state == NotificationDownloadState.PROCESSING
                                        ) {
                                            clipPath(fillPath) {
                                                val shiftPx = if (isAnimating) stripeOffset else 0f
                                                val step = 14.dp.toPx()
                                                var x = -barH - step + (shiftPx % step)
                                                while (x < fillW + barH) {
                                                    drawLine(
                                                        color = Color.White.copy(alpha = 0.22f),
                                                        start = Offset(x, topY + barH),
                                                        end = Offset(x + barH * 0.7f, topY),
                                                        strokeWidth = 4.dp.toPx()
                                                    )
                                                    x += step
                                                }
                                                // Soft shimmer sweep
                                                val sx = fillW * shimmerProgress
                                                drawRect(
                                                    brush = Brush.horizontalGradient(
                                                        colors = listOf(
                                                            Color.Transparent,
                                                            Color.White.copy(alpha = 0.35f),
                                                            Color.Transparent
                                                        ),
                                                        startX = sx - 24f,
                                                        endX = sx + 24f
                                                    ),
                                                    topLeft = Offset(0f, topY),
                                                    size = Size(fillW, barH)
                                                )
                                            }
                                        }

                                        // Glowing lead orb head on active progress tip
                                        if (sample.state == NotificationDownloadState.DOWNLOADING ||
                                            sample.state == NotificationDownloadState.PAUSED
                                        ) {
                                            val headX = fillW.coerceIn(r, w - r)
                                            val headY = size.height / 2f
                                            val haloRadius = 7.dp.toPx() * (if (isAnimating) (0.85f + pulseFactor * 0.25f) else 0.9f)
                                            drawCircle(
                                                color = stateAccent.copy(alpha = 0.38f),
                                                radius = haloRadius,
                                                center = Offset(headX, headY)
                                            )
                                            drawCircle(
                                                color = Color(0xFFFFF8EB),
                                                radius = 4.8.dp.toPx(),
                                                center = Offset(headX, headY)
                                            )
                                            drawCircle(
                                                color = stateAccent,
                                                radius = 4.8.dp.toPx(),
                                                center = Offset(headX, headY),
                                                style = Stroke(width = 1.6.dp.toPx())
                                            )
                                        }
                                    }
                                }
                            }
                            Text(
                                text = meta.percentLabel,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = stateAccent,
                                maxLines = 1
                            )
                        }

                        // Sparkline + Inline Size / ETA telemetry row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                PreviewSparkline(
                                    samples = sample.speedHistory,
                                    accent = stateAccent,
                                    modifier = Modifier
                                        .width(52.dp)
                                        .height(12.dp)
                                )
                                Text(
                                    text = meta.sizeInlineLabel,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 9.sp,
                                    color = textMuted,
                                    maxLines = 1
                                )
                            }
                            Text(
                                text = meta.etaInlineLabel,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.sp,
                                color = textSecondary,
                                maxLines = 1
                            )
                        }
                    }

                    // Expandable 2x2 Metadata Grid + Integrated Pill Action Bar
                    AnimatedVisibility(
                        visible = isExpanded,
                        enter = expandVertically(tween(240, easing = FastOutSlowInEasing)) + fadeIn(tween(180)),
                        exit = shrinkVertically(tween(200, easing = FastOutSlowInEasing)) + fadeOut(tween(140))
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(metaBoxBg)
                                    .border(1.dp, dividerColor, RoundedCornerShape(12.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    PreviewMetaCell(
                                        iconRes = R.drawable.ic_notif_meta_size,
                                        label = "Ukuran",
                                        value = meta.sizeLabel,
                                        accent = stateAccent,
                                        labelColor = textMuted,
                                        valueColor = textPrimary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    PreviewMetaCell(
                                        iconRes = R.drawable.ic_notif_meta_source,
                                        label = "Sumber",
                                        value = meta.platformLabel,
                                        accent = stateAccent,
                                        labelColor = textMuted,
                                        valueColor = textPrimary,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    PreviewMetaCell(
                                        iconRes = R.drawable.ic_notif_meta_speed,
                                        label = "Kecepatan",
                                        value = meta.speedLabel,
                                        accent = stateAccent,
                                        labelColor = textMuted,
                                        valueColor = textPrimary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    PreviewMetaCell(
                                        iconRes = R.drawable.ic_notif_meta_clock,
                                        label = "Estimasi",
                                        value = meta.etaLabel,
                                        accent = stateAccent,
                                        labelColor = textMuted,
                                        valueColor = stateAccent,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }

                            // Action bar
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = meta.statusHint,
                                    fontSize = 9.5.sp,
                                    color = textMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (sample.state == NotificationDownloadState.COMPLETED) {
                                        IslandActionPill(
                                            iconRes = R.drawable.ic_notif_btn_open,
                                            label = "Buka",
                                            bg = stateSoft,
                                            border = Color.Transparent,
                                            fg = stateAccent
                                        )
                                    } else if (sample.state == NotificationDownloadState.FAILED) {
                                        IslandActionPill(
                                            iconRes = R.drawable.ic_notif_btn_retry,
                                            label = "Ulangi",
                                            bg = stateSoft,
                                            border = Color.Transparent,
                                            fg = stateAccent
                                        )
                                    }
                                    IslandActionPill(
                                        iconRes = R.drawable.ic_notif_btn_cancel,
                                        label = if (sample.state.isActive) "Batal" else "Tutup",
                                        bg = controlBg,
                                        border = controlBorder,
                                        fg = textPrimary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Honest preview footnote
        Text(
            text = if (enabled) {
                "Contoh visual mengikuti tema aktif. Notifikasi asli selalu memakai metadata & kecepatan unduhan real-time."
            } else {
                "Notifikasi sistem standar aktif. Nyalakan toggle di atas untuk memakai Custom Notification Bar."
            },
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = tokens.textTertiary
        )
    }
}

@Composable
private fun IslandChip(label: String, bg: Color, fg: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(bg)
            .padding(horizontal = 5.dp, vertical = 1.5.dp)
    ) {
        Text(
            text = label.uppercase(),
            fontFamily = FontFamily.Monospace,
            fontSize = 8.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.4.sp,
            color = fg,
            maxLines = 1
        )
    }
}

@Composable
private fun PreviewSparkline(
    samples: List<Long>,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (samples.size < 2 || samples.all { it <= 0L }) {
            drawLine(
                color = accent.copy(alpha = 0.35f),
                start = Offset(0f, h - 1.5f),
                end = Offset(w, h - 1.5f),
                strokeWidth = 1.4.dp.toPx(),
                cap = StrokeCap.Round
            )
            return@Canvas
        }
        val maxVal = samples.maxOrNull()?.coerceAtLeast(1L)?.toFloat() ?: 1f
        val padY = 1.5f
        val usableH = (h - padY * 2f).coerceAtLeast(2f)
        val stepX = w / (samples.size - 1).coerceAtLeast(1)

        val linePath = Path()
        val areaPath = Path()
        samples.forEachIndexed { idx, value ->
            val x = idx * stepX
            val norm = (value.toFloat() / maxVal).coerceIn(0f, 1f)
            val y = h - padY - (norm * usableH)
            if (idx == 0) {
                linePath.moveTo(x, y)
                areaPath.moveTo(x, h)
                areaPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                areaPath.lineTo(x, y)
            }
        }
        areaPath.lineTo(w, h)
        areaPath.close()

        drawPath(
            path = areaPath,
            brush = Brush.verticalGradient(
                colors = listOf(accent.copy(alpha = 0.32f), Color.Transparent)
            )
        )
        drawPath(
            path = linePath,
            color = accent,
            style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
private fun PreviewMetaCell(
    iconRes: Int,
    label: String,
    value: String,
    accent: Color,
    labelColor: Color,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            painter = painterResource(id = iconRes),
            contentDescription = null,
            tint = accent.copy(alpha = 0.85f),
            modifier = Modifier.size(11.dp)
        )
        Text(
            text = "$label:",
            fontSize = 9.sp,
            color = labelColor,
            maxLines = 1
        )
        Text(
            text = value,
            fontFamily = FontFamily.Monospace,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Medium,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun IslandActionPill(
    iconRes: Int,
    label: String,
    bg: Color,
    border: Color,
    fg: Color
) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, border, CircleShape)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painterResource(id = iconRes),
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(10.dp)
        )
        Text(
            text = label,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Medium,
            color = fg,
            maxLines = 1
        )
    }
}

/** Swaps measured width & height so rotated vertical percent labels don't clip horizontally. */
private fun Modifier.verticalLayout(): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    layout(placeable.height, placeable.width) {
        placeable.place(
            x = -(placeable.width - placeable.height) / 2,
            y = -(placeable.height - placeable.width) / 2
        )
    }
}
