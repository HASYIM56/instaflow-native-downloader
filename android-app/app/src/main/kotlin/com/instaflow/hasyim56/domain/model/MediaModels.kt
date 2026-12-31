package com.instaflow.hasyim56.domain.model

import com.instaflow.hasyim56.floating.ui.FloatingUiConfig
import com.instaflow.hasyim56.subtitle.model.SubtitleSettings

enum class MediaPlatform(val id: String, val label: String) {
    INSTAGRAM("instagram", "Instagram"),
    YOUTUBE("youtube", "YouTube"),
    TIKTOK("tiktok", "TikTok"),
    FACEBOOK("facebook", "Facebook");

    companion object {
        fun fromId(raw: String?): MediaPlatform {
            return when {
                raw.equals("youtube", ignoreCase = true) -> YOUTUBE
                raw.equals("tiktok", ignoreCase = true) -> TIKTOK
                raw.equals("facebook", ignoreCase = true) -> FACEBOOK
                else -> INSTAGRAM
            }
        }
    }
}

enum class MediaType {
    POST,
    REEL,
    VIDEO,
    CAROUSEL
}

enum class DownloadStatus {
    QUEUED,
    FETCHING,
    PROCESSING,
    COMPLETED,
    FAILED,
    CANCELLED
}

data class MediaFormat(
    val id: String,
    val label: String,
    val container: String,
    val resolution: String,
    val codec: String,
    val sizeBytes: Long,
    val hasAudio: Boolean,
    val isAudioOnly: Boolean,
    val sizeEstimated: Boolean = false,
    val sizeSource: String = "unknown",
    val bitrateKbps: Int = 0,
    val verifiedBitrate: Boolean = false,
    val qualityTag: String = "",
    val fps: Double? = null,
    val dynamicRange: String? = null,
    val aspectRatio: String? = null,
    val rawFormatId: String? = null,
    val formatNote: String? = null,
    val protocol: String? = null,
    val audioSampleRate: Int? = null,
    val audioChannels: Int? = null,
    val watermarked: Boolean? = null
)

data class AudioTrackOption(
    val id: String,
    val formatId: String,
    val language: String = "",
    val languageName: String = "Unknown",
    val formatNote: String = "",
    val codec: String = "",
    val container: String = "",
    val bitrateKbps: Int = 0,
    val sampleRate: Int? = null,
    val channels: Int? = null,
    val sizeBytes: Long = 0L,
    val sizeEstimated: Boolean = false,
    val sizeSource: String = "unknown",
    val languagePreference: Int = 0,
    val isOriginal: Boolean = false,
    val isDefault: Boolean = false,
    val isAutoDubbed: Boolean = false,
    val label: String = ""
)

data class MediaMetadata(
    val postId: String,
    val normalizedUrl: String,
    val mediaType: MediaType,
    val authorHandle: String,
    val authorName: String,
    val caption: String,
    val thumbnailUrl: String?,
    val durationSec: Double,
    val publishedAt: String,
    val sourceMode: String,
    val requiresAuth: Boolean,
    val formats: List<MediaFormat>,
    val embedUrl: String? = null,
    val availableMaxAudioKbps: Int = 0,
    val platform: MediaPlatform = MediaPlatform.INSTAGRAM,
    val targetFolder: String? = null,
    val tikTokDetails: TikTokInspectionMetadata? = null,
    val facebookDetails: FacebookInspectionMetadata? = null,
    val audioTracks: List<AudioTrackOption> = emptyList()
)

data class DownloadRecord(
    val id: String,
    val postId: String,
    val normalizedUrl: String,
    val mediaType: MediaType,
    val formatId: String,
    val formatLabel: String,
    val container: String,
    val authorHandle: String,
    val caption: String,
    val status: DownloadStatus,
    val progress: Int,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val attempt: Int,
    val localUri: String?,
    val fileName: String?,
    val errorCode: String?,
    val errorMessage: String?,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val thumbnailUrl: String? = null,
    val storageMode: String? = null,
    val lifecycleStage: String = status.name,
    val contentChecksum: String? = null
) {
    val platform: MediaPlatform
        get() = when {
            normalizedUrl.contains("tiktok.com", ignoreCase = true) ||
                fileName?.startsWith("tiktok_", ignoreCase = true) == true -> MediaPlatform.TIKTOK
            normalizedUrl.contains("facebook.com", ignoreCase = true) ||
                normalizedUrl.contains("fb.watch", ignoreCase = true) ||
                normalizedUrl.contains("fb.com", ignoreCase = true) ||
                fileName?.startsWith("facebook_", ignoreCase = true) == true -> MediaPlatform.FACEBOOK
            normalizedUrl.contains("youtube.com", ignoreCase = true) ||
                normalizedUrl.contains("youtube-nocookie.com", ignoreCase = true) ||
                normalizedUrl.contains("youtu.be", ignoreCase = true) ||
                fileName?.startsWith("youtube_", ignoreCase = true) == true -> MediaPlatform.YOUTUBE
            else -> MediaPlatform.INSTAGRAM
        }

    val subFolder: String?
        get() = when {
            platform == MediaPlatform.TIKTOK -> "TikTok"
            platform == MediaPlatform.FACEBOOK -> "Facebook"
            platform == MediaPlatform.YOUTUBE -> "Youtube"
            container.lowercase() in setOf("jpg", "jpeg", "png", "webp") ||
                formatId.lowercase() in setOf("original_image", "carousel_images", "carousel_all") -> "InstaFlow_Images"
            else -> null
        }
}

enum class AppTheme(
    val id: String,
    val label: String,
    val description: String,
    val isDark: Boolean
) {
    PITCH_BLACK(
        id = "pitch",
        label = "Pitch Black",
        description = "Ultra-deep obsidian canvas with crisp white accents",
        isDark = true
    ),
    SOFT_CHARCOAL(
        id = "charcoal",
        label = "Soft Charcoal",
        description = "Cozy layered charcoal surfaces with balanced contrast",
        isDark = true
    ),
    MINIMAL_WHITE(
        id = "light",
        label = "Minimal White",
        description = "Clean porcelain surfaces with deep ink highlights",
        isDark = false
    ),
    DARK_SILVER(
        id = "dark_silver",
        label = "Dark Silver",
        description = "Modern cartoon dark silver surfaces with soft pastel accents",
        isDark = true
    ),
    VELORIS(
        id = "veloris",
        label = "Veloris",
        description = "Pure Obsidian Gold & M3 surfaces with Bricolage Grotesque & IBM Plex Mono",
        isDark = true
    ),
    DARK_SMOOTH_MINT(
        id = "dark_smooth_mint",
        label = "Dark Smooth Mint",
        description = "Absolute black canvas with calm dark tonal layers, controlled mint accents, Nunito & Plus Jakarta Sans",
        isDark = true
    ),
    MATTE_TACTILE(
        id = "matte_tactile",
        label = "Matte Tactile",
        description = "Matte dark graphite surfaces with gummy tactile pills, inner highlights, and rounded Nunito typography",
        isDark = true
    );

    companion object {
        fun fromId(id: String?, fallbackDark: Boolean = true): AppTheme {
            return entries.firstOrNull { it.id == id }
                ?: if (fallbackDark) PITCH_BLACK else MINIMAL_WHITE
        }
    }
}

data class UserPreferences(
    val darkMode: Boolean = true,
    val themeId: String = AppTheme.PITCH_BLACK.id,
    val autoPreview: Boolean = true,
    val hapticFeedback: Boolean = true,
    val biometricLockEnabled: Boolean = false,
    val defaultFormatId: String = "hd_1080p",
    val onboardingCompleted: Boolean = false,
    val outputFormat: String = "auto",
    val wifiOnlyDownloads: Boolean = false,
    val notificationsEnabled: Boolean = true,
    val vibrateOnComplete: Boolean = true,
    val customStorageUri: String? = null,
    val aiSubtitleSettings: SubtitleSettings = SubtitleSettings(),
    val floatingPopupEnabled: Boolean = true,
    val clipboardDetectionEnabled: Boolean = false,
    val floatingUiConfig: FloatingUiConfig = FloatingUiConfig(),
    val duplicateDetectionEnabled: Boolean = true,
    val customNotificationBarEnabled: Boolean = true
)

sealed interface AppResult<out T> {
    data class Success<T>(val data: T) : AppResult<T>
    data class Error(
        val code: String,
        val message: String,
        val retryable: Boolean = false
    ) : AppResult<Nothing>
}
