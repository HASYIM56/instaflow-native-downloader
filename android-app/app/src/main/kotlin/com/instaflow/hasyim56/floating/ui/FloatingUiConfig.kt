package com.instaflow.hasyim56.floating.ui

import com.instaflow.hasyim56.domain.model.MediaFormat
import com.instaflow.hasyim56.domain.model.MediaPlatform
import com.instaflow.hasyim56.floating.FloatingPopupMediaController
import com.instaflow.hasyim56.floating.FloatingPopupUiState
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Selectable floating overlay design variants.
 *
 * Adding future variants only requires adding an enum entry and registering a renderer branch
 * in [FloatingUiOverlayRenderer]; existing variants (including [LEGACY]) remain untouched.
 */
enum class FloatingUiVariant(
    val id: String,
    val label: String,
    val shortLabel: String,
    val description: String
) {
    LEGACY(
        id = "legacy",
        label = "Legacy",
        shortLabel = "Legacy",
        description = "Original floating control center with URL input, inline format list, and classic card layout."
    ),
    ISLAND(
        id = "island",
        label = "Media Island",
        shortLabel = "Island",
        description = "Minimal floating rounded island anchored at top center with crisp hairline glass & specs grid."
    ),
    GLASS_DOCK(
        id = "glass_dock",
        label = "Glass Dock",
        shortLabel = "Glass Dock",
        description = "Edge-attached liquid glass dock with bottom bulge tab and animated mini-pill collapse."
    );

    companion object {
        fun fromId(raw: String?): FloatingUiVariant {
            val normalized = raw?.trim()?.lowercase(Locale.US)
            return entries.firstOrNull { it.id == normalized } ?: LEGACY
        }
    }
}

/**
 * Surface appearance mode for the clean floating UI renderers.
 */
enum class FloatingUiSurfaceStyle(
    val id: String,
    val label: String
) {
    AUTO("auto", "Auto"),
    DARK("dark", "Dark"),
    LIGHT("light", "Light");

    companion object {
        fun fromId(raw: String?): FloatingUiSurfaceStyle {
            val normalized = raw?.trim()?.lowercase(Locale.US)
            return entries.firstOrNull { it.id == normalized } ?: AUTO
        }
    }
}

/**
 * Persistent user configuration for floating overlay customization.
 */
data class FloatingUiConfig(
    val variant: FloatingUiVariant = FloatingUiVariant.LEGACY,
    val opacity: Float = DEFAULT_OPACITY,
    val blurRadiusDp: Int = DEFAULT_BLUR_DP,
    val surfaceStyle: FloatingUiSurfaceStyle = FloatingUiSurfaceStyle.AUTO
) {
    fun sanitized(): FloatingUiConfig {
        val safeOpacity = if (opacity.isNaN() || opacity.isInfinite()) {
            DEFAULT_OPACITY
        } else {
            opacity.coerceIn(MIN_OPACITY, MAX_OPACITY)
        }
        return copy(
            opacity = safeOpacity,
            blurRadiusDp = blurRadiusDp.coerceIn(MIN_BLUR_DP, MAX_BLUR_DP)
        )
    }

    fun resolveIsDark(appThemeIsDark: Boolean): Boolean = when (surfaceStyle) {
        FloatingUiSurfaceStyle.AUTO -> appThemeIsDark
        FloatingUiSurfaceStyle.DARK -> true
        FloatingUiSurfaceStyle.LIGHT -> false
    }

    fun effectiveOpacityPercent(): Int = (sanitized().opacity * 100f).roundToInt().coerceIn(45, 98)

    fun effectiveBlurRadiusPx(density: Float, maxBlurPx: Int = 120): Int {
        val safeDensity = if (density.isNaN() || density.isInfinite() || density <= 0f) 1f else density
        val safeMax = maxBlurPx.coerceAtLeast(0)
        return (sanitized().blurRadiusDp * safeDensity).roundToInt().coerceIn(0, safeMax)
    }

    companion object {
        const val MIN_OPACITY = 0.45f
        const val MAX_OPACITY = 0.98f
        const val DEFAULT_OPACITY = 0.86f
        const val MIN_BLUR_DP = 0
        const val MAX_BLUR_DP = 48
        const val DEFAULT_BLUR_DP = 32
        const val ANDROID_BLUR_MIN_SDK = 31

        /**
         * Returns true on Android 12+ (`API 31+`) where `RenderEffect` / hardware blur APIs are
         * available for container-scoped glass rendering. Retained under its existing name for
         * source and test compatibility.
         */
        fun supportsCrossWindowBlur(sdkInt: Int): Boolean = sdkInt >= ANDROID_BLUR_MIN_SDK
    }
}

enum class FloatingPreviewSampleState(val label: String) {
    DOWNLOADING("Downloading"),
    READY("Ready"),
    COMPLETED("Saved"),
    IDLE("Idle")
}

data class FloatingSpecItem(
    val label: String,
    val value: String,
    val unit: String = ""
)

/**
 * Pure presentation model consumed by both the live `WindowManager` Compose renderers
 * and the interactive Settings preview, ensuring 1:1 visual parity.
 */
data class FloatingUiRenderModel(
    val statusBadge: String,
    val isLivePulsing: Boolean,
    val mediaTypeLabel: String,
    val title: String,
    val subtitle: String,
    val originDomain: String,
    val durationBadge: String,
    val thumbnailUrl: String?,
    val qualityChips: List<String>,
    val specs: List<FloatingSpecItem>,
    val progressLabel: String,
    val progressPercent: Int,
    val isIndeterminate: Boolean,
    val progressDetail: String,
    val progressSpeed: String,
    val footerDestination: String,
    val footerCode: String = "INSTAFLOW · 01",
    val bulgeCaption: String = "DOWNLOAD ACTIVE",
    val showProgressSection: Boolean = true,
    val primaryActionLabel: String? = null,
    val secondaryActionLabel: String? = null,
    val isError: Boolean = false,
    val isSuccess: Boolean = false,
    val isActiveDownload: Boolean = false
)

/**
 * Projects live [FloatingPopupUiState] (or sample preview states) into [FloatingUiRenderModel].
 */
object FloatingUiStateProjector {

    fun project(
        state: FloatingPopupUiState,
        platformFallback: MediaPlatform = MediaPlatform.INSTAGRAM
    ): FloatingUiRenderModel {
        return when (state) {
            is FloatingPopupUiState.Hidden -> FloatingUiRenderModel(
                statusBadge = "READY",
                isLivePulsing = false,
                mediaTypeLabel = "MEDIA ENGINE",
                title = "InstaFlow Control Center",
                subtitle = "Share or inspect a supported link",
                originDomain = domainFor(platformFallback),
                durationBadge = "",
                thumbnailUrl = null,
                qualityChips = listOf("IG", "YT", "TT", "FB"),
                specs = listOf(
                    FloatingSpecItem("Engine", "yt-dlp"),
                    FloatingSpecItem("Mode", "Native"),
                    FloatingSpecItem("Storage", "Gallery"),
                    FloatingSpecItem("Queue", "Idle"),
                    FloatingSpecItem("Privacy", "Local"),
                    FloatingSpecItem("Status", "Ready")
                ),
                progressLabel = "Waiting for media",
                progressPercent = 0,
                isIndeterminate = false,
                progressDetail = "Ready to inspect",
                progressSpeed = "",
                footerDestination = "Saving to Downloads",
                bulgeCaption = "READY",
                showProgressSection = false,
                primaryActionLabel = "Open App",
                secondaryActionLabel = "Dismiss"
            )

            is FloatingPopupUiState.Detected -> FloatingUiRenderModel(
                statusBadge = "DETECTED",
                isLivePulsing = true,
                mediaTypeLabel = "${state.link.platform.label.uppercase(Locale.US)} LINK",
                title = "${state.link.platform.label} Media",
                subtitle = state.link.normalizedUrl.take(48),
                originDomain = domainFor(state.link.platform),
                durationBadge = "",
                thumbnailUrl = null,
                qualityChips = listOf("HTTPS", state.link.platform.label.uppercase(Locale.US)),
                specs = listOf(
                    FloatingSpecItem("Platform", state.link.platform.label),
                    FloatingSpecItem("Source", state.link.source.name.take(8)),
                    FloatingSpecItem("Direct", if (state.link.isDirectMediaUrl) "Yes" else "No"),
                    FloatingSpecItem("ID", state.link.mediaId.take(10)),
                    FloatingSpecItem("Format", "Auto"),
                    FloatingSpecItem("Status", "Queued")
                ),
                progressLabel = "Link ready to inspect",
                progressPercent = 0,
                isIndeterminate = false,
                progressDetail = state.link.normalizedUrl.take(32),
                progressSpeed = "",
                footerDestination = FloatingPopupMediaController.destinationLabelFor(state.link.platform),
                bulgeCaption = "LINK DETECTED",
                showProgressSection = false,
                primaryActionLabel = if (state.link.isDirectMediaUrl) "Download" else "Inspect",
                secondaryActionLabel = "Dismiss"
            )

            is FloatingPopupUiState.Inspecting -> FloatingUiRenderModel(
                statusBadge = "INSPECTING",
                isLivePulsing = true,
                mediaTypeLabel = "${state.link.platform.label.uppercase(Locale.US)} STREAM",
                title = "Inspecting ${state.link.platform.label} media",
                subtitle = state.message,
                originDomain = domainFor(state.link.platform),
                durationBadge = "",
                thumbnailUrl = null,
                qualityChips = listOf(state.link.platform.label.uppercase(Locale.US), "META"),
                specs = listOf(
                    FloatingSpecItem("Platform", state.link.platform.label),
                    FloatingSpecItem("Stage", "Inspect"),
                    FloatingSpecItem("TLS", "HTTPS"),
                    FloatingSpecItem("Engine", "Active"),
                    FloatingSpecItem("Formats", "Loading"),
                    FloatingSpecItem("Status", "Busy")
                ),
                progressLabel = "Fetching metadata",
                progressPercent = 0,
                isIndeterminate = true,
                progressDetail = "Reading stream info",
                progressSpeed = "",
                footerDestination = FloatingPopupMediaController.destinationLabelFor(state.link.platform),
                bulgeCaption = "INSPECTING",
                showProgressSection = true,
                primaryActionLabel = "Cancel",
                secondaryActionLabel = "Dismiss",
                isActiveDownload = true
            )

            is FloatingPopupUiState.Ready -> {
                val meta = state.metadata
                val chosen = meta.formats.firstOrNull { it.id == state.selectedFormatId }
                    ?: meta.formats.firstOrNull()
                val durationStr = FloatingPopupMediaController.formatDurationSec(meta.durationSec)
                val sizeStr = chosen?.let {
                    FloatingPopupMediaController.formatSizeBytes(it.sizeBytes, it.sizeEstimated)
                } ?: "Pending"
                val resolutionText = chosen?.resolution?.takeIf { it.isNotBlank() } ?: "Auto"
                val fpsText = chosen?.fps?.takeIf { it > 0.0 }?.let { "${it.toInt()}" } ?: "Auto"
                val codecText = chosen?.codec?.substringBefore("/")?.trim()?.ifBlank { "Auto" } ?: "Auto"
                val audioCodecText = chosen?.codec?.substringAfter("/", "")?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?: if (chosen?.hasAudio == true) "AAC" else "None"

                FloatingUiRenderModel(
                    statusBadge = if (state.isStartingDownload) "STARTING" else "READY",
                    isLivePulsing = state.isStartingDownload,
                    mediaTypeLabel = "${meta.mediaType.name} CONTENT",
                    title = FloatingPopupMediaController.buildDisplayTitle(meta),
                    subtitle = meta.authorHandle.ifBlank { meta.authorName.ifBlank { "Original media · High quality" } },
                    originDomain = domainFor(meta.platform),
                    durationBadge = durationStr,
                    thumbnailUrl = meta.thumbnailUrl,
                    qualityChips = buildQualityChips(chosen, fpsText),
                    specs = listOf(
                        FloatingSpecItem("Resolution", resolutionText.take(12)),
                        FloatingSpecItem("Frame rate", fpsText, if (fpsText != "Auto") "FPS" else ""),
                        FloatingSpecItem("Duration", durationStr.ifBlank { "—" }),
                        FloatingSpecItem("Video codec", codecText.take(10).uppercase(Locale.US)),
                        FloatingSpecItem("Audio codec", audioCodecText.take(8).uppercase(Locale.US)),
                        FloatingSpecItem("File size", sizeStr.take(11))
                    ),
                    progressLabel = if (state.isStartingDownload) "Starting transfer" else "Ready to download",
                    progressPercent = 0,
                    isIndeterminate = state.isStartingDownload,
                    progressDetail = chosen?.label ?: "Best available",
                    progressSpeed = if (chosen != null && chosen.bitrateKbps > 0) "${chosen.bitrateKbps} kbps" else "",
                    footerDestination = "Saving to ${FloatingPopupMediaController.destinationLabelFor(meta.platform, chosen).removePrefix("Downloads/")}",
                    bulgeCaption = "READY TO SAVE",
                    showProgressSection = state.isStartingDownload,
                    primaryActionLabel = if (state.isStartingDownload) "Starting..." else "Download",
                    secondaryActionLabel = "Open App"
                )
            }

            is FloatingPopupUiState.Loading -> FloatingUiRenderModel(
                statusBadge = "PREPARING",
                isLivePulsing = true,
                mediaTypeLabel = "${state.link.platform.label.uppercase(Locale.US)} MEDIA",
                title = state.message,
                subtitle = state.link.normalizedUrl.take(44),
                originDomain = domainFor(state.link.platform),
                durationBadge = "",
                thumbnailUrl = null,
                qualityChips = listOf(state.link.platform.label.uppercase(Locale.US)),
                specs = listOf(
                    FloatingSpecItem("Platform", state.link.platform.label),
                    FloatingSpecItem("Stage", "Prepare"),
                    FloatingSpecItem("Queue", "Active"),
                    FloatingSpecItem("TLS", "HTTPS"),
                    FloatingSpecItem("Status", "Loading"),
                    FloatingSpecItem("Mode", "Native")
                ),
                progressLabel = "Preparing stream",
                progressPercent = 0,
                isIndeterminate = true,
                progressDetail = "Allocating storage",
                progressSpeed = "",
                footerDestination = "Saving to Downloads",
                bulgeCaption = "PREPARING",
                showProgressSection = true,
                isActiveDownload = true
            )

            is FloatingPopupUiState.Downloading -> {
                val chosen = state.metadata?.formats?.firstOrNull { it.id == state.selectedFormatId }
                val durationStr = state.metadata?.let {
                    FloatingPopupMediaController.formatDurationSec(it.durationSec)
                }.orEmpty()
                val clamped = state.progressPercent.coerceIn(0, 100)
                val progressDetail = if (state.totalBytes > 0L) {
                    "${FloatingPopupMediaController.formatSizeBytes(state.bytesDownloaded)} / ${FloatingPopupMediaController.formatSizeBytes(state.totalBytes)}"
                } else {
                    state.statusMessage
                }
                val resolutionText = chosen?.resolution?.takeIf { it.isNotBlank() } ?: "Auto"
                val fpsText = chosen?.fps?.takeIf { it > 0.0 }?.let { "${it.toInt()}" } ?: "—"
                val vCodec = chosen?.codec?.substringBefore("/")?.trim()?.ifBlank { "H.264" } ?: "H.264"
                val aCodec = chosen?.codec?.substringAfter("/", "")?.trim()?.takeIf { it.isNotBlank() } ?: "AAC"
                val sizeTotal = if (state.totalBytes > 0L) {
                    FloatingPopupMediaController.formatSizeBytes(state.totalBytes)
                } else {
                    "Pending"
                }

                FloatingUiRenderModel(
                    statusBadge = state.lifecycleStage?.uppercase(Locale.US)?.take(12) ?: "DOWNLOADING",
                    isLivePulsing = true,
                    mediaTypeLabel = "${state.link.platform.label.uppercase(Locale.US)} VIDEO",
                    title = state.title?.takeIf { it.isNotBlank() } ?: "${state.link.platform.label} Video",
                    subtitle = state.formatLabel?.takeIf { it.isNotBlank() } ?: "Original media · High quality",
                    originDomain = domainFor(state.link.platform),
                    durationBadge = durationStr,
                    thumbnailUrl = state.thumbnailUrl,
                    qualityChips = buildQualityChips(chosen, fpsText.takeIf { it != "—" }),
                    specs = listOf(
                        FloatingSpecItem("Resolution", resolutionText.take(12)),
                        FloatingSpecItem("Frame rate", fpsText, if (fpsText != "—") "FPS" else ""),
                        FloatingSpecItem("Duration", durationStr.ifBlank { "—" }),
                        FloatingSpecItem("Video codec", vCodec.take(8).uppercase(Locale.US)),
                        FloatingSpecItem("Audio codec", aCodec.take(8).uppercase(Locale.US)),
                        FloatingSpecItem("File size", sizeTotal.take(11))
                    ),
                    progressLabel = "Downloading media",
                    progressPercent = clamped,
                    isIndeterminate = clamped <= 0,
                    progressDetail = progressDetail,
                    progressSpeed = if (clamped in 1..99) "Active" else "",
                    footerDestination = "Saving to ${FloatingPopupMediaController.destinationLabelFor(state.link.platform, chosen).removePrefix("Downloads/")}",
                    bulgeCaption = "DOWNLOAD ACTIVE",
                    showProgressSection = true,
                    primaryActionLabel = "Cancel",
                    secondaryActionLabel = "Open App",
                    isActiveDownload = true
                )
            }

            is FloatingPopupUiState.Success -> {
                val chosen = state.metadata?.formats?.firstOrNull()
                val durationStr = state.metadata?.let {
                    FloatingPopupMediaController.formatDurationSec(it.durationSec)
                }.orEmpty()
                val sizeStr = if (state.totalBytes > 0L) {
                    FloatingPopupMediaController.formatSizeBytes(state.totalBytes)
                } else {
                    "Saved"
                }

                FloatingUiRenderModel(
                    statusBadge = "COMPLETED",
                    isLivePulsing = false,
                    mediaTypeLabel = "SAVED MEDIA",
                    title = state.title?.takeIf { it.isNotBlank() } ?: state.fileName,
                    subtitle = state.formatLabel?.takeIf { it.isNotBlank() } ?: state.fileName,
                    originDomain = domainFor(state.link.platform),
                    durationBadge = durationStr,
                    thumbnailUrl = state.thumbnailUrl,
                    qualityChips = buildQualityChips(chosen, null),
                    specs = listOf(
                        FloatingSpecItem("Resolution", chosen?.resolution?.take(12) ?: "Original"),
                        FloatingSpecItem("Duration", durationStr.ifBlank { "—" }),
                        FloatingSpecItem("Container", chosen?.container?.uppercase(Locale.US) ?: "MP4"),
                        FloatingSpecItem("File size", sizeStr.take(11)),
                        FloatingSpecItem("Storage", "Gallery"),
                        FloatingSpecItem("Status", "Saved")
                    ),
                    progressLabel = "Download complete",
                    progressPercent = 100,
                    isIndeterminate = false,
                    progressDetail = state.savedLocationLabel,
                    progressSpeed = "100%",
                    footerDestination = "Saved to ${state.savedLocationLabel}",
                    bulgeCaption = "SAVED",
                    showProgressSection = true,
                    primaryActionLabel = if (!state.outputUri.isNullOrBlank()) "Open File" else "Done",
                    secondaryActionLabel = "Dismiss",
                    isSuccess = true
                )
            }

            is FloatingPopupUiState.Error -> {
                val isCancelled = state.errorCode == "CANCELLED"
                FloatingUiRenderModel(
                    statusBadge = if (isCancelled) "CANCELLED" else "ERROR",
                    isLivePulsing = false,
                    mediaTypeLabel = "${state.link.platform.label.uppercase(Locale.US)} STATUS",
                    title = if (isCancelled) "Download cancelled" else "Transfer interrupted",
                    subtitle = state.message.take(72),
                    originDomain = domainFor(state.link.platform),
                    durationBadge = "",
                    thumbnailUrl = state.metadata?.thumbnailUrl,
                    qualityChips = listOf(state.errorCode.take(12), "TRY ${state.attempt}"),
                    specs = listOf(
                        FloatingSpecItem("Code", state.errorCode.take(10)),
                        FloatingSpecItem("Attempt", "${state.attempt}"),
                        FloatingSpecItem("Retryable", if (state.retryable) "Yes" else "No"),
                        FloatingSpecItem("Platform", state.link.platform.label),
                        FloatingSpecItem("State", if (isCancelled) "Stopped" else "Failed"),
                        FloatingSpecItem("Action", if (state.retryable) "Retry" else "Inspect")
                    ),
                    progressLabel = if (isCancelled) "Cancelled" else "Failed",
                    progressPercent = 0,
                    isIndeterminate = false,
                    progressDetail = state.message.take(40),
                    progressSpeed = "",
                    footerDestination = "InstaFlow Recovery",
                    bulgeCaption = if (isCancelled) "CANCELLED" else "ACTION NEEDED",
                    showProgressSection = false,
                    primaryActionLabel = if (state.retryable) "Retry" else "Inspect",
                    secondaryActionLabel = "Dismiss",
                    isError = !isCancelled
                )
            }
        }
    }

    /**
     * Generates a faithful sample [FloatingUiRenderModel] matching the attached HTML reference specs
     * for the interactive live preview inside Settings.
     */
    fun samplePreview(
        sampleState: FloatingPreviewSampleState = FloatingPreviewSampleState.DOWNLOADING,
        platform: MediaPlatform = MediaPlatform.INSTAGRAM
    ): FloatingUiRenderModel {
        val domain = domainFor(platform)
        val title = when (platform) {
            MediaPlatform.INSTAGRAM -> "Instagram Reel Video"
            MediaPlatform.YOUTUBE -> "YouTube HD Video"
            MediaPlatform.TIKTOK -> "TikTok Creator Video"
            MediaPlatform.FACEBOOK -> "Facebook Watch Video"
        }
        return when (sampleState) {
            FloatingPreviewSampleState.DOWNLOADING -> FloatingUiRenderModel(
                statusBadge = "DOWNLOADING",
                isLivePulsing = true,
                mediaTypeLabel = "VIDEO CONTENT",
                title = title,
                subtitle = "Original media · High quality",
                originDomain = domain,
                durationBadge = "00:42",
                thumbnailUrl = null,
                qualityChips = listOf("MP4", "H.264", "1080P FHD", "30 FPS"),
                specs = listOf(
                    FloatingSpecItem("Resolution", "1920×1080"),
                    FloatingSpecItem("Frame rate", "30", "FPS"),
                    FloatingSpecItem("Duration", "00:42", "MIN"),
                    FloatingSpecItem("Video codec", "H.264"),
                    FloatingSpecItem("Audio codec", "AAC"),
                    FloatingSpecItem("File size", "18.6", "MB")
                ),
                progressLabel = "Downloading media",
                progressPercent = 68,
                isIndeterminate = false,
                progressDetail = "12.8 MB / 18.6 MB",
                progressSpeed = "4.2 MB/s",
                footerDestination = "Saving to Downloads",
                bulgeCaption = "DOWNLOAD ACTIVE",
                showProgressSection = true,
                primaryActionLabel = "Cancel",
                secondaryActionLabel = "Open App",
                isActiveDownload = true
            )

            FloatingPreviewSampleState.READY -> FloatingUiRenderModel(
                statusBadge = "READY",
                isLivePulsing = false,
                mediaTypeLabel = "VIDEO CONTENT",
                title = title,
                subtitle = "Original media · High quality",
                originDomain = domain,
                durationBadge = "00:42",
                thumbnailUrl = null,
                qualityChips = listOf("MP4", "H.264", "1080P FHD", "30 FPS"),
                specs = listOf(
                    FloatingSpecItem("Resolution", "1920×1080"),
                    FloatingSpecItem("Frame rate", "30", "FPS"),
                    FloatingSpecItem("Duration", "00:42", "MIN"),
                    FloatingSpecItem("Video codec", "H.264"),
                    FloatingSpecItem("Audio codec", "AAC"),
                    FloatingSpecItem("File size", "18.6", "MB")
                ),
                progressLabel = "Ready to download",
                progressPercent = 0,
                isIndeterminate = false,
                progressDetail = "1080p Full HD MP4",
                progressSpeed = "3.4 Mbps",
                footerDestination = "Saving to Downloads",
                bulgeCaption = "READY TO SAVE",
                showProgressSection = false,
                primaryActionLabel = "Download",
                secondaryActionLabel = "Open App"
            )

            FloatingPreviewSampleState.COMPLETED -> FloatingUiRenderModel(
                statusBadge = "COMPLETED",
                isLivePulsing = false,
                mediaTypeLabel = "SAVED MEDIA",
                title = title,
                subtitle = "Saved to device gallery",
                originDomain = domain,
                durationBadge = "00:42",
                thumbnailUrl = null,
                qualityChips = listOf("MP4", "H.264", "1080P FHD"),
                specs = listOf(
                    FloatingSpecItem("Resolution", "1920×1080"),
                    FloatingSpecItem("Frame rate", "30", "FPS"),
                    FloatingSpecItem("Duration", "00:42", "MIN"),
                    FloatingSpecItem("Video codec", "H.264"),
                    FloatingSpecItem("Audio codec", "AAC"),
                    FloatingSpecItem("File size", "18.6", "MB")
                ),
                progressLabel = "Saved successfully",
                progressPercent = 100,
                isIndeterminate = false,
                progressDetail = "Downloads/InstaFlow",
                progressSpeed = "100%",
                footerDestination = "Saved to Downloads",
                bulgeCaption = "SAVED",
                showProgressSection = true,
                primaryActionLabel = "Open File",
                secondaryActionLabel = "Done",
                isSuccess = true
            )

            FloatingPreviewSampleState.IDLE -> FloatingUiRenderModel(
                statusBadge = "IDLE",
                isLivePulsing = false,
                mediaTypeLabel = "MEDIA ENGINE",
                title = "InstaFlow Downloader",
                subtitle = "Paste or share a supported URL",
                originDomain = domain,
                durationBadge = "",
                thumbnailUrl = null,
                qualityChips = listOf("IG", "YT", "TT", "FB"),
                specs = listOf(
                    FloatingSpecItem("Engine", "yt-dlp"),
                    FloatingSpecItem("Mode", "Native"),
                    FloatingSpecItem("Storage", "Gallery"),
                    FloatingSpecItem("Queue", "Idle"),
                    FloatingSpecItem("Privacy", "Local"),
                    FloatingSpecItem("Status", "Ready")
                ),
                progressLabel = "Waiting for media",
                progressPercent = 0,
                isIndeterminate = false,
                progressDetail = "No active transfers",
                progressSpeed = "",
                footerDestination = "Saving to Downloads",
                bulgeCaption = "IDLE",
                showProgressSection = false,
                primaryActionLabel = "Inspect",
                secondaryActionLabel = "Open App"
            )
        }
    }

    private fun buildQualityChips(format: MediaFormat?, fpsText: String?): List<String> {
        if (format == null) return listOf("MP4", "HD")
        val chips = mutableListOf<String>()
        chips.add(format.container.uppercase(Locale.US).ifBlank { "MP4" })
        val codecShort = format.codec.substringBefore("/").trim().uppercase(Locale.US)
        if (codecShort.isNotBlank() && codecShort != "UNKNOWN") {
            chips.add(codecShort.take(8))
        }
        val resTag = when {
            format.qualityTag.isNotBlank() -> format.qualityTag.uppercase(Locale.US)
            format.resolution.contains("1080") -> "1080P FHD"
            format.resolution.contains("720") -> "720P HD"
            format.resolution.isNotBlank() -> format.resolution.take(10)
            else -> ""
        }
        if (resTag.isNotBlank()) chips.add(resTag)
        if (!fpsText.isNullOrBlank() && fpsText != "Auto" && fpsText != "—") {
            chips.add("$fpsText FPS")
        }
        return chips.distinct().take(4)
    }

    private fun domainFor(platform: MediaPlatform): String = when (platform) {
        MediaPlatform.INSTAGRAM -> "instagram.com"
        MediaPlatform.YOUTUBE -> "youtube.com"
        MediaPlatform.TIKTOK -> "tiktok.com"
        MediaPlatform.FACEBOOK -> "facebook.com"
    }
}
