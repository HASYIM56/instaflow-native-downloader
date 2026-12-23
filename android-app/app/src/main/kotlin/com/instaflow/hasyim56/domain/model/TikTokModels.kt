package com.instaflow.hasyim56.domain.model

enum class TikTokLifecycleState {
    QUEUED,
    INITIALIZING,
    VALIDATING,
    EXTRACTING,
    READY,
    DOWNLOADING,
    PROCESSING,
    SAVING,
    COMPLETED,
    FAILED,
    CANCELLED
}

enum class TikTokQualityTier {
    BEST,
    MEDIUM,
    LOW,
    AUDIO,
    MANUAL
}

/**
 * Metadata hasil inspeksi TikTok dari yt-dlp (`extract_info(url, download=False)`).
 * Dipisahkan secara eksplisit dari daftar format yang dapat diunduh dan info file final.
 */
data class TikTokInspectionMetadata(
    val videoId: String?,
    val title: String?,
    val description: String?,
    val uploader: String?,
    val uploaderId: String?,
    val creator: String?,
    val channel: String?,
    val channelId: String?,
    val webpageUrl: String?,
    val originalUrl: String?,
    val extractor: String?,
    val extractorKey: String?,
    val thumbnailUrl: String?,
    val thumbnailWidth: Int?,
    val thumbnailHeight: Int?,
    val uploadDate: String?,
    val timestamp: Long?,
    val durationSec: Double?,
    val durationFormatted: String?,
    val categories: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val viewCount: Long?,
    val likeCount: Long?,
    val commentCount: Long?,
    val repostCount: Long?,
    val availability: String?,
    val track: String? = null,
    val artist: String? = null,
    val extraMetadata: Map<String, String> = emptyMap()
)

/**
 * Detail teknis satu format stream TikTok yang benar-benar tersedia dari extractor.
 */
data class TikTokFormatInfo(
    val formatId: String,
    val formatNote: String?,
    val resolution: String?,
    val width: Int?,
    val height: Int?,
    val aspectRatio: String?,
    val fps: Double?,
    val vcodec: String?,
    val acodec: String?,
    val audioSampleRate: Int?,
    val audioChannels: Int?,
    val vbr: Double?,
    val abr: Double?,
    val tbr: Double?,
    val filesize: Long?,
    val filesizeApprox: Long?,
    val sizeBytes: Long,
    val sizeEstimated: Boolean,
    val sizeSource: String,
    val ext: String,
    val protocol: String?,
    val dynamicRange: String?,
    val qualityEstimate: String,
    val hasVideo: Boolean,
    val hasAudio: Boolean,
    val isAudioOnly: Boolean,
    val watermarked: Boolean
)

/**
 * Informasi file final setelah unduhan selesai dan terverifikasi.
 */
data class TikTokFinalFileInfo(
    val filePath: String,
    val fileName: String,
    val sizeBytes: Long,
    val extension: String,
    val mimeType: String,
    val resolution: String?,
    val width: Int?,
    val height: Int?,
    val videoCodec: String?,
    val audioCodec: String?,
    val durationSec: Double?,
    val durationFormatted: String?,
    val valid: Boolean,
    val validationMessage: String
)
